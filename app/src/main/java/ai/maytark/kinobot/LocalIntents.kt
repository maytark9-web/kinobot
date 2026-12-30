package ai.maytark.kinobot

import org.json.JSONObject

sealed class LocalResult {
    data class Act(val tool: String, val args: JSONObject) : LocalResult()
    data class Say(val text: String) : LocalResult()
    object Unknown : LocalResult()
}

/**
 * The offline brain: a rule based parser for Egyptian Arabic and English commands.
 * No network, no model. It understands the phrasing May actually uses, not textbook Arabic.
 */
object LocalIntents {

    internal val WORD_NUMBERS: Map<String, Int> = mapOf(
        "صفر" to 0, "واحد" to 1, "واحده" to 1, "اتنين" to 2, "تنين" to 2, "تلاته" to 3, "ثلاثه" to 3,
        "اربعه" to 4, "خمسه" to 5, "سته" to 6, "سبعه" to 7, "تمانيه" to 8, "تمنيه" to 8, "تسعه" to 9,
        "عشره" to 10, "حداشر" to 11, "احداشر" to 11, "اتناشر" to 12, "تلاتاشر" to 13, "اربعتاشر" to 14,
        "خمستاشر" to 15, "ستاشر" to 16, "سبعتاشر" to 17, "تمنتاشر" to 18, "تسعتاشر" to 19, "عشرين" to 20,
        "تلاتين" to 30, "اربعين" to 40, "خمسين" to 50, "ستين" to 60,
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
        "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "twenty" to 20, "thirty" to 30
    )

    fun args(vararg pairs: Pair<String, Any>): JSONObject {
        val o = JSONObject()
        for ((k, v) in pairs) o.put(k, v)
        return o
    }

    fun normalize(input: String): String {
        val sb = StringBuilder()
        for (ch in input.trim().lowercase()) {
            val mapped = when (ch) {
                'أ', 'إ', 'آ', 'ٱ', 'ٲ', 'ٳ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                'ـ' -> ' '
                in '\u064B'..'\u065F' -> ' '
                '\u0670' -> ' '
                '؟', '،', '؛', '٬', '۔', '“', '”', '‘', '’' -> ' '
                in '٠'..'٩' -> ('0' + (ch - '٠'))
                in '۰'..'۹' -> ('0' + (ch - '۰'))
                else -> ch
            }
            sb.append(mapped)
        }
        var s = sb.toString()
        s = s.replace(Regex("\\s+"), " ")
        s = s.replace(Regex("[\\p{Punct}&&[^%:.+/-]]"), " ")
        s = s.replace(Regex("\\s+"), " ")
        return s.trim()
    }

    private fun tokens(t: String): List<String> = t.split(" ").filter { it.isNotBlank() }

    private fun hasWord(t: String, vararg words: String): Boolean {
        val toks = tokens(t)
        return words.any { w -> toks.contains(w) }
    }

    private fun hasAny(t: String, vararg parts: String): Boolean = parts.any { t.contains(it) }

    private fun tokenNumber(tok: String): Int? {
        tok.toIntOrNull()?.let { return it }
        return WORD_NUMBERS[tok]
    }

    private fun firstNumber(t: String): Int? {
        for (tok in tokens(t)) {
            val n = tokenNumber(tok)
            if (n != null) return n
        }
        return null
    }

    private fun afterTrigger(t: String, triggers: List<String>): String? {
        for (tr in triggers) {
            val i = t.indexOf(tr)
            if (i < 0) continue
            var rest = t.substring(i + tr.length).trim()
            rest = rest.replace(Regex("^(بي|ب|علي|على|ل|الي|إلى|مع)\\s+"), "").trim()
            if (rest.length > 2 && (rest.startsWith("ب") || rest.startsWith("ل"))) {
                val stripped = rest.substring(1).trim()
                if (stripped.isNotEmpty()) rest = stripped
            }
            rest = rest.replace(Regex("^(من|في)\\s+"), "").trim()
            if (rest.isNotBlank()) return rest
        }
        return null
    }

    private fun period(text: String): Int {
        val pm = hasAny(
            text, "بليل", "بالليل", "العصر", "بالعصر", "المغرب", "بالمغرب", "مسا", "مساء",
            "بعد الضهر", "بعد الظهر", "pm"
        )
        val am = hasAny(text, "الصبح", "صباح", "الفجر", "قبل الضهر", "قبل الظهر", "am")
        return when {
            pm -> 1
            am -> -1
            else -> 0
        }
    }

    private fun to24(hour: Int, text: String): Int {
        var h = hour
        val p = period(text)
        if (p > 0 && h in 1..11) h += 12
        if (p < 0 && h == 12) h = 0
        if (p == 0 && h in 1..7) h += 12 // «الساعة ٧» بعد الضهر افتراضيًا في الكلام العادي
        return h % 24
    }

    private fun clock(text: String): Pair<Int, Int>? {
        val colon = Regex("(\\d{1,2})\\s*[:.٫]\\s*(\\d{1,2})").find(text)
        if (colon != null) {
            val h = colon.groupValues[1].toIntOrNull() ?: return null
            val m = colon.groupValues[2].toIntOrNull() ?: 0
            return Pair(to24(h, text), m.coerceIn(0, 59))
        }
        val hour = firstNumber(text) ?: return null
        var minute = 0
        if (hasAny(text, "ونص", "و نص")) minute = 30
        if (hasAny(text, "والربع", "و الربع", "وربع")) minute = 15
        if (hasAny(text, "الا ربع", "إلا ربع")) minute = 45
        if (hasAny(text, "الا تلت", "إلا تلت")) minute = 40
        if (hour !in 0..23) return null
        return Pair(to24(hour, text), minute)
    }

    private fun durationSeconds(text: String): Int? {
        val m = Regex("(\\d{1,4}|[\\p{L}]+)\\s*(ثانيه|ثواني|دقيقه|دقيقتين|دقايق|دقائق|ساعه|ساعتين|ساعات)")
            .find(text) ?: return null
        val n = tokenNumber(m.groupValues[1]) ?: return null
        val unit = m.groupValues[2]
        return when (unit) {
            "ثانيه", "ثواني" -> n
            "ساعه", "ساعتين", "ساعات" -> n * 3600
            else -> n * 60
        }
    }

    private fun messageText(text: String): String? {
        val m = Regex("(?:وقول(?:ه|ها|لهم)?|بتقول|يقول|رسالتها|النص|مكتوب فيها|قول)\\s+(.+)$").find(text)
        val raw = m?.groupValues?.get(1)?.trim()
        return raw?.ifBlank { null }
    }

    fun parse(raw: String, rules: List<AliasRule> = emptyList(), now: Long = System.currentTimeMillis()): LocalResult {
        var t = normalize(raw)
        if (t.isBlank()) return LocalResult.Unknown

        // A rule she taught it after a misfire wins over the generic parser.
        if (rules.isNotEmpty()) {
            val hit = rules.sortedByDescending { normalize(it.said).length }
                .firstOrNull { r ->
                    val key = normalize(r.said)
                    key.isNotBlank() && (t == key || t.contains(key))
                }
            if (hit != null) return LocalResult.Act(hit.tool, JSONObject(hit.args.toString()))
        }

        t = WakeWords.strip(t)
        if (t.isBlank()) return LocalResult.Say("أيوه؟")

        // ---------- screen ----------
        if (hasAny(t, "وقف اللايف", "اقفل اللايف", "وقف الشاشه", "وقف التصوير", "stop live", "stop screen")) {
            return LocalResult.Act("stop_screen", args())
        }
        if (hasAny(
                t, "لايف لشاشتي", "لايف للشاشه", "لايف شاشتي", "شوف شاشتي", "راقب شاشتي",
                "افتح شاشتي", "live my screen", "watch my screen"
            )
        ) {
            return LocalResult.Act("watch_screen", args())
        }
        if (hasAny(
                t, "لايف لشاشتك", "لايف شاشتك", "وريني شاشتك", "شاشتك", "بتعمل ايه", "انت بتعمل ايه",
                "your screen", "show your screen"
            )
        ) {
            return LocalResult.Act("show_agent_screen", args())
        }
        if (hasAny(
                t, "اقرا اللي علي الشاشه", "اقرا الشاشه", "اللي علي الشاشه", "اقري الشاشه",
                "read the screen", "read screen", "اقرا اللي في الشاشه"
            )
        ) {
            return LocalResult.Act("read_screen", args())
        }

        // ---------- full control ----------
        if (hasAny(t, "تحكم كامل", "التحكم الكامل", "full control", "تحكم في الموبايل")) {
            if (hasAny(t, "اقفل", "وقف", "بطل", "off", "stop")) {
                return LocalResult.Act("full_control_off", args())
            }
            return LocalResult.Act("open_control_screen", args())
        }
        if (hasAny(t, "اقفل التحكم", "وقف التحكم", "stop control")) {
            return LocalResult.Act("full_control_off", args())
        }

        // ---------- small talk ----------
        if (hasAny(t, "ازيك", "ازاي حالك", "عامل ايه", "اخبارك", "how are you")) {
            return LocalResult.Say("تمام، تحت أمرك.")
        }
        if (hasAny(t, "شكرا", "متشكر", "تسلم", "thank")) {
            return LocalResult.Say("العفو.")
        }
        if (hasAny(t, "مين انت", "انت مين", "اسمك ايه", "who are you")) {
            return LocalResult.Say("أنا كينو. بشتغل من غير نت في حاجات كتير، ولو محتاج موديل بستخدم اللي ظبطتيه.")
        }
        if (hasAny(t, "صباح الخير")) return LocalResult.Say("صباح النور.")
        if (hasAny(t, "مساء الخير")) return LocalResult.Say("مساء النور.")

        // ---------- alarms and reminders ----------
        if (hasAny(
                t, "منبه", "نبهني", "فكرني", "صحيني", "الارم", "alarm", "wake me", "remind me", "reminder"
            )
        ) {
            val rel = TimeWords.relativeSeconds(t)
            if (rel != null) {
                val at = now + rel.seconds * 1000L
                val cal = java.util.Calendar.getInstance().apply { timeInMillis = at }
                val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
                val m = cal.get(java.util.Calendar.MINUTE)
                val whenText = "بعد " + TimeWords.humanDuration(rel.seconds) + " (" + TimeWords.humanClock(h, m) + ")"
                return LocalResult.Act(
                    "set_alarm",
                    args("hour" to h, "minute" to m, "at" to at, "when" to whenText, "label" to "منبه كينو")
                )
            }
            val c = TimeWords.absoluteClock(t, now)
                ?: return LocalResult.Say("الساعة كام؟ قول مثلًا: اظبط المنبه على 7 الصبح، أو بعد 10 دقايق.")
            return LocalResult.Act(
                "set_alarm",
                args(
                    "hour" to c.first, "minute" to c.second,
                    "when" to TimeWords.humanClock(c.first, c.second), "label" to "منبه كينو"
                )
            )
        }

        // ---------- timers ----------
        if (hasAny(t, "مؤقت", "موقت", "تايمر", "timer", "عد تنازلي", "عد تنازلى", "countdown")) {
            val rel = TimeWords.relativeSeconds(t)
            val secs = rel?.seconds ?: durationSeconds(t)
            ?: return LocalResult.Say("المؤقت كام؟ قول مثلًا: مؤقت 10 دقايق.")
            return LocalResult.Act(
                "set_timer",
                args("seconds" to secs, "when" to TimeWords.humanDuration(secs), "label" to "مؤقت كينو")
            )
        }

        // ---------- torch ----------
        if (hasAny(t, "كشاف", "الفلاش", "flash", "torch")) {
            val off = hasAny(t, "طفي", "اطفي", "اقفل", "بطل", "off", "اقفلي")
            return LocalResult.Act("torch", args("on" to !off))
        }

        // ---------- volume ----------
        if (hasAny(t, "الصوت", "volume", "صوت")) {
            if (hasAny(t, "اكتم", "اسكت", "صامت", "mute")) {
                return LocalResult.Act("set_volume", args("mode" to "mute"))
            }
            if (hasAny(t, "شغل الصوت", "فك الكتم", "unmute")) {
                return LocalResult.Act("set_volume", args("mode" to "unmute"))
            }
            val level = Regex("(\\d{1,3})\\s*%?").find(t)?.groupValues?.get(1)?.toIntOrNull()
            if (level != null && hasAny(t, "خلي", "خلى", "set")) {
                return LocalResult.Act("set_volume", args("mode" to "level", "level" to level))
            }
            if (hasAny(t, "وطي", "قلل", "اخفض", "down", "lower")) {
                return LocalResult.Act("set_volume", args("mode" to "down"))
            }
            if (hasAny(t, "علي", "زود", "ارفع", "up", "raise")) {
                return LocalResult.Act("set_volume", args("mode" to "up"))
            }
        }

        // ---------- call ----------
        if (hasAny(t, "اتصل", "كلم", "رن علي", "رن على", "call ", "مكالمه", "مكالمة")) {
            val who = afterTrigger(t, listOf("اتصل", "كلم", "رن علي", "رن على", "call", "مكالمه ل", "مكالمه"))
            if (who != null) {
                if (who.all { it.isDigit() || it == '+' || it == ' ' }) {
                    return LocalResult.Act("place_call", args("number" to who.replace(" ", "")))
                }
                return LocalResult.Act("place_call", args("name" to who))
            }
        }

        // ---------- whatsapp ----------
        if (hasAny(t, "واتساب", "واتس", "whatsapp")) {
            val m = Regex(
                "(?:واتساب|واتس|whatsapp)\\s+(?:ل|الي|علي)?\\s*(.+?)\\s+" +
                    "(?:وقول(?:ه|ها|لهم|له|ليها)?|بتقول|يقول|النص|مكتوب فيها|قول)\\s+(.+)$"
            ).find(t)
            if (m != null) {
                val who = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                if (who.isNotBlank() && msg.isNotBlank()) {
                    return LocalResult.Act("send_whatsapp", args("name" to who, "message" to msg))
                }
            }
            val chat = Regex(
                "(?:واتساب|واتس|whatsapp)\\s+(?:على|علي|في)?\\s*(?:محادثه|محادثة|شات|دردشه|دردشة)\\s+(.+)$"
            ).find(t)
            if (chat != null) {
                val who = chat.groupValues[1].trim()
                if (who.isNotBlank()) {
                    return LocalResult.Act("open_whatsapp_chat", args("name" to who))
                }
            }
            val who = afterTrigger(t, listOf("واتساب", "واتس", "whatsapp"))
            if (who != null) {
                return LocalResult.Act("open_app", args("name" to "واتساب"))
            }
        }

        // ---------- sms ----------
        if (hasAny(t, "رساله", "sms", "مسج", "text")) {
            val m = Regex(
                "(?:رساله|sms|مسج|text)\\s+(?:ل|الي|علي)?\\s*(.+?)\\s+" +
                    "(?:وقول(?:ه|ها|لهم|له|ليها)?|بتقول|يقول|النص|مكتوب فيها|قول)\\s+(.+)$"
            ).find(t)
            if (m != null) {
                val who = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                if (who.isNotBlank() && msg.isNotBlank()) {
                    return LocalResult.Act("send_sms", args("name" to who, "message" to msg))
                }
            }
            val who = afterTrigger(t, listOf("رساله ل", "رساله الي", "رساله", "sms"))
            if (who != null) {
                return LocalResult.Say("هبعت رسالة لـ $who، بس محتاج أعرف النص. قولي: ابعت رسالة لـ $who وقوله ...")
            }
        }

        // ---------- camera ----------
        if (hasAny(t, "صور", "صورة", "صوره", "كاميرا", "camera", "photo")) {
            if (hasAny(t, "افتح الكاميرا", "افتح كاميرا", "open camera")) {
                return LocalResult.Act("take_photo", args())
            }
            if (hasAny(t, "خد", "التقط", "صور", "take")) {
                return LocalResult.Act("take_photo", args())
            }
        }

        // ---------- notes ----------
        if (hasAny(t, "ملاحظه", "ملاحظة", "note", "سجل")) {
            if (hasAny(t, "اقرا", "اقرأ", "قولي الملاحظات", "read")) {
                return LocalResult.Act("read_notes", args())
            }
            val body = afterTrigger(t, listOf("اكتب ملاحظه", "اكتب ملاحظة", "سجل", "خد ملاحظه", "note"))
            if (body != null) return LocalResult.Act("save_note", args("text" to body))
        }

        // ---------- notifications ----------
        if (hasAny(t, "اشعارات", "إشعارات", "notification", "عندي ايه", "في ايه جديد")) {
            return LocalResult.Act("read_notifications", args())
        }

        // ---------- settings pages ----------
        if (hasAny(t, "اعدادات", "إعدادات", "settings")) {
            if (hasAny(t, "واي فاي", "wifi", "wi-fi")) return LocalResult.Act("open_settings", args("page" to "wifi"))
            if (hasAny(t, "بلوتوث", "bluetooth")) return LocalResult.Act("open_settings", args("page" to "bluetooth"))
            if (hasAny(t, "طيران", "airplane")) return LocalResult.Act("open_settings", args("page" to "airplane"))
            if (hasAny(t, "موقع", "location", "gps")) return LocalResult.Act("open_settings", args("page" to "location"))
            if (hasAny(t, "صوت", "sound")) return LocalResult.Act("open_settings", args("page" to "sound"))
            if (hasAny(t, "شاشه", "شاشة", "سطوع", "display", "brightness")) return LocalResult.Act("open_settings", args("page" to "display"))
            if (hasAny(t, "بطاريه", "بطارية", "battery")) return LocalResult.Act("open_settings", args("page" to "battery"))
            return LocalResult.Act("open_settings", args("page" to "main"))
        }
        if (hasAny(t, "شغل الواي فاي", "افتح الواي فاي", "turn on wifi")) {
            return LocalResult.Act("open_settings", args("page" to "wifi"))
        }

        // ---------- location ----------
        if (hasAny(t, "انا فين", "أنا فين", "مكاني", "اللوكيشن", "my location")) {
            return LocalResult.Act("get_location", args())
        }

        // ---------- home ----------
        if (t == "اقفل" ||
            Regex("(روح|ارجع|خروج|go).*(رئيس|رييس)").containsMatchIn(t) ||
            hasAny(t, "go home")
        ) {
            return LocalResult.Act("go_home", args())
        }

        // ---------- time ----------
        if (hasAny(t, "الساعه كام", "الساعة كام", "الوقت", "time", "قولي الساعه", "قولي الساعة")) {
            return LocalResult.Act("get_time", args())
        }

        // ---------- date ----------
        if (hasAny(t, "التاريخ", "تاريخ النهارده", "انهارده كام", "النهارده كام", "date", "اليوم ايه")) {
            return LocalResult.Act("get_time", args("with_date" to true))
        }

        // ---------- battery ----------
        if (hasAny(t, "بطاريه", "بطارية", "شحن", "battery")) {
            return LocalResult.Act("device_status", args())
        }

        // ---------- connectivity ----------
        if (hasAny(t, "النت", "الشبكه", "الشبكة", "واي فاي", "wifi", "network", "داتا") ||
            hasWord(t, "نت")
        ) {
            return LocalResult.Act("device_status", args())
        }

        // ---------- search the web ----------
        // «ابحث في جوجل عن كذا» / «دور في النت على كذا»: the site words are not part of the query.
        val siteSearch = Regex(
            "^(?:ابحث|ابحثي|دور|دوري)\\s+(?:في|علي|على|علي|جوه)\\s*(?:جوجل|google|النت|الانترنت|الإنترنت|الويب|المتصفح)?\\s*(?:عن|علي|على)?\\s+(.+)$"
        ).find(t)
        if (siteSearch != null) {
            val q = siteSearch.groupValues[1].trim()
            if (q.length > 1) return LocalResult.Act("web_search", args("query" to q))
        }
        if (hasAny(t, "ابحث", "دور علي", "دور على", "search")) {
            val q = afterTrigger(
                t, listOf("ابحث عن", "ابحث", "دور علي", "دور على", "search for", "search")
            )
            if (q != null && q.length > 1) return LocalResult.Act("web_search", args("query" to q))
        }

        // ---------- open app ----------
        val open = Regex("^(?:افتح|افتحي|افتحلي|شغل|شغلي|شغللي|open|launch|start)\\s+(.+)$").find(t)
        if (open != null) {
            var target = open.groupValues[1].trim()
            target = target.replace(Regex("^(تطبيق|ابليكيشن|app|the)\\s+"), "").trim()
            if (target.isNotBlank()) {
                return LocalResult.Act("open_app", args("name" to target))
            }
        }

        return LocalResult.Unknown
    }
}
