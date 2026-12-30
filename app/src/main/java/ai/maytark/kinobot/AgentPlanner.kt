package ai.maytark.kinobot

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * One step at a time from the model he configured: the goal, what has already been tried, and
 * the current screen (as an image when one is available, plus the accessibility tree as text).
 * The model answers with exactly one action from the small schema below.
 */
class ModelStepPlanner(private val client: ChatClient) : StepPlanner {

    override suspend fun nextStep(goal: String, history: List<String>, screen: String?): AgentAction =
        withContext(Dispatchers.IO) {
            val tree = KinoAccessibilityService.instance?.hierarchy()?.take(3000).orEmpty()
            val userText = buildString {
                append("الهدف: ").append(goal).append("\n")
                if (history.isNotEmpty()) {
                    append("اللي عملته قبل كده:\n")
                    history.takeLast(6).forEach { append("- ").append(it).append("\n") }
                }
                if (tree.isNotBlank()) {
                    append("شجرة الشاشة (نص):\n").append(tree).append("\n")
                }
                append("قول الخطوة الجاية كـ JSON واحد بس.")
            }
            val messages = JSONArray()
            messages.put(JSONObject().put("role", "system").put("content", SYSTEM))
            val user = JSONObject().put("role", "user")
            if (screen != null) {
                val content = JSONArray()
                content.put(JSONObject().put("type", "text").put("text", userText))
                content.put(
                    JSONObject().put("type", "image_url").put(
                        "image_url",
                        JSONObject().put("url", "data:image/jpeg;base64,$screen")
                    )
                )
                user.put("content", content)
            } else {
                user.put("content", userText)
            }
            messages.put(user)
            val reply = client.chatRaw(messages, null)
            parse(reply.optString("content"))
        }

    private fun parse(text: String): AgentAction {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return AgentAction(AgentAction.KIND_DONE, note = text.take(120))
        val o = try {
            JSONObject(text.substring(start, end + 1))
        } catch (t: Throwable) {
            return AgentAction(AgentAction.KIND_DONE, note = text.take(120))
        }
        val kind = o.optString("action").ifBlank { o.optString("type") }.lowercase()
        return when (kind) {
            "tap" -> AgentAction(
                AgentAction.KIND_TAP,
                x = o.optDouble("x", 0.0).toFloat(),
                y = o.optDouble("y", 0.0).toFloat(),
                note = o.optString("note")
            )
            "type" -> AgentAction(
                AgentAction.KIND_TYPE,
                text = o.optString("text"),
                note = o.optString("note")
            )
            "swipe" -> AgentAction(
                AgentAction.KIND_SWIPE,
                x = o.optDouble("x", 0.0).toFloat(),
                y = o.optDouble("y", 0.0).toFloat(),
                x2 = o.optDouble("x2", 0.0).toFloat(),
                y2 = o.optDouble("y2", 0.0).toFloat(),
                note = o.optString("note")
            )
            "key" -> AgentAction(
                AgentAction.KIND_KEY,
                key = o.optString("key").ifBlank { "back" },
                note = o.optString("note")
            )
            "wait" -> AgentAction(AgentAction.KIND_WAIT, note = o.optString("note", "ثانية"))
            else -> AgentAction(AgentAction.KIND_DONE, note = o.optString("note").ifBlank { text.take(120) })
        }
    }

    companion object {
        val SYSTEM = """
أنت وكيل بيتحكم في تليفون أندرويد خطوة واحدة في المرة.

قواعد:
1. ردك JSON واحد بس، من غير أي كلام تاني ومن غير ماركداون.
2. الأشكال المسموحة:
   {"action":"tap","x":540,"y":1200,"note":"..."}
   {"action":"type","text":"...","note":"..."}
   {"action":"swipe","x":540,"y":1800,"x2":540,"y2":600,"note":"..."}
   {"action":"key","key":"back|home|recents","note":"..."}
   {"action":"wait","note":"ثانية"}
   {"action":"done","note":"ملخص قصير"}
3. الإحداثيات بالبكسل على الصورة اللي شوفتها.
4. لو الهدف خلص، رد {"action":"done"} ومتعملش خطوة زيادة.
5. لو مش قادر تكمل، رد {"action":"done","note":"السبب"}.
6. متدوسش على دفع أو مسح أو إرسال من غير ما الهدف يطلبه صريح.
""".trimIndent()
    }
}
