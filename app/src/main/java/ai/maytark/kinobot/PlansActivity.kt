package ai.maytark.kinobot

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

/**
 * The plan picker. KinoBot has no plans of its own, so the row list stays hidden and the
 * screen shows a real empty state rather than invented names and prices.
 */
class PlansActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_plans)
        val hasPlans = false
        findViewById<View>(R.id.planRows).visibility = if (hasPlans) View.VISIBLE else View.GONE
        findViewById<View>(R.id.planEmpty).visibility = if (hasPlans) View.GONE else View.VISIBLE
        findViewById<MaterialButton>(R.id.btnPlansBack).setOnClickListener { finish() }
    }
}
