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
                say(getString(R.string.ag2_capture_opened))
            } else {
                say(getString(R.string.ag2_no_consent))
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
            say(getString(R.string.ag2_stopping))
        }
        render()
    }

    private fun render() {
        tvLog.text = if (lines.isEmpty()) getString(R.string.ag2_no_steps) else lines.joinToString("\n")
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
            say(getString(R.string.ag2_goal_first))
            return
        }
        if (running) return
        // Preflight: no key, no accessibility, no capture: one Arabic sentence and stop.
        if (!settings.hasKey) {
            say(getString(R.string.ag2_no_key))
            return
        }
        val service = KinoAccessibilityService.instance
        if (service == null || !service.ready()) {
            say(getString(R.string.ag2_need_control))
            return
        }
        if (!ScreenCaptureService.running || !ScreenFrames.isFresh(60000)) {
            val intent = ScreenCaptureFlow.consentIntent(this)
            if (intent == null) {
                say(getString(R.string.ag2_no_capture))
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
        say(getString(R.string.ag2_running))

        val client = ChatClient(settings.baseUrl, settings.apiKey, settings.model)
        val mode = AgentMode(
            planner = ModelStepPlanner(client),
            actor = AgentActor(this),
            maxSteps = 15,
            onEvent = { event ->
                runOnUiThread {
                    when (event) {
                        is AgentStepEvent.Step -> append("${event.index}. ${event.action.describe()}" + if (event.ok) " ✓" else " ✗")
                        is AgentStepEvent.NeedsConfirmation -> say(getString(R.string.ag2_waiting_permission, event.why))
                        is AgentStepEvent.Stopped -> say(getString(R.string.ag2_stopped_reason, event.reason))
                        is AgentStepEvent.Finished -> say(getString(R.string.ag2_done_summary, event.summary))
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
                AgentRun(emptyList(), false, getString(R.string.ag2_problem))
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
                .setTitle(getString(R.string.ag2_step_risk, why))
                .setMessage(action.describe() + getString(R.string.ag2_continue))
                .setPositiveButton(getString(R.string.ag2_agree)) { _, _ -> answer.complete(true) }
                .setNegativeButton(getString(R.string.ag2_cancel)) { _, _ -> answer.complete(false) }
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
