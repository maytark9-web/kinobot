package ai.maytark.kinobot

import java.util.Calendar

/**
 * Time words, the way he actually says them: «بعد دقيقة»، «كمان دقيقتين»، «بعد ربع ساعة»،
 * «بعد ساعة ونص»، «كمان ١٠ دقايق»، «بعد شوية»، «بعد ٣ ساعات»، «الساعة ٧ الصبح».
 *
 * Works on text that already went through [LocalIntents.normalize] (Arabic-Indic digits become
 * Latin, ة becomes ه, diacritics and tatweel are gone). Pure Kotlin, no Android, so it is testable.
 */
object TimeWords {

    class Relative(val seconds: Int, val phrase: String)

    private val UNIT_SECONDS = mapOf(
        "ثانيه" to 1, "ثواني" to 1, "ثانيتين" to 2,
        "دقيقه" to 60, "دقايق" to 60, "دقائق" to 60, "دقيقتين" to 120,
        "ساعه" to 3600, "ساعات" to 3600, "ساعتين" to 7200,
        "يوم" to 86400, "ايام" to 86400
    )

    private val PREFIXES = setOf("بعد", "كمان", "خلال", "بعدين", "من", "دلوقتي")

    private val HALF = setOf("نص", "نصف")
    private val QUARTER = setOf("ربع")
    private val THIRD = setOf("تلت", "ثلت")

    /** «بعد شوية» without a unit: a short, useful default rather than a question. */
    private const val LITTLE_SECONDS = 300

    private fun number(tok: String): Int? {
        tok.toIntOrNull()?.let { return it }
        return LocalIntents.WORD_NUMBERS[tok]
    }

    /**
     * The offset in seconds from now, when the text carries one. Null when there is no time
     * expression at all, so the caller can ask instead of guessing.
     */
    fun relativeSeconds(text: String): Relative? {
        val toks = text.split(" ").filter { it.isNotBlank() }
        if (toks.isEmpty()) return null

        if (toks.contains("شويه") || toks.contains("شوي")) {
            return Relative(LITTLE_SECONDS, "شوية")
        }

        for (i in toks.indices) {
            val unit = UNIT_SECONDS[toks[i]] ?: continue
            val unitTok = toks[i]

            // Quantity: the token before the unit, or a fraction word.
            var amount: Double = 1.0
            var phraseStart = i
            if (i > 0) {
                val prev = toks[i - 1]
                when {
                    number(prev) != null -> {
                        amount = number(prev)!!.toDouble()
                        phraseStart = i - 1
                    }
                    HALF.contains(prev) -> {
                        amount = 0.5
                        phraseStart = i - 1
                    }
                    QUARTER.contains(prev) -> {
                        amount = 0.25
                        phraseStart = i - 1
                    }
                    THIRD.contains(prev) -> {
                        amount = 1.0 / 3.0
                        phraseStart = i - 1
                    }
                }
            }
            if (unitTok == "دقيقتين" || unitTok == "ساعتين" || unitTok == "ثانيتين") amount = 1.0

            // «ونص»، «والربع»، «الا ربع» after the unit.
            if (i + 1 < toks.size) {
                val next = toks[i + 1]
                when {
                    next == "ونص" || next == "ونصف" -> amount += 0.5
                    next == "وربع" -> amount += 0.25
                    next == "والربع" -> amount += 0.25
                    next == "الا" && i + 2 < toks.size && QUARTER.contains(toks[i + 2]) -> amount -= 0.25
                }
            }

            // A relative expression needs a relative word, unless the sentence is a reminder.
            val window = toks.subList(maxOf(0, phraseStart - 3), phraseStart)
            val hasPrefix = window.any { PREFIXES.contains(it) } ||
                toks.any { it in setOf("منبه", "مؤقت", "موقت", "تايمر", "فكرني", "نبهني", "صحيني", "عد") }
            if (!hasPrefix) continue

            val seconds = (amount * unit).toInt()
            if (seconds <= 0) continue
            val phrase = toks.subList(phraseStart, minOf(toks.size, i + 2)).joinToString(" ")
            return Relative(seconds, phrase)
        }
        return null
    }

    private fun period(text: String): Int {
        val pm = listOf(
            "بليل", "بالليل", "العصر", "بالعصر", "المغرب", "بالمغرب", "مسا", "مساء",
            "بعد الضهر", "بعد الظهر", "pm", "الليل"
        ).any { text.contains(it) }
        val am = listOf("الصبح", "صباح", "الفجر", "قبل الضهر", "قبل الظهر", "am").any { text.contains(it) }
        return when {
            pm -> 1
            am -> -1
            else -> 0
        }
    }

    /**
     * An absolute clock time resolved to the next real moment: «الساعة 7» at 5 PM is 7 PM
     * tonight, «الساعة 7 الصبح» is tomorrow morning. Returns 24h hour and minute.
     */
    fun absoluteClock(text: String, nowMillis: Long): Pair<Int, Int>? {
        val colon = Regex("(\\d{1,2})\\s*[:.]\\s*(\\d{1,2})").find(text)
        var hour: Int?
        var minute = 0
        if (colon != null) {
            hour = colon.groupValues[1].toIntOrNull()
            minute = colon.groupValues[2].toIntOrNull() ?: 0
        } else {
            hour = null
            for (tok in text.split(" ")) {
                val n = number(tok)
                if (n != null && n in 0..23) {
                    hour = n
                    break
                }
            }
        }
        if (hour == null) return null

        if (text.contains("ونص")) minute = 30
        if (text.contains("والربع") || text.contains("وربع")) minute = 15
        if (text.contains("الا ربع")) minute = 45
        if (text.contains("الا تلت")) minute = 40
        minute = minute.coerceIn(0, 59)

        val p = period(text)
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val base = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val candidates = ArrayList<Int>()
        when {
            p > 0 -> {
                val night = text.contains("ليل") || text.contains("مسا") || text.contains("مساء")
                val h24 = when {
                    hour == 12 && night -> 0
                    hour in 1..11 -> hour + 12
                    else -> hour
                }
                candidates.add(h24)
            }
            p < 0 -> {
                val h24 = if (hour == 12) 0 else hour
                candidates.add(h24)
            }
            else -> {
                if (hour in 0..23 && hour > 12) {
                    candidates.add(hour)
                } else {
                    // 12-hour clock with no marker: whichever comes next.
                    val h = if (hour == 0) 12 else hour
                    val first = if (h in 1..11) h else 0
                    val second = if (h in 1..11) h + 12 else 12
                    candidates.add(first)
                    candidates.add(second)
                }
            }
        }

        var best: Calendar? = null
        for (h in candidates) {
            val c = base.clone() as Calendar
            c.set(Calendar.HOUR_OF_DAY, h)
            c.set(Calendar.MINUTE, minute)
            if (c.timeInMillis <= now.timeInMillis) c.add(Calendar.DAY_OF_YEAR, 1)
            if (best == null || c.timeInMillis < best!!.timeInMillis) best = c
        }
        val chosen = best ?: return null
        return Pair(chosen.get(Calendar.HOUR_OF_DAY), chosen.get(Calendar.MINUTE))
    }

    /** «6:05 الصبح» — what the app says back so a mishear is caught before the alarm is set. */
    fun humanClock(hour: Int, minute: Int): String {
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        val suffix = if (hour < 12) "الصبح" else "بالليل"
        val mm = if (minute < 10) "0$minute" else "$minute"
        return "$h12:$mm $suffix"
    }

    fun humanDuration(seconds: Int): String {
        return when {
            seconds < 60 -> "$seconds ثانية"
            seconds % 3600 == 0 -> "${seconds / 3600} ساعة"
            seconds % 60 == 0 -> "${seconds / 60} دقيقة"
            else -> "${seconds / 60} دقيقة و ${seconds % 60} ثانية"
        }
    }
}
