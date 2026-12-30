package ai.maytark.kinobot

import android.content.Context
import android.provider.ContactsContract

/** One contact the phone actually has, with the number it will dial. */
data class ContactMatch(val name: String, val number: String)

/**
 * The offline call flow: look the name up in the phone's contacts, say what was found, wait
 * for a yes, then dial. Nothing here touches the network — contacts and the dialer are both
 * on the phone.
 */
object CallFlow {

    /** How long he has to say yes before the call is dropped. */
    const val CONFIRM_MS = 5000L

    fun yes(text: String): Boolean {
        val n = LocalIntents.normalize(text)
        if (n.isBlank()) return false
        val words = listOf(
            "اه", "ايه", "أيوه", "ايوه", "تمام", "اتصل", "اتصل عليه", "اتصل عليها",
            "ايوه اتصل", "اه اتصل", "ماشي", "يلا", "أكيد", "اكيد"
        )
        return words.any { w -> n == LocalIntents.normalize(w) || n.startsWith(LocalIntents.normalize(w) + " ") }
    }

    fun no(text: String): Boolean {
        val n = LocalIntents.normalize(text)
        if (n.isBlank()) return false
        val words = listOf("لا", "لأ", "لاء", "بلاش", "الغاء", "إلغاء", "الغي", "إلغي", "مش دلوقتي", "بطل")
        return words.any { w -> n == LocalIntents.normalize(w) || n.startsWith(LocalIntents.normalize(w) + " ") }
    }

    /** «لقيت أحمد — أتصل؟» Said before dialing, so he hears exactly what was found. */
    fun announcement(match: ContactMatch): String = "لقيت ${match.name}، ${spoken(match.number)}. أتصل؟"

    /** More than one contact fits the name: read them and ask which one. */
    fun multiple(matches: List<ContactMatch>): String {
        val names = matches.take(4).joinToString("، ") { it.name }
        return "في أكتر من واحد بنفس الاسم: $names. أي واحد؟"
    }

    fun cancelled(): String = "ألغيت"

    fun noNumber(name: String): String =
        if (name.isBlank()) "مفيش رقم بالاسم ده" else "مفيش رقم بالاسم ده ($name)"

    fun notFound(): String = "مفيش رقم بالاسم ده"

    /** Digits read one by one, so a number is spoken the way people say it. */
    fun spoken(number: String): String = number.filter { it.isDigit() }.map { d ->
        "٠١٢٣٤٥٦٧٨٩"[d - '0']
    }.joinToString(" ")

    /** Every contact whose name contains [name], one entry per distinct number. */
    fun lookup(context: Context, name: String): List<ContactMatch> {
        val query = name.trim()
        if (query.isBlank()) return emptyList()
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val out = LinkedHashMap<String, ContactMatch>()
        try {
            context.contentResolver.query(uri, projection, selection, arrayOf("%$query%"), null)?.use { c ->
                while (c.moveToNext() && out.size < 8) {
                    val display = c.getString(0)?.trim().orEmpty()
                    val raw = c.getString(1)?.trim().orEmpty()
                    if (display.isBlank() || raw.isBlank()) continue
                    val digits = raw.replace(Regex("[^0-9+]"), "")
                    if (digits.count { it.isDigit() } < 4) continue
                    out.putIfAbsent(digits, ContactMatch(display, digits))
                }
            }
        } catch (t: Throwable) {
            return emptyList()
        }
        return out.values.toList()
    }
}
