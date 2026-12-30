package ai.maytark.kinobot

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** One notification as the read_notifications tool reports it. */
class NotificationRow(
    val app: String,
    val title: String,
    val text: String,
    val at: Long
)

/**
 * The notification listener only holds recent notifications in memory; the tool reads
 * from here. Nothing is uploaded anywhere.
 */
object NotificationStore {

    private val rows = ArrayList<NotificationRow>()

    @Synchronized
    fun put(app: String, title: String, text: String) {
        rows.add(0, NotificationRow(app, title, text, System.currentTimeMillis()))
        while (rows.size > 60) rows.removeAt(rows.size - 1)
    }

    @Synchronized
    fun clear() {
        rows.clear()
    }

    @Synchronized
    fun recent(limit: Int): List<NotificationRow> {
        val n = minOf(limit, rows.size)
        return ArrayList(rows.subList(0, n))
    }

    fun hasAccess(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val expected = ComponentName(context, InstinctNotificationService::class.java)
        return flat.split(":").any {
            val c = ComponentName.unflattenFromString(it)
            c != null && c.packageName == expected.packageName
        }
    }
}

class InstinctNotificationService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val active = activeNotifications ?: return
            for (sbn in active) add(sbn)
        } catch (_: Throwable) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) add(sbn)
    }

    private fun add(sbn: StatusBarNotification) {
        try {
            val e = sbn.notification.extras
            val title = e.getCharSequence("android.title")?.toString().orEmpty()
            val text = e.getCharSequence("android.text")?.toString().orEmpty()
            if (title.isBlank() && text.isBlank()) return
            val app = try {
                val pm = packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
            } catch (t: Throwable) {
                sbn.packageName
            }
            NotificationStore.put(app, title, text)
        } catch (_: Throwable) {
        }
    }
}
