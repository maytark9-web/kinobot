package ai.maytark.kinobot

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

class HistoryActivity : AppCompatActivity() {

    private lateinit var store: HistoryStore
    private lateinit var container: LinearLayout
    private lateinit var count: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        store = HistoryStore(this)
        container = findViewById(R.id.historyContainer)
        count = findViewById(R.id.tvCount)
        findViewById<MaterialButton>(R.id.btnClear).setOnClickListener {
            store.clear()
            refresh()
        }
        refresh()
    }

    private fun refresh() {
        val entries = store.recent(60)
        count.text = getString(R.string.history_count, entries.size)
        HistoryRenderer.render(this, container, entries)
    }
}
