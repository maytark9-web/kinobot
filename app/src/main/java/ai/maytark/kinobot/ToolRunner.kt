package ai.maytark.kinobot

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.URLEncoder

class ToolResult(
    val ok: Boolean,
    val text: String,
    val spoken: String,
    val outcome: String = if (ok) HistoryStore.OUTCOME_OK else HistoryStore.OUTCOME_FAILED
)

/**
 * Executes one tool call. Sensitive tools go through the gate first: the request names
 * the exact action and arguments, and a refusal is final for that call.
 */
class ToolRunner(
    private val context: Context,
    private val host: Host
) {

    interface Host {
        suspend fun askPermission(request: GateRequest): Boolean
        suspend fun ensurePermission(permission: String): Boolean
        suspend fun takePhoto(): String
        fun progress(text: String)
        /** Opens the live view of the user's screen; returns a short line for the model. */
        suspend fun openLiveScreen(): String
        /** Opens the «شاشة كينو» panel. */
        fun openAgentScreen()
        /** Two installed apps fit the name; returns the index she picked, or -1. */
        suspend fun chooseApp(candidates: List<String>): Int
    }

    /** True while the last thing this run read was the screen. The gate says so. */
    private var screenSourced = false

    suspend fun execute(name: String, argsIn: JSONObject, alreadyConfirmed: Boolean = false): ToolResult {
        val spec = ToolSpecs.byName(name)
            ?: return ToolResult(false, context.getString(R.string.tr_004, name), context.getString(R.string.tr_088))

        val args = if (name == "place_call" || name == "send_sms" || name == "send_whatsapp" ||
            name == "open_whatsapp_chat"
        ) {
            val resolved = resolveTarget(argsIn)
            if (resolved == null) {
                val who = argsIn.optString("name").ifBlank { argsIn.optString("number") }
                return ToolResult(false, context.getString(R.string.tr_099, who), context.getString(R.string.tr_099, who))
            }
            resolved
        } else {
            argsIn
        }

        if (spec.sensitive && !alreadyConfirmed) {
            val gate = Gate.build(context, name, args, screenSourced = screenSourced && name != "read_screen")
                ?: return ToolResult(false, context.getString(R.string.tr_044, name), context.getString(R.string.tr_084))
            host.progress(context.getString(R.string.tr_087, gate))
            if (!host.askPermission(gate)) {
                return ToolResult(
                    false,
                    context.getString(R.string.tr_036, name),
                    context.getString(R.string.tr_048),
                    HistoryStore.OUTCOME_REFUSED
                )
            }
        }

        return try {
            val result = run(name, args)
            if (spec.sensitive) screenSourced = false
            result
        } catch (t: Throwable) {
            // One Arabic sentence, never a raw exception.
            ToolResult(
                false,
                context.getString(R.string.tr_097, name),
                context.getString(R.string.tr_098)
            )
        }
    }

    private suspend fun resolveTarget(a: JSONObject): JSONObject? {
        val number = a.optString("number")
        if (number.isNotBlank()) {
            return JSONObject(a.toString()).put("number", number).put("display", number)
        }
        val name = a.optString("name")
        if (name.isBlank()) return null
        if (!host.ensurePermission(Manifest.permission.READ_CONTACTS)) return null
        val found = findContact(name) ?: findContact(name.trim().removePrefix("ال")) ?: return null
        return JSONObject(a.toString())
            .put("number", found.second)
            .put("display", "${found.first} (${found.second})")
    }

    private fun findContact(name: String): Pair<String, String>? {
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        try {
            context.contentResolver.query(uri, projection, selection, arrayOf("%$name%"), null)?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0) ?: continue
                    val num = c.getString(1) ?: continue
                    if (num.isNotBlank()) return Pair(n, num.replace(" ", ""))
                }
            }
        } catch (t: Throwable) {
            return null
        }
        return null
    }

    /** With full control on, tap the send button in the app that just opened. */
    private suspend fun tapSendIfPossible(): Boolean {
        return try {
            if (!KinoAccessibilityService.connected) return false
            val service = KinoAccessibilityService.instance ?: return false
            kotlinx.coroutines.delay(2500)
            val engine = ControlEngine(
                service,
                { ControlStore(context).exclusions },
                { ControlStore(context).active(context) }
            )
            engine.tapText("إرسال").ok || engine.tapText("Send").ok
        } catch (t: Throwable) {
            false
        }
    }

    private fun launch(intent: Intent, label: String): ToolResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            ToolResult(true, context.getString(R.string.tr_047, label), context.getString(R.string.tr_063, label))
        } catch (t: Throwable) {
            ToolResult(false, context.getString(R.string.tr_096, label, t), context.getString(R.string.tr_095, label))
        }
    }

    private suspend fun run(name: String, a: JSONObject): ToolResult {
        ToolRegistry.handlerFor(name)?.let { handler ->
            return try {
                handler(a)
            } catch (t: Throwable) {
                ToolResult(false, context.getString(R.string.tr_020, t), context.getString(R.string.tr_049))
            }
        }

        return when (name) {

            "open_app" -> {
                val raw = a.optString("name")
                when (val match = AppResolver.resolveAll(context, raw)) {
                    is AppResolver.AppMatch.One -> launch(match.intent, match.label)
                    is AppResolver.AppMatch.Many -> {
                        val pick = host.chooseApp(match.options.map { it.first })
                        if (pick in match.options.indices) {
                            val chosen = match.options[pick]
                            launch(chosen.second, chosen.first)
                        } else {
                            ToolResult(false, context.getString(R.string.tr_103), context.getString(R.string.tr_100))
                        }
                    }
                    AppResolver.AppMatch.None ->
                        ToolResult(false, context.getString(R.string.tr_104, raw), context.getString(R.string.tr_104, raw))
                }
            }

            "watch_screen" -> {
                val status = host.openLiveScreen()
                ToolResult(true, status, status)
            }

            "show_agent_screen" -> {
                host.openAgentScreen()
                ToolResult(true, context.getString(R.string.tr_068), context.getString(R.string.tr_054))
            }

            "stop_screen" -> {
                ScreenCaptureService.stop(context)
                ToolResult(true, context.getString(R.string.tr_074), context.getString(R.string.tr_074))
            }

            "read_screen" -> {
                if (!ScreenCaptureService.running) {
                    val msg = context.getString(R.string.tr_034)
                    return ToolResult(false, msg, context.getString(R.string.tr_018))
                }
                val reading = ScreenOcr.read(context, force = true, liveOpen = true)
                when {
                    reading.blocked -> {
                        screenSourced = false
                        val note = reading.note ?: context.getString(R.string.tr_092)
                        ToolResult(false, note, note)
                    }
                    reading.text.isBlank() -> {
                        screenSourced = false
                        ToolResult(true, context.getString(R.string.tr_112), context.getString(R.string.tr_112))
                    }
                    else -> {
                        screenSourced = true
                        ToolResult(
                            true,
                            ScreenText.forModel(reading.text, reading.looksLikeCommand),
                            context.getString(R.string.tr_071) + reading.text.replace("\n", " ").take(90)
                        )
                    }
                }
            }

            "share_screen_frame" -> {
                val settings = Settings.get(context)
                if (!settings.sendFrameToVisionModel) {
                    val msg = context.getString(R.string.tr_011)
                    return ToolResult(false, msg, msg)
                }
                val frame = ScreenFrames.get()
                if (frame == null || !ScreenFrames.isFresh(5000) || ScreenFrames.lastEmpty) {
                    val msg = context.getString(R.string.tr_107)
                    return ToolResult(false, msg, msg)
                }
                val answer = try {
                    Vision.ask(settings, frame, a.optString("question"))
                } catch (t: Throwable) {
                    val msg = context.getString(R.string.tr_039, t)
                    return ToolResult(false, msg, context.getString(R.string.tr_089))
                }
                ToolResult(true, answer, answer.take(200))
            }

            "open_url" -> {
                var url = a.optString("url").trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
                launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)), context.getString(R.string.tr_035))
            }

            "web_search" -> {
                val q = a.optString("query")
                val url = "https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8")
                launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)), context.getString(R.string.tr_022))
            }

            "set_alarm" -> {
                val h = a.optInt("hour", 7).coerceIn(0, 23)
                val m = a.optInt("minute", 0).coerceIn(0, 59)
                val label = a.optString("label", context.getString(R.string.tr_115))
                val whenText = a.optString("when").ifBlank { TimeWords.humanClock(h, m) }
                if (AlarmScheduler.setAlarm(context, h, m, label)) {
                    ToolResult(true, context.getString(R.string.tr_114, whenText), context.getString(R.string.tr_060, whenText))
                } else {
                    ToolResult(
                        false,
                        context.getString(R.string.tr_094),
                        context.getString(R.string.tr_093)
                    )
                }
            }

            "set_timer" -> {
                val secs = a.optInt("seconds", 60).coerceAtLeast(1)
                val whenText = a.optString("when").ifBlank { TimeWords.humanDuration(secs) }
                if (AlarmScheduler.setTimer(context, secs, a.optString("label", context.getString(R.string.tr_078)))) {
                    ToolResult(true, context.getString(R.string.tr_077, whenText), context.getString(R.string.tr_042, whenText))
                } else {
                    ToolResult(
                        false,
                        context.getString(R.string.tr_091),
                        context.getString(R.string.tr_090)
                    )
                }
            }

            "device_status" -> {
                val s = Device.statusText(context)
                ToolResult(true, s, s)
            }

            "get_time" -> {
                val withDate = a.optBoolean("with_date", false)
                val s = if (withDate) context.getString(R.string.tr_001, Device) else context.getString(R.string.tr_026, Device)
                ToolResult(true, s, s)
            }

            "read_notifications" -> {
                if (!NotificationStore.hasAccess(context)) {
                    val msg = context.getString(R.string.tr_085)
                    return ToolResult(false, msg, msg)
                }
                val limit = a.optInt("limit", 5).coerceIn(1, 10)
                val rows = NotificationStore.recent(limit)
                if (rows.isEmpty()) {
                    return ToolResult(true, context.getString(R.string.tr_101), context.getString(R.string.tr_102))
                }
                val sb = StringBuilder()
                for (r in rows) {
                    sb.append(r.app).append(": ").append(r.title)
                    if (r.text.isNotBlank()) sb.append(" — ").append(r.text)
                    sb.append("\n")
                }
                val spoken = rows.joinToString("، ") { it.title.ifBlank { it.app } }
                ToolResult(true, sb.toString().trim(), context.getString(R.string.tr_062, spoken))
            }

            "get_location" -> {
                val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                if (!fine && !coarse) {
                    val msg = context.getString(R.string.tr_082)
                    return ToolResult(false, msg, msg)
                }
                val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                var best: android.location.Location? = null
                for (p in lm.getProviders(true)) {
                    val l = try {
                        lm.getLastKnownLocation(p)
                    } catch (t: Throwable) {
                        null
                    }
                    if (l != null && (best == null || l.time > best.time)) best = l
                }
                if (best == null) {
                    val msg = context.getString(R.string.tr_110)
                    ToolResult(false, msg, msg)
                } else {
                    val s = "%.4f, %.4f".format(best.latitude, best.longitude)
                    ToolResult(true, context.getString(R.string.tr_040, s), context.getString(R.string.tr_006, s))
                }
            }

            "torch" -> {
                val on = a.optBoolean("on", true)
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                var done = false
                for (id in cm.cameraIdList) {
                    val chars = cm.getCameraCharacteristics(id)
                    if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                        cm.setTorchMode(id, on)
                        done = true
                        break
                    }
                }
                if (done) {
                    ToolResult(true, if (on) context.getString(R.string.tr_032) else context.getString(R.string.tr_033), if (on) context.getString(R.string.tr_116) else context.getString(R.string.tr_059))
                } else {
                    ToolResult(false, context.getString(R.string.tr_106), context.getString(R.string.tr_106))
                }
            }

            "set_volume" -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                when (a.optString("mode", "up")) {
                    "mute" -> {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                        ToolResult(true, context.getString(R.string.tr_028), context.getString(R.string.tr_075))
                    }
                    "unmute" -> {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                        ToolResult(true, context.getString(R.string.tr_029), context.getString(R.string.tr_056))
                    }
                    "level" -> {
                        val pct = a.optInt("level", 50).coerceIn(0, 100)
                        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val v = Math.round(max * pct / 100f)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, v, AudioManager.FLAG_SHOW_UI)
                        ToolResult(true, context.getString(R.string.tr_030, pct), context.getString(R.string.tr_052, pct))
                    }
                    "down" -> {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                        ToolResult(true, context.getString(R.string.tr_119), context.getString(R.string.tr_119))
                    }
                    else -> {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                        ToolResult(true, context.getString(R.string.tr_061), context.getString(R.string.tr_061))
                    }
                }
            }

            "open_settings" -> {
                val action = when (a.optString("page", "main")) {
                    "wifi" -> android.provider.Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> android.provider.Settings.ACTION_BLUETOOTH_SETTINGS
                    "airplane" -> android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS
                    "location" -> android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS
                    "sound" -> android.provider.Settings.ACTION_SOUND_SETTINGS
                    "display" -> android.provider.Settings.ACTION_DISPLAY_SETTINGS
                    "battery" -> android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS
                    else -> android.provider.Settings.ACTION_SETTINGS
                }
                launch(Intent(action), context.getString(R.string.tr_021))
            }

            "save_note" -> {
                val text = a.optString("text").trim()
                if (text.isBlank()) return ToolResult(false, context.getString(R.string.tr_038), context.getString(R.string.tr_038))
                NotesStore.add(context, text)
                ToolResult(true, context.getString(R.string.tr_016, text), context.getString(R.string.tr_053, text))
            }

            "read_notes" -> {
                val limit = a.optInt("limit", 5).coerceIn(1, 10)
                val notes = NotesStore.recent(context, limit)
                if (notes.isEmpty()) {
                    ToolResult(true, context.getString(R.string.tr_108), context.getString(R.string.tr_109))
                } else {
                    val sb = StringBuilder()
                    for (n in notes) sb.append("• ").append(n.second).append("\n")
                    ToolResult(true, sb.toString().trim(), context.getString(R.string.tr_003) + notes.joinToString("، ") { it.second })
                }
            }

            "go_home" -> {
                val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                launch(i, context.getString(R.string.tr_027))
            }

            "send_sms" -> {
                val number = a.optString("number")
                val msg = a.optString("message")
                if (!host.ensurePermission(Manifest.permission.SEND_SMS)) {
                    return ToolResult(false, context.getString(R.string.tr_007), context.getString(R.string.tr_079))
                }
                val sms: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                }
                sms.sendTextMessage(number, null, msg, null, null)
                ToolResult(true, context.getString(R.string.tr_015, number), context.getString(R.string.tr_043))
            }

            "place_call" -> {
                if (!host.ensurePermission(Manifest.permission.CALL_PHONE)) {
                    return ToolResult(false, context.getString(R.string.tr_009), context.getString(R.string.tr_081))
                }
                val number = a.optString("number")
                launch(Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")), context.getString(R.string.tr_037))
            }

            "open_whatsapp_chat" -> {
                val who = a.optString("name").ifBlank { a.optString("display") }
                val number = a.optString("number").replace(Regex("[^0-9+]"), "")
                if (number.isBlank()) {
                    return ToolResult(false, context.getString(R.string.tr_099, who), context.getString(R.string.tr_099, who))
                }
                val url = "https://wa.me/" + number.replace("+", "")
                val r = launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "واتساب")
                if (r.ok) {
                    ToolResult(true, context.getString(R.string.tr_069), context.getString(R.string.tr_070))
                } else r
            }

            "send_whatsapp" -> {
                val number = a.optString("number").replace(Regex("[^0-9+]"), "")
                val msg = a.optString("message")
                val url = "https://wa.me/$number?text=" + URLEncoder.encode(msg, "UTF-8")
                val r = launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)), context.getString(R.string.tr_117))
                if (!r.ok) return r
                // The deep link types the text. Tapping send needs the accessibility service,
                // and even then we say what we did, never that it was delivered.
                if (tapSendIfPossible()) {
                    ToolResult(true, context.getString(R.string.tr_069b), context.getString(R.string.tr_070b))
                } else {
                    ToolResult(true, context.getString(R.string.tr_069), context.getString(R.string.tr_070))
                }
            }

            "take_photo" -> {
                if (!host.ensurePermission(Manifest.permission.CAMERA)) {
                    return ToolResult(false, context.getString(R.string.tr_008), context.getString(R.string.tr_080))
                }
                val path = host.takePhoto()
                if (path.isBlank()) {
                    ToolResult(false, context.getString(R.string.tr_105), context.getString(R.string.tr_105))
                } else {
                    ToolResult(true, context.getString(R.string.tr_031, path), context.getString(R.string.tr_058))
                }
            }

            "read_contacts" -> {
                if (!host.ensurePermission(Manifest.permission.READ_CONTACTS)) {
                    return ToolResult(false, context.getString(R.string.tr_010), context.getString(R.string.tr_083))
                }
                val q = a.optString("query")
                val limit = a.optInt("limit", 10).coerceIn(1, 30)
                val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                val projection = arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                val sel = if (q.isBlank()) null else "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
                val selArgs = if (q.isBlank()) null else arrayOf("%$q%")
                val sb = StringBuilder()
                var count = 0
                context.contentResolver.query(uri, projection, sel, selArgs, null)?.use { c ->
                    while (c.moveToNext() && count < limit) {
                        val n = c.getString(0) ?: continue
                        val num = c.getString(1) ?: continue
                        sb.append(n).append(": ").append(num).append("\n")
                        count++
                    }
                }
                if (count == 0) ToolResult(true, context.getString(R.string.tr_111), context.getString(R.string.tr_111))
                else ToolResult(true, sb.toString().trim(), context.getString(R.string.tr_076, count))
            }

            "set_system_setting" -> {
                val setting = a.optString("setting")
                val enabled = a.optBoolean("enabled", true)
                when (setting) {
                    "dnd" -> {
                        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                        if (nm.isNotificationPolicyAccessGranted) {
                            nm.setInterruptionFilter(
                                if (enabled) android.app.NotificationManager.INTERRUPTION_FILTER_NONE
                                else android.app.NotificationManager.INTERRUPTION_FILTER_ALL
                            )
                            ToolResult(true, context.getString(R.string.tr_118) + if (enabled) context.getString(R.string.tr_055) else context.getString(R.string.tr_113), context.getString(R.string.tr_046))
                        } else {
                            launch(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), context.getString(R.string.tr_014))
                            ToolResult(false, context.getString(R.string.tr_086), context.getString(R.string.tr_017))
                        }
                    }
                    "wifi" -> {
                        launch(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS), context.getString(R.string.tr_041))
                        ToolResult(true, context.getString(R.string.tr_066), context.getString(R.string.tr_067))
                    }
                    "bluetooth" -> {
                        launch(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS), context.getString(R.string.tr_023))
                        ToolResult(true, context.getString(R.string.tr_064), context.getString(R.string.tr_065))
                    }
                    else -> ToolResult(false, context.getString(R.string.tr_013, setting), context.getString(R.string.tr_012))
                }
            }

            "open_payment_page" -> {
                var url = a.optString("url").trim()
                if (!url.startsWith("http")) url = "https://$url"
                launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)), context.getString(R.string.tr_057))
            }

            "open_control_screen" -> launch(Intent(context, ControlActivity::class.java), context.getString(R.string.tr_045))

            "full_control_off" -> {
                val store = ControlStore.get(context)
                store.killed = true
                store.masterEnabled = false
                ControlStatus.refresh(context)
                ToolResult(true, context.getString(R.string.tr_024), context.getString(R.string.tr_073))
            }

            "read_screen_tree" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(
                        false,
                        context.getString(R.string.tr_051),
                        context.getString(R.string.tr_025)
                    )
                val r = engine.readTree()
                if (r.ok) {
                    ToolResult(
                        true,
                        ScreenText.forModel(r.text, ScreenText.looksLikeCommand(r.text)),
                        context.getString(R.string.tr_072)
                    )
                } else {
                    ToolResult(false, r.text, r.text)
                }
            }

            "tap_on_screen" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(false, context.getString(R.string.tr_050), context.getString(R.string.tr_025))
                val r = engine.tapText(
                    a.optString("text"),
                    a.optString("amount").ifBlank { null },
                    a.optString("contact").ifBlank { null }
                )
                ToolResult(r.ok, r.text, r.text)
            }

            "type_on_screen" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(false, context.getString(R.string.tr_050), context.getString(R.string.tr_025))
                val r = engine.typeText(a.optString("text"), a.optString("into").ifBlank { null })
                ToolResult(r.ok, r.text, r.text)
            }

            "scroll_screen" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(false, context.getString(R.string.tr_050), context.getString(R.string.tr_025))
                val r = engine.scroll(a.optString("direction") != "backward")
                ToolResult(r.ok, r.text, r.text)
            }

            "nav_action" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(false, context.getString(R.string.tr_050), context.getString(R.string.tr_025))
                val r = engine.navigate(a.optString("where"))
                ToolResult(r.ok, r.text, r.text)
            }

            else -> ToolResult(false, context.getString(R.string.tr_005, name), context.getString(R.string.tr_088))
        }
    }
}
