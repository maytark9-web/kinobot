package ai.maytark.kinobot

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One JSON file with everything the user owns: history, notes, misfires, alias rules and
 * settings. The API keys are left out on purpose — a backup file gets copied around, and a
 * key in it is a key in someone else's hands.
 */
object Backup {

    const val VERSION = 1
    const val MIME = "application/json"

    class Report(val ok: Boolean, val message: String, val counts: Map<String, Int> = emptyMap())

    fun export(context: Context): String {
        val root = JSONObject()
        root.put("app", "kino-bot")
        root.put("version", VERSION)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("secretsIncluded", false)
        root.put("history", readArray(context, "history.json"))
        root.put("notes", readArray(context, "notes.json"))
        root.put("misfires", readArray(context, "misfires.json"))
        root.put("aliasRules", AliasRuleStore(context).asJson())
        root.put("settings", settingsJson(Settings.get(context)))
        return root.toString(2)
    }

    fun import(context: Context, json: String): Report {
        val root = try {
            JSONObject(json)
        } catch (t: Throwable) {
            return Report(false, "الملف مش JSON صالح")
        }
        if (root.optString("app") != "kino-bot") {
            return Report(false, "الملف ده مش نسخة احتياطية من كينو")
        }
        val version = root.optInt("version", 0)
        if (version > VERSION) {
            return Report(false, "النسخة دي أحدث من التطبيق. حدّث كينو الأول.")
        }
        val counts = HashMap<String, Int>()
        val history = root.optJSONArray("history") ?: JSONArray()
        val notes = root.optJSONArray("notes") ?: JSONArray()
        val misfires = root.optJSONArray("misfires") ?: JSONArray()
        val rules = root.optJSONArray("aliasRules") ?: JSONArray()
        writeArray(context, "history.json", history)
        counts["history"] = history.length()
        writeArray(context, "notes.json", notes)
        counts["notes"] = notes.length()
        writeArray(context, "misfires.json", misfires)
        counts["misfires"] = misfires.length()
        AliasRuleStore(context).replaceAll(rules)
        counts["rules"] = rules.length()
        root.optJSONObject("settings")?.let { applySettings(Settings.get(context), it) }
        return Report(
            true,
            "ات restored: ${history.length()} دور، ${notes.length()} ملاحظة، ${misfires.length()} غلطة، ${rules.length()} قاعدة.",
            counts
        )
    }

    private fun settingsJson(s: Settings): JSONObject {
        val o = JSONObject()
        o.put("baseUrl", s.baseUrl)
        o.put("model", s.model)
        o.put("speechLang", s.speechLang)
        o.put("replyMode", s.replyMode)
        o.put("offlineMode", s.offlineMode)
        o.put("engine", s.engine)
        o.put("wakeEnabled", s.wakeEnabled)
        o.put("wakeEngine", s.wakeEngine)
        o.put("wakeWords", s.wakeWords)
        o.put("wakeSensitivity", s.wakeSensitivity.toDouble())
        o.put("alwaysArabic", s.alwaysArabic)
        o.put("pauseOnScreenOff", s.pauseOnScreenOff)
        o.put("batteryFloor", s.batteryFloor)
        o.put("lightTheme", s.lightTheme)
        o.put("micCooldownMs", s.micCooldownMs)
        o.put("ocrWhileLive", s.ocrWhileLive)
        o.put("sendFrameToVisionModel", s.sendFrameToVisionModel)
        return o
    }

    private fun applySettings(s: Settings, o: JSONObject) {
        if (o.has("baseUrl")) s.baseUrl = o.optString("baseUrl")
        if (o.has("model")) s.model = o.optString("model")
        if (o.has("speechLang")) s.speechLang = o.optString("speechLang")
        if (o.has("replyMode")) s.replyMode = o.optString("replyMode")
        if (o.has("offlineMode")) s.offlineMode = o.optString("offlineMode")
        if (o.has("engine")) s.engine = o.optString("engine")
        if (o.has("wakeEnabled")) s.wakeEnabled = o.optBoolean("wakeEnabled")
        if (o.has("wakeEngine")) s.wakeEngine = o.optString("wakeEngine")
        if (o.has("wakeWords")) s.wakeWords = o.optString("wakeWords")
        if (o.has("wakeSensitivity")) s.wakeSensitivity = o.optDouble("wakeSensitivity", 0.5).toFloat()
        if (o.has("alwaysArabic")) s.alwaysArabic = o.optBoolean("alwaysArabic")
        if (o.has("pauseOnScreenOff")) s.pauseOnScreenOff = o.optBoolean("pauseOnScreenOff")
        if (o.has("batteryFloor")) s.batteryFloor = o.optInt("batteryFloor", 15)
        if (o.has("lightTheme")) s.lightTheme = o.optBoolean("lightTheme")
        if (o.has("micCooldownMs")) s.micCooldownMs = o.optInt("micCooldownMs", 1800)
        if (o.has("ocrWhileLive")) s.ocrWhileLive = o.optBoolean("ocrWhileLive", true)
        if (o.has("sendFrameToVisionModel")) s.sendFrameToVisionModel = o.optBoolean("sendFrameToVisionModel", false)
    }

    private fun readArray(context: Context, name: String): JSONArray {
        val f = File(context.filesDir, name)
        return try {
            if (!f.exists()) JSONArray() else JSONArray(f.readText())
        } catch (t: Throwable) {
            JSONArray()
        }
    }

    private fun writeArray(context: Context, name: String, arr: JSONArray) {
        runCatching { File(context.filesDir, name).writeText(arr.toString()) }
    }
}
