package ai.maytark.kinobot

import android.Manifest
import android.content.Intent
import android.provider.Settings as AndroidSettings
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity(), ToolRunner.Host {

    private lateinit var settings: Settings
    private lateinit var speaker: Speaker
    private lateinit var voice: VoiceInput
    private lateinit var historyStore: HistoryStore
    private lateinit var pendingStore: PendingStore
    private lateinit var loop: AgentLoop
    private lateinit var runner: ToolRunner

    private lateinit var avatarImage: com.google.android.material.imageview.ShapeableImageView
    private lateinit var btnTalk: MicButton
    private lateinit var btnSend: MaterialButton
    private lateinit var btnPending: MaterialButton
    private lateinit var btnSettings: View
    private lateinit var btnHistory: View
    private lateinit var input: EditText
    private lateinit var chatList: android.widget.LinearLayout
    private lateinit var thinkingRow: View
    private lateinit var status: TextView
    private lateinit var badge: TextView
    private lateinit var scroll: android.widget.ScrollView
    private lateinit var btnWrong: MaterialButton
    private lateinit var gateScrim: View
    private lateinit var gateAction: TextView
    private lateinit var gateArgs: android.widget.LinearLayout
    private lateinit var btnGateAllow: MaterialButton
    private lateinit var btnGateCancel: MaterialButton
    private var pendingGate: CompletableDeferred<Boolean>? = null
    private lateinit var translator: TranslationLayer
    private var replyLang: String = "ar"
    private var lastUtterance: String = ""
    private var lastUnderstood: String = ""

    private var pendingPermission: CompletableDeferred<Boolean>? = null
    private var pendingWakeStart = false
    private var chipMode: ChipMode = ChipMode.NORMAL
    private var pendingDataQuestion: String? = null
    private var autoSendJob: Job? = null
    private var pendingHeard: String = ""
    private lateinit var chatStore: ChatStore
    private lateinit var welcomeCard: View
    private var actionRow: View? = null
    private var actionRowFor: View? = null

    /** Data analysis can take one file or photo; text is read here, images go to the vision model. */
    private val attachForAnalysis = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        val question = pendingDataQuestion.orEmpty()
        pendingDataQuestion = null
        if (uri == null) {
            if (question.isNotBlank()) {
                chipMode = ChipMode.DATA
                handleUtterance("حلل البيانات دي: $question")
            }
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            val read = withContext(Dispatchers.IO) { readForAnalysis(uri) }
            if (read == null) {
                append(getString(R.string.speaker_prefix) + getString(R.string.file_unreadable))
                say(getString(R.string.file_unreadable))
                return@launch
            }
            chipMode = ChipMode.DATA
            val head = if (question.isBlank()) getString(R.string.data_prompt, "") else getString(R.string.data_prompt, question)
            handleUtterance("$head\n\n$read")
        }
    }

    private fun readForAnalysis(uri: android.net.Uri): String? {
        return try {
            val type = contentResolver.getType(uri).orEmpty()
            if (type.startsWith("image/")) {
                // Images need the vision model; without it there is nothing honest to say.
                return if (settings.sendFrameToVisionModel && settings.hasKey) {
                    "[صورة مرفقة: " + (uri.lastPathSegment ?: "صورة") + "]"
                } else {
                    null
                }
            }
            contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes()
                val capped = if (bytes.size > 200_000) bytes.copyOf(200_000) else bytes
                String(capped, Charsets.UTF_8)
            }
        } catch (t: Throwable) {
            null
        }
    }
    private var appChoice: CompletableDeferred<Int>? = null
    private var liveScreenCont: CompletableDeferred<String>? = null
    private var micBlockedUntil: Long = 0L
    private lateinit var aliasStore: AliasRuleStore
    private lateinit var stepPanel: LinearLayout
    private lateinit var stepTitle: TextView
    private var photoCont: CompletableDeferred<String>? = null
    private var photoFile: File? = null
    private var steps = ArrayList<String>()
    private var onlineFallbackTried = false

    private val screenConsentLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cont = liveScreenCont
            liveScreenCont = null
            val data = result.data
            if (result.resultCode == RESULT_OK && data != null &&
                ScreenCaptureFlow.startWith(this, result.resultCode, data)
            ) {
                startActivity(LiveScreenActivity.intent(this))
                append(getString(R.string.ma_live_opened))
                cont?.complete(getString(R.string.ma_live_open_now))
            } else {
                cont?.complete(getString(R.string.ma_capture_cancelled))
            }
        }

    private val photoLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val cont = photoCont
        photoCont = null
        val f = photoFile
        val ok = result.resultCode == RESULT_OK && f != null && f.exists() && f.length() > 0
        cont?.complete(if (ok) f!!.absolutePath else "")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settings = Settings.get(this)
        speaker = Speaker(this)
        speaker.configure(settings)
        speaker.setLanguage(settings.speechLang)
        speaker.onSpeaking = { speaking ->
            if (speaking) setStatus("بتكلم…")
            else if (!voice.isListening()) setStatus(getString(R.string.ma_ready))
        }
        translator = TranslationLayer(this)
        historyStore = HistoryStore(this)
        pendingStore = PendingStore(this)
        runner = ToolRunner(this, this)
        loop = AgentLoop(Brains.create(settings), runner)

        avatarImage = findViewById(R.id.avatarImage)
        btnTalk = findViewById(R.id.btnTalk)
        btnSend = findViewById(R.id.btnSend)
        btnPending = findViewById(R.id.btnPending)
        btnSettings = findViewById(R.id.btnSettings)
        btnHistory = findViewById(R.id.btnHistory)
        input = findViewById(R.id.input)
        chatList = findViewById(R.id.chatList)
        welcomeCard = findViewById(R.id.welcomeCard)
        chatStore = ChatStore(this)
        thinkingRow = findViewById(R.id.thinkingRow)
        status = findViewById(R.id.status)
        badge = findViewById(R.id.badge)
        scroll = findViewById(R.id.scroll)
        btnWrong = findViewById(R.id.btnWrong)
        stepPanel = findViewById(R.id.stepPanel)
        stepTitle = findViewById(R.id.stepTitle)
        loadTranscript()
        aliasStore = AliasRuleStore(this)
        StepBus.listen(stepListener)
        renderSteps()

        gateScrim = findViewById(R.id.gateScrim)
        gateAction = findViewById(R.id.gateAction)
        gateArgs = findViewById(R.id.gateArgs)
        btnGateAllow = findViewById(R.id.btnGateAllow)
        btnGateCancel = findViewById(R.id.btnGateCancel)
        btnGateAllow.setOnClickListener { pendingGate?.complete(true) }
        btnGateCancel.setOnClickListener { pendingGate?.complete(false) }

        voice = VoiceInput(
            this,
            onReady = { setStatus(getString(R.string.ma_listening)) },
            onPartial = { partial ->
                setStatus(getString(R.string.ma_listening_text, partial))
                if (partial.isNotBlank()) armAutoSend(partial)
            },
            onFinal = { text ->
                setStatus(getString(R.string.ma_thinking))
                StepBus.finish()
                StepBus.add(StepBus.Kind.ANALYSING, getString(R.string.ma_understanding))
                handleUtterance(text)
            },
            onRms = { level -> if (this::btnTalk.isInitialized) btnTalk.amplitude = level },
            onError = { code, message ->
                setStatus(getString(R.string.ma_ready))
                if (voice.usedOnDevice && code != 5) {
                    if (Device.isOnline(this) && !onlineFallbackTried) {
                        onlineFallbackTried = true
                        append(getString(R.string.ma_offline_recognizer))
                        startListening(preferOnDevice = false)
                        return@VoiceInput
                    }
                }
                if (code != 5) {
                    append(getString(R.string.ma_bubble_bot_prefix) + " " + getString(R.string.ma_didnt_hear))
                    sayPhrase(Phrases.DIDNT_HEAR)
                }
            },
            onEnd = {}
        )

        btnTalk.setOnClickListener {
            if (!cancelAutoSend()) toggleListening()
        }
        btnTalk.onHold = { startContinuousMode() }

        btnSend.setOnClickListener { sendTyped() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                sendTyped()
                true
            } else false
        }

        refreshAvatar()
        avatarImage.setOnClickListener { showAccountMenu() }
        findViewById<android.view.View>(R.id.btnAvatarPencil).setOnClickListener { pickPhoto.launch("image/*") }
        btnSettings.setOnClickListener { showSettingsSheet() }
        btnHistory.setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }

        bindChips()
        btnPending.setOnClickListener { retryPending() }
        btnWrong.setOnClickListener { logMisfire() }

        AlarmScheduler.createChannel(this)
        refreshBadge()
        refreshPending()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val cmd = intent?.getStringExtra(EXTRA_COMMAND)?.trim().orEmpty()
        if (cmd.isNotBlank()) {
            intent?.removeExtra(EXTRA_COMMAND)
            append(getString(R.string.ma_from_wake, cmd))
            handleUtterance(cmd)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshBadge()
        refreshPending()
        speaker.configure(settings)
        speaker.setLanguage(settings.speechLang)
        if (settings.engine != loopEngineName) {
            loop = AgentLoop(Brains.create(settings), runner)
            loopEngineName = settings.engine
        }
    }

    private var loopEngineName: String = ""

    override fun onDestroy() {
        StepBus.unlisten(stepListener)
        voice.cancel()
        translator.close()
        speaker.shutdown()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- voice

    private fun toggleListening() {
        if (voice.isListening()) {
            stopListening()
            return
        }
        val wait = micBlockedUntil - System.currentTimeMillis()
        if (wait > 0) {
            append("النظام: استنى ${wait / 1000 + 1} ثانية عشان ما أسمعش صوتي.")
            return
        }
        speaker.stop()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            lifecycleScope.launch {
                val granted = ensurePermission(Manifest.permission.RECORD_AUDIO)
                if (granted) startListening(true)
                else append(getString(R.string.ma_need_mic_system))
            }
            return
        }
        onlineFallbackTried = false
        startListening(true)
    }

    private fun startListening(preferOnDevice: Boolean) {
        StepBus.beginRun()
        StepBus.add(StepBus.Kind.LISTENING, getString(R.string.ma_hears_you))
        renderSteps()
        voice.start(settings.speechLang, preferOnDevice)
        setStatus(if (preferOnDevice) getString(R.string.ma_listening_device) else getString(R.string.ma_listening_net))
    }

    /** Long press: the mic stays open in the background until three minutes of silence. */
    private fun startContinuousMode() {
        stopListening()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_PERM)
            append(getString(R.string.speaker_prefix) + getString(R.string.continuous_need_mic))
            return
        }
        if (!WakeService.startContinuous(this)) {
            append(getString(R.string.speaker_prefix) + getString(R.string.service_refused))
            say(getString(R.string.service_refused))
            return
        }
        setStatus(getString(R.string.continuous_status))
        append(getString(R.string.speaker_prefix) + getString(R.string.continuous_started))
    }

    // ------------------------------------------------------------ offline call flow

    private var voiceConfirm: VoiceInput? = null
    private var confirmJob: Job? = null
    private var confirmDone = false

    /**
     * «اتصل على أحمد»: look the name up in the phone, say what was found, wait five seconds
     * for a yes, then dial. A no or silence cancels and says so. All of it is offline.
     */
    private fun startCallFlow(name: String, raw: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            val line = getString(R.string.contacts_need_permission)
            append(getString(R.string.ma_bubble_bot_prefix) + " " + line)
            say(line)
            return
        }
        val matches = CallFlow.lookup(this, name)
        when {
            matches.isEmpty() -> {
                val line = CallFlow.noNumber(name)
                append(getString(R.string.ma_bubble_bot_prefix) + " " + line)
                say(line)
                historyStore.add(HistoryStore.Entry(System.currentTimeMillis(), raw, line, emptyList()))
                setStatus(getString(R.string.ma_ready))
            }
            matches.size > 1 -> {
                val line = CallFlow.multiple(matches)
                append(getString(R.string.ma_bubble_bot_prefix) + " " + line)
                announceThenListen(
                    line,
                    onHeard = { heard ->
                        val pick = matches.firstOrNull { m ->
                            LocalIntents.normalize(heard).contains(LocalIntents.normalize(m.name))
                        }
                        if (pick == null) cancelCall() else confirmAndDial(pick, raw)
                    },
                    onSilence = { cancelCall() }
                )
            }
            else -> confirmAndDial(matches.first(), raw)
        }
    }

    private fun confirmAndDial(match: ContactMatch, raw: String) {
        val line = CallFlow.announcement(match)
        append(getString(R.string.ma_bubble_bot_prefix) + " " + line)
        announceThenListen(
            line,
            onHeard = { heard -> if (CallFlow.yes(heard)) dial(match, raw) else cancelCall() },
            onSilence = { cancelCall() }
        )
    }

    /**
     * Speak the line, then listen. The listen starts when the speech finishes or after a short
     * fallback, whichever comes first: if the engine never calls back (muted, busy, or text-only
     * replies) the confirmation still gets its five seconds instead of dying silently.
     */
    private fun announceThenListen(line: String, onHeard: (String) -> Unit, onSilence: () -> Unit) {
        var started = false
        val start = {
            if (!started) {
                started = true
                listenOnce(CallFlow.CONFIRM_MS, onHeard = onHeard, onSilence = onSilence)
            }
        }
        if (settings.replyMode == "text") {
            start()
        } else {
            speaker.speak(line) { start() }
            lifecycleScope.launch {
                delay(2500)
                start()
            }
        }
    }

    private fun dial(match: ContactMatch, raw: String) {
        setStatus(getString(R.string.ma_running))
        val args = org.json.JSONObject()
            .put("number", match.number)
            .put("display", "${match.name} (${match.number})")
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) { runner.execute("place_call", args, alreadyConfirmed = true) }
            append((if (res.ok) "✓ " else "✗ ") + res.text)
            say(res.spoken)
            historyStore.add(
                HistoryStore.Entry(System.currentTimeMillis(), raw, res.spoken, listOf("place_call ${match.number}"), res.outcome)
            )
            setStatus(getString(R.string.ma_ready))
        }
    }

    private fun cancelCall() {
        val line = CallFlow.cancelled()
        append(getString(R.string.ma_bubble_bot_prefix) + " " + line)
        say(line)
        setStatus(getString(R.string.ma_ready))
    }

    /** One short listening turn: five seconds, then it gives up and cancels. */
    private fun listenOnce(ms: Long, onHeard: (String) -> Unit, onSilence: () -> Unit) {
        confirmDone = false
        confirmJob?.cancel()
        val v = VoiceInput(
            this,
            onReady = {},
            onPartial = {},
            onFinal = { text ->
                if (!confirmDone) {
                    confirmDone = true
                    confirmJob?.cancel()
                    voiceConfirm?.cancel()
                    voiceConfirm = null
                    onHeard(text)
                }
            },
            onError = { _, _ -> },
            onEnd = {}
        )
        voiceConfirm = v
        v.start(settings.speechLang, preferOnDevice = true)
        setStatus(getString(R.string.ma_listening))
        confirmJob = lifecycleScope.launch {
            delay(ms)
            if (!confirmDone) {
                confirmDone = true
                voiceConfirm?.cancel()
                voiceConfirm = null
                onSilence()
            }
        }
    }

    /**
     * Three seconds of silence sends what he said, with the ring on the mic showing the wait.
     * A tap during the wait cancels instead of sending.
     */
    private fun armAutoSend(text: String) {
        pendingHeard = text
        autoSendJob?.cancel()
        autoSendJob = lifecycleScope.launch {
            for (tenths in 30 downTo 1) {
                btnTalk.countdown = tenths / 30f
                if (tenths % 10 == 0) {
                    setStatus(getString(R.string.ma_sending_in, tenths / 10))
                }
                delay(100)
            }
            btnTalk.countdown = null
            val said = pendingHeard.trim()
            pendingHeard = ""
            if (said.isBlank()) {
                val line = getString(R.string.ma_didnt_hear)
                append(getString(R.string.ma_bubble_bot_prefix) + " " + line)
                say(line)
                setStatus(getString(R.string.ma_ready))
                return@launch
            }
            voice.stopListening()
            handleUtterance(said)
        }
    }

    /** Tapping during the countdown cancels the send. */
    private fun cancelAutoSend(): Boolean {
        val job = autoSendJob ?: return false
        if (!job.isActive) return false
        job.cancel()
        autoSendJob = null
        pendingHeard = ""
        btnTalk.countdown = null
        return true
    }

    private fun stopListening() {
        voice.stopListening()
        setStatus(getString(R.string.ma_thinking))
    }

    private fun sendTyped() {
        val text = input.text.toString().trim()
        if (text.isBlank()) return
        input.setText("")
        speaker.stop()
        handleUtterance(text)
    }

    // ---------------------------------------------------------------- routing

    private fun handleUtterance(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        append(getString(R.string.ma_bubble_user_prefix) + " " + trimmed)
        lastUtterance = trimmed
        lastUnderstood = ""
        btnWrong.visibility = View.VISIBLE
        steps = ArrayList()
        refreshBadge()

        // Ten commands at once are carried out one after another, never in parallel.
        val commands = CommandQueue.split(trimmed)
        if (commands.size > 1) {
            lifecycleScope.launch {
                setStatus("بنفذ ${commands.size} أوامر…")
                val result = CommandQueue.run(commands) { cmd -> executeOne(cmd) }
                append(getString(R.string.ma_bubble_bot_prefix) + " " + result.summary)
                say(result.summary)
                setStatus(getString(R.string.ma_ready))
            }
            return
        }
        lifecycleScope.launch { executeOne(trimmed) }
    }

    /** One command all the way through: translate when offline, local first, model when allowed. */
    private suspend fun executeOne(text: String): Boolean {
        val online = Device.isOnline(this@MainActivity)
        var working = text
        replyLang = "ar"
        if (!online || settings.offlineMode == "local_only") {
            val lang = translator.identify(text)
            if (!translator.isArabic(lang)) {
                val ar = translator.toArabic(text, lang)
                if (ar == null) {
                    val msg = getString(R.string.ma_cant_translate_offline)
                    append(getString(R.string.ma_bubble_bot_prefix) + " " + msg)
                    say(msg)
                    setStatus(getString(R.string.ma_ready))
                    return false
                }
                working = ar
                replyLang = lang
                append(getString(R.string.ma_translated, ar))
            }
        }
        val local = LocalIntents.parse(working, aliasStore.all())
        return when {
            settings.offlineMode == "local_only" -> runLocal(local, working, online)
            local !is LocalResult.Unknown -> runLocal(local, working, online)
            online && settings.hasKey -> runCloud(working)
            else -> runLocal(local, working, online)
        }
    }

    private suspend fun runLocal(result: LocalResult, raw: String, online: Boolean): Boolean {
        when (result) {
            is LocalResult.Say -> {
                append(getString(R.string.ma_bubble_bot_prefix) + " " + result.text)
                lastUnderstood = result.text
                say(result.text)
                historyStore.add(HistoryStore.Entry(System.currentTimeMillis(), raw, result.text, emptyList()))
                setStatus(getString(R.string.ma_ready))
                return true
            }
            is LocalResult.Act -> {
                if (result.tool == "place_call" && result.args.optString("number").isBlank()) {
                    startCallFlow(result.args.optString("name"), raw)
                    return true
                }
                if (ToolSpecs.byName(result.tool)?.needsControl == true && !ControlStatus.serviceEnabled(this)) {
                    val line = getString(R.string.ma_need_full_control)
                    append(getString(R.string.ma_bubble_bot_prefix) + " " + line)
                    say(line)
                    addActionButton(getString(R.string.ma_open_control)) {
                        startActivity(Intent(this, ControlActivity::class.java))
                    }
                    setStatus(getString(R.string.ma_ready))
                    return false
                }
                setStatus(getString(R.string.ma_running))
                StepBus.add(StepBus.Kind.TOOL, ToolSpecs.byName(result.tool)?.arabic ?: result.tool)
                val res = runner.execute(result.tool, result.args)
                StepBus.add(
                    if (res.ok) StepBus.Kind.RESULT else StepBus.Kind.ERROR,
                    res.spoken.take(60)
                )
                StepBus.finish()
                steps.add("${result.tool} ${result.args}")
                append((if (res.ok) "✓ " else "✗ ") + res.text)
                say(res.spoken)
                historyStore.add(
                    HistoryStore.Entry(
                        System.currentTimeMillis(), raw, res.spoken, steps.toList(), res.outcome
                    )
                )
                setStatus(getString(R.string.ma_ready))
                return res.ok
            }
            LocalResult.Unknown -> {
                if (settings.offlineMode == "local_only") {
                    needsInternet(raw, getString(R.string.ma_local_only_unknown))
                } else if (!settings.hasKey) {
                    showKeyPrompt(raw)
                } else if (online) {
                    return runCloud(raw)
                } else {
                    needsInternet(raw, getString(R.string.ma_no_net_unknown))
                }
                return false
            }
        }
    }

    /** No model key: say exactly what is missing and put the fix one tap away. */
    private fun showKeyPrompt(raw: String) {
        pendingStore.add(raw)
        val line = getString(R.string.ma_no_key_unknown)
        append(getString(R.string.ma_bubble_bot_prefix) + " " + line)
        say(line)
        addActionButton(getString(R.string.ma_add_key)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        setStatus(getString(R.string.ma_ready))
        refreshPending()
    }

    /** A chip under the last line that does one thing when tapped. */
    private fun addActionButton(label: String, action: () -> Unit) {
        val button = TextView(this)
        button.text = label
        button.setTextColor(ContextCompat.getColor(this, R.color.kb_blue_deep))
        button.textSize = 13f
        button.setPadding(dp(14), dp(8), dp(14), dp(8))
        button.background = ContextCompat.getDrawable(this, R.drawable.bg_chip)
        androidx.core.content.res.ResourcesCompat.getFont(this, R.font.cairo)?.let { button.typeface = it }
        button.setOnClickListener { action() }
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = android.view.Gravity.CENTER_HORIZONTAL
        row.setPadding(0, dp(4), 0, dp(4))
        row.addView(button)
        val index = chatList.indexOfChild(thinkingRow)
        if (index >= 0) chatList.addView(row, index) else chatList.addView(row)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun needsInternet(raw: String, reason: String) {
        pendingStore.add(raw)
        val text = getString(R.string.ma_saved_pending, reason)
        append(getString(R.string.ma_bubble_bot_prefix) + " " + text)
        say(text)
        setStatus(getString(R.string.ma_ready))
        refreshPending()
    }

    private suspend fun runCloud(text: String): Boolean {
        setStatus(getString(R.string.ma_thinking))
        return try {
            val extra = chipMode.systemExtra
            val reply = loop.run(text, extra) { event ->
                when (event) {
                    is AgentEvent.ToolStarted -> {
                        val arabic = ToolSpecs.byName(event.name)?.arabic ?: event.name
                        setStatus(getString(R.string.ma_running_tool, arabic))
                        append("⚙ $arabic ${event.args}")
                        steps.add("${event.name} ${event.args}")
                        StepBus.add(StepBus.Kind.TOOL, arabic)
                    }
                    is AgentEvent.ToolFinished -> {
                        append((if (event.result.ok) "✓ " else "✗ ") + event.result.text)
                        StepBus.add(
                            if (event.result.ok) StepBus.Kind.RESULT else StepBus.Kind.ERROR,
                            event.result.spoken.take(60)
                        )
                    }
                    is AgentEvent.AssistantSaid -> {
                    }
                    is AgentEvent.StepLimitReached -> {
                        append("النظام: وقفت بعد ${event.steps} خطوات.")
                    }
                }
            }
            var shown = reply
            if (settings.alwaysArabic && replyLang.startsWith("ar")) {
                val lang = translator.identify(reply)
                if (!translator.isArabic(lang)) {
                    val ar = translator.toArabic(reply, lang)
                    if (ar != null) shown = ar
                }
            }
            append(getString(R.string.ma_bubble_bot_prefix) + " " + shown)
            lastUnderstood = shown
            say(shown)
            val outcome = if (steps.any { it.startsWith("✗") || it.contains("failed") }) {
                HistoryStore.OUTCOME_FAILED
            } else {
                HistoryStore.OUTCOME_OK
            }
            historyStore.add(
                HistoryStore.Entry(System.currentTimeMillis(), text, reply, steps.toList(), outcome)
            )
            outcome == HistoryStore.OUTCOME_OK
        } catch (e: BrainException) {
            val msg = e.message ?: getString(R.string.ma_model_unavailable)
            append(getString(R.string.ma_bubble_bot_prefix) + " " + msg)
            say(msg)
            false
        } catch (e: Exception) {
            append(getString(R.string.ma_bubble_bot_prefix) + " " + getString(R.string.ma_cant_reach_model))
            say("مش قادر أوصل للموديل دلوقتي.")
            pendingStore.add(text)
            refreshPending()
            false
        } finally {
            chipMode = ChipMode.NORMAL
            setStatus(getString(R.string.ma_ready))
        }
    }

    // ---------------------------------------------------------------- chips + sheet

    /** Model chips need the key and the network; say so in one sentence instead of doing nothing. */
    private fun modelReady(): Boolean {
        if (!Device.isOnline(this)) {
            append(getString(R.string.speaker_prefix) + getString(R.string.need_net))
            say(getString(R.string.need_net_short))
            return false
        }
        if (!settings.hasKey) {
            append(getString(R.string.speaker_prefix) + getString(R.string.need_key))
            say(getString(R.string.need_key_short))
            return false
        }
        return true
    }

    private fun bindChips() {
        findViewById<MaterialButton>(R.id.chipCode).setOnClickListener {
            if (!modelReady()) return@setOnClickListener
            chipMode = ChipMode.CODE
            askThen(getString(R.string.code_title), getString(R.string.code_hint)) { getString(R.string.code_prompt, it) }
        }
        findViewById<MaterialButton>(R.id.chipData).setOnClickListener {
            if (!modelReady()) return@setOnClickListener
            chipMode = ChipMode.DATA
            askThen(getString(R.string.data_title), getString(R.string.data_hint)) { q ->
                pendingDataQuestion = q
                attachForAnalysis.launch(arrayOf("text/*", "application/json", "text/comma-separated-values", "image/*"))
                ""
            }
        }
        findViewById<MaterialButton>(R.id.chipThink).setOnClickListener {
            if (!modelReady()) return@setOnClickListener
            chipMode = ChipMode.THINK
            askThen(getString(R.string.think_title), getString(R.string.think_hint)) { getString(R.string.think_prompt, it) }
        }
        findViewById<MaterialButton>(R.id.chipSearch).setOnClickListener {
            if (!Device.isOnline(this)) {
                append(getString(R.string.speaker_prefix) + getString(R.string.search_need_net))
                say(getString(R.string.search_need_net_short))
                return@setOnClickListener
            }
            askThen(getString(R.string.search_title), getString(R.string.search_hint)) { q ->
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runner.execute("web_search", org.json.JSONObject().put("query", q))
                    }
                    append(getString(R.string.ma_bubble_bot_prefix) + " " + result.spoken)
                    say(result.spoken)
                }
                ""
            }
        }
        findViewById<MaterialButton>(R.id.chipCall).setOnClickListener {
            askThen(getString(R.string.ma_call_who), getString(R.string.ma_name_or_number)) { getString(R.string.ma_call_to, it) }
        }
        findViewById<MaterialButton>(R.id.chipAlarm).setOnClickListener {
            askThen(getString(R.string.ma_alarm_time), getString(R.string.ma_alarm_example)) { getString(R.string.ma_alarm_at, it) }
        }
        findViewById<MaterialButton>(R.id.chipApp).setOnClickListener {
            askThen(getString(R.string.ma_which_app), getString(R.string.ma_app_example)) { getString(R.string.ma_open_app, it) }
        }
        findViewById<MaterialButton>(R.id.chipScreen).setOnClickListener {
            handleUtterance(getString(R.string.ma_read_screen_cmd))
        }
        findViewById<MaterialButton>(R.id.chipAgent).setOnClickListener {
            startActivity(Intent(this, AgentRunActivity::class.java))
        }
    }

    /** A chip asks one short question, then runs the sentence through the same path as speech. */
    private fun askThen(title: String, hint: String, build: (String) -> String) {
        val field = EditText(this)
        field.hint = hint
        field.setTextColor(getColor(R.color.text_primary))
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(field)
            .setPositiveButton(getString(R.string.ma_ok)) { _, _ ->
                val answer = field.text.toString().trim()
                if (answer.isNotBlank()) handleUtterance(build(answer))
            }
            .setNegativeButton(getString(R.string.ma_cancel), null)
            .show()
    }

    // ------------------------------------------------------------ avatar + account menu

    private val pickPhoto = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@registerForActivityResult   // cancelled: nothing changes, nothing said
        val saved = try {
            val target = java.io.File(filesDir, "avatar.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target.absolutePath
        } catch (t: Throwable) {
            ""
        }
        if (saved.isBlank()) {
            append(getString(R.string.ma_bubble_bot_prefix) + " " + getString(R.string.ma_cant_save_photo))
            return@registerForActivityResult
        }
        settings.avatarPath = saved
        refreshAvatar()
        append(getString(R.string.ma_bubble_bot_prefix) + " " + getString(R.string.avatar_saved))
    }

    /** The blob when he has no photo, his photo once he picks one. */
    private fun refreshAvatar() {
        if (!this::avatarImage.isInitialized) return
        val path = settings.avatarPath
        val bitmap = if (path.isNotBlank()) android.graphics.BitmapFactory.decodeFile(path) else null
        if (bitmap != null) {
            avatarImage.setImageBitmap(bitmap)
        } else {
            avatarImage.setImageResource(R.drawable.ic_bot_blob)
        }
    }

    private fun showAccountMenu() {
        val view = layoutInflater.inflate(R.layout.menu_account, null)
        val popup = android.widget.PopupWindow(
            view,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        popup.elevation = 16f
        if (settings.avatarPath.isNotBlank()) {
            view.findViewById<android.view.View>(R.id.menuResetAvatar).visibility = android.view.View.VISIBLE
        }
        view.findViewById<android.view.View>(R.id.menuProfile).setOnClickListener {
            popup.dismiss()
            startActivity(Intent(this, ProfileActivity::class.java))
        }
        view.findViewById<android.view.View>(R.id.menuPlans).setOnClickListener {
            popup.dismiss()
            startActivity(Intent(this, PlansActivity::class.java))
        }
        view.findViewById<android.view.View>(R.id.menuSettings).setOnClickListener {
            popup.dismiss()
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        view.findViewById<android.view.View>(R.id.menuHelp).setOnClickListener {
            popup.dismiss()
            startActivity(Intent(this, HelpActivity::class.java))
        }
        view.findViewById<android.view.View>(R.id.menuResetAvatar).setOnClickListener {
            popup.dismiss()
            settings.avatarPath = ""
            try {
                java.io.File(filesDir, "avatar.jpg").delete()
            } catch (_: Throwable) {
            }
            refreshAvatar()
            append(getString(R.string.ma_bubble_bot_prefix) + " " + getString(R.string.avatar_reset_done))
        }
        // Below the whole header, so the status line is never left half-covered.
        val anchor = findViewById<android.view.View>(R.id.headerBar)
        popup.showAsDropDown(anchor, dp(8), dp(2))
    }

    private fun showSettingsSheet() {
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.sheet_settings, null)
        sheet.setContentView(view)

        val swWake = view.findViewById<MaterialSwitch>(R.id.swWake)
        swWake.isChecked = settings.wakeEnabled
        bindWakeSwitch(swWake)

        val swInCall = view.findViewById<MaterialSwitch>(R.id.swInCall)
        swInCall.isChecked = settings.inCallHelper
        view.findViewById<TextView>(R.id.tvInCallState).text = inCallStateLine()
        swInCall.setOnCheckedChangeListener { _, checked ->
            setInCallHelper(checked, swInCall, view.findViewById(R.id.tvInCallState))
        }

        view.findViewById<TextView>(R.id.tvControlLine).text = getString(R.string.ma_control_prefix) + ControlStatus.summary(this)

        view.findViewById<TextView>(R.id.tvToolCount).text =
            "الأدوات: ${ToolRegistry.count()} • ${ToolRegistry.gated().size} منها بتسألك قبل ما تنفذ"

        view.findViewById<MaterialButton>(R.id.btnVoice).setOnClickListener {
            sheet.dismiss()
            startActivity(Intent(this, VoiceActivity::class.java))
        }
        view.findViewById<MaterialButton>(R.id.btnWakeTest).setOnClickListener {
            sheet.dismiss()
            startActivity(Intent(this, WakeTestActivity::class.java))
        }
        view.findViewById<MaterialButton>(R.id.btnControl).setOnClickListener {
            sheet.dismiss()
            startActivity(Intent(this, ControlActivity::class.java))
        }
        view.findViewById<MaterialButton>(R.id.btnAgent).setOnClickListener {
            sheet.dismiss()
            startActivity(Intent(this, AgentRunActivity::class.java))
        }
        view.findViewById<MaterialButton>(R.id.btnProfile).setOnClickListener {
            sheet.dismiss()
            startActivity(Intent(this, ProfileActivity::class.java))
        }
        view.findViewById<MaterialButton>(R.id.btnAllSettings).setOnClickListener {
            sheet.dismiss()
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        sheet.show()
    }

    private fun bindWakeSwitch(sw: MaterialSwitch) {
        sw.setOnCheckedChangeListener { _, checked ->
            settings.wakeEnabled = checked
            if (checked) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    // Ask, then start only when it is actually granted. Without this the
                    // switch said «listening» while nothing was listening.
                    pendingWakeStart = true
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_PERM)
                    return@setOnCheckedChangeListener
                }
                startWakeNow(sw)
            } else {
                WakeService.stop(this)
                append(getString(R.string.ma_wake_off))
            }
        }
    }

    private fun startWakeNow(sw: MaterialSwitch?) {
        val ok = WakeService.start(this)
        if (!ok) {
            append(getString(R.string.ma_service_failed))
            sw?.isChecked = false
            settings.wakeEnabled = false
        } else {
            append(getString(R.string.ma_wake_on))
        }
    }

    private fun inCallStateLine(): String = when {
        !settings.inCallHelper -> getString(R.string.ma_incall_off)
        !InCallHelperService.canDrawOverlay(this) -> getString(R.string.ma_incall_need_overlay)
        else -> getString(R.string.ma_incall_running)
    }

    private fun setInCallHelper(checked: Boolean, sw: MaterialSwitch, note: TextView) {
        if (!checked) {
            settings.inCallHelper = false
            InCallHelperService.stop(this)
            note.text = inCallStateLine()
            return
        }
        lifecycleScope.launch {
            if (!ensurePermission(Manifest.permission.READ_PHONE_STATE)) {
                settings.inCallHelper = false
                sw.isChecked = false
                note.text = getString(R.string.ma_incall_no_call_state)
                return@launch
            }
            if (!InCallHelperService.canDrawOverlay(this@MainActivity)) {
                settings.inCallHelper = false
                sw.isChecked = false
                note.text = getString(R.string.ma_overlay_permission)
                try {
                    startActivity(
                        Intent(
                            AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Throwable) {
                }
                return@launch
            }
            settings.inCallHelper = true
            val ok = InCallHelperService.start(this@MainActivity)
            if (!ok) {
                settings.inCallHelper = false
                sw.isChecked = false
                note.text = getString(R.string.ma_cant_start_incall)
                return@launch
            }
            note.text = inCallStateLine()
        }
    }

    private fun retryPending() {
        val all = pendingStore.all()
        if (all.isEmpty()) {
            refreshPending()
            return
        }
        if (!Device.isOnline(this)) {
            append(getString(R.string.ma_no_net_system))
            return
        }
        val first = all.first()
        pendingStore.clear()
        for (t in all.drop(1)) pendingStore.add(t)
        refreshPending()
        append(getString(R.string.ma_trying_saved, first))
        handleUtterance(first)
    }

    // ---------------------------------------------------------------- ui

    /** Everything the app says lands in the transcript as a real bubble, not a text blob. */
    private fun append(line: String) {
        val trimmed = line.trim()
        if (trimmed.isNotBlank()) {
            val user = getString(R.string.ma_bubble_user_prefix)
            val bot = getString(R.string.ma_bubble_bot_prefix)
            when {
                trimmed.startsWith(user) ->
                    chatStore.add(true, trimmed.removePrefix(user).trim())
                trimmed.startsWith(bot) ->
                    chatStore.add(false, trimmed.removePrefix(bot).trim())
            }
        }
        ChatBubbles.append(this, chatList, thinkingRow, line) { view, text -> showMessageActions(view, text) }
        hideWelcomeIfNeeded()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    /** The welcome card is for the first run only; history means he is past it. */
    private fun hideWelcomeIfNeeded() {
        if (!this::welcomeCard.isInitialized) return
        welcomeCard.visibility =
            if (chatStore.isEmpty()) View.VISIBLE else View.GONE
    }

    /** Replays everything stored on the phone, oldest first, and keeps it all. */
    private fun loadTranscript() {
        for (m in chatStore.all()) {
            val prefix = getString(
                if (m.fromUser) R.string.ma_bubble_user_prefix else R.string.ma_bubble_bot_prefix
            )
            ChatBubbles.append(this, chatList, thinkingRow, "$prefix ${m.text}") { view, text ->
                showMessageActions(view, text)
            }
        }
        hideWelcomeIfNeeded()
    }

    // ------------------------------------------------------- message actions (copy/delete/share)

    private fun showMessageActions(anchor: View, text: String) {
        dismissActions()
        val row = MessageActions.build(
            this,
            onCopy = { copyMessage(text) },
            onDelete = { confirmDelete(anchor, text) },
            onShare = { shareMessage(text) }
        )
        val wrapper = LinearLayout(this)
        wrapper.orientation = LinearLayout.HORIZONTAL
        wrapper.setPadding(0, dp(2), 0, dp(4))
        wrapper.addView(row)
        val parent = anchor.parent as? LinearLayout
        val index = if (parent != null) chatList.indexOfChild(parent) else -1
        if (index >= 0) chatList.addView(wrapper, index + 1) else chatList.addView(wrapper)
        actionRow = wrapper
        actionRowFor = anchor
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun dismissActions() {
        val row = actionRow ?: return
        (row.parent as? android.view.ViewGroup)?.removeView(row)
        actionRow = null
        actionRowFor = null
    }

    private fun copyMessage(text: String) {
        val clipboard = getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Kino", text))
        append(getString(R.string.ma_bubble_bot_prefix) + " " + getString(R.string.msg_copied))
    }

    private fun shareMessage(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, getString(R.string.msg_share_chooser)))
    }

    private fun confirmDelete(anchor: View, text: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.msg_delete_title))
            .setMessage(getString(R.string.msg_delete_body))
            .setPositiveButton(getString(R.string.msg_delete_yes)) { _, _ -> deleteMessage(anchor, text) }
            .setNegativeButton(getString(R.string.ma_cancel), null)
            .show()
    }

    private fun deleteMessage(anchor: View, text: String) {
        val parent = anchor.parent as? android.view.ViewGroup
        chatStore.deleteByText(text)
        parent?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        dismissActions()
        hideWelcomeIfNeeded()
    }

    private fun setStatus(text: String) {
        val arListening = text.startsWith("بتسمع")
        val enListening = text.startsWith("Listening")
        val arThinking = text.startsWith("بفكر") || text.startsWith("بنفذ") ||
            text.startsWith("مستني") || text.startsWith("بجرب")
        val enThinking = text.startsWith("Thinking") || text.startsWith("Running") ||
            text.startsWith("Waiting") || text.startsWith("Trying")
        val arSpeaking = text.startsWith("بتكلم")
        val enSpeaking = text.startsWith("Speaking")

        val shown = when {
            arListening || enListening -> getString(R.string.status_listening)
            arSpeaking || enSpeaking -> getString(R.string.status_speaking)
            arThinking || enThinking -> getString(R.string.status_thinking)
            else -> text
        }
        status.text = shown

        val mic = when {
            arListening || enListening -> MicButton.State.LISTENING
            arSpeaking || enSpeaking -> MicButton.State.SPEAKING
            arThinking || enThinking -> MicButton.State.THINKING
            else -> MicButton.State.IDLE
        }
        if (this::btnTalk.isInitialized) btnTalk.state = mic
        if (this::thinkingRow.isInitialized) {
            thinkingRow.visibility =
                if (mic == MicButton.State.THINKING) View.VISIBLE else View.GONE
        }
        status.setTextColor(
            ContextCompat.getColor(
                this,
                if (mic == MicButton.State.IDLE) R.color.text_secondary else R.color.accent
            )
        )
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun refreshBadge() {
        val mode = getString(
            if (settings.offlineMode == "local_only") R.string.badge_mode_offline
            else R.string.badge_mode_first
        )
        val net = getString(
            if (Device.isOnline(this)) R.string.badge_net_online else R.string.badge_net_offline
        )
        val engine = getString(
            when {
                settings.engine == "on_device" -> R.string.badge_engine_device
                settings.hasKey -> R.string.badge_engine_cloud
                else -> R.string.badge_engine_nokey
            }
        )
        badge.text = getString(R.string.badge_line, mode, net, engine)
    }

    private fun refreshPending() {
        val n = pendingStore.all().size
        if (n == 0) {
            btnPending.visibility = View.GONE
        } else {
            btnPending.visibility = View.VISIBLE
            btnPending.text = getString(R.string.ma_pending_count, n)
        }
    }

    private fun logMisfire() {
        val inputView = EditText(this)
        inputView.hint = getString(R.string.ma_what_did_you_mean)
        inputView.setTextColor(getColor(R.color.text_primary))
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.ma_not_what_i_meant))
            .setMessage(
                "اللي سمعته: «$lastUtterance»\nاللي فهمته: «${lastUnderstood.ifBlank { "مفيش" }}»\n\n" +
                    getString(R.string.ma_misfire_hint)
            )
            .setView(inputView)
            .setPositiveButton(getString(R.string.ma_save)) { _, _ ->
                val want = inputView.text.toString().trim()
                MisfireStore(this).add(lastUtterance, lastUnderstood, want)
                val parsed = LocalIntents.parse(want)
                if (parsed is LocalResult.Act) {
                    aliasStore.add(lastUtterance, parsed.tool, parsed.args, want)
                    append("النظام: سجلت قاعدة: لما أقول «$lastUtterance» أنفذ ${parsed.tool}. تقدر تحذفها من الإعدادات.")
                    renderSteps()
                } else {
                    append(getString(R.string.ma_misfire_logged))
                }
                btnWrong.visibility = View.GONE
            }
            .setNegativeButton(getString(R.string.ma_cancel), null)
            .show()
    }

    private fun renderSteps() {
        if (!this::stepPanel.isInitialized) return
        val snapshot = StepBus.snapshot()
        val card = findViewById<android.view.View>(R.id.stepCard)
        card?.visibility = if (snapshot.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        StepPanel.bind(this, stepPanel, snapshot)
        if (this::stepTitle.isInitialized) {
            stepTitle.text = getString(R.string.ma_screen_ready) + StepBus.statusLine()
        }
    }

    private val stepListener: () -> Unit = { runOnUiThread { renderSteps() } }

    private fun sayPhrase(id: String) {
        micBlockedUntil = System.currentTimeMillis() + settings.micCooldownMs
        if (settings.replyMode == "text") return
        speaker.say(id)
    }

    private fun say(text: String) {
        micBlockedUntil = System.currentTimeMillis() + settings.micCooldownMs
        if (settings.replyMode == "text") return
        val lang = replyLang
        if (translator.isArabic(lang)) {
            speaker.setLanguage(settings.speechLang)
            speaker.speak(text)
            return
        }
        lifecycleScope.launch {
            val translated = translator.fromArabic(text, lang)
            speaker.setLanguage(lang)
            speaker.speak(translated ?: text)
            speaker.setLanguage(settings.speechLang)
        }
    }

    // ---------------------------------------------------------------- host

    override suspend fun askPermission(request: GateRequest): Boolean {
        StepBus.add(StepBus.Kind.GATE, request.title)
        say(request.speech)
        val answer = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) {
            pendingGate = answer
            showGate(request)
        }
        val granted = answer.await()
        withContext(Dispatchers.Main) {
            hideGate()
        }
        StepBus.add(
            if (granted) StepBus.Kind.RESULT else StepBus.Kind.NOTE,
            if (granted) getString(R.string.ma_approved_title, request.title) else getString(R.string.ma_cancelled_title, request.title)
        )
        pendingGate = null
        return granted
    }

    /** The gate: the exact tool call, in a bordered block, with cancel kept visually secondary. */
    private fun showGate(request: GateRequest) {
        GateBinder.bind(this, gateAction, gateArgs, request)
        gateScrim.visibility = View.VISIBLE
        gateScrim.alpha = 0f
        gateScrim.animate().alpha(1f).setDuration(150).start()
    }

    private fun hideGate() {
        if (gateScrim.visibility != View.VISIBLE) return
        gateScrim.animate().alpha(0f).setDuration(120).withEndAction {
            gateScrim.visibility = View.GONE
        }.start()
    }

    @Deprecated("The gate is the only thing back can dismiss here")
    override fun onBackPressed() {
        val waiting = pendingGate
        if (waiting != null && !waiting.isCompleted) {
            waiting.complete(false)
            return
        }
        super.onBackPressed()
    }

    override suspend fun ensurePermission(permission: String): Boolean {
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) return true
        val answer = CompletableDeferred<Boolean>()
        pendingPermission = answer
        withContext(Dispatchers.Main) {
            requestPermissions(arrayOf(permission), REQ_PERM)
        }
        return answer.await()
    }

    override suspend fun takePhoto(): String = withContext(Dispatchers.Main) {
        val dir = File(getExternalFilesDir(null), "photos")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "kino_${System.currentTimeMillis()}.jpg")
        photoFile = file
        val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", file)
        val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (i.resolveActivity(packageManager) == null) {
            return@withContext ""
        }
        val answer = CompletableDeferred<String>()
        photoCont = answer
        photoLauncher.launch(i)
        answer.await()
    }

    override fun progress(text: String) {
        setStatus(text)
    }

    override suspend fun openLiveScreen(): String = withContext(Dispatchers.Main) {
        if (ScreenCaptureService.running) {
            startActivity(LiveScreenActivity.intent(this@MainActivity))
            return@withContext getString(R.string.ma_live_already_open)
        }
        val intent = ScreenCaptureFlow.consentIntent(this@MainActivity)
            ?: return@withContext getString(R.string.ma_no_screen_capture)
        val answer = CompletableDeferred<String>()
        liveScreenCont = answer
        screenConsentLauncher.launch(intent)
        answer.await()
    }

    override fun openAgentScreen() {
        startActivity(Intent(this, AgentScreenActivity::class.java))
    }

    override suspend fun chooseApp(candidates: List<String>): Int = withContext(Dispatchers.Main) {
        if (candidates.isEmpty()) return@withContext -1
        val answer = CompletableDeferred<Int>()
        appChoice = answer
        MaterialAlertDialogBuilder(this@MainActivity)
            .setTitle(getString(R.string.ma_which_one))
            .setItems(candidates.toTypedArray()) { _, which ->
                appChoice?.complete(which)
            }
            .setOnCancelListener { appChoice?.complete(-1) }
            .show()
        val picked = answer.await()
        appChoice = null
        picked
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERM) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            val cont = pendingPermission
            pendingPermission = null
            cont?.complete(granted)
            if (pendingWakeStart) {
                pendingWakeStart = false
                if (granted) {
                    startWakeNow(null)
                } else {
                    settings.wakeEnabled = false
                    append(getString(R.string.ma_no_mic_wake))
                }
            }
        }
    }

    companion object {
        const val EXTRA_COMMAND = "command"
        const val REQ_PERM = 1001
    }
}
