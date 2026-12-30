package ai.maytark.kinobot

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.Calendar

/**
 * Alarms and timers set by the app itself, through [AlarmManager], never by launching the clock
 * app's screen. Starting another app's activity from the background is refused on Android 12+
 * (the Permission Denial he hit), so nothing here opens anyone else's UI.
 *
 * The alarm shows in the system's alarm list through [AlarmManager.setAlarmClock], and the
 * notification is ours, so it works whether or not the phone has a clock app.
 */
object AlarmScheduler {

    const val CHANNEL = "kino_alarm"
    private const val REQ_ALARM = 5101
    private const val REQ_TIMER = 5102

    /** Next real moment for a wall-clock hour and minute: today if still ahead, else tomorrow. */
    fun nextTrigger(hour: Int, minute: Int, now: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun setAlarm(context: Context, hour: Int, minute: Int, label: String): Boolean {
        val at = nextTrigger(hour, minute)
        return schedule(context, at, label.ifBlank { "منبه كينو" }, REQ_ALARM, "alarm")
    }

    fun setTimer(context: Context, seconds: Int, label: String): Boolean {
        val at = System.currentTimeMillis() + seconds.coerceAtLeast(1) * 1000L
        return schedule(context, at, label.ifBlank { "مؤقت كينو" }, REQ_TIMER, "timer")
    }

    private fun schedule(context: Context, at: Long, label: String, req: Int, kind: String): Boolean {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val intent = Intent(context, KinoAlarmReceiver::class.java).apply {
            putExtra(KinoAlarmReceiver.EXTRA_LABEL, label)
            putExtra(KinoAlarmReceiver.EXTRA_KIND, kind)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        val operation = PendingIntent.getBroadcast(context, req, intent, flags)
        val show = PendingIntent.getActivity(
            context,
            req,
            Intent(context, MainActivity::class.java),
            flags
        )
        return try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), operation)
            true
        } catch (t: Throwable) {
            // Some ROMs refuse the clock alarm without the exact-alarm grant; fall back to an
            // inexact one instead of failing at him.
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
                } else {
                    manager.setExact(AlarmManager.RTC_WAKEUP, at, operation)
                }
                true
            } catch (t2: Throwable) {
                try {
                    manager.set(AlarmManager.RTC_WAKEUP, at, operation)
                    true
                } catch (t3: Throwable) {
                    false
                }
            }
        }
    }

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val ch = NotificationChannel(CHANNEL, "المنبه والمؤقت", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "منبهات ومؤقتات كينو"
            enableVibration(true)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        }
        nm.createNotificationChannel(ch)
    }
}

/** Fires when a Kino alarm or timer is due: one notification, our own sound, no other app. */
class KinoAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty().ifBlank { "منبه كينو" }
        val kind = intent?.getStringExtra(EXTRA_KIND).orEmpty()
        AlarmScheduler.createChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, AlarmScheduler.CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(if (kind == "timer") "المؤقت خلص" else "المنبه")
            .setContentText(label)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            nm.notify((System.currentTimeMillis() % 100000).toInt(), n)
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val EXTRA_LABEL = "label"
        const val EXTRA_KIND = "kind"
    }
}
