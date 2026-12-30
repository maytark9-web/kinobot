package ai.maytark.kinobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallFlowTest {

    @Test
    fun yesWordsAreYes() {
        for (t in listOf("اه", "أيوه", "اتصل", "اتصل عليه", "تمام اتصل", "ايوه اتصل")) {
            assertTrue(t, CallFlow.yes(t))
        }
    }

    @Test
    fun noWordsAreNo() {
        for (t in listOf("لا", "لأ", "بلاش", "إلغاء", "مش دلوقتي")) {
            assertTrue(t, CallFlow.no(t))
        }
    }

    @Test
    fun somethingElseIsNeither() {
        assertFalse(CallFlow.yes("ابعت رسالة"))
        assertFalse(CallFlow.no("ابعت رسالة"))
        assertFalse(CallFlow.yes(""))
    }

    @Test
    fun announcementSaysTheNameAndTheNumber() {
        val line = CallFlow.announcement(ContactMatch("أحمد محمد", "01012345678"))
        assertTrue(line.contains("أحمد محمد"))
        assertTrue(line.contains("٠ ١ ٠ ١ ٢ ٣ ٤ ٥ ٦ ٧ ٨"))
        assertTrue(line.endsWith("أتصل؟"))
    }

    @Test
    fun moreThanOneNameIsReadAndAsksWhich() {
        val line = CallFlow.multiple(
            listOf(ContactMatch("أحمد محمد", "0100"), ContactMatch("أحمد علي", "0111"))
        )
        assertTrue(line.contains("في أكتر من واحد بنفس الاسم"))
        assertTrue(line.contains("أحمد محمد"))
        assertTrue(line.contains("أحمد علي"))
        assertTrue(line.endsWith("أي واحد؟"))
    }

    @Test
    fun missingNameGetsOneSentence() {
        assertEquals("مفيش رقم بالاسم ده", CallFlow.notFound())
        assertEquals("ألغيت", CallFlow.cancelled())
        assertEquals(5000L, CallFlow.CONFIRM_MS)
    }

    @Test
    fun theNumberIsSpokenDigitByDigit() {
        assertEquals("٠ ١ ٠", CallFlow.spoken("010"))
        assertEquals("", CallFlow.spoken("لا يوجد"))
    }
}
