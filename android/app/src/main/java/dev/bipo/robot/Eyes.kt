@file:Suppress("DEPRECATION") // the old Camera API: simplest way to get built-in face detection on Android 8

package dev.bipo.robot

import android.app.Activity
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.view.Surface
import java.util.Locale

/**
 * Bipo's eyes: the front camera finds faces, so Bipo can look at you.
 *
 * Face detection is done by the camera chip itself (no neural network, almost no CPU).
 * No picture is shown, saved or sent anywhere: only the face position is used.
 *
 * Events: ("face", "x,y,size") — x and y from -1 to 1 as seen on the screen
 * (x = -1 left edge, y = -1 top), size = face width / screen width;
 * ("face", "none") when the face is gone; ("eyes", "on|off|unsupported|error ...").
 */
class Eyes(private val activity: Activity, private val onEvent: (String, String) -> Unit) {

    private var camera: Camera? = null
    private var texture: SurfaceTexture? = null
    private var lastFace = 0L
    private var lastSent = 0L
    private var faceVisible = false

    fun start() {
        if (camera != null) return
        val id = (0 until Camera.getNumberOfCameras()).firstOrNull {
            val info = Camera.CameraInfo(); Camera.getCameraInfo(it, info)
            info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
        } ?: run { onEvent("eyes", "unsupported"); return }

        try {
            val cam = Camera.open(id)
            val params = cam.parameters
            if (params.maxNumDetectedFaces <= 0) {
                cam.release(); onEvent("eyes", "unsupported"); return
            }
            // The smallest preview: we never look at the picture, so save CPU and battery.
            params.supportedPreviewSizes.minByOrNull { it.width * it.height }?.let { params.setPreviewSize(it.width, it.height) }
            params.supportedPreviewFpsRange?.minByOrNull { it[1] }?.let { params.setPreviewFpsRange(it[0], it[1]) }
            cam.parameters = params

            // How the camera picture is turned relative to the screen right now.
            val info = Camera.CameraInfo(); Camera.getCameraInfo(id, info)
            val degrees = when (activity.windowManager.defaultDisplay.rotation) {
                Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0
            }
            val displayOrientation = (360 - (info.orientation + degrees) % 360) % 360

            // A preview needs somewhere to go: an invisible texture.
            texture = SurfaceTexture(10)
            cam.setPreviewTexture(texture)
            cam.setFaceDetectionListener { faces, _ -> onFaces(faces, displayOrientation) }
            cam.startPreview()
            cam.startFaceDetection()
            camera = cam
            onEvent("eyes", "on")
        } catch (e: Exception) {
            stop()
            onEvent("eyes", "error " + e.message)
        }
    }

    fun stop() {
        camera?.let {
            try { it.stopFaceDetection() } catch (_: Exception) {}
            try { it.stopPreview() } catch (_: Exception) {}
            it.release()
        }
        camera = null
        texture?.release()
        texture = null
        if (faceVisible) { faceVisible = false; onEvent("face", "none") }
        onEvent("eyes", "off")
    }

    private fun onFaces(faces: Array<Camera.Face>, orientation: Int) {
        val now = System.currentTimeMillis()
        val f = faces.maxByOrNull { it.rect.width() * it.rect.height() }
        if (f == null) {
            // Camera loses a face for a moment quite often: wait 0.8 s before "gone".
            if (faceVisible && now - lastFace > 800) { faceVisible = false; onEvent("face", "none") }
            return
        }
        lastFace = now
        faceVisible = true
        if (now - lastSent < 150) return          // ~6 updates per second is plenty
        lastSent = now

        // Face rect is in camera coordinates -1000..1000. Turn it like the screen,
        // and mirror it (front camera = mirror), so x/y match what the user sees.
        var x = -f.rect.exactCenterX() / 1000f      // mirror
        var y = f.rect.exactCenterY() / 1000f
        repeat(orientation / 90) { val t = x; x = -y; y = t }   // rotate by 90° steps
        val size = maxOf(f.rect.width(), f.rect.height()) / 2000f
        onEvent("face", String.format(Locale.US, "%.3f,%.3f,%.3f", x, y, size))
    }
}
