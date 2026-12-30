package ai.maytark.kinobot

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat

/**
 * «تحكم كامل» is never silently on: while the accessibility service is connected the phone
 * shows an ongoing notification saying so, and the settings screen shows the same state.
 */
object ControlStatus {

    private const val CHANNEL = "kino_control"
    private const val NOTIFICATION_ID = 7301

    fun serviceEnabled(context: Context): Boolean {
        val expected = ComponentName(context, KinoAccessibilityService::class.java)
        val flat = expected.flattenToString()
        val short = expected.flattenToShortString()
        val raw = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (t: Throwable) {
            null
        } ?: return false
        return raw.split(':').any { it.equals(flat, true) || it.equals(short, true) }
    }

    fun connected(): Boolean = KinoAccessibilityService.connected

    /** One line the UI can show without guessing. */
    fun summary(context: Context): String {
        val store = ControlStore.get(context)
        return when {
            !serviceEnabled(context) -> context.getString(R.string.cs_service_off)
            store.killed -> context.getString(R.string.cs_killed)
            !store.masterEnabled -> context.getString(R.string.cs_service_only)
            else -> context.getString(R.string.cs_on)
        }
    }

    fun refresh(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val on = connected() && serviceEnabled(context) && !ControlStore.get(context).killed
        if (!on) {
            runCatching { nm.cancel(NOTIFICATION_ID) }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL,
                context.getString(R.string.cs_full_control),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = context.getString(R.string.cs_badge_note) }
            nm.createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, ControlActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.cs_controlling))
            .setContentText(context.getString(R.string.cs_short))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }
}
