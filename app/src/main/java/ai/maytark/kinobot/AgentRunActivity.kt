package ai.maytark.kinobot

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * «وكيل»: one goal in, a few steps out. The loop itself lives in [AgentMode]; this screen
 * supplies the phone, the model, the stop button and the confirmation for risky steps.
 */
class AgentRunActivity : AppCompatActivity() {

    private lateinit var settings: Settings
    private lateinit var tvState: TextView
    private lateinit var tvLog: TextView
    private lateinit var edGoal: EditText
    private lateinit var btnStart: MaterialButton
    private lateinit var btnStop: MaterialButton
    private val lines = ArrayList<String>()
    @Volatile private var stopRequested = false
    private var running = false
    private var pendingConfirm: CompletableDeferred<Boolean>? = null

    private val captureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            val ok = result.resultCode == RESULT_OK && data != null &&
                ScreenCaptureFlow.startWith(this, result.resultCode, data)
            if (ok) {
                startActivity(LiveScreenActivity.intent(this))
                say("فتحت تصوير الشاشة. دوس ابدأ تاني.")
            } else {
                say("من غير إذن تصوير الشاشة، الوكيل مش هيقدر يشوف حاجة.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_agent_run)
        settings = Settings.get(this)
        tvState = findViewById(R.id.tvAgentState)
        tvLog = findViewById(R.id.tvAgentLog)
        edGoal = findViewById(R.id.edAgentGoal)
        btnStart = findViewById(R.id.btnAgentStart)
        btnStop = findViewById(R.id.btnAgentStop)

        findViewById<MaterialButton>(R.id.btnAgentClose).setOnClickListener { finish() }
        btnStart.setOnClickListener { begin() }
        btnStop.setOnClickListener {
            stopRequested = true
            say("بوقف…")
        }
        render()
    }

    private fun render() {
        tvLog.text = if (lines.isEmpty()) "لسه مفيش خطوات." else lines.joinToString("\n")
    }

    private fun say(text: String) {
        tvState.text = text
    }

    private fun append(text: String) {
        lines.add(text)
        render()
    }

    private fun begin() {
        val goal = edGoal.text.toString().trim()
        if (goal.isBlank()) {
            say("اكتب الهدف الأول.")
            return
        }
        if (running) return
        // Preflight: no key, no accessibility, no capture: one Arabic sentence and stop.
        if (!settings.hasKey) {
            say("مفيش مفتاح موديل في الإعدادات، والوكيل محتاج الموديل. حط المفتاح الأول.")
            return
        }
        val service = KinoAccessibilityService.instance
        if (service == null || !service.ready()) {
            say("الوكيل محتاج «تحكم كامل» شغال. افتح الإعدادات وشغّله.")
            return
        }
        if (!ScreenCaptureService.running || !ScreenFrames.isFresh(60000)) {
            val intent = ScreenCaptureFlow.consentIntent(this)
            if (intent == null) {
                say("التليفون ده مش بيدعم تصوير الشاشة، فالوكيل مش هيشتغل.")
                return
            }
            captureLauncher.launch(intent)
            return
        }
        run(goal)
    }

    private fun run(goal: String) {
        running = true
        stopRequested = false
        lines.clear()
        render()
        btnStart.isEnabled = false
        btnStop.isEnabled = true
        say("شغال…")

        val client = ChatClient(settings.baseUrl, settings.apiKey, settings.model)
        val mode = AgentMode(
            planner = ModelStepPlanner(client),
            actor = AgentActor(this),
            maxSteps = 15,
            onEvent = { event ->
                runOnUiThread {
                    when (event) {
                        is AgentStepEvent.Step -> append("${event.index}. ${event.action.describe()}" + if (event.ok) " ✓" else " ✗")
                        is AgentStepEvent.NeedsConfirmation -> say("مستني إذنك: ${event.why}")
                        is AgentStepEvent.Stopped -> say("وقفت: ${event.reason}")
                        is AgentStepEvent.Finished -> say("خلصت: ${event.summary}")
                    }
                }
            },
            confirm = { action, why -> askConfirmation(action, why) },
            shouldStop = { stopRequested }
        )

        lifecycleScope.launch {
            val result = try {
                mode.run(goal)
            } catch (t: Throwable) {
                AgentRun(emptyList(), false, "حصلت مشكلة في الوكيل")
            }
            withContext(Dispatchers.Main) {
                running = false
                btnStart.isEnabled = true
                btnStop.isEnabled = false
                if (result.done) {
                    say("خلصت: ${result.steps.lastOrNull() ?: goal}")
                } else {
                    say("وقفت. ${result.stoppedBecause ?: ""}".trim())
                }
            }
        }
    }

    private suspend fun askConfirmation(action: AgentAction, why: String): Boolean {
        val answer = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) {
            pendingConfirm = answer
            MaterialAlertDialogBuilder(this@AgentRunActivity)
                .setTitle("الخطوة دي فيها $why")
                .setMessage(action.describe() + "\n\nأكمل؟")
                .setPositiveButton("موافق") { _, _ -> answer.complete(true) }
                .setNegativeButton("إلغاء") { _, _ -> answer.complete(false) }
                .setOnCancelListener { answer.complete(false) }
                .show()
        }
        val granted = answer.await()
        pendingConfirm = null
        return granted
    }

    override fun onDestroy() {
        stopRequested = true
        pendingConfirm?.complete(false)
        super.onDestroy()
    }
}
