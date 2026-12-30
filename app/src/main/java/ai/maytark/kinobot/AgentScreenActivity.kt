package ai.maytark.kinobot

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * «شاشة كينو»: what the assistant is doing, step by step, with the time each step took.
 * It shows work, not a picture of the phone — nothing here is captured.
 */
class AgentScreenActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private lateinit var container: LinearLayout

    private val listener: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_agent_screen)
        status = findViewById(R.id.agentStatus)
        container = findViewById(R.id.agentSteps)
        StepBus.listen(listener)
        render()
        lifecycleScope.launch {
            while (isActive) {
                delay(500)
                render()
            }
        }
    }

    private fun render() {
        status.text = StepBus.statusLine()
        StepPanel.bind(this, container, StepBus.snapshot())
    }

    override fun onDestroy() {
        StepBus.unlisten(listener)
        super.onDestroy()
    }
}
