package dev.bipo.robot

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import java.util.Calendar

/**
 * Wakes Bipo up in the morning after night mode: turns the screen on and tells the page.
 * Uses the system alarm clock, so it works even when the phone sleeps deeply.
 */
object MorningAlarm {
    const val EXTRA = "bipo_morning"

    private fun pending(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, MorningReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Light up the screen for a moment (the activity then keeps it on by itself). */
    fun wakeScreen(context: Context) {
        val pm = context.getSystemService(PowerManager::class.java)
        @Suppress("DEPRECATION")
        pm?.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "bipo:morning"
        )?.acquire(5000)
    }

    /** [minutes] after midnight (7:30 = 450); -1 = no alarm. */
    fun set(context: Context, minutes: Int) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pending(context))
        if (minutes < 0) return
        val at = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minutes / 60)
            set(Calendar.MINUTE, minutes % 60)
            set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.timeInMillis, pending(context))
    }
}

class MorningReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MorningAlarm.wakeScreen(context)
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .putExtra(MorningAlarm.EXTRA, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }
}
