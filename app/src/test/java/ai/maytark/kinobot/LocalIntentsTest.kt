package ai.maytark.kinobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The way he talks, not textbook Arabic: relative times, Arabic-Indic digits, word numbers,
 * every verb he listed, and his own failing phrase from the phone.
 */
class LocalIntentsTest {

    // 2026-12-30 17:40 Cairo, so "after a minute" lands on a clock time the test can predict.
    private val now = 1798645200000L

    private fun act(text: String, now: Long = this.now): LocalResult.Act? =
        LocalIntents.parse(text, emptyList(), now) as? LocalResult.Act

    private fun toolOf(text: String): String? = act(text)?.tool

    private val toolCases: List<Pair<String, String>> = listOf(
        // alarms, relative
        "اظبط المنبه على كمان دقيقة" to "set_alarm",
        "اعمل منبه كمان دقيقتين" to "set_alarm",
        "حط منبه بعد ٥ دقايق" to "set_alarm",
        "ضيف منبه بعد ربع ساعة" to "set_alarm",
        "نبهني بعد نص ساعة" to "set_alarm",
        "فكرني بعد ساعة" to "set_alarm",
        "صحيني بعد ساعة ونص" to "set_alarm",
        "اظبط منبه كمان ١٠ دقايق" to "set_alarm",
        "نبهني بعد شوية" to "set_alarm",
        "اعمل منبه بعد ٣ ساعات" to "set_alarm",
        "نبهني بعد تلاتة دقايق" to "set_alarm",
        "فكرني بعد ساعتين" to "set_alarm",
        // alarms, absolute
        "اظبط منبه الساعة 7 الصبح" to "set_alarm",
        "حط منبه على 6:30 بالليل" to "set_alarm",
        "ضيف منبه ٥:١٥ الصبح" to "set_alarm",
        "اعمل منبه الساعة ١٢ بالليل" to "set_alarm",
        // timers
        "مؤقت 10 دقايق" to "set_timer",
        "تايمر دقيقتين" to "set_timer",
        "عد تنازلي ٣٠ ثانية" to "set_timer",
        "موقت ساعة" to "set_timer",
        // calls
        "اتصل بأحمد" to "place_call",
        "كلم ماما" to "place_call",
        "اتصل على 01000000000" to "place_call",
        "اعمل مكالمة لبابا" to "place_call",
        // messages
        "ابعت رسالة لأحمد وقوله وصلت" to "send_sms",
        "ابعت مسج لمحمد وقول له تمام" to "send_sms",
        "ابعت واتساب لأحمد وقوله أنا في الطريق" to "send_whatsapp",
        // apps and web
        "افتح واتساب" to "open_app",
        "شغل يوتيوب" to "open_app",
        "ابحث عن أسعار الذهب" to "web_search",
        "دور على أفضل مطعم" to "web_search",
        // screen, torch, volume
        "اقرا الشاشة" to "read_screen",
        "اقرأ اللي على الشاشة" to "read_screen",
        "نور الكشاف" to "torch",
        "طفي الكشاف" to "torch",
        "علي الصوت" to "set_volume",
        "وطي الصوت" to "set_volume",
        "اكتم الصوت" to "set_volume",
        // device
        "في نت؟" to "device_status",
        "البطارية كام" to "device_status",
        "الساعة كام" to "get_time",
        "انهارده كام" to "get_time",
        "روح للرئيسية" to "go_home",
        "اكتب ملاحظة اشتري لبن" to "save_note"
    )

    @Test
    fun everyPhraseMapsToItsTool() {
        val failures = ArrayList<String>()
        for ((phrase, expected) in toolCases) {
            val got = toolOf(phrase)
            if (got != expected) failures.add("«$phrase» -> $got, expected $expected")
        }
        val passed = toolCases.size - failures.size
        val rate = passed * 100.0 / toolCases.size
        println("PARSE PASS $passed/${toolCases.size} = ${"%.1f".format(rate)}%")
        failures.forEach { println("PARSE FAIL $it") }
        assertTrue("pass rate $rate% under 90%", rate >= 90.0)
        assertEquals(emptyList<String>(), failures)
    }

    private val relativeCases: List<Pair<String, Int>> = listOf(
        "اظبط المنبه على كمان دقيقة" to 60,
        "اعمل منبه كمان دقيقتين" to 120,
        "حط منبه بعد ٥ دقايق" to 300,
        "ضيف منبه بعد ربع ساعة" to 900,
        "نبهني بعد نص ساعة" to 1800,
        "فكرني بعد ساعة" to 3600,
        "صحيني بعد ساعة ونص" to 5400,
        "اظبط منبه كمان ١٠ دقايق" to 600,
        "اعمل منبه بعد ٣ ساعات" to 10800,
        "نبهني بعد تلاتة دقايق" to 180,
        "فكرني بعد ساعتين" to 7200,
        "نبهني بعد شوية" to 300
    )

    @Test
    fun relativeTimesResolveToTheRightMoment() {
        val failures = ArrayList<String>()
        for ((phrase, seconds) in relativeCases) {
            val a = act(phrase)
            if (a == null || a.tool != "set_alarm") {
                failures.add("«$phrase» did not become an alarm")
                continue
            }
            val at = a.args.optLong("at", 0L)
            val delta = ((at - now) / 1000).toInt()
            if (kotlin.math.abs(delta - seconds) > 2) {
                failures.add("«$phrase» -> $delta s, expected $seconds s")
            }
            val whenText = a.args.optString("when")
            if (whenText.isBlank()) failures.add("«$phrase» has no confirmation text")
        }
        println("RELATIVE FAILURES: ${failures.size}")
        failures.forEach { println("RELATIVE FAIL $it") }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun absoluteAlarmsLandOnTheRightClockTime() {
        val cases = listOf(
            "اظبط منبه الساعة 7 الصبح" to (7 to 0),
            "حط منبه على 6:30 بالليل" to (18 to 30),
            "ضيف منبه ٥:١٥ الصبح" to (5 to 15),
            "اعمل منبه الساعة ١٢ بالليل" to (0 to 0)
        )
        for ((phrase, expected) in cases) {
            val a = act(phrase) ?: throw AssertionError("«$phrase» did not parse")
            assertEquals("«$phrase» hour", expected.first, a.args.optInt("hour"))
            assertEquals("«$phrase» minute", expected.second, a.args.optInt("minute"))
        }
    }

    @Test
    fun timersGetSeconds() {
        assertEquals(600, act("مؤقت 10 دقايق")!!.args.optInt("seconds"))
        assertEquals(120, act("تايمر دقيقتين")!!.args.optInt("seconds"))
        assertEquals(30, act("عد تنازلي ٣٠ ثانية")!!.args.optInt("seconds"))
        assertEquals(3600, act("موقت ساعة")!!.args.optInt("seconds"))
    }

    @Test
    fun hisFailingPhraseFromThePhone() {
        val a = act("اظبط المنبه على كمان دقيقة")
        assertTrue(a != null && a.tool == "set_alarm")
        assertEquals(60, ((a!!.args.optLong("at") - now) / 1000).toInt())
        assertTrue(a.args.optString("when").contains("بعد"))
    }

    @Test
    fun nonsenseIsNotGuessed() {
        assertTrue(LocalIntents.parse("كلام مش مفهوم خالص", emptyList(), now) is LocalResult.Unknown)
    }
}
