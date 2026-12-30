package ai.maytark.kinobot

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** مركز المساعدة: what works on the phone and what needs the network, in one honest page. */
class HelpActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_help)
        findViewById<TextView>(R.id.tvHelpOffline).text = getString(R.string.help_offline_body)
        findViewById<TextView>(R.id.tvHelpOnline).text = getString(R.string.help_online_body)
    }
}
