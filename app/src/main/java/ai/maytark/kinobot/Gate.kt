package ai.maytark.kinobot

import org.json.JSONObject

/**
 * What the confirmation dialog shows and speaks. Built from the exact tool call, so the
 * user sees who will be messaged, what will be said and what will be spent.
 */
class GateRequest(
    val tool: String,
    val title: String,
    val lines: List<String>,
    val speech: String
) {
    fun dialogText(): String {
        val sb = StringBuilder()
        sb.append(title)
        for (l in lines) {
            sb.append("\n• ").append(l)
        }
        return sb.toString()
    }
}

object Gate {

    /**
     * @param screenSourced the arguments came out of screen text. The gate then says so, on
     * top of showing the exact recipient, number, amount and message, so a line read off the
     * screen cannot quietly swap who is being messaged or how much is being paid.
     */
    fun build(tool: String, a: JSONObject, screenSourced: Boolean = false): GateRequest? {
        val base = baseRequest(tool, a) ?: return null
        if (!screenSourced) return base
        val lines = ArrayList(base.lines)
        lines.add("مصدر البيانات: نص اتقرا من الشاشة — راجع الاسم والرقم والمبلغ بنفسك")
        return GateRequest(
            base.tool,
            base.title,
            lines,
            base.speech + " البيانات دي جت من الشاشة، راجعها."
        )
    }

    private fun baseRequest(tool: String, a: JSONObject): GateRequest? {
        return when (tool) {
            "send_sms" -> {
                val to = a.optString("display").ifBlank { a.optString("number") }
                val msg = a.optString("message")
                if (to.isBlank() || msg.isBlank()) return null
                GateRequest(
                    tool,
                    "هبعت رسالة SMS",
                    listOf("لـ: $to", "النص: «$msg»"),
                    "عايز أبعت رسالة لـ $to. النص: $msg. موافقة؟"
                )
            }
            "place_call" -> {
                val to = a.optString("display").ifBlank { a.optString("number") }
                if (to.isBlank()) return null
                GateRequest(
                    tool,
                    "هعمل مكالمة",
                    listOf("هتصل بـ: $to"),
                    "عايز أتصل بـ $to. موافقة؟"
                )
            }
            "send_whatsapp" -> {
                val to = a.optString("display").ifBlank { a.optString("number") }
                val msg = a.optString("message")
                if (to.isBlank() || msg.isBlank()) return null
                GateRequest(
                    tool,
                    "هبعت رسالة واتساب",
                    listOf("لـ: $to", "النص: «$msg»", "هفتح الشات والرسالة جاهزة، وأنت اللي تدوس إرسال"),
                    "عايز أفتح واتساب لـ $to برسالة: $msg. موافقة؟"
                )
            }
            "set_alarm" -> {
                val whenText = a.optString("when").ifBlank {
                    String.format(java.util.Locale.US, "%d:%02d", a.optInt("hour", 7), a.optInt("minute", 0))
                }
                GateRequest(
                    tool,
                    "هظبط منبه",
                    listOf("الوقت: $whenText", "بيرن من التطبيق نفسه، مش بفتح تطبيق الساعة"),
                    "هظبط منبه على $whenText. موافقة؟"
                )
            }
            "set_timer" -> {
                val whenText = a.optString("when").ifBlank {
                    TimeWords.humanDuration(a.optInt("seconds", 60))
                }
                GateRequest(
                    tool,
                    "هبدأ مؤقت",
                    listOf("المدة: $whenText", "بيرن من التطبيق نفسه"),
                    "هبدأ مؤقت $whenText. موافقة؟"
                )
            }
            "take_photo" -> GateRequest(
                tool,
                "هفتح الكاميرا وأصور",
                listOf("الصورة هتتحفظ في ملفات التطبيق"),
                "عايز أفتح الكاميرا وأصور. موافقة؟"
            )
            "read_contacts" -> {
                val q = a.optString("query")
                GateRequest(
                    tool,
                    "هقرأ جهات الاتصال",
                    listOf(if (q.isBlank()) "كل الأسماء" else "هبحث عن: $q"),
                    "عايز أقرأ جهات الاتصال. موافقة؟"
                )
            }
            "set_system_setting" -> {
                val setting = a.optString("setting")
                val on = a.optBoolean("enabled", true)
                val name = when (setting) {
                    "wifi" -> "الواي فاي"
                    "bluetooth" -> "البلوتوث"
                    "dnd" -> "وضع عدم الإزعاج"
                    else -> setting
                }
                GateRequest(
                    tool,
                    "هغير إعداد في النظام",
                    listOf("هشغل $name" + if (on) "" else " (هقفله)"),
                    "عايز أغير $name. موافقة؟"
                )
            }
            "read_screen" -> GateRequest(
                tool,
                "هقرأ اللي على الشاشة",
                listOf(
                    "هقرأ النص الظاهر على الشاشة دلوقتي",
                    "النص هو اللي هيتبعت للموديل، مش صورة",
                    "اللقطات نفسها بتفضل على التليفون"
                ),
                "عايز أقرا اللي على الشاشة. موافقة؟"
            )
            "share_screen_frame" -> {
                val q = a.optString("question").ifBlank { "إيه اللي في اللقطة دي؟" }
                GateRequest(
                    tool,
                    "هبعت لقطة شاشة للموديل",
                    listOf(
                        "دي أول مرة الصورة نفسها تسيب التليفون",
                        "اللقطة الحالية بكل اللي فيها",
                        "السؤال: «$q»"
                    ),
                    "عايز أبعت لقطة من الشاشة للموديل. موافقة؟"
                )
            }
            "read_screen_tree" -> GateRequest(
                tool,
                "هقرا شجرة الشاشة",
                listOf(
                    "هقرا النص والأزرار والخانات الظاهرة على الشاشة دلوقتي",
                    "ده بيستخدم خدمة الإتاحة، مش صورة",
                    "الحاجات اللي قفلتها في «تحكم كامل» مش هتتنفذ"
                ),
                "عايز أقرا شجرة الشاشة. موافقة؟"
            )
            "tap_on_screen" -> {
                val target = a.optString("text")
                if (target.isBlank()) return null
                GateRequest(
                    tool,
                    "هدوس على حاجة في الشاشة",
                    listOf("الهدف: «$target»", "بعد المرور على قايمة اللي قفلتيه"),
                    "عايز أدوس على $target. موافقة؟"
                )
            }
            "type_on_screen" -> {
                val body = a.optString("text")
                if (body.isBlank()) return null
                GateRequest(
                    tool,
                    "هكتب في خانة على الشاشة",
                    listOf("النص: «$body»", "بعد المرور على قايمة اللي قفلتيه"),
                    "عايز أكتب: $body. موافقة؟"
                )
            }
            "open_payment_page" -> {
                val url = a.optString("url")
                if (url.isBlank()) return null
                val what = a.optString("description").ifBlank { "مش متحدد" }
                val amount = a.optString("amount").ifBlank { "مش متحدد" }
                GateRequest(
                    tool,
                    "هفتح صفحة دفع",
                    listOf("المبلغ: $amount", "الحاجة: $what", "اللينك: $url"),
                    "عايز أفتح صفحة دفع بمبلغ $amount لـ $what. موافقة؟"
                )
            }
            else -> null
        }
    }
}
