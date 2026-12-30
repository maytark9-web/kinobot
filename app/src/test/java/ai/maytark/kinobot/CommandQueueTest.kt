package ai.maytark.kinobot

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ten-command queue: splitting, order, continue-on-failure, the cap and the summary. */
class CommandQueueTest {

    @Test
    fun splitsOnRealConnectorsOnly() {
        assertEquals(
            listOf("اظبط منبه بعد 10 دقايق", "افتح واتساب", "قولي الساعة كام"),
            CommandQueue.split("اظبط منبه بعد 10 دقايق وبعدين افتح واتساب، ثم قولي الساعة كام")
        )
        // A plain «و» is part of the sentence, not a separator.
        assertEquals(listOf("افتح واتساب"), CommandQueue.split("افتح واتساب"))
        assertEquals(listOf("ابعت رسالة لأحمد وقوله وصلت"), CommandQueue.split("ابعت رسالة لأحمد وقوله وصلت"))
    }

    @Test
    fun runsThemInOrder() = runBlocking {
        val seen = ArrayList<String>()
        val result = CommandQueue.run(listOf("أول", "تاني", "تالت")) { cmd ->
            seen.add(cmd)
            true
        }
        assertEquals(listOf("أول", "تاني", "تالت"), seen)
        assertEquals(3, result.done)
        assertEquals(0, result.failed)
    }

    @Test
    fun keepsGoingWhenOneFails() = runBlocking {
        val result = CommandQueue.run(listOf("شغال", "بيفشل", "شغال كمان")) { cmd -> cmd != "بيفشل" }
        assertEquals(2, result.done)
        assertEquals(1, result.failed)
        assertTrue(result.summary.contains("بيفشل"))
    }

    @Test
    fun capsAtTenAndSaysSo() = runBlocking {
        val commands = (1..13).map { "أمر $it" }
        val result = CommandQueue.run(commands) { true }
        assertEquals(10, result.outcomes.size)
        assertEquals(3, result.skipped)
        assertTrue(result.summary.contains("10"))
    }

    @Test
    fun anExecutorThatThrowsCountsAsFailedAndDoesNotStopTheRest() = runBlocking {
        val result = CommandQueue.run(listOf("أ", "ب", "ج")) { cmd ->
            if (cmd == "ب") throw IllegalStateException("boom")
            true
        }
        assertEquals(2, result.done)
        assertEquals(1, result.failed)
    }

    @Test
    fun summaryReadsLikeArabic() {
        val all = listOf(
            CommandQueue.Outcome("أ", true, "تم"),
            CommandQueue.Outcome("ب", true, "تم")
        )
        assertEquals("خلصت 2 أوامر.", CommandQueue.summarize(all, 0))
        val one = listOf(CommandQueue.Outcome("أ", true, "تم"))
        assertEquals("خلصت 1 أمر.", CommandQueue.summarize(one, 0))
    }
}
