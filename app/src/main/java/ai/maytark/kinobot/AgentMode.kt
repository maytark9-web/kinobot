package ai.maytark.kinobot

/**
 * The on-device agent loop: one step at a time, decided by the model from a screenshot plus the
 * goal and what has already been tried, carried out through the accessibility service.
 *
 * Kept free of Android types on purpose so the loop can be tested deterministically with a
 * stubbed planner: the phone only supplies the [ScreenActor] and the [StepPlanner].
 */
class AgentAction(
    val kind: String,
    val x: Float = 0f,
    val y: Float = 0f,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val text: String = "",
    val key: String = "",
    val note: String = ""
) {
    fun describe(): String = when (kind) {
        KIND_TAP -> "دوس على ($x, $y)"
        KIND_TYPE -> "اكتب: «$text»"
        KIND_SWIPE -> "اسحب من ($x, $y) لـ ($x2, $y2)"
        KIND_KEY -> "زرار: $key"
        KIND_WAIT -> "استنى ${note.ifBlank { "ثانية" }}"
        KIND_DONE -> "خلصت"
        else -> "$kind ${note.ifBlank { text }}".trim()
    }

    companion object {
        const val KIND_TAP = "tap"
        const val KIND_TYPE = "type"
        const val KIND_SWIPE = "swipe"
        const val KIND_KEY = "key"
        const val KIND_WAIT = "wait"
        const val KIND_DONE = "done"
    }
}

/** What the loop needs from the phone. */
interface ScreenActor {
    suspend fun screenshot(): String?
    suspend fun tap(x: Float, y: Float): Boolean
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean
    suspend fun type(text: String): Boolean
    suspend fun key(name: String): Boolean
    suspend fun wait(ms: Long)
}

/** What the loop needs from the model. */
interface StepPlanner {
    suspend fun nextStep(goal: String, history: List<String>, screen: String?): AgentAction
}

sealed class AgentStepEvent {
    class Step(val index: Int, val action: AgentAction, val ok: Boolean) : AgentStepEvent()
    class NeedsConfirmation(val action: AgentAction, val why: String) : AgentStepEvent()
    class Stopped(val reason: String) : AgentStepEvent()
    class Finished(val summary: String) : AgentStepEvent()
}

class AgentRun(
    val steps: List<String>,
    val done: Boolean,
    val stoppedBecause: String?
)

/**
 * @param confirm called for an action classified as risky; returning false skips that action and
 *        ends the run, because a refusal is final.
 * @param shouldStop polled before every step so the stop button works at any moment.
 */
class AgentMode(
    private val planner: StepPlanner,
    private val actor: ScreenActor,
    private val maxSteps: Int = 15,
    private val onEvent: (AgentStepEvent) -> Unit = {},
    private val confirm: suspend (AgentAction, String) -> Boolean = { _, _ -> false },
    private val shouldStop: () -> Boolean = { false }
) {

    private val history = ArrayList<String>()

    suspend fun run(goal: String): AgentRun {
        if (goal.isBlank()) return AgentRun(emptyList(), false, "مفيش هدف")
        var step = 0
        while (step < maxSteps) {
            if (shouldStop()) {
                onEvent(AgentStepEvent.Stopped("وقفتها"))
                return AgentRun(history.toList(), false, "وقفتها")
            }
            step++
            val screen = actor.screenshot()
            val action = try {
                planner.nextStep(goal, history.toList(), screen)
            } catch (t: Throwable) {
                val reason = "الموديل مش راضي يرد"
                onEvent(AgentStepEvent.Stopped(reason))
                return AgentRun(history.toList(), false, reason)
            }

            if (action.kind == AgentAction.KIND_DONE) {
                history.add("خلصت: ${action.note}")
                onEvent(AgentStepEvent.Step(step, action, true))
                onEvent(AgentStepEvent.Finished(action.note.ifBlank { "خلصت" }))
                return AgentRun(history.toList(), true, null)
            }

            val risk = Risk.classify(action, goal)
            if (risk != null) {
                onEvent(AgentStepEvent.NeedsConfirmation(action, risk))
                val allowed = confirm(action, risk)
                if (!allowed) {
                    history.add("${action.describe()} — مرفوضة")
                    onEvent(AgentStepEvent.Step(step, action, false))
                    onEvent(AgentStepEvent.Stopped("رفضت: $risk"))
                    return AgentRun(history.toList(), false, "رفضت: $risk")
                }
            }

            val ok = perform(action)
            history.add(action.describe() + if (ok) " ✓" else " ✗")
            onEvent(AgentStepEvent.Step(step, action, ok))
            actor.wait(if (action.kind == AgentAction.KIND_WAIT) 1500 else 700)
        }
        onEvent(AgentStepEvent.Stopped("وصلت لحد $maxSteps خطوة"))
        return AgentRun(history.toList(), false, "وصلت لحد $maxSteps خطوة")
    }

    private suspend fun perform(action: AgentAction): Boolean = try {
        when (action.kind) {
            AgentAction.KIND_TAP -> actor.tap(action.x, action.y)
            AgentAction.KIND_SWIPE -> actor.swipe(action.x, action.y, action.x2, action.y2)
            AgentAction.KIND_TYPE -> actor.type(action.text)
            AgentAction.KIND_KEY -> actor.key(action.key)
            AgentAction.KIND_WAIT -> true
            else -> false
        }
    } catch (t: Throwable) {
        false
    }
}

/** What counts as risky, decided from the action and the goal in plain Arabic or English. */
object Risk {

    private val payment = listOf("دفع", "اشتري", "شراء", "ادفع", "pay", "buy", "checkout", "purchase")
    private val deleting = listOf("امسح", "احذف", "مسح", "حذف", "delete", "remove", "erase")
    private val sending = listOf("ابعت", "ارسل", "أرسل", "رسالة", "واتساب", "send", "message", "share")
    private val uninstall = listOf("الغاء تثبيت", "شيل التطبيق", "uninstall")
    private val settings = listOf("اعدادات", "إعدادات", "settings", "صلاحيات", "permission")

    fun classify(action: AgentAction, goal: String): String? {
        val hay = (action.text + " " + action.note + " " + goal).lowercase()
        return when {
            uninstall.any { hay.contains(it) } -> "إلغاء تثبيت"
            payment.any { hay.contains(it) } -> "دفع أو شراء"
            deleting.any { hay.contains(it) } -> "مسح حاجة"
            sending.any { hay.contains(it) } -> "إرسال رسالة"
            settings.any { hay.contains(it) } -> "تغيير إعدادات"
            else -> null
        }
    }
}
