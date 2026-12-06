package dev.bipo.robot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager

/**
 * Sensors the web page cannot read by itself:
 *  - light (lux): dark room -> Bipo gets sleepy;
 *  - proximity: a hand near the screen;
 *  - charger plugged / unplugged and battery level.
 * The accelerometer (shaking) works in the page directly, so it is not here.
 *
 * Events: ("light", "12.0"), ("near", "true|false"), ("power", "{\"charging\":true,\"level\":48}")
 */
class Senses(private val context: Context, private val onEvent: (String, String) -> Unit) : SensorEventListener {

    private val sm = context.getSystemService(SensorManager::class.java)
    private var lastLux = -1f
    private var lastLuxTime = 0L
    private var started = false

    private val power = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / maxOf(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100))
            onEvent("power", "{\"charging\":$charging,\"level\":$level}")
        }
    }

    fun start() {
        if (started) return
        started = true
        sm?.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        sm?.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        context.registerReceiver(power, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    fun stop() {
        if (!started) return
        started = false
        sm?.unregisterListener(this)
        try { context.unregisterReceiver(power) } catch (_: Exception) {}
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_LIGHT -> {
                // Send only real changes (or once in 5 s), not 10 values per second.
                val lux = e.values[0]
                val now = System.currentTimeMillis()
                val changed = lastLux < 0 || kotlin.math.abs(lux - lastLux) > maxOf(3f, lastLux * 0.3f)
                if (changed || now - lastLuxTime > 5000) {
                    lastLux = lux
                    lastLuxTime = now
                    onEvent("light", lux.toString())
                }
            }
            Sensor.TYPE_PROXIMITY -> onEvent("near", (e.values[0] < e.sensor.maximumRange).toString())
        }
    }

    override fun onAccuracyChanged(s: Sensor, a: Int) {}
}
