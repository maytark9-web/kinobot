package ai.maytark.kinobot

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Finds the app a spoken name refers to: an Arabic/English alias index first, then a fuzzy
 * match on the launcher labels of the installed apps. When two installed apps both fit,
 * the caller asks «تقصدي أنهي واحد؟» instead of picking one silently.
 */
object AppResolver {

    sealed class AppMatch {
        class One(val intent: Intent, val label: String) : AppMatch()
        class Many(val options: List<Pair<String, Intent>>) : AppMatch()
        object None : AppMatch()
    }

    /** Arabic and English names, both folded to the same normalised key. */
    private val ALIASES: Map<String, String> = mapOf(
        "واتساب" to "com.whatsapp", "واتس" to "com.whatsapp", "وتساب" to "com.whatsapp", "whatsapp" to "com.whatsapp",
        "فيسبوك" to "com.facebook.katana", "فيس" to "com.facebook.katana", "facebook" to "com.facebook.katana",
        "ماسنجر" to "com.facebook.orca", "مسنجر" to "com.facebook.orca", "messenger" to "com.facebook.orca",
        "يوتيوب" to "com.google.android.youtube", "يوتوب" to "com.google.android.youtube", "youtube" to "com.google.android.youtube",
        "تليجرام" to "org.telegram.messenger", "تلجرام" to "org.telegram.messenger", "تلغرام" to "org.telegram.messenger", "telegram" to "org.telegram.messenger",
        "انستجرام" to "com.instagram.android", "انستا" to "com.instagram.android", "انستقرام" to "com.instagram.android", "instagram" to "com.instagram.android",
        "تيك توك" to "com.zhiliaoapp.musically", "تيكتوك" to "com.zhiliaoapp.musically", "tiktok" to "com.zhiliaoapp.musically",
        "تويتر" to "com.twitter.android", "twitter" to "com.twitter.android", "x" to "com.twitter.android",
        "جوجل" to "com.google.android.googlequicksearchbox", "google" to "com.google.android.googlequicksearchbox",
        "كروم" to "com.android.chrome", "chrome" to "com.android.chrome", "المتصفح" to "com.android.chrome", "براوزر" to "com.android.chrome",
        "خرايط" to "com.google.android.apps.maps", "خرايط جوجل" to "com.google.android.apps.maps", "maps" to "com.google.android.apps.maps",
        "جوجل ماب" to "com.google.android.apps.maps", "google maps" to "com.google.android.apps.maps",
        "سبوتيفاي" to "com.spotify.music", "سبوتفاي" to "com.spotify.music", "spotify" to "com.spotify.music",
        "نتفليكس" to "com.netflix.mediaclient", "نتفلكس" to "com.netflix.mediaclient", "netflix" to "com.netflix.mediaclient",
        "جيميل" to "com.google.android.gm", "الايميل" to "com.google.android.gm", "ايميل" to "com.google.android.gm", "gmail" to "com.google.android.gm",
        "التقويم" to "com.google.android.calendar", "calendar" to "com.google.android.calendar",
        "كاميرا" to "camera", "الكاميرا" to "camera", "camera" to "camera",
        "المعرض" to "gallery", "الصور" to "gallery", "gallery" to "gallery", "photos" to "gallery",
        "الاعدادات" to "settings", "settings" to "settings",
        "الهاتف" to "dialer", "التليفون" to "dialer", "phone" to "dialer", "dialer" to "dialer",
        "الرسايل" to "sms", "الرسائل" to "sms", "messages" to "sms", "sms" to "sms",
        "الحاسبه" to "calculator", "calculator" to "calculator",
        "الساعه" to "clock", "المنبه" to "clock", "clock" to "clock",
        "كينو" to "ai.maytark.kinobot", "kino" to "ai.maytark.kinobot"
    )

    private val SYSTEM_ALIASES: Map<String, String> = mapOf(
        "camera" to "android.media.action.IMAGE_CAPTURE",
        "settings" to "android.settings.SETTINGS",
        "dialer" to "android.intent.action.DIAL",
        "sms" to "android.intent.action.SENDTO",
        "calculator" to "android.intent.category.APP_CALCULATOR",
        "clock" to "android.intent.category.APP_ALARM_CLOCK"
    )

    fun resolve(context: Context, rawName: String): Intent? {
        return when (val m = resolveAll(context, rawName)) {
            is AppMatch.One -> m.intent
            is AppMatch.Many -> m.options.firstOrNull()?.second
            AppMatch.None -> null
        }
    }

    fun resolveAll(context: Context, rawName: String): AppMatch {
        val n = LocalIntents.normalize(rawName).replace(" ", "")
        if (n.length < 2) return AppMatch.None

        ALIASES[n]?.let { key ->
            SYSTEM_ALIASES[key]?.let { action ->
                val i = systemIntent(action)
                if (i != null) return AppMatch.One(i, systemLabel(action))
            }
            launchIntent(context, key)?.let { return AppMatch.One(it, appLabel(context, key)) }
        }

        val pm = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = try {
            pm.queryIntentActivities(query, 0)
        } catch (t: Throwable) {
            emptyList()
        }
        val exact = LinkedHashMap<String, Pair<String, Intent>>()
        val loose = LinkedHashMap<String, Pair<String, Intent>>()
        for (ri in list) {
            val pkg = ri.activityInfo.packageName
            val label = try {
                LocalIntents.normalize(ri.loadLabel(pm).toString()).replace(" ", "")
            } catch (t: Throwable) {
                pkg
            }
            val intent = launchIntent(context, pkg) ?: continue
            if (label == n || pkg.replace(".", "").contains(n)) {
                exact.putIfAbsent(pkg, Pair(ri.loadLabel(pm).toString(), intent))
            } else if (label.length > 1 && (label.contains(n) || n.contains(label))) {
                loose.putIfAbsent(pkg, Pair(ri.loadLabel(pm).toString(), intent))
            }
        }
        val pool = if (exact.isNotEmpty()) exact else loose
        return when {
            pool.isEmpty() -> AppMatch.None
            pool.size == 1 -> pool.values.first().let { AppMatch.One(it.second, it.first) }
            else -> AppMatch.Many(pool.values.take(4).toList())
        }
    }

    fun labelOf(context: Context, intent: Intent): String {
        return try {
            val ri = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ri?.loadLabel(context.packageManager)?.toString() ?: "التطبيق"
        } catch (t: Throwable) {
            "التطبيق"
        }
    }

    private fun appLabel(context: Context, pkg: String): String {
        return try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (t: Throwable) {
            pkg
        }
    }

    private fun systemLabel(action: String): String = when (action) {
        "android.media.action.IMAGE_CAPTURE" -> "الكاميرا"
        "android.settings.SETTINGS" -> "الإعدادات"
        "android.intent.action.DIAL" -> "الهاتف"
        "android.intent.action.SENDTO" -> "الرسايل"
        "android.intent.category.APP_CALCULATOR" -> "الحاسبة"
        "android.intent.category.APP_ALARM_CLOCK" -> "الساعة"
        else -> "التطبيق"
    }

    private fun launchIntent(context: Context, pkg: String): Intent? {
        if (pkg.contains(".") && !pkg.startsWith("android.")) {
            return try {
                context.packageManager.getLaunchIntentForPackage(pkg)
            } catch (t: Throwable) {
                null
            }
        }
        return null
    }

    private fun systemIntent(action: String): Intent? {
        return when (action) {
            "android.media.action.IMAGE_CAPTURE" -> Intent(action)
            "android.settings.SETTINGS" -> Intent(action)
            "android.intent.action.DIAL" -> Intent(action, android.net.Uri.parse("tel:"))
            "android.intent.action.SENDTO" -> Intent(action, android.net.Uri.parse("smsto:"))
            "android.intent.category.APP_CALCULATOR" -> Intent(Intent.ACTION_MAIN).addCategory(action)
            "android.intent.category.APP_ALARM_CLOCK" -> Intent(Intent.ACTION_MAIN).addCategory(action)
            else -> null
        }
    }
}
