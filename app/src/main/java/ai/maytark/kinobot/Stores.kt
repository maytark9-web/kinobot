package ai.maytark.kinobot

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Saved notes, so «اكتب ملاحظة» works on a plane. */
object NotesStore {

    private fun file(context: android.content.Context): File = File(context.filesDir, "notes.json")

    @Synchronized
    fun add(context: android.content.Context, text: String) {
        val arr = load(context)
        arr.put(JSONObject().put("ts", System.currentTimeMillis()).put("text", text))
        while (arr.length() > 200) arr.remove(0)
        runCatching { file(context).writeText(arr.toString()) }
    }

    @Synchronized
    fun recent(context: android.content.Context, limit: Int): List<Pair<Long, String>> {
        val arr = load(context)
        val out = ArrayList<Pair<Long, String>>()
        var i = arr.length() - 1
        while (i >= 0 && out.size < limit) {
            val o = arr.optJSONObject(i)
            if (o != null) out.add(Pair(o.optLong("ts"), o.optString("text")))
            i--
        }
        return out
    }

    private fun load(context: android.content.Context): JSONArray {
        return try {
            val f = file(context)
            if (!f.exists()) JSONArray() else JSONArray(f.readText())
        } catch (t: Throwable) {
            JSONArray()
        }
    }
}

/** Turns the user said while there was no connection, kept until one comes back. */
class PendingStore(context: android.content.Context) {

    private val file = File(context.filesDir, "pending.json")

    @Synchronized
    fun add(text: String) {
        val arr = load()
        arr.put(JSONObject().put("ts", System.currentTimeMillis()).put("text", text))
        while (arr.length() > 50) arr.remove(0)
        runCatching { file.writeText(arr.toString()) }
    }

    @Synchronized
    fun all(): List<String> {
        val arr = load()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val t = o.optString("text")
            if (t.isNotBlank()) out.add(t)
        }
        return out
    }

    @Synchronized
    fun clear() {
        runCatching { file.writeText("[]") }
    }

    private fun load(): JSONArray {
        return try {
            if (!file.exists()) JSONArray() else JSONArray(file.readText())
        } catch (t: Throwable) {
            JSONArray()
        }
    }
}

/** Every turn, its tool calls and their outcome, so the user can see what happened. */
class HistoryStore(context: android.content.Context) {

    class Entry(
        val time: Long,
        val user: String,
        val reply: String,
        val steps: List<String>,
        val outcome: String = OUTCOME_OK
    )

    private val file = File(context.filesDir, "history.json")

    @Synchronized
    fun add(entry: Entry) {
        val arr = load()
        val steps = JSONArray()
        for (s in entry.steps) steps.put(s)
        arr.put(
            JSONObject()
                .put("ts", entry.time)
                .put("user", entry.user)
                .put("reply", entry.reply)
                .put("steps", steps)
                .put("outcome", entry.outcome)
        )
        while (arr.length() > 300) arr.remove(0)
        runCatching { file.writeText(arr.toString()) }
    }

    @Synchronized
    fun recent(limit: Int): List<Entry> {
        val arr = load()
        val out = ArrayList<Entry>()
        var i = arr.length() - 1
        while (i >= 0 && out.size < limit) {
            val o = arr.optJSONObject(i)
            if (o != null) {
                val steps = ArrayList<String>()
                val s = o.optJSONArray("steps")
                if (s != null) for (j in 0 until s.length()) steps.add(s.optString(j))
                out.add(
                    Entry(
                        o.optLong("ts"),
                        o.optString("user"),
                        o.optString("reply"),
                        steps,
                        o.optString("outcome", OUTCOME_OK)
                    )
                )
            }
            i--
        }
        return out
    }

    @Synchronized
    fun clear() {
        runCatching { file.writeText("[]") }
    }

    private fun load(): JSONArray {
        return try {
            if (!file.exists()) JSONArray() else JSONArray(file.readText())
        } catch (t: Throwable) {
            JSONArray()
        }
    }

    companion object {
        /** The turn did what was asked. */
        const val OUTCOME_OK = "ok"
        /** The user refused at the gate. */
        const val OUTCOME_REFUSED = "refused"
        /** It was allowed but did not work. */
        const val OUTCOME_FAILED = "failed"
    }
}

/** The misfire log: every «ده مش اللي قصدته» press, kept on the phone only. */
class MisfireStore(context: android.content.Context) {

    class Entry(val time: Long, val utterance: String, val understood: String, val expected: String)

    private val file = File(context.filesDir, "misfires.json")

    @Synchronized
    fun add(utterance: String, understood: String, expected: String) {
        val arr = load()
        arr.put(
            JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("said", utterance)
                .put("got", understood)
                .put("want", expected)
        )
        while (arr.length() > 200) arr.remove(0)
        runCatching { file.writeText(arr.toString()) }
    }

    @Synchronized
    fun recent(limit: Int): List<Entry> {
        val arr = load()
        val out = ArrayList<Entry>()
        var i = arr.length() - 1
        while (i >= 0 && out.size < limit) {
            val o = arr.optJSONObject(i)
            if (o != null) {
                out.add(
                    Entry(
                        o.optLong("ts"),
                        o.optString("said"),
                        o.optString("got"),
                        o.optString("want")
                    )
                )
            }
            i--
        }
        return out
    }

    @Synchronized
    fun clear() {
        runCatching { file.writeText("[]") }
    }

    private fun load(): JSONArray {
        return try {
            if (!file.exists()) JSONArray() else JSONArray(file.readText())
        } catch (t: Throwable) {
            JSONArray()
        }
    }
}
