package dev.bipo.robot

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Hears music and finds its beat, so Bipo can dance in time.
 *
 * Works on the same 16 kHz microphone stream as speech recognition, cheaply:
 *  1. every 10 ms: loudness of the whole sound and of the bass (kick drum);
 *     a sudden rise of loudness is an "onset" (a hit, a note);
 *  2. every 0.5 s: look for a repeating pattern in the last 5 s of onsets
 *     (autocorrelation). Music repeats at a steady tempo, speech and noise do not;
 *  3. when the pattern is strong and the sound does not stop, it is music:
 *     report tempo and the time to the next beat.
 *
 * [feed] returns an event for the face or null:
 *   "bpm,msToNextBeat,strength" while music plays, "off" when it stopped.
 */
class Beat {
    private val hop = 160                       // 10 ms at 16 kHz
    private val size = 500                      // 5 s of onsets
    private val onset = FloatArray(size)
    private val loud = BooleanArray(size)
    private var pos = 0                         // next write index
    private var filled = 0
    private var lowY = 0.0                      // bass filter state
    private var prevFull = 0.0
    private var prevLow = 0.0
    private var hopBuf = ShortArray(hop)
    private var hopN = 0
    private var framesSinceCheck = 0
    private var floor = 1e-5                    // quiet-room energy

    private var hits = 0                        // checks in a row that look like music
    private var misses = 0
    var music = false
        private set
    private var lag = 0                         // beat period in 10 ms frames

    private var checks = 0

    /** Last estimate, for debugging: periodicity 0..1. */
    var strength = 0.0
        private set

    fun reset() {
        java.util.Arrays.fill(onset, 0f); java.util.Arrays.fill(loud, false)
        pos = 0; filled = 0; hopN = 0; framesSinceCheck = 0
        hits = 0; misses = 0; music = false; lag = 0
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
        var el = 0.0
        for (i in 0 until hop) {
            val x = hopBuf[i] / 32768.0
            e += x * x
            lowY += 0.06 * (x - lowY)               // ~150 Hz low-pass: bass and kick drum
            el += lowY * lowY
        }
        e /= hop; el /= hop
        val lf = ln(e + 1e-9)
        val ll = ln(el + 1e-9)
        val o = max(0.0, lf - prevFull) + max(0.0, ll - prevLow)
        prevFull = lf; prevLow = ll
        val isLoud = e > floor * 4 && e > 2e-6
        if (!isLoud) floor = floor * 0.99 + e * 0.01
        onset[pos] = o.toFloat()
        loud[pos] = isLoud
        pos = (pos + 1) % size
        if (filled < size) filled++
    }

    /** i = 0 is the newest frame. */
    private fun at(i: Int) = onset[(pos - 1 - i + size * 2) % size]

    private fun check(): String? {
        if (filled < 300) return null              // need 3 s of sound first
        val n = filled
        // Sound must be (almost) continuous: speech has pauses.
        var loudCount = 0
        for (i in 0 until 400.coerceAtMost(n)) if (loud[(pos - 1 - i + size * 2) % size]) loudCount++
        val continuous = loudCount > 0.75 * 400.coerceAtMost(n)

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
        checks++
        if (android.util.Log.isLoggable("BipoBeat", android.util.Log.DEBUG) || checks % 4 == 0)
            android.util.Log.d("BipoBeat", String.format(java.util.Locale.US,
                "r=%.2f bpm=%.0f loud=%d%% music=%b", bestR, 6000.0 / max(1, bestLag), loudCount / 4, music))
        val musicLike = continuous && bestR > 0.3
        if (musicLike) {
            // keep the tempo steady: small changes are noise
            lag = if (lag != 0 && kotlin.math.abs(bestLag - lag) <= 2) lag else bestLag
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

    /** Music starts after 3 good checks in a row (1.5 s) and stops after 4 bad ones (2 s). */
    private fun update(musicLike: Boolean): String? {
        if (musicLike) { hits++; misses = 0 } else { misses++; hits = 0 }
        if (!music && hits >= 3) { music = true }
        else if (music && misses >= 4) { music = false; lag = 0; return "off" }
        return null
    }
}
