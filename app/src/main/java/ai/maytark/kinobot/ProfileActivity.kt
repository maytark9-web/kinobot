package ai.maytark.kinobot

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

/**
 * The profile screen, in his palette: a hero block, the name with the verified mark, tabs,
 * the two counters, the follow/message pair, and two content cards that say the truth when
 * there is nothing in them yet.
 */
class ProfileActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profile)
        findViewById<MaterialButton>(R.id.btnPlans).setOnClickListener {
            startActivity(Intent(this, PlansActivity::class.java))
        }
    }
}
