package ai.maytark.kinobot

import org.json.JSONArray
import org.json.JSONObject

sealed class AgentEvent {
    class AssistantSaid(val text: String) : AgentEvent()
    class ToolStarted(val name: String, val args: JSONObject) : AgentEvent()
    class ToolFinished(val name: String, val result: ToolResult) : AgentEvent()
    class StepLimitReached(val steps: Int) : AgentEvent()
}

/**
 * The tool calling loop: user text -> model -> tool calls -> results -> model, until the
 * model answers in words or the step cap is hit. Follows the OpenAI tool-call schema:
 * the assistant message carries tool_calls and every tool message answers with its id.
 */
class AgentLoop(
    private val brain: Brain,
    private val runner: ToolRunner,
    private val maxSteps: Int = 6
) {

    private val messages = ArrayList<JSONObject>()

    fun reset() {
        messages.clear()
    }

    fun transcriptSize(): Int = messages.size

    suspend fun run(
        userText: String,
        systemExtra: String = "",
        onEvent: (AgentEvent) -> Unit
    ): String {
        if (messages.isEmpty()) {
            val base = if (systemExtra.isBlank()) SYSTEM_PROMPT else SYSTEM_PROMPT + "\n\n" + systemExtra
            messages.add(JSONObject().put("role", "system").put("content", base))
        }
        messages.add(JSONObject().put("role", "user").put("content", userText))
        trim()

        var lastText = ""
        var step = 0
        while (step < maxSteps) {
            step++
            val reply = brain.reply(messages, ToolSpecs.asJsonArray())
            val calls = reply.toolCalls

            if (calls.isEmpty()) {
                val text = reply.text?.trim().orEmpty().ifBlank { "تم." }
                lastText = text
                messages.add(JSONObject().put("role", "assistant").put("content", text))
                onEvent(AgentEvent.AssistantSaid(text))
                trim()
                return text
            }

            val assistant = JSONObject().put("role", "assistant")
            if (reply.text.isNullOrBlank()) {
                assistant.put("content", JSONObject.NULL)
            } else {
                assistant.put("content", reply.text)
            }
            val arr = JSONArray()
            for (c in calls) {
                arr.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("type", "function")
                        .put("function", JSONObject().put("name", c.name).put("arguments", c.rawArgs))
                )
            }
            assistant.put("tool_calls", arr)
            messages.add(assistant)

            for (c in calls) {
                onEvent(AgentEvent.ToolStarted(c.name, c.args))
                val result = runner.execute(c.name, c.args)
                messages.add(
                    JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", c.id)
                        .put("content", result.text)
                )
                onEvent(AgentEvent.ToolFinished(c.name, result))
            }
        }

        onEvent(AgentEvent.StepLimitReached(maxSteps))
        val fallback = "وقفت بعد $maxSteps خطوات من غير إجابة نهائية."
        return if (lastText.isNotBlank()) lastText else fallback
    }

    private fun trim() {
        if (messages.size <= 24) return
        val keep = ArrayList<JSONObject>()
        keep.add(messages.first())
        // Keep the tail but never start with an orphan tool message.
        var start = messages.size - 20
        while (start < messages.size && messages[start].optString("role") == "tool") start++
        for (i in start until messages.size) keep.add(messages[i])
        messages.clear()
        messages.addAll(keep)
    }

    companion object {
        val SYSTEM_PROMPT = """
أنت كينو، مساعد صوتي على تليفون المستخدم. بتكلم مصري بسيط وقصير.

قواعد:
1. لو الطلب محتاج فعل على التليفون، استعمل الأدوات. متقولش إنك عملت حاجة من غير ما تنفذها.
2. الأدوات الحساسة (إرسال رسالة، مكالمة، واتساب، تصوير، قراءة جهات الاتصال، تغيير إعدادات، دفع) بتسأل المستخدم الأول. لو المستخدم رفض، متحاولش تاني و متلفش عليها.
3. ردودك للمستخدم بتتقرا بصوت، فخليها جملة أو جملتين من غير رموز ولا ماركداون ولا إيموجي.
4. لو الأداة رجعت خطأ، قول للمستخدم اللي حصل بصراحة.
5. متخترعش أرقام تليفونات ولا أسعار ولا مواعيد. لو محتاج معلومة ناقصة، اسأل.
6. بالعربي المصري افتراضيًا إلا لو المستخدم كتب بإنجليزي.
""".trimIndent()
    }
}
