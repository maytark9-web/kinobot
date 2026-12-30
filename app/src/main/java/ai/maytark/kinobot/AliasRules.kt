package ai.maytark.kinobot

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A misfire becomes a rule: «لما أقول كذا، نفذ كذا». Rules are local, they are checked
 * before the generic parser, and each one can be deleted with one tap in settings.
 */
class AliasRule(
    val id: String,
    val said: String,
    val tool: String,
    val args: JSONObject,
    val createdAt: Long,
    val understood: String = ""
)

class AliasRuleStore(context: Context) {

    private val file = File(context.filesDir, "alias_rules.json")

    @Synchronized
    fun all(): List<AliasRule> {
        val arr = load()
        val out = ArrayList<AliasRule>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val said = o.optString("said")
            val tool = o.optString("tool")
            if (said.isBlank() || tool.isBlank()) continue
            val args = o.optJSONObject("args") ?: JSONObject()
            out.add(
                AliasRule(
                    o.optString("id", "r$i"),
                    said,
                    tool,
                    args,
                    o.optLong("ts"),
                    o.optString("got")
                )
            )
        }
        return out
    }

    @Synchronized
    fun add(said: String, tool: String, args: JSONObject, understood: String = ""): AliasRule {
        val arr = load()
        val rule = AliasRule(
            id = "r" + System.currentTimeMillis().toString(36),
            said = said.trim(),
            tool = tool,
            args = args,
            createdAt = System.currentTimeMillis(),
            understood = understood
        )
        arr.put(
            JSONObject()
                .put("id", rule.id)
                .put("said", rule.said)
                .put("tool", rule.tool)
                .put("args", rule.args)
                .put("got", rule.understood)
                .put("ts", rule.createdAt)
        )
        while (arr.length() > 100) arr.remove(0)
        save(arr)
        return rule
    }

    @Synchronized
    fun remove(id: String) {
        val arr = load()
        val keep = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") != id) keep.put(o)
        }
        save(keep)
    }

    @Synchronized
    fun clear() {
        save(JSONArray())
    }

    @Synchronized
    fun replaceAll(items: JSONArray) {
        save(items)
    }

    @Synchronized
    fun asJson(): JSONArray = load()

    /** The rule whose phrase the utterance matches, most specific first. */
    fun match(utterance: String): AliasRule? {
        val n = LocalIntents.normalize(utterance)
        if (n.isBlank()) return null
        val rules = all().sortedByDescending { LocalIntents.normalize(it.said).length }
        for (r in rules) {
            val key = LocalIntents.normalize(r.said)
            if (key.isBlank()) continue
            if (n == key || n.contains(key)) return r
        }
        return null
    }

    private fun load(): JSONArray {
        return try {
            if (!file.exists()) JSONArray() else JSONArray(file.readText())
        } catch (t: Throwable) {
            JSONArray()
        }
    }

    private fun save(arr: JSONArray) {
        runCatching { file.writeText(arr.toString()) }
    }
}
