package dev.bipo.robot

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Hears music and finds its beat, so Bipo can dance in time.
 *
 * Works on the same 16 kHz microphone stream as speech recognition, cheaply:
 *  1. every 10 ms: the spectrum of the last 32 ms (FFT); how much louder each pitch got
 *     since the last frame is the "onset" ("spectral flux"). Drums, but also new notes
 *     and chords give onsets, even when the total loudness hardly changes;
 *  2. every 0.5 s: look for a repeating pattern in the last 5 s of onsets
 *     (autocorrelation). Music repeats at a steady tempo, speech and noise do not;
 *  3. a strong pattern, or a weaker one with the same tempo for 8 s, is music
 *     (speech and noise never repeat like that):
 *     report tempo and the time to the next beat.
 *
 * [feed] returns an event for the face or null:
 *   "bpm,msToNextBeat,strength" while music plays, "off" when it stopped.
 */
class Beat {
    private val hop = 160                       // 10 ms at 16 kHz
    private val size = 500                      // 5 s of onsets
    private val onset = FloatArray(size)
    private val energy = FloatArray(size)       // loudness of each 10 ms frame
    private var pos = 0                         // next write index
    private var filled = 0
    // FFT: 512 samples (32 ms), new frame every 160 samples
    private val fftN = 512
    private val bins = 200                      // 31 Hz .. 6.2 kHz
    private val ring = FloatArray(fftN)
    private val window = FloatArray(fftN) { (0.5 - 0.5 * Math.cos(2 * Math.PI * it / fftN)).toFloat() }
    private val re = DoubleArray(fftN)
    private val im = DoubleArray(fftN)
    private val cosT = DoubleArray(fftN / 2) { Math.cos(2 * Math.PI * it / fftN) }
    private val sinT = DoubleArray(fftN / 2) { -Math.sin(2 * Math.PI * it / fftN) }
    private val rev = IntArray(fftN).also { r ->
        val bitsN = Integer.numberOfTrailingZeros(fftN)
        for (i in 0 until fftN) r[i] = Integer.reverse(i) ushr (32 - bitsN)
    }
    private val mag = DoubleArray(bins)
    private val prevMag = DoubleArray(bins)
    private var havePrev = false
    private var hopBuf = ShortArray(hop)
    private var hopN = 0
    private var framesSinceCheck = 0

    private var hits = 0                        // checks in a row that look like music
    private var misses = 0
    var music = false
        private set
    private var lag = 0                         // beat period in 10 ms frames
    private val recent = IntArray(16)           // last tempo estimates (periods), 8 s
    private var recentPos = 0
    private var recentN = 0

    /** Last check for debugging, "periodicity,bpm,level x 10000"; the reader sets it back to null. */
    @Volatile var info: String? = null

    /** Last estimate, for debugging: periodicity 0..1. */
    var strength = 0.0
        private set

    fun reset() {
        java.util.Arrays.fill(onset, 0f); java.util.Arrays.fill(energy, 0f)
        java.util.Arrays.fill(ring, 0f); havePrev = false
        pos = 0; filled = 0; hopN = 0; framesSinceCheck = 0
        hits = 0; misses = 0; music = false; lag = 0; recentN = 0; recentPos = 0
    }

    fun feed(buf: ShortArray, n: Int): String? {
        var event: String? = null
        for (i in 0 until n) {
            hopBuf[hopN++] = buf[i]
            if (hopN == hop) {
                hopN = 0
                frame()
                if (++framesSinceCheck >= 50) {          // every 0.5 s
                    framesSinceCheck = 0
                    event = check() ?: event
                }
            }
        }
        return event
    }

    private fun frame() {
        var e = 0.0
        System.arraycopy(ring, hop, ring, 0, fftN - hop)
        for (i in 0 until hop) {
            val x = hopBuf[i] / 32768.0
            e += x * x
            ring[fftN - hop + i] = x.toFloat()
        }
        e /= hop
        fft()
        var o = 0.0
        for (k in 0 until bins) {
            val a = re[k + 1]; val b = im[k + 1]
            mag[k] = ln(1.0 + 1000.0 * Math.sqrt(a * a + b * b))
            if (havePrev) o += max(0.0, mag[k] - prevMag[k])
            prevMag[k] = mag[k]
        }
        havePrev = true
        onset[pos] = o.toFloat()
        energy[pos] = e.toFloat()
        pos = (pos + 1) % size
        if (filled < size) filled++
    }

    /** In-place radix-2 FFT of the windowed ring buffer into [re], [im]. */
    private fun fft() {
        for (i in 0 until fftN) { re[rev[i]] = (ring[i] * window[i]).toDouble(); im[rev[i]] = 0.0 }
        var len = 2
        while (len <= fftN) {
            val half = len / 2
            val step = fftN / len
            var i = 0
            while (i < fftN) {
                for (j in 0 until half) {
                    val c = cosT[j * step]; val sn = sinT[j * step]
                    val a = i + j; val b = a + half
                    val tr = re[b] * c - im[b] * sn
                    val ti = re[b] * sn + im[b] * c
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                }
                i += len
            }
            len *= 2
        }
    }

    /** i = 0 is the newest frame. */
    private fun at(i: Int) = onset[(pos - 1 - i + size * 2) % size]

    private fun check(): String? {
        if (filled < 300) return null              // need 3 s of sound first
        val n = filled
        // Something must be playing: the last 4 s louder than a quiet room.
        // (A level that adapts to the room does not work: steady music becomes "the room".)
        val m = 400.coerceAtMost(n)
        var es = 0.0
        for (i in 0 until m) es += energy[(pos - 1 - i + size * 2) % size]
        val level = Math.sqrt(es / m)
        val sounding = level > MIN_LEVEL

        // Only sharp hits count: subtract the local average (0.25 s), so slow swells
        // of sound are not taken for beats. Then remove the overall average.
        val sum = DoubleArray(n + 1)
        for (i in 0 until n) sum[i + 1] = sum[i] + at(i)
        val x = DoubleArray(n) {
            val a = max(0, it - 12); val b = minOf(n, it + 13)
            max(0.0, at(it) - (sum[b] - sum[a]) / (b - a))
        }
        val mean = x.average()
        for (i in 0 until n) x[i] -= mean
        var r0 = 0.0
        for (v in x) r0 += v * v
        if (r0 < 1e-6) return update(false)

        // Tempo 67..200 BPM = 30..90 frames. People hear tempos near 120 BPM most easily.
        var bestLag = 0
        var bestScore = 0.0
        var bestR = 0.0
        for (l in 30..90) {
            var r = 0.0
            for (i in 0 until n - l) r += x[i] * x[i + l]
            r /= r0 * (n - l) / n
            // a real beat repeats again two beats later
            var r2 = 0.0
            if (2 * l < n) { for (i in 0 until n - 2 * l) r2 += x[i] * x[i + 2 * l]; r2 /= r0 * (n - 2 * l) / n }
            val bpm = 6000.0 / l
            val prefer = exp(-0.5 * Math.pow(ln(bpm / 120.0) / ln(2.0) / 0.7, 2.0))
            val score = (r + 0.5 * r2) * (0.6 + 0.4 * prefer)
            if (score > bestScore) { bestScore = score; bestLag = l; bestR = r }
        }
        strength = bestR
        info = String.format(java.util.Locale.US, "%.2f,%.0f,%.0f", bestR, 6000.0 / max(1, bestLag), level * 10000)
        // Drums and melodies give 0.7..1.0, speech at most 0.35, a quiet room about 0.1.
        // A song from a small speaker across the room gives only 0.3..0.5, but its tempo
        // stays the same check after check (or jumps between related tempos like 85 and
        // 125 = counting in 2 or in 3), while for speech and noise it jumps around.
        // Tuned on a phone recording of a real song plus logs of speech and silence.
        recent[recentPos] = bestLag; recentPos = (recentPos + 1) % recent.size
        if (recentN < recent.size) recentN++
        val musicLike = if (music) {
            // already dancing: keep going while the same tempo is still there
            sounding && bestR > 0.15 && near(lag, 8) >= 5
        } else {
            // Each check looks at 5 s, so even speech can keep one "tempo" for a few seconds;
            // the same tempo for 8 s (longer than the window) is music.
            sounding && (bestR > 0.45 || (bestR > 0.25 && recentN == recent.size &&
                near(bestLag, 16) >= 12))
        }
        if (musicLike) {
            // follow small tempo changes; a different tempo starts from scratch
            lag = if (music) (if (kotlin.math.abs(bestLag - lag) <= 2) bestLag else lag) else bestLag
        }
        update(musicLike)?.let { return it }
        if (!music) return null
        // Beat phase: where in the period do onsets line up best (last ~3 s).
        var bestPhase = 0
        var bestSum = -1.0
        for (ph in 0 until lag) {
            var s = 0.0
            var k = ph
            while (k < 300) { s += at(k); if (k + 1 < n) s += 0.5 * at(k + 1); k += lag }
            if (s > bestSum) { bestSum = s; bestPhase = ph }
        }
        val msToNext = (lag - bestPhase) * 10
        return String.format(java.util.Locale.US, "%.1f,%d,%.2f", 6000.0 / lag, msToNext, bestR)
    }

    /** How many of the last [count] tempo estimates belong to the same rhythm as [l]. */
    private fun near(l: Int, count: Int): Int {
        var c = 0
        for (j in 1..minOf(count, recentN)) {
            if (sameRhythm(recent[(recentPos - j + recent.size) % recent.size], l)) c++
        }
        return c
    }

    /** Same period, or double / half / 3:2 of it (one song counted differently). */
    private fun sameRhythm(a: Int, b: Int): Boolean {
        for (k in RELATED) if (kotlin.math.abs(a - b * k) <= maxOf(2.0, 0.04 * a)) return true
        return false
    }

    private companion object {
        val RELATED = doubleArrayOf(1.0, 2.0, 0.5, 1.5, 1 / 1.5)
        /** Average loudness (RMS) below this is a quiet room. Music from a small speaker
         *  across the room measured 0.002..0.005. */
        const val MIN_LEVEL = 0.001
    }

    /** Music starts after 3 good checks in a row (1.5 s) and stops after 4 bad ones (2 s). */
    private fun update(musicLike: Boolean): String? {
        if (musicLike) { hits++; misses = 0 } else { misses++; hits = 0 }
        if (!music && hits >= 3) { music = true }
        else if (music && misses >= 4) { music = false; lag = 0; return "off" }
        return null
    }
}
