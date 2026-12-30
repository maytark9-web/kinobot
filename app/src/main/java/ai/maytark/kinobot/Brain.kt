package ai.maytark.kinobot

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class ToolCall(
    val id: String,
    val name: String,
    val rawArgs: String,
    val args: JSONObject
)

class BrainReply(val text: String?, val toolCalls: List<ToolCall>)

class BrainException(message: String) : Exception(message)

/**
 * The pluggable brain. v1 ships the cloud implementation; [OnDeviceBrain] is the hook
 * where a small GGUF/MediaPipe model goes later without touching the loop.
 */
interface Brain {
    val label: String
    suspend fun reply(messages: List<JSONObject>, tools: JSONArray): BrainReply
}

class ApiException(message: String, val code: Int = 0) : Exception(message)

/** Minimal OpenAI-compatible chat-completions client (no streaming). */
class ChatClient(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String
) {

    private fun endpoint(): String {
        var base = baseUrl.trim().trimEnd('/')
        if (base.endsWith("/chat/completions")) return base
        return "$base/chat/completions"
    }

    fun chat(messages: List<JSONObject>, tools: JSONArray?): JSONObject =
        chatRaw(JSONArray(messages), tools)

    fun chatRaw(messages: JSONArray, tools: JSONArray?): JSONObject {
        if (apiKey.isBlank()) throw ApiException("مفيش API key متسجل في الإعدادات")
        if (model.isBlank()) throw ApiException("مفيش اسم موديل متسجل في الإعدادات")

        val body = JSONObject()
        body.put("model", model)
        body.put("messages", messages)
        if (tools != null && tools.length() > 0) {
            body.put("tools", tools)
            body.put("tool_choice", "auto")
        }
        body.put("temperature", 0.4)

        val url = URL(endpoint())
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Accept", "application/json")
            val bytes = body.toString().toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }

            val code = conn.responseCode
            if (code !in 200..299) {
                val err = try {
                    conn.errorStream?.let { s ->
                        BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() }
                    }.orEmpty()
                } catch (t: Throwable) {
                    ""
                }
                val short = err.replace(Regex("\\s+"), " ").take(300)
                throw ApiException("HTTP $code من $url: $short", code)
            }

            val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val root = JSONObject(text)
            val choices = root.optJSONArray("choices")
                ?: throw ApiException("الرد مالوش choices")
            if (choices.length() == 0) throw ApiException("الرد فاضي")
            val message = choices.getJSONObject(0).optJSONObject("message")
                ?: throw ApiException("الرد مالوش message")
            return message
        } finally {
            conn.disconnect()
        }
    }

    fun ping(): String {
        val msgs = listOf(
            JSONObject().put("role", "system").put("content", "Reply with the single word: ok"),
            JSONObject().put("role", "user").put("content", "ping")
        )
        val m = chat(msgs, null)
        return m.optString("content").ifBlank { "(رد فاضي)" }
    }
}

/**
 * Reads a reply from any OpenAI-compatible provider, including the ones that get the
 * tool-call shape slightly wrong: arguments as an object instead of a string, a missing
 * id, the older `function_call` field, or the call written into the text as JSON.
 */
object ToolCallParser {

    fun parse(message: JSONObject): BrainReply {
        val content = if (message.has("content") && !message.isNull("content")) {
            message.optString("content").takeIf { it.isNotBlank() }
        } else {
            null
        }
        val calls = ArrayList<ToolCall>()
        val arr = message.optJSONArray("tool_calls")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val fn = c.optJSONObject("function") ?: c
                val name = fn.optString("name").ifBlank { fn.optString("tool") }
                if (name.isBlank()) continue
                val raw = argumentsRaw(fn)
                calls.add(
                    ToolCall(
                        c.optString("id").ifBlank { "call_${System.nanoTime()}_$i" },
                        name,
                        raw,
                        parseArgs(raw)
                    )
                )
            }
        }
        val legacy = message.optJSONObject("function_call")
        if (calls.isEmpty() && legacy != null) {
            val name = legacy.optString("name")
            if (name.isNotBlank()) {
                val raw = argumentsRaw(legacy)
                calls.add(ToolCall("call_legacy_${System.nanoTime()}", name, raw, parseArgs(raw)))
            }
        }
        if (calls.isEmpty() && content != null) {
            val embedded = fromContent(content)
            if (embedded != null) {
                val rest = content.replace(embedded.second, "").trim()
                return BrainReply(rest.ifBlank { null }, listOf(embedded.first))
            }
        }
        return BrainReply(content, calls)
    }

    private fun argumentsRaw(fn: JSONObject): String {
        if (fn.has("arguments")) {
            return when (val a = fn.opt("arguments")) {
                is JSONObject -> a.toString()
                is String -> a
                null -> ""
                else -> a.toString()
            }
        }
        fn.optJSONObject("parameters")?.let { return it.toString() }
        return ""
    }

    private fun parseArgs(raw: String): JSONObject {
        if (raw.isBlank()) return JSONObject()
        try {
            return JSONObject(raw)
        } catch (t: Throwable) {
            // Salvage the first complete object in a malformed string.
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start >= 0 && end > start) {
                try {
                    return JSONObject(raw.substring(start, end + 1))
                } catch (t2: Throwable) {
                }
            }
        }
        return JSONObject()
    }

    /** A tool call written into the text: fenced JSON, or a bare object with a known tool name. */
    private fun fromContent(content: String): Pair<ToolCall, String>? {
        val fenced = Regex("```(?:json|JSON)?\\s*(\\{[\\s\\S]*?\\})\\s*```").find(content)
        if (fenced != null) {
            val block = fenced.groupValues[1]
            callFromJson(block)?.let { return Pair(it, fenced.value) }
        }
        val bare = Regex("\\{[\\s\\S]*?\\}").findAll(content)
        for (m in bare) {
            callFromJson(m.value)?.let { return Pair(it, m.value) }
        }
        return null
    }

    private fun callFromJson(text: String): ToolCall? {
        val o = try {
            JSONObject(text)
        } catch (t: Throwable) {
            return null
        }
        val name = o.optString("name").ifBlank { o.optString("tool") }.ifBlank { o.optString("action") }
        if (name.isBlank() || ToolSpecs.byName(name) == null) return null
        val args = o.optJSONObject("arguments")
            ?: o.optJSONObject("args")
            ?: o.optJSONObject("parameters")
            ?: JSONObject()
        return ToolCall("call_text_${System.nanoTime()}", name, args.toString(), args)
    }
}

class CloudBrain(private val client: ChatClient) : Brain {

    override val label: String = "السحابة"

    override suspend fun reply(messages: List<JSONObject>, tools: JSONArray): BrainReply {
        val message = try {
            client.chat(messages, tools)
        } catch (e: ApiException) {
            // Some compatible providers reject `tools` outright. Retry as a plain chat and
            // read the tool call out of the text instead of giving up.
            val looksLikeTools = e.code in 400..499 && (
                e.message?.contains("tool", true) == true ||
                    e.message?.contains("function", true) == true ||
                    e.code == 404
                )
            if (!looksLikeTools || tools.length() == 0) throw e
            client.chat(messages, null)
        }
        return ToolCallParser.parse(message)
    }
}

/**
 * Placeholder for a future on-device model. Deliberately does nothing: it throws a
 * message the UI shows instead of pretending to answer.
 */
class OnDeviceBrain : Brain {
    override val label: String = "على الجهاز"
    override suspend fun reply(messages: List<JSONObject>, tools: JSONArray): BrainReply {
        throw BrainException("موديل الجهاز لسه مش متضاف في النسخة دي")
    }
}

object Brains {
    fun create(settings: Settings): Brain {
        return if (settings.engine == "on_device") {
            OnDeviceBrain()
        } else {
            CloudBrain(ChatClient(settings.baseUrl, settings.apiKey, settings.model))
        }
    }
}
