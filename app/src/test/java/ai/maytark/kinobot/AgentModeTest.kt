package ai.maytark.kinobot

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The agent loop, driven by a stubbed planner so the run is deterministic: order of actions,
 * the step cap, the stop button, and the refusal path for a risky action.
 */
class AgentModeTest {

    private class FakeActor : ScreenActor {
        val performed = ArrayList<String>()
        override suspend fun screenshot(): String? = "screen"
        override suspend fun tap(x: Float, y: Float): Boolean { performed.add("tap"); return true }
        override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
            performed.add("swipe"); return true
        }
        override suspend fun type(text: String): Boolean { performed.add("type:$text"); return true }
        override suspend fun key(name: String): Boolean { performed.add("key:$name"); return true }
        override suspend fun wait(ms: Long) {}
    }

    private class ScriptedPlanner(private val actions: List<AgentAction>) : StepPlanner {
        var calls = 0
        override suspend fun nextStep(goal: String, history: List<String>, screen: String?): AgentAction {
            val a = actions[minOf(calls, actions.size - 1)]
            calls++
            return a
        }
    }

    @Test
    fun runsTheScriptedStepsInOrderAndStopsOnDone() = runBlocking {
        val actor = FakeActor()
        val planner = ScriptedPlanner(
            listOf(
                AgentAction(AgentAction.KIND_TAP, x = 10f, y = 20f),
                AgentAction(AgentAction.KIND_TYPE, text = "مرحبا"),
                AgentAction(AgentAction.KIND_KEY, key = "enter"),
                AgentAction(AgentAction.KIND_DONE, note = "فتحت الشات")
            )
        )
        val run = AgentMode(planner, actor).run("افتح الشات")
        assertEquals(listOf("tap", "type:مرحبا", "key:enter"), actor.performed)
        assertTrue(run.done)
        assertNull(run.stoppedBecause)
        assertEquals(4, run.steps.size)
    }

    @Test
    fun stopsAtTheStepCapInsteadOfLoopingForever() = runBlocking {
        val actor = FakeActor()
        val planner = ScriptedPlanner(listOf(AgentAction(AgentAction.KIND_TAP, x = 1f, y = 1f)))
        val run = AgentMode(planner, actor, maxSteps = 5).run("حاجة طويلة")
        assertFalse(run.done)
        assertEquals(5, actor.performed.size)
        assertTrue(run.stoppedBecause!!.contains("5"))
    }

    @Test
    fun theStopButtonEndsItBeforeAnyAction() = runBlocking {
        val actor = FakeActor()
        val planner = ScriptedPlanner(listOf(AgentAction(AgentAction.KIND_TAP, x = 1f, y = 1f)))
        val run = AgentMode(planner, actor, shouldStop = { true }).run("أي حاجة")
        assertTrue(actor.performed.isEmpty())
        assertFalse(run.done)
        assertEquals("وقفتها", run.stoppedBecause)
    }

    @Test
    fun aRiskyActionAsksFirstAndARefusalIsFinal() = runBlocking {
        val actor = FakeActor()
        val planner = ScriptedPlanner(
            listOf(
                AgentAction(AgentAction.KIND_TYPE, text = "ابعت الرسالة دي"),
                AgentAction(AgentAction.KIND_DONE)
            )
        )
        var asked = 0
        val run = AgentMode(
            planner, actor,
            confirm = { _, why ->
                asked++
                assertEquals("إرسال رسالة", why)
                false
            }
        ).run("ابعت رسالة لأحمد")
        assertEquals(1, asked)
        assertTrue(actor.performed.isEmpty())
        assertFalse(run.done)
        assertTrue(run.stoppedBecause!!.contains("رفضت"))
    }

    @Test
    fun anApprovedRiskyActionRuns() = runBlocking {
        val actor = FakeActor()
        val planner = ScriptedPlanner(
            listOf(
                AgentAction(AgentAction.KIND_TAP, x = 5f, y = 5f, note = "زرار الدفع"),
                AgentAction(AgentAction.KIND_DONE)
            )
        )
        val run = AgentMode(planner, actor, confirm = { _, _ -> true }).run("كمّل الدفع")
        assertEquals(listOf("tap"), actor.performed)
        assertTrue(run.done)
    }

    @Test
    fun aPlannerThatThrowsStopsCleanly() = runBlocking {
        val actor = FakeActor()
        val planner = object : StepPlanner {
            override suspend fun nextStep(goal: String, history: List<String>, screen: String?): AgentAction =
                throw IllegalStateException("no key")
        }
        val run = AgentMode(planner, actor).run("حاجة")
        assertFalse(run.done)
        assertEquals("الموديل مش راضي يرد", run.stoppedBecause)
    }

    @Test
    fun riskClassificationCoversTheFiveCases() {
        assertEquals("دفع أو شراء", Risk.classify(AgentAction(AgentAction.KIND_TAP, note = "زرار الشراء"), "افتح المتجر"))
        assertEquals("مسح حاجة", Risk.classify(AgentAction(AgentAction.KIND_TAP, note = "احذف المحادثة"), "نظف الشات"))
        assertEquals("إرسال رسالة", Risk.classify(AgentAction(AgentAction.KIND_TYPE, text = "ابعت"), "رد على أحمد"))
        assertEquals("إلغاء تثبيت", Risk.classify(AgentAction(AgentAction.KIND_TAP, note = "uninstall app"), "شيل التطبيق"))
        assertEquals("تغيير إعدادات", Risk.classify(AgentAction(AgentAction.KIND_TAP, note = "settings"), "شغل الواي فاي"))
        assertNull(Risk.classify(AgentAction(AgentAction.KIND_TAP, note = "التالي"), "اتفرج على الصور"))
    }
}
