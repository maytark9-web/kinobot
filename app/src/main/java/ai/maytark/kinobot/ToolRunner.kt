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
            ?: return ToolResult(false, "أداة غير معروفة: $name", "مش عارف أعمل كده")

        val args = if (name == "place_call" || name == "send_sms" || name == "send_whatsapp") {
            val resolved = resolveTarget(argsIn)
            if (resolved == null) {
                val who = argsIn.optString("name").ifBlank { argsIn.optString("number") }
                return ToolResult(false, "مش لاقي رقم لـ $who", "مش لاقي رقم لـ $who")
            }
            resolved
        } else {
            argsIn
        }

        if (spec.sensitive && !alreadyConfirmed) {
            val gate = Gate.build(name, args, screenSourced = screenSourced && name != "read_screen")
                ?: return ToolResult(false, "بيانات ناقصة لـ $name", "محتاج بيانات ناقصة")
            host.progress("مستني إذنك: ${gate.title}")
            if (!host.askPermission(gate)) {
                return ToolResult(
                    false,
                    "المستخدم رفض العملية ($name) وطلب إنك متعملهاش. متحاولش تاني.",
                    "تمام، لغيت.",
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
                "مش قادر أنفذ «$name» على التلفون ده. جرّب تاني.",
                "مش قادر أنفذها على التلفون ده"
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

    private fun launch(intent: Intent, label: String): ToolResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            ToolResult(true, "تم فتح $label", "فتحت $label")
        } catch (t: Throwable) {
            ToolResult(false, "مش قادر أفتح $label: ${t.message}", "مش قادر أفتح $label")
        }
    }

    private suspend fun run(name: String, a: JSONObject): ToolResult {
        ToolRegistry.handlerFor(name)?.let { handler ->
            return try {
                handler(a)
            } catch (t: Throwable) {
                ToolResult(false, "الأداة وقعت: ${t.message}", "حصلت مشكلة في الأداة")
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
                            ToolResult(false, "مفيش اختيار من التطبيقات", "معلش، مش هفتح حاجة")
                        }
                    }
                    AppResolver.AppMatch.None ->
                        ToolResult(false, "مفيش تطبيق اسمه $raw", "مفيش تطبيق اسمه $raw")
                }
            }

            "watch_screen" -> {
                val status = host.openLiveScreen()
                ToolResult(true, status, status)
            }

            "show_agent_screen" -> {
                host.openAgentScreen()
                ToolResult(true, "فتحت شاشة كينو", "شاشة كينو مفتوحة")
            }

            "stop_screen" -> {
                ScreenCaptureService.stop(context)
                ToolResult(true, "قفلت لايف الشاشة", "قفلت لايف الشاشة")
            }

            "read_screen" -> {
                if (!ScreenCaptureService.running) {
                    val msg = "اللايف مقفول. محتاج «افتح لايف لشاشتي» الأول، وبعدها أقدر أقرا الشاشة."
                    return ToolResult(false, msg, "افتح لايف شاشتي الأول")
                }
                val reading = ScreenOcr.read(context, force = true, liveOpen = true)
                when {
                    reading.blocked -> {
                        screenSourced = false
                        val note = reading.note ?: "مش قادر أشوف الشاشة دي"
                        ToolResult(false, note, note)
                    }
                    reading.text.isBlank() -> {
                        screenSourced = false
                        ToolResult(true, "مفيش نص واضح على الشاشة", "مفيش نص واضح على الشاشة")
                    }
                    else -> {
                        screenSourced = true
                        ToolResult(
                            true,
                            ScreenText.forModel(reading.text, reading.looksLikeCommand),
                            "قريت اللي على الشاشة: " + reading.text.replace("\n", " ").take(90)
                        )
                    }
                }
            }

            "share_screen_frame" -> {
                val settings = Settings.get(context)
                if (!settings.sendFrameToVisionModel) {
                    val msg = "إرسال اللقطات للموديل مقفول في الإعدادات"
                    return ToolResult(false, msg, msg)
                }
                val frame = ScreenFrames.get()
                if (frame == null || !ScreenFrames.isFresh(5000) || ScreenFrames.lastEmpty) {
                    val msg = "مفيش لقطة واضحة أبعتاها"
                    return ToolResult(false, msg, msg)
                }
                val answer = try {
                    Vision.ask(settings, frame, a.optString("question"))
                } catch (t: Throwable) {
                    val msg = "الموديل مش عارف يقرا الصورة: ${t.message}"
                    return ToolResult(false, msg, "مش قادر أبعت اللقطة للموديل")
                }
                ToolResult(true, answer, answer.take(200))
            }

            "open_url" -> {
                var url = a.optString("url").trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
                launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "اللينك")
            }

            "web_search" -> {
                val q = a.optString("query")
                val url = "https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8")
                launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "البحث")
            }

            "set_alarm" -> {
                val h = a.optInt("hour", 7).coerceIn(0, 23)
                val m = a.optInt("minute", 0).coerceIn(0, 59)
                val label = a.optString("label", "منبه كينو")
                val whenText = a.optString("when").ifBlank { TimeWords.humanClock(h, m) }
                if (AlarmScheduler.setAlarm(context, h, m, label)) {
                    ToolResult(true, "منبه اتظبط على $whenText", "ظبطت منبه على $whenText")
                } else {
                    ToolResult(
                        false,
                        "مش قادر أظبط المنبه على التلفون ده. جرّب من تطبيق الساعة.",
                        "مش قادر أظبط المنبه على التلفون ده"
                    )
                }
            }

            "set_timer" -> {
                val secs = a.optInt("seconds", 60).coerceAtLeast(1)
                val whenText = a.optString("when").ifBlank { TimeWords.humanDuration(secs) }
                if (AlarmScheduler.setTimer(context, secs, a.optString("label", "مؤقت كينو"))) {
                    ToolResult(true, "مؤقت $whenText بدأ", "بدأت مؤقت $whenText")
                } else {
                    ToolResult(
                        false,
                        "مش قادر أشغل المؤقت على التلفون ده. جرّب من تطبيق الساعة.",
                        "مش قادر أشغل المؤقت على التلفون ده"
                    )
                }
            }

            "device_status" -> {
                val s = Device.statusText(context)
                ToolResult(true, s, s)
            }

            "get_time" -> {
                val withDate = a.optBoolean("with_date", false)
                val s = if (withDate) "${Device.timeText()}، ${Device.dateText()}" else "الساعة ${Device.timeText()}"
                ToolResult(true, s, s)
            }

            "read_notifications" -> {
                if (!NotificationStore.hasAccess(context)) {
                    val msg = "محتاج تفعّل إذن قراءة الإشعارات من إعدادات النظام"
                    return ToolResult(false, msg, msg)
                }
                val limit = a.optInt("limit", 5).coerceIn(1, 10)
                val rows = NotificationStore.recent(limit)
                if (rows.isEmpty()) {
                    return ToolResult(true, "مفيش إشعارات", "مفيش إشعارات دلوقتي")
                }
                val sb = StringBuilder()
                for (r in rows) {
                    sb.append(r.app).append(": ").append(r.title)
                    if (r.text.isNotBlank()) sb.append(" — ").append(r.text)
                    sb.append("\n")
                }
                val spoken = rows.joinToString("، ") { it.title.ifBlank { it.app } }
                ToolResult(true, sb.toString().trim(), "عندك: $spoken")
            }

            "get_location" -> {
                val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                if (!fine && !coarse) {
                    val msg = "محتاج إذن الموقع من التطبيق"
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
                    val msg = "مفيش موقع معروف دلوقتي"
                    ToolResult(false, msg, msg)
                } else {
                    val s = "%.4f, %.4f".format(best.latitude, best.longitude)
                    ToolResult(true, "الموقع التقريبي: $s", "أنت قريب من $s")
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
                    ToolResult(true, if (on) "الكشاف شغال" else "الكشاف مقفول", if (on) "نورت الكشاف" else "طفيته")
                } else {
                    ToolResult(false, "مفيش فلاش على الجهاز", "مفيش فلاش على الجهاز")
                }
            }

            "set_volume" -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                when (a.optString("mode", "up")) {
                    "mute" -> {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                        ToolResult(true, "الصوت اتكتم", "كتمت الصوت")
                    }
                    "unmute" -> {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                        ToolResult(true, "الصوت شغال", "شغلت الصوت")
                    }
                    "level" -> {
                        val pct = a.optInt("level", 50).coerceIn(0, 100)
                        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val v = Math.round(max * pct / 100f)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, v, AudioManager.FLAG_SHOW_UI)
                        ToolResult(true, "الصوت على $pct%", "خليت الصوت $pct في المية")
                    }
                    "down" -> {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                        ToolResult(true, "وطيت الصوت", "وطيت الصوت")
                    }
                    else -> {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                        ToolResult(true, "عليت الصوت", "عليت الصوت")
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
                launch(Intent(action), "الإعدادات")
            }

            "save_note" -> {
                val text = a.optString("text").trim()
                if (text.isBlank()) return ToolResult(false, "الملاحظة فاضية", "الملاحظة فاضية")
                NotesStore.add(context, text)
                ToolResult(true, "اتحفظت ملاحظة: $text", "سجلت: $text")
            }

            "read_notes" -> {
                val limit = a.optInt("limit", 5).coerceIn(1, 10)
                val notes = NotesStore.recent(context, limit)
                if (notes.isEmpty()) {
                    ToolResult(true, "مفيش ملاحظات", "مفيش ملاحظات محفوظة")
                } else {
                    val sb = StringBuilder()
                    for (n in notes) sb.append("• ").append(n.second).append("\n")
                    ToolResult(true, sb.toString().trim(), "آخر ملاحظات: " + notes.joinToString("، ") { it.second })
                }
            }

            "go_home" -> {
                val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                launch(i, "الشاشة الرئيسية")
            }

            "send_sms" -> {
                val number = a.optString("number")
                val msg = a.optString("message")
                if (!host.ensurePermission(Manifest.permission.SEND_SMS)) {
                    return ToolResult(false, "إذن إرسال الرسايل مرفوض", "محتاج إذن إرسال الرسايل")
                }
                val sms: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                }
                sms.sendTextMessage(number, null, msg, null, null)
                ToolResult(true, "اتبعتت رسالة لـ $number", "بعتت الرسالة")
            }

            "place_call" -> {
                if (!host.ensurePermission(Manifest.permission.CALL_PHONE)) {
                    return ToolResult(false, "إذن المكالمات مرفوض", "محتاج إذن المكالمات")
                }
                val number = a.optString("number")
                launch(Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")), "المكالمة")
            }

            "send_whatsapp" -> {
                val number = a.optString("number").replace(Regex("[^0-9+]"), "")
                val msg = a.optString("message")
                val url = "https://wa.me/$number?text=" + URLEncoder.encode(msg, "UTF-8")
                val r = launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "واتساب")
                if (r.ok) {
                    ToolResult(true, "فتحت واتساب والرسالة جاهزة، محتاج تدوس إرسال", "فتحت واتساب، دوس إرسال")
                } else r
            }

            "take_photo" -> {
                if (!host.ensurePermission(Manifest.permission.CAMERA)) {
                    return ToolResult(false, "إذن الكاميرا مرفوض", "محتاج إذن الكاميرا")
                }
                val path = host.takePhoto()
                if (path.isBlank()) {
                    ToolResult(false, "مفيش صورة اتاخدت", "مفيش صورة اتاخدت")
                } else {
                    ToolResult(true, "الصورة اتحفظت في $path", "صورت وحفظت الصورة")
                }
            }

            "read_contacts" -> {
                if (!host.ensurePermission(Manifest.permission.READ_CONTACTS)) {
                    return ToolResult(false, "إذن جهات الاتصال مرفوض", "محتاج إذن جهات الاتصال")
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
                if (count == 0) ToolResult(true, "مفيش نتايج", "مفيش نتايج")
                else ToolResult(true, sb.toString().trim(), "لقيت $count نتيجة")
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
                            ToolResult(true, "وضع عدم الإزعاج " + if (enabled) "شغال" else "مقفول", "تم")
                        } else {
                            launch(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), "إعدادات عدم الإزعاج")
                            ToolResult(false, "محتاج تفعّل صلاحية عدم الإزعاج", "افتح الإعدادات واسمح بالصلاحية")
                        }
                    }
                    "wifi" -> {
                        launch(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS), "الواي فاي")
                        ToolResult(true, "فتحت إعدادات الواي فاي", "فتحت إعدادات الواي فاي، شغله من هناك")
                    }
                    "bluetooth" -> {
                        launch(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS), "البلوتوث")
                        ToolResult(true, "فتحت إعدادات البلوتوث", "فتحت إعدادات البلوتوث، شغله من هناك")
                    }
                    else -> ToolResult(false, "إعداد غير معروف: $setting", "إعداد غير معروف")
                }
            }

            "open_payment_page" -> {
                var url = a.optString("url").trim()
                if (!url.startsWith("http")) url = "https://$url"
                launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "صفحة الدفع")
            }

            "open_control_screen" -> launch(Intent(context, ControlActivity::class.java), "تحكم كامل")

            "full_control_off" -> {
                val store = ControlStore.get(context)
                store.killed = true
                store.masterEnabled = false
                ControlStatus.refresh(context)
                ToolResult(true, "التحكم الكامل اتقفل. مفيش ضغطة هتتنفذ.", "قفلت التحكم الكامل")
            }

            "read_screen_tree" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(
                        false,
                        "خدمة التحكم مش شغالة. افتحها من الإعدادات ← تحكم كامل.",
                        "التحكم الكامل مش مفعّل"
                    )
                val r = engine.readTree()
                if (r.ok) {
                    ToolResult(
                        true,
                        ScreenText.forModel(r.text, ScreenText.looksLikeCommand(r.text)),
                        "قريت شجرة الشاشة"
                    )
                } else {
                    ToolResult(false, r.text, r.text)
                }
            }

            "tap_on_screen" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(false, "خدمة التحكم مش شغالة.", "التحكم الكامل مش مفعّل")
                val r = engine.tapText(
                    a.optString("text"),
                    a.optString("amount").ifBlank { null },
                    a.optString("contact").ifBlank { null }
                )
                ToolResult(r.ok, r.text, r.text)
            }

            "type_on_screen" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(false, "خدمة التحكم مش شغالة.", "التحكم الكامل مش مفعّل")
                val r = engine.typeText(a.optString("text"), a.optString("into").ifBlank { null })
                ToolResult(r.ok, r.text, r.text)
            }

            "scroll_screen" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(false, "خدمة التحكم مش شغالة.", "التحكم الكامل مش مفعّل")
                val r = engine.scroll(a.optString("direction") != "backward")
                ToolResult(r.ok, r.text, r.text)
            }

            "nav_action" -> {
                val engine = KinoAccessibilityService.engine(context)
                    ?: return ToolResult(false, "خدمة التحكم مش شغالة.", "التحكم الكامل مش مفعّل")
                val r = engine.navigate(a.optString("where"))
                ToolResult(r.ok, r.text, r.text)
            }

            else -> ToolResult(false, "أداة غير منفذة: $name", "مش عارف أعمل كده")
        }
    }
}
