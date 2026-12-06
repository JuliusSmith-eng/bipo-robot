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
import kotlin.math.sqrt

/**
 * Bipo's ears: one microphone reader for everything.
 *  - offline speech recognition with Vosk, limited to a list of phrases (grammar);
 *  - loudness of the room, 10 times per second.
 *
 * Android 8 lets only one app part use the microphone at a time,
 * so the web page does not open the microphone itself: it gets the loudness from here.
 *
 * Events go to [onEvent]: ("ears", "loading|ready|error ..."), ("level", "0.0123"), ("heard", "привет").
 */
class Ears(private val context: Context, private val onEvent: (String, String) -> Unit) {

    private var model: Model? = null
    @Volatile private var grammar: String? = null   // new phrase list from JavaScript
    @Volatile private var running = false
    @Volatile var muteUntil = 0L                     // ignore sound while Bipo speaks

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
                    val r = recognizer ?: continue

                    // Do not listen to our own voice.
                    if (System.currentTimeMillis() < muteUntil) { r.reset(); continue }

                    if (r.acceptWaveForm(buf, n)) {
                        val text = JSONObject(r.result).optString("text")
                        if (text.isNotBlank()) onEvent("heard", text)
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
