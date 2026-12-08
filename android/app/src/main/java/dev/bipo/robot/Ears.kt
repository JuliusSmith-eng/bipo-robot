package dev.bipo.robot

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import java.io.File
import kotlin.math.sqrt

/**
 * Bipo's ears: one microphone reader for everything.
 *  - offline speech recognition with Vosk, limited to a list of phrases (grammar);
 *  - loudness of the room, 10 times per second.
 *
 * Android 8 lets only one app part use the microphone at a time,
 * so the web page does not open the microphone itself: it gets the loudness from here.
 *
 *  - "parrot": the next thing somebody says is recognized as free text (the whole
 *    dictionary of the model, not only commands), so Bipo can repeat it with its own voice.
 *
 *  - music: [Beat] finds the beat of music; while music plays, speech recognition rests
 *    (music would keep it busy for nothing, and Bipo is dancing anyway).
 *
 * Events go to [onEvent]: ("ears", "loading|ready|error ..."), ("level", "0.0123"), ("heard", "привет"),
 * ("said", "любой текст" or "" if nothing was understood), ("music", "bpm,msToNextBeat,strength" or "off").
 */
class Ears(private val context: Context, private val onEvent: (String, String) -> Unit) {

    private var model: Model? = null
    @Volatile private var grammar: String? = null   // new phrase list from JavaScript
    @Volatile private var running = false
    @Volatile private var generation = 0             // each start() gets a new number; old loops then quit
    @Volatile var muteUntil = 0L                     // ignore sound while Bipo speaks

    // ---- Parrot: listen to one phrase with the full dictionary ----
    private class Clip {
        val started = System.currentTimeMillis()
        var speaking = false
        var lastLoud = 0L
        val text = StringBuilder()
    }
    @Volatile private var clipRequest = false
    private var clip: Clip? = null
    private val clipPreroll = ArrayDeque<ShortArray>()
    private var freeRecognizer: Recognizer? = null      // no phrase list: understands any words
    private val beat = Beat()

    // ---- Debug recording (see MainActivity.debugRecord) ----
    @Volatile private var debugFile: File? = null
    @Volatile private var debugSamples = 0
    @Volatile private var source = MediaRecorder.AudioSource.VOICE_RECOGNITION

    fun debugRecord(seconds: Int, file: File) { debugSamples = seconds * 16000; debugFile = file }

    /** Microphone mode; a change restarts the microphone. */
    fun setSource(s: Int) {
        if (s == source) return
        source = s
        if (running) { stop(); start() }
    }

    /** Understand the next phrase somebody says (waits up to ~6 s, listens up to ~4 s). */
    fun recordClip() { clipRequest = true }

    @Volatile private var wanted = false               // stop() while the model loads -> don't start
    private var loading = false

    fun start() {
        wanted = true
        if (running) return
        if (model != null) { startLoop(); return }        // after stop(): model is already loaded
        if (loading) return
        loading = true
        onEvent("ears", "loading")
        // The model is inside the APK (assets/model-ru). Vosk needs real files,
        // so on the first start it is copied to the app folder (takes ~10 seconds, once).
        StorageService.unpack(context, "model-ru", "model",
            { m: Model -> model = m; loading = false; if (wanted) startLoop() },
            { e: java.io.IOException -> loading = false; onEvent("ears", "error " + e.message) })
    }

    private var lastGrammar: String? = null

    fun setGrammar(json: String) {
        lastGrammar = json
        grammar = json
    }

    /** One 100 ms piece of the parrot phrase. */
    private fun recordStep(c: Clip, chunk: ShortArray, now: Long, loud: Boolean, m: Model) {
        val r = freeRecognizer ?: Recognizer(m, 16000f).also { freeRecognizer = it }
        if (!c.speaking) {
            // Waiting for the phrase to start; keep 0.2 s before it.
            clipPreroll.addLast(chunk)
            if (clipPreroll.size > 2) clipPreroll.removeFirst()
            if (loud) {
                c.speaking = true
                c.lastLoud = now
                r.reset()
                for (p in clipPreroll) if (r.acceptWaveForm(p, p.size)) addText(c, r.result)
                clipPreroll.clear()
            } else if (now - c.started > 6000) {
                clip = null
                onEvent("said", "")                          // nobody said anything
            }
            return
        }
        if (loud) c.lastLoud = now
        if (r.acceptWaveForm(chunk, chunk.size)) addText(c, r.result)
        if (now - c.lastLoud > 700 || now - c.started > 10000) {
            addText(c, r.finalResult)
            r.reset()
            clip = null
            onEvent("said", c.text.toString().trim())
        }
    }

    private fun addText(c: Clip, json: String) {
        val t = JSONObject(json).optString("text")
        if (t.isNotBlank()) c.text.append(t).append(' ')
    }

    private fun emit(json: String) {
        val text = JSONObject(json).optString("text")
        if (text.isNotBlank()) onEvent("heard", text)
    }

    /** Release the microphone (night mode, exit). start() turns it back on. */
    fun stop() {
        wanted = false
        running = false
        generation++
        clip = null
    }

    @SuppressLint("MissingPermission") // checked by MainActivity before start()
    private fun startLoop() {
        val m = model ?: return
        val myGen = ++generation
        running = true
        Thread({
            val rate = 16000
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            // After stop() the previous loop may need a moment to release the microphone.
            var rec: AudioRecord? = null
            for (attempt in 1..10) {
                val r = AudioRecord(source, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, rate))
                if (r.state == AudioRecord.STATE_INITIALIZED) { rec = r; break }
                r.release()
                Thread.sleep(300)
            }
            if (rec == null) {
                onEvent("ears", "error microphone busy")
                if (generation == myGen) running = false
                return@Thread
            }
            grammar = lastGrammar                          // same phrase list as before stop()
            var recognizer: Recognizer? = null
            val buf = ShortArray(rate / 10) // 100 ms

            // Speech recognition costs a whole CPU core, so it runs only while someone talks.
            // Quiet room -> only loudness is measured. The last 0.3 s are kept, so the
            // beginning of a word is not lost when the recognizer wakes up.
            val preroll = ArrayDeque<ShortArray>()
            var noiseFloor = 0.005
            var active = false
            var lastLoud = 0L
            // Old versions kept audio recordings of words; now only text is kept.
            File(context.filesDir, "parrot").deleteRecursively()
            beat.reset()
            var debugOut: java.io.OutputStream? = null
            var debugLeft = 0
            rec.startRecording()
            onEvent("ears", "ready")
            try {
                while (running && generation == myGen) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue

                    if (generation == myGen) debugFile?.let { f ->       // not an old loop after a restart
                        debugFile = null
                        debugOut?.close()
                        debugOut = java.io.BufferedOutputStream(java.io.FileOutputStream(f)); debugLeft = debugSamples
                    }
                    debugOut?.let { out ->
                        val m = minOf(n, debugLeft)
                        val bytes = ByteArray(m * 2)
                        for (i in 0 until m) { bytes[2 * i] = buf[i].toInt().toByte(); bytes[2 * i + 1] = (buf[i].toInt() shr 8).toByte() }
                        out.write(bytes); debugLeft -= m
                        if (debugLeft <= 0) { out.close(); debugOut = null; onEvent("debugrec", "done") }
                    }

                    // Loudness for reactions ("loud noise -> scared").
                    var sum = 0.0
                    for (i in 0 until n) { val v = buf[i] / 32768.0; sum += v * v }
                    onEvent("level", String.format(java.util.Locale.US, "%.4f", sqrt(sum / n)))

                    // A new phrase list: make a new recognizer with it.
                    grammar?.let { g ->
                        recognizer?.close()
                        recognizer = Recognizer(m, rate.toFloat()).apply { setGrammar(g) }
                        grammar = null
                    }
                    val now = System.currentTimeMillis()
                    val level = sqrt(sum / n)
                    val loud = level > maxOf(0.008, noiseFloor * 3)

                    // Parrot mode: record instead of recognizing.
                    if (clipRequest) { clipRequest = false; clip = Clip(); clipPreroll.clear(); active = false; recognizer?.reset() }
                    // Music: find the beat. Bipo's own voice is not music, skip it.
                    if (now >= muteUntil) beat.feed(buf, n)?.let { onEvent("music", it) }
                    beat.info?.let { beat.info = null; onEvent("beatinfo", it) }       // for debugging

                    val c = clip
                    if (c != null) {
                        if (now >= muteUntil) recordStep(c, buf.copyOf(n), now, loud, m)
                        continue
                    }

                    val r = recognizer ?: continue

                    // Do not listen to our own voice; rest while music plays.
                    if (now < muteUntil || beat.music) { r.reset(); active = false; preroll.clear(); continue }

                    if (!loud) noiseFloor = noiseFloor * 0.95 + level * 0.05   // learn the room noise
                    if (loud) lastLoud = now

                    if (!active) {
                        preroll.addLast(buf.copyOf(n))
                        if (preroll.size > 3) preroll.removeFirst()
                        if (!loud) continue
                        active = true                                            // someone speaks
                        for (chunk in preroll) {
                            if (r.acceptWaveForm(chunk, chunk.size)) emit(r.result)
                        }
                        preroll.clear()
                        continue
                    }

                    if (r.acceptWaveForm(buf, n)) emit(r.result)
                    if (now - lastLoud > 1200) {                                // quiet again
                        emit(r.finalResult)
                        r.reset()
                        active = false
                    }
                }
            } catch (e: Exception) {
                onEvent("ears", "error " + e.message)
            } finally {
                debugOut?.close()
                rec.stop()
                rec.release()
                recognizer?.close()
                freeRecognizer?.close()
                freeRecognizer = null
                if (generation == myGen) running = false
            }
        }, "bipo-ears").start()
    }
}
