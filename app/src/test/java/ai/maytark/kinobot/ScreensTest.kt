package ai.maytark.kinobot

import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Renders the real screens with the real layouts, theme and fonts through layoutlib — the same
 * engine Android Studio's preview uses. No device is involved; these are not mockups.
 */
class ScreensTest {

    private val device = DeviceConfig.PIXEL_5.copy(
        screenWidth = 1170,
        screenHeight = 2532,
        xdpi = 480,
        ydpi = 480,
        nightMode = NightMode.NIGHT
    )

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = device,
        theme = "Theme.Kino",
        showSystemUi = false
    )

    @Before
    fun nightMode() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
    }

    private fun home(state: MicButton.State, status: String, log: String): View {
        val view = paparazzi.inflate<View>(R.layout.activity_main)
        view.findViewById<TextView>(R.id.badge).text = "محلي الأول • متصل • سحابة"
        view.findViewById<TextView>(R.id.status).text = status
        view.findViewById<TextView>(R.id.status).setTextColor(
            view.context.getColor(if (state == MicButton.State.IDLE) R.color.text_secondary else R.color.accent)
        )
        view.findViewById<TextView>(R.id.log).text = log
        view.findViewById<MicButton>(R.id.btnTalk).state = state
        view.findViewById<MicButton>(R.id.btnTalk).phase = 0.38f
        return view
    }

    @Test
    fun homeIdle() {
        paparazzi.snapshot(
            home(
                MicButton.State.IDLE, "جاهز",
                "أنت: اعمل منبه الساعة ٧ الصبح\n✓ اتعمل منبه ٧:٠٠ الصبح\nكينو: تمام، المنبه اتظبط على ٧ الصبح."
            )
        )
    }

    @Test
    fun homeListening() {
        paparazzi.snapshot(home(MicButton.State.LISTENING, "بتسمع…", "دوس تاني لما تخلص."))
    }

    @Test
    fun homeThinking() {
        paparazzi.snapshot(
            home(MicButton.State.THINKING, "بفكر…", "أنت: ابعت واتساب لأحمد وقوله وصلت")
        )
    }

    @Test
    fun homeSpeaking() {
        paparazzi.snapshot(
            home(
                MicButton.State.SPEAKING, "بتكلم…",
                "أنت: البطارية كام\nكينو: البطارية ٦٨ في المية."
            )
        )
    }

    @Test
    fun settings() {
        val view = paparazzi.inflate<View>(R.layout.activity_settings)
        view.findViewById<EditText>(R.id.edBaseUrl).setText("https://api.openai.com/v1")
        view.findViewById<EditText>(R.id.edModel).setText("gpt-4o-mini")
        view.findViewById<EditText>(R.id.edLang).setText("ar-EG")
        view.findViewById<EditText>(R.id.edWakeWords).setText("كينو, kino")
        view.findViewById<EditText>(R.id.edBatteryFloor).setText("15")
        view.findViewById<MaterialSwitch>(R.id.swVoice).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swLocalOnly).isChecked = false
        view.findViewById<MaterialSwitch>(R.id.swOnDevice).isChecked = false
        view.findViewById<MaterialSwitch>(R.id.swAlwaysArabic).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swWake).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swPorcupine).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swPauseScreenOff).isChecked = true
        view.findViewById<SeekBar>(R.id.seekSensitivity).progress = 50
        view.findViewById<TextView>(R.id.tvSensitivity).text = "حساسية اسم كينو: 50% — حساسية متوسطة"
        view.findViewById<TextView>(R.id.tvWakeEngineInfo).text = "Porcupine: جاهز • Vosk: الموديل مش متحمّل"
        view.findViewById<TextView>(R.id.tvModelState).text = "موديل Vosk مش متحمّل. الحجم حوالي ٤٠ ميجا، والتحميل مرة واحدة."
        paparazzi.snapshot(view)
    }

    @Test
    fun settingsLower() {
        val view = paparazzi.inflate<View>(R.layout.activity_settings)
        view.findViewById<EditText>(R.id.edBaseUrl).setText("https://api.openai.com/v1")
        view.findViewById<EditText>(R.id.edModel).setText("gpt-4o-mini")
        view.findViewById<EditText>(R.id.edLang).setText("ar-EG")
        view.findViewById<EditText>(R.id.edWakeWords).setText("كينو, kino")
        view.findViewById<EditText>(R.id.edBatteryFloor).setText("15")
        view.findViewById<MaterialSwitch>(R.id.swVoice).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swAlwaysArabic).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swWake).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swPorcupine).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swPauseScreenOff).isChecked = true
        view.findViewById<SeekBar>(R.id.seekSensitivity).progress = 50
        view.findViewById<TextView>(R.id.tvSensitivity).text = "حساسية اسم كينو: 50% — حساسية متوسطة"
        view.findViewById<TextView>(R.id.tvWakeEngineInfo).text = "Porcupine: جاهز • Vosk: الموديل مش متحمّل"
        view.findViewById<TextView>(R.id.tvModelState).text = "موديل Vosk مش متحمّل. الحجم حوالي ٤٠ ميجا، والتحميل مرة واحدة."
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1170, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2532, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1170, 2532)
        val root = view as android.view.ViewGroup
        val scroll = (0 until root.childCount)
            .map { root.getChildAt(it) }
            .first { it is ScrollView } as ScrollView
        scroll.scrollTo(0, 1560)
        paparazzi.snapshot(view)
    }

    @Test
    fun controlScreen() {
        val view = paparazzi.inflate<View>(R.layout.activity_control)
        view.findViewById<TextView>(R.id.tvControlStatus).text = "التحكم مفعّل — الحاجات اللي قفلتيها مستثناة"
        view.findViewById<TextView>(R.id.tvControlStatus).setTextColor(
            view.context.getColor(R.color.success)
        )
        view.findViewById<MaterialSwitch>(R.id.swMaster).isChecked = true
        view.findViewById<TextView>(R.id.tvServiceNote).text =
            "الخدمة شغالة والتحكم مفعّل. الحاجات اللي قفلتها مستثناة."
        view.findViewById<MaterialSwitch>(R.id.swBanks).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swPhotos).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swCamera).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swContacts).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swApps).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swMoney).isChecked = true
        view.findViewById<TextView>(R.id.tvContacts).text = "• أحمد (01012345678)"
        view.findViewById<TextView>(R.id.tvApps).text = "• واتساب"
        paparazzi.snapshot(view)
    }

    @Test
    fun controlExclusions() {
        val view = paparazzi.inflate<View>(R.layout.activity_control)
        view.findViewById<TextView>(R.id.tvControlStatus).text = "التحكم مفعّل — الحاجات اللي قفلتيها مستثناة"
        view.findViewById<MaterialSwitch>(R.id.swMaster).isChecked = true
        view.findViewById<TextView>(R.id.tvServiceNote).text =
            "الخدمة شغالة والتحكم مفعّل. الحاجات اللي قفلتها مستثناة."
        view.findViewById<MaterialSwitch>(R.id.swBanks).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swPhotos).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swCamera).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swContacts).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swApps).isChecked = true
        view.findViewById<MaterialSwitch>(R.id.swMoney).isChecked = true
        view.findViewById<TextView>(R.id.tvContacts).text = "• أحمد (01012345678)\n• ماما"
        view.findViewById<TextView>(R.id.tvApps).text = "• واتساب\n• انستجرام"
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1170, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2532, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1170, 2532)
        val root = view as android.view.ViewGroup
        val scroll = (0 until root.childCount)
            .map { root.getChildAt(it) }
            .first { it is ScrollView } as ScrollView
        scroll.scrollTo(0, 1560)
        paparazzi.snapshot(view)
    }

    @Test
    fun history() {
        val view = paparazzi.inflate<View>(R.layout.activity_history)
        val container = view.findViewById<LinearLayout>(R.id.historyContainer)
        val now = 1_767_000_000_000L
        val entries = listOf(
            HistoryStore.Entry(now, "ابعت واتساب لأحمد وقوله وصلت", "الشات اتفتح والرسالة جاهزة.", listOf("send_whatsapp"), HistoryStore.OUTCOME_OK),
            HistoryStore.Entry(now - 3_600_000, "صور", "تمام، لغيت.", listOf("take_photo"), HistoryStore.OUTCOME_REFUSED),
            HistoryStore.Entry(now - 7_200_000, "ابعت رسالة لمحمد", "حصلت مشكلة: مفيش شبكة.", listOf("send_sms"), HistoryStore.OUTCOME_FAILED),
            HistoryStore.Entry(now - 86_400_000, "اعمل منبه الساعة ٧ الصبح", "اتعمل منبه ٧:٠٠ الصبح.", listOf("set_alarm"), HistoryStore.OUTCOME_OK)
        )
        view.findViewById<TextView>(R.id.tvCount).text = view.context.getString(R.string.history_count, entries.size)
        HistoryRenderer.render(view.context, container, entries)
        paparazzi.snapshot(view)
    }

    @Test
    fun liveScreen() {
        val view = paparazzi.inflate<View>(R.layout.activity_live_screen)
        view.findViewById<TextView>(R.id.liveIndicator).text = "بيشوف شاشتك"
        view.findViewById<TextView>(R.id.liveCaption).text =
            "دقة اللقطة: 1080×2400 • آخر لقطة: 0.4ث فاتت"
        view.findViewById<TextView>(R.id.liveOcr).text =
            "«محادثة»\n«أحمد: وصلت؟»\n«الرصيد: 1,240 جنيه»"
        paparazzi.snapshot(view)
    }

    @Test
    fun agentScreen() {
        val view = paparazzi.inflate<View>(R.layout.activity_agent_screen)
        view.findViewById<TextView>(R.id.agentStatus).text = "بينفذ: أبعت واتساب"
        val container = view.findViewById<LinearLayout>(R.id.agentSteps)
        val now = System.currentTimeMillis()
        val steps = listOf(
            StepBus.Step(1, StepBus.Kind.LISTENING, "بيسمعك", now - 4200, now - 2600),
            StepBus.Step(2, StepBus.Kind.ANALYSING, "بيفهم الأمر", now - 2600, now - 1400),
            StepBus.Step(3, StepBus.Kind.TOOL, "أبعت واتساب", now - 1400, now - 900),
            StepBus.Step(4, StepBus.Kind.GATE, "هبعت رسالة واتساب", now - 900, now - 300),
            StepBus.Step(5, StepBus.Kind.RESULT, "الشات اتفتح والرسالة جاهزة", now - 300, null)
        )
        StepPanel.bind(view.context, container, steps)
        paparazzi.snapshot(view)
    }

    @Test
    fun permissionGate() {
        val view = paparazzi.inflate<View>(R.layout.activity_main)
        view.findViewById<TextView>(R.id.badge).text = "محلي الأول • متصل • سحابة"
        view.findViewById<TextView>(R.id.status).text = "مستني إذنك: هبعت رسالة واتساب"
        view.findViewById<TextView>(R.id.log).text = "أنت: ابعت واتساب لأحمد وقوله وصلت"
        val mic = view.findViewById<MicButton>(R.id.btnTalk)
        mic.state = MicButton.State.THINKING
        mic.phase = 0.55f
        val request = GateRequest(
            "send_whatsapp",
            "هبعت رسالة واتساب",
            listOf("لـ: أحمد (01012345678)", "النص: «وصلت»", "هفتح الشات والرسالة جاهزة، وأنت اللي تدوس إرسال"),
            ""
        )
        val scrim = view.findViewById<View>(R.id.gateScrim)
        GateBinder.bind(view.context, view.findViewById(R.id.gateAction), view.findViewById(R.id.gateArgs), request)
        scrim.visibility = View.VISIBLE
        paparazzi.snapshot(view)
    }
}
