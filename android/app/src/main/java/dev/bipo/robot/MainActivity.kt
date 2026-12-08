package dev.bipo.robot

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.os.VibrationEffect
import android.os.Vibrator
import org.json.JSONObject
import java.util.Locale

/**
 * The whole app is one screen: a full-screen WebView with Bipo's face (web/index.html).
 * Kotlin only does what the web page cannot do by itself:
 *  - keep the screen on, hide system bars, ask for the microphone;
 *  - speak with Android text-to-speech;
 *  - vibrate, open Android settings.
 * JavaScript calls it through the object `window.BipoNative`.
 */
class MainActivity : Activity() {

    private lateinit var web: WebView
    private var tts: TextToSpeech? = null
    private var ttsStatus = "starting"   // starting | ok | no-russian | error
    private var pitch = 1.7f             // higher = smaller, cuter robot
    private var rate = 1.05f

    /** Microphone: speech commands + loudness. Events go straight to the page. */
    private val ears by lazy {
        Ears(this) { type, value ->
            js("window.bipoNativeEvent&&bipoNativeEvent(" + JSONObject.quote(type) + "," + JSONObject.quote(value) + ")")
        }
    }

    /** Front camera face tracking. [eyesWanted] = the page asked for it (Bipo is awake). */
    private val eyes by lazy {
        Eyes(this) { type, value ->
            js("window.bipoNativeEvent&&bipoNativeEvent(" + JSONObject.quote(type) + "," + JSONObject.quote(value) + ")")
        }
    }
    private var eyesWanted = false

    private fun hasCamera() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** Light, proximity and charger. */
    private val senses by lazy {
        Senses(this) { type, value ->
            js("window.bipoNativeEvent&&bipoNativeEvent(" + JSONObject.quote(type) + "," + JSONObject.quote(value) + ")")
        }
    }

    private val prefs by lazy { getSharedPreferences("bipo", MODE_PRIVATE) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // "Exit" pressed earlier: Bipo stays off. As the home screen it just hands over
        // to the normal launcher. Tapping the Bipo app icon turns Bipo on again.
        if (intent.hasCategory(Intent.CATEGORY_LAUNCHER)) prefs.edit().putBoolean("exited", false).apply()
        if (prefs.getBoolean("exited", false)) { openOtherHome(); finish(); return }

        // Only one Bipo at a time (as the home screen and from the app icon Android may
        // start two copies; two copies would fight for the microphone).
        live.toList().forEach { it.finish() }
        live.add(this)

        // Screen never sleeps and shows Bipo even above the lock screen.
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        // Debug builds: the page can be inspected from a PC (chrome://inspect).
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true                 // localStorage for settings
        web.settings.mediaPlaybackRequiresUserGesture = false // sounds without a first tap
        web.settings.allowFileAccess = true
        web.addJavascriptInterface(Bridge(), "BipoNative")

        // The page asks for the microphone (getUserMedia): allow it if Android allowed it.
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    if (hasMic()) request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                    else request.deny()
                }
            }
        }

        // Links never leave Bipo (without this Android would open them in the browser).
        web.webViewClient = WebViewClient()

        web.loadUrl("file:///android_asset/web/index.html")

        val need = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
        startTts()
    }

    /** Called by the page when it is ready to receive sensor events. */
    private fun startSenses() = runOnUiThread { senses.start() }

    private fun hasMic() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        // Tell the page, it will start listening.
        js("window.bipoNativeEvent&&bipoNativeEvent('mic'," + hasMic() + ")")
        if (eyesWanted && hasCamera()) eyes.start()
    }

    // ---------- Text-to-speech ----------

    private fun startTts() {
        tts = TextToSpeech(this) { status ->
            val t = tts
            if (status != TextToSpeech.SUCCESS || t == null) {
                ttsStatus = "error"
            } else {
                val r = t.setLanguage(Locale("ru", "RU"))
                ttsStatus = if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
                    "no-russian" else "ok"
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    // While Bipo speaks, its ears ignore the sound (+0.4 s echo).
                    override fun onStart(id: String) {
                        ears.muteUntil = Long.MAX_VALUE
                        js("window.bipoNativeEvent&&bipoNativeEvent('speak','start')")
                    }
                    override fun onDone(id: String) {
                        ears.muteUntil = System.currentTimeMillis() + 400
                        js("window.bipoNativeEvent&&bipoNativeEvent('speak','done')")
                    }
                    @Deprecated("old API, still required")
                    override fun onError(id: String) = onDone(id)
                })
            }
            js("window.bipoNativeEvent&&bipoNativeEvent('tts','$ttsStatus')")
        }
    }

    /** Run JavaScript in the page (always on the UI thread). */
    private fun js(code: String) = runOnUiThread { if (::web.isInitialized) web.evaluateJavascript(code, null) }

    // ---------- Night mode and exit ----------

    /**
     * Night: microphone and camera off, screen as dark as possible and allowed to switch off
     * by itself (normal screen timeout). [wakeAt] = minutes after midnight to wake up, or -1.
     */
    private fun setNight(on: Boolean, wakeAt: Int) {
        val lp = window.attributes
        if (on) {
            ears.stop()
            eyesWanted = false
            eyes.stop()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            lp.screenBrightness = 0f
            MorningAlarm.set(this, wakeAt)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            MorningAlarm.set(this, -1)
            if (hasMic()) ears.start()
        }
        window.attributes = lp
    }

    /** Switch Bipo off completely and show the normal launcher. */
    private fun exitBipo() {
        prefs.edit().putBoolean("exited", true).apply()
        MorningAlarm.set(this, -1)
        openOtherHome()
        live.toList().forEach { it.finish() }
    }

    /** Start the phone's normal home screen (not Bipo). */
    private fun openOtherHome() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val other = packageManager.queryIntentActivities(home, 0)
            .firstOrNull { it.activityInfo.packageName != packageName }
        if (other != null) {
            startActivity(Intent(home).setClassName(other.activityInfo.packageName, other.activityInfo.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Morning alarm or Home button while Bipo is running. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(MorningAlarm.EXTRA, false)) {
            MorningAlarm.wakeScreen(this)
            setNight(false, -1)
            js("window.bipoNativeEvent&&bipoNativeEvent('morning','true')")
        }
    }

    /** Everything here is callable from JavaScript as BipoNative.xxx(). */
    inner class Bridge {
        @JavascriptInterface
        fun say(text: String) {
            val t = tts ?: return
            if (ttsStatus != "ok") return
            t.setPitch(pitch)
            t.setSpeechRate(rate)
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bipo")
        }

        /**
         * Start listening. [grammarJson] is a JSON array of phrases Bipo understands,
         * for example ["привет","спать","[unk]"]. Can be called again with a new list.
         */
        @JavascriptInterface
        fun listen(grammarJson: String): Boolean {
            if (!hasMic()) return false
            ears.setGrammar(grammarJson)
            ears.start()
            return true
        }

        @JavascriptInterface
        fun senses() = startSenses()

        /** Night mode on/off. wakeAt = minutes after midnight (7:30 = 450) or -1. */
        @JavascriptInterface
        fun night(on: Boolean, wakeAt: Int) = runOnUiThread { setNight(on, wakeAt) }

        /** "Exit" button: microphone, camera, everything off; normal home screen. */
        @JavascriptInterface
        fun exit() = runOnUiThread { exitBipo() }

        /** Turn face tracking on (awake) or off (asleep: saves battery). */
        @JavascriptInterface
        fun eyes(on: Boolean) = runOnUiThread {
            eyesWanted = on
            if (on && hasCamera()) eyes.start() else eyes.stop()
        }

        // ---- Parrot ----
        /** Understand the next phrase (result comes as the "said" event). */
        @JavascriptInterface
        fun parrotRecord(): Boolean {
            if (!hasMic()) return false
            ears.recordClip()
            return true
        }

        /**
         * Debug builds only, called from a computer over ADB/devtools to tune the beat
         * detector: record [seconds] of what the microphone hears into files/debug-[name].pcm
         * (16 kHz mono, 16 bit) using microphone mode [source] ("voice" or "mic").
         * Never called by the face; release builds refuse.
         */
        @JavascriptInterface
        fun debugRecord(seconds: Int, name: String, source: String): Boolean {
            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return false
            if (!hasMic() || !name.matches(Regex("[a-z0-9-]{1,20}"))) return false
            ears.setSource(if (source == "mic") android.media.MediaRecorder.AudioSource.MIC
                           else android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION)
            ears.debugRecord(seconds.coerceIn(1, 60), java.io.File(filesDir, "debug-$name.pcm"))
            return true
        }

        /** Ears ignore sound for [ms] (Bipo plays something itself). */
        @JavascriptInterface
        fun muteEars(ms: Int) {
            ears.muteUntil = maxOf(ears.muteUntil, System.currentTimeMillis() + ms)
        }

        @JavascriptInterface
        fun setVoice(newPitch: Float, newRate: Float) {
            pitch = newPitch.coerceIn(0.5f, 2.5f)
            rate = newRate.coerceIn(0.5f, 2f)
        }

        @JavascriptInterface
        fun info(): String = JSONObject()
            .put("tts", ttsStatus)
            .put("engine", tts?.defaultEngine ?: "")
            .put("mic", hasMic())
            .put("version", appVersion())
            .toString()

        @JavascriptInterface
        fun vibrate(ms: Int) {
            val v = getSystemService(Vibrator::class.java) ?: return
            v.vibrate(VibrationEffect.createOneShot(ms.toLong().coerceIn(1, 1000), VibrationEffect.DEFAULT_AMPLITUDE))
        }

        /** Way out for the owner: open normal Android settings. */
        @JavascriptInterface
        fun openSettings() = runOnUiThread {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        /** Choose which app is the home screen (Bipo or the normal launcher). */
        @JavascriptInterface
        fun openHomeSettings() = runOnUiThread {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    // ---------- Full screen ----------

    /** Phone turned upside down: the camera picture turned too, restart face tracking. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (eyesWanted && hasCamera()) { eyes.stop(); eyes.start() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            // Old API, but the right one for Android 8 (the new one needs Android 11).
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::web.isInitialized) return
        web.onResume()
        if (eyesWanted && hasCamera()) eyes.start()
        js("window.bipoNativeEvent&&bipoNativeEvent('resume',true)")
    }

    override fun onPause() {
        if (::web.isInitialized) {
            eyes.stop()             // other apps (or Android settings) may need the camera
            web.onPause()
        }
        super.onPause()
    }

    /** "Back" does nothing: Bipo is not an app you leave by accident. */
    @Deprecated("old API, still used on Android 8")
    override fun onBackPressed() {}

    override fun onDestroy() {
        live.remove(this)
        if (::web.isInitialized) {
            ears.stop()
            eyes.stop()
            senses.stop()
            tts?.shutdown()
            web.destroy()
        }
        super.onDestroy()
    }

}

/** Version shown in the menu (set by CI from the release tag). */
private fun android.content.Context.appVersion(): String =
    try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }

/** Running Bipo screens (normally exactly one). */
private val live = mutableSetOf<MainActivity>()
