package ai.maytark.kinobot

import android.content.Context

/**
 * «تحكم كامل» state: whether she turned it on, whether the kill switch is tripped, and the
 * exclusions she picked. Kept in plain SharedPreferences on purpose — it is a list of what
 * the assistant may NOT touch, and it has to be readable by the accessibility service.
 */
class ControlStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("kino_control", Context.MODE_PRIVATE)

    /** She went through the opt-in screen and turned the switch on. */
    var masterEnabled: Boolean
        get() = prefs.getBoolean(K_MASTER, false)
        set(value) {
            prefs.edit().putBoolean(K_MASTER, value).apply()
        }

    /** The one-tap kill switch. Checked on every single action, not only in the UI. */
    var killed: Boolean
        get() = prefs.getBoolean(K_KILLED, false)
        set(value) {
            prefs.edit().putBoolean(K_KILLED, value).apply()
        }

    var exclusions: ControlExclusions
        get() {
            val blocked = prefs.getStringSet(K_CATEGORIES, null)
            val categories = if (blocked == null) {
                ControlCategory.entries.toSet()
            } else {
                ControlCategory.entries.filter { blocked.contains(it.name) }.toSet()
            }
            return ControlExclusions(
                excluded = categories,
                blockedContacts = prefs.getStringSet(K_CONTACTS, emptySet())?.toSet() ?: emptySet(),
                blockedPackages = prefs.getStringSet(K_PACKAGES, emptySet())?.toSet() ?: emptySet()
            )
        }
        set(value) {
            prefs.edit()
                .putStringSet(K_CATEGORIES, value.excluded.map { it.name }.toSet())
                .putStringSet(K_CONTACTS, value.blockedContacts)
                .putStringSet(K_PACKAGES, value.blockedPackages)
                .apply()
        }

    /** True only when she opted in, the service is on, and the kill switch is not tripped. */
    fun active(context: Context): Boolean =
        masterEnabled && !killed && ControlStatus.serviceEnabled(context)

    fun reset() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val K_MASTER = "master"
        private const val K_KILLED = "killed"
        private const val K_CATEGORIES = "categories"
        private const val K_CONTACTS = "contacts"
        private const val K_PACKAGES = "packages"

        @Volatile private var instance: ControlStore? = null

        fun get(context: Context): ControlStore =
            instance ?: synchronized(this) {
                instance ?: ControlStore(context).also { instance = it }
            }
    }
}
