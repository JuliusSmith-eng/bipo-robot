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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Bipo's ears: one microphone reader for everything.
 *  - offline speech recognition with Vosk, limited to a list of phrases (grammar);
 *  - loudness of the room, 10 times per second.
 *
 * Android 8 lets only one app part use the microphone at a time,
 * so the web page does not open the microphone itself: it gets the loudness from here.
 *
 *  - "parrot": records one short word and saves it (filesDir/parrot/<id>.pcm, 16 kHz mono 16-bit).
 *
 * Events go to [onEvent]: ("ears", "loading|ready|error ..."), ("level", "0.0123"), ("heard", "привет"),
 * ("clip", "{\"id\":\"170...\",\"ms\":800}" or "{}" if nothing was said).
 */
class Ears(private val context: Context, private val onEvent: (String, String) -> Unit) {

    private var model: Model? = null
    @Volatile private var grammar: String? = null   // new phrase list from JavaScript
    @Volatile private var running = false
    @Volatile var muteUntil = 0L                     // ignore sound while Bipo speaks

    // ---- Parrot: one recording at a time ----
    private class Clip {
        val started = System.currentTimeMillis()
        val chunks = ArrayList<ShortArray>()
        var speaking = false
        var lastLoud = 0L
        var lastLoudIdx = 0
    }
    @Volatile private var clipRequest = false
    private var clip: Clip? = null
    private val clipPreroll = ArrayDeque<ShortArray>()
    val clipDir: File get() = File(context.filesDir, "parrot").apply { mkdirs() }

    /** Record the next word somebody says (waits up to ~6 s, records up to ~2 s). */
    fun recordClip() { clipRequest = true }

    fun start() {
        if (running || model != null) return
        onEvent("ears", "loading")
        // The model is inside the APK (assets/model-ru). Vosk needs real files,
        // so on the first start it is copied to the app folder (takes ~10 seconds, once).
        StorageService.unpack(context, "model-ru", "model",
            { m: Model -> model = m; startLoop() },
            { e: java.io.IOException -> onEvent("ears", "error " + e.message) })
    }

    fun setGrammar(json: String) {
        grammar = json
    }

    /** One 100 ms piece of the parrot recording. */
    private fun recordStep(c: Clip, chunk: ShortArray, now: Long, loud: Boolean, rate: Int) {
        if (!c.speaking) {
            // Waiting for the word to start; keep 0.2 s before it.
            clipPreroll.addLast(chunk)
            if (clipPreroll.size > 2) clipPreroll.removeFirst()
            if (loud) {
                c.speaking = true
                c.chunks.addAll(clipPreroll)
                c.lastLoud = now
                c.lastLoudIdx = c.chunks.size - 1
            } else if (now - c.started > 6000) {
                clip = null
                onEvent("clip", "{}")                       // nobody said anything
            }
            return
        }
        c.chunks.add(chunk)
        if (loud) { c.lastLoud = now; c.lastLoudIdx = c.chunks.size - 1 }
        val ms = c.chunks.sumOf { it.size } * 1000 / rate
        if (now - c.lastLoud > 500 || ms >= 2200) {
            clip = null
            saveClip(c, rate)
        }
    }

    /** Cut the silence at the end and save as raw 16-bit PCM. */
    private fun saveClip(c: Clip, rate: Int) {
        val keep = c.chunks.subList(0, minOf(c.chunks.size, c.lastLoudIdx + 2))
        val samples = keep.sumOf { it.size }
        if (samples < rate * 3 / 10) { onEvent("clip", "{}"); return }   // shorter than 0.3 s
        val bytes = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (part in keep) for (v in part) bytes.putShort(v)
        val id = System.currentTimeMillis().toString()
        File(clipDir, "$id.pcm").writeBytes(bytes.array())
        onEvent("clip", "{\"id\":\"$id\",\"ms\":${samples * 1000 / rate}}")
    }

    private fun emit(json: String) {
        val text = JSONObject(json).optString("text")
        if (text.isNotBlank()) onEvent("heard", text)
    }

    fun stop() {
        running = false
    }

    @SuppressLint("MissingPermission") // checked by MainActivity before start()
    private fun startLoop() {
        val m = model ?: return
        running = true
        Thread({
            val rate = 16000
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, rate))
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                onEvent("ears", "error microphone busy")
                running = false
                return@Thread
            }
            var recognizer: Recognizer? = null
            val buf = ShortArray(rate / 10) // 100 ms

            // Speech recognition costs a whole CPU core, so it runs only while someone talks.
            // Quiet room -> only loudness is measured. The last 0.3 s are kept, so the
            // beginning of a word is not lost when the recognizer wakes up.
            val preroll = ArrayDeque<ShortArray>()
            var noiseFloor = 0.005
            var active = false
            var lastLoud = 0L
            rec.startRecording()
            onEvent("ears", "ready")
            try {
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue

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
                    val c = clip
                    if (c != null) {
                        if (now >= muteUntil) recordStep(c, buf.copyOf(n), now, loud, rate)
                        continue
                    }

                    val r = recognizer ?: continue

                    // Do not listen to our own voice.
                    if (now < muteUntil) { r.reset(); active = false; preroll.clear(); continue }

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
                rec.stop()
                rec.release()
                recognizer?.close()
                running = false
            }
        }, "bipo-ears").start()
    }
}
