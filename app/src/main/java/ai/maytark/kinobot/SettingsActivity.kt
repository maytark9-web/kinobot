package ai.maytark.kinobot

import android.net.Uri
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

class SettingsActivity : AppCompatActivity() {

    private lateinit var settings: Settings

    private lateinit var edBaseUrl: EditText
    private lateinit var edApiKey: EditText
    private lateinit var edModel: EditText
    private lateinit var edLang: EditText
    private lateinit var edPorcupineKey: EditText
    private lateinit var edWakeWords: EditText
    private lateinit var edBatteryFloor: EditText
    private lateinit var swVoice: MaterialSwitch
    private lateinit var swLocalOnly: MaterialSwitch
    private lateinit var swOnDevice: MaterialSwitch
    private lateinit var swAlwaysArabic: MaterialSwitch
    private lateinit var swWake: MaterialSwitch
    private lateinit var swWakeChime: MaterialSwitch
    private lateinit var swPorcupine: MaterialSwitch
    private lateinit var swPauseScreenOff: MaterialSwitch
    private lateinit var btnTheme: MaterialButton
    private lateinit var tvTestResult: TextView
    private lateinit var tvModelState: TextView
    private lateinit var tvSensitivity: TextView
    private lateinit var tvWakeEngineInfo: TextView
    private lateinit var seekSensitivity: SeekBar
    private lateinit var swOcrLive: MaterialSwitch
    private lateinit var swVision: MaterialSwitch
    private lateinit var edCooldown: EditText
    private lateinit var rulesList: LinearLayout
    private lateinit var tvBackupState: TextView

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri == null) return@registerForActivityResult
            val report = writeBackup(uri)
            tvBackupState.text = report
        }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            tvBackupState.text = readBackup(uri)
            refreshRules()
            fillFromSettings()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        settings = Settings.get(this)

        edBaseUrl = findViewById(R.id.edBaseUrl)
        edApiKey = findViewById(R.id.edApiKey)
        edModel = findViewById(R.id.edModel)
        edLang = findViewById(R.id.edLang)
        edPorcupineKey = findViewById(R.id.edPorcupineKey)
        edWakeWords = findViewById(R.id.edWakeWords)
        edBatteryFloor = findViewById(R.id.edBatteryFloor)
        swVoice = findViewById(R.id.swVoice)
        swLocalOnly = findViewById(R.id.swLocalOnly)
        swOnDevice = findViewById(R.id.swOnDevice)
        swAlwaysArabic = findViewById(R.id.swAlwaysArabic)
        swWake = findViewById(R.id.swWake)
        swWakeChime = findViewById(R.id.swWakeChime)
        swPorcupine = findViewById(R.id.swPorcupine)
        swPauseScreenOff = findViewById(R.id.swPauseScreenOff)
        btnTheme = findViewById(R.id.btnTheme)
        tvTestResult = findViewById(R.id.tvTestResult)
        tvModelState = findViewById(R.id.tvModelState)
        tvSensitivity = findViewById(R.id.tvSensitivity)
        tvWakeEngineInfo = findViewById(R.id.tvWakeEngineInfo)
        seekSensitivity = findViewById(R.id.seekSensitivity)
        swOcrLive = findViewById(R.id.swOcrLive)
        swVision = findViewById(R.id.swVision)
        edCooldown = findViewById(R.id.edCooldown)
        rulesList = findViewById(R.id.rulesList)
        tvBackupState = findViewById(R.id.tvBackupState)

        edBaseUrl.setText(settings.baseUrl)
        edApiKey.setText(settings.apiKey)
        edModel.setText(settings.model)
        edLang.setText(settings.speechLang)
        edPorcupineKey.setText(settings.porcupineKey)
        edWakeWords.setText(settings.wakeWords)
        edBatteryFloor.setText(settings.batteryFloor.toString())

        swVoice.isChecked = settings.replyMode != "text"
        swLocalOnly.isChecked = settings.offlineMode == "local_only"
        swOnDevice.isChecked = settings.engine == "on_device"
        swAlwaysArabic.isChecked = settings.alwaysArabic
        swWake.isChecked = settings.wakeEnabled
        swWakeChime.isChecked = settings.wakeChime
        swPorcupine.isChecked = settings.wakeEngine != "vosk"
        swPauseScreenOff.isChecked = settings.pauseOnScreenOff
        swOcrLive.isChecked = settings.ocrWhileLive
        swVision.isChecked = settings.sendFrameToVisionModel
        edCooldown.setText(String.format(java.util.Locale.US, "%.1f", settings.micCooldownMs / 1000f))

        btnTheme.text = getString(if (settings.lightTheme) R.string.theme_dark else R.string.theme_light)
        btnTheme.setOnClickListener {
            settings.lightTheme = !settings.lightTheme
            applyTheme()
        }

        seekSensitivity.progress = (settings.wakeSensitivity * 100).toInt()
        updateSensitivityLabel()
        seekSensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateSensitivityLabel()
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })

        swWake.setOnCheckedChangeListener { _, checked ->
            settings.wakeEnabled = checked
            if (checked) {
                if (androidx.core.content.ContextCompat.checkSelfPermission(
                        this, android.Manifest.permission.RECORD_AUDIO
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_MIC_WAKE)
                } else {
                    startWake()
                }
            } else {
                WakeService.stop(this)
            }
        }

        findViewById<MaterialButton>(R.id.btnTest).setOnClickListener { testConnection() }
        findViewById<MaterialButton>(R.id.btnSave).setOnClickListener {
            save()
            finish()
        }
        findViewById<MaterialButton>(R.id.btnDownloadModel).setOnClickListener { downloadModel() }

        findViewById<MaterialButton>(R.id.btnExport).setOnClickListener {
            save()
            exportLauncher.launch("kino-backup.json")
        }
        findViewById<MaterialButton>(R.id.btnImport).setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "*/*"))
        }

        findViewById<MaterialButton>(R.id.btnControl).setOnClickListener {
            startActivity(android.content.Intent(this, ControlActivity::class.java))
        }

        findViewById<MaterialButton>(R.id.btnVoice).setOnClickListener {
            startActivity(android.content.Intent(this, VoiceActivity::class.java))
        }
        findViewById<TextView>(R.id.tvControlState).text = ControlStatus.summary(this)

        refreshModelState()
        refreshWakeInfo()
        refreshRules()
    }

    override fun onResume() {
        super.onResume()
        if (this::settings.isInitialized) {
            findViewById<TextView>(R.id.tvControlState).text = ControlStatus.summary(this)
        }
    }

    private companion object {
        const val REQ_MIC_WAKE = 3301
    }

    private fun applyTheme() {
        AppCompatDelegate.setDefaultNightMode(
            if (settings.lightTheme) AppCompatDelegate.MODE_NIGHT_NO
            else AppCompatDelegate.MODE_NIGHT_YES
        )
    }

    private fun updateSensitivityLabel() {
        val v = seekSensitivity.progress
        val hint = when {
            v < 35 -> getString(R.string.stg_sens_low)
            v > 70 -> getString(R.string.stg_sens_high)
            else -> getString(R.string.stg_sens_mid)
        }
        tvSensitivity.text = getString(R.string.stg_sensitivity, v, hint)
    }

    private fun startWake() {
        if (!WakeService.start(this)) {
            settings.wakeEnabled = false
            swWake.isChecked = false
            tvWakeEngineInfo.text = getString(R.string.stg_service_refused)
        } else {
            refreshWakeInfo()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC_WAKE) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (granted) {
                startWake()
            } else {
                settings.wakeEnabled = false
                swWake.isChecked = false
                tvWakeEngineInfo.text = getString(R.string.stg_no_mic_permission)
            }
        }
    }

    private fun refreshWakeInfo() {
        val voskOk = VoskEngine().isAvailable(this)
        val porcOk = settings.porcupineKey.isNotBlank()
        val deviceOk = DeviceWakeEngine().isAvailable(this)
        val pick = WakeChoice.pick(settings.wakeEngine, porcOk, voskOk, deviceOk)
        tvWakeEngineInfo.text = buildString {
            append(WakeChoice.describe(pick, settings.wakeEngine))
            append("\n")
            append("Porcupine: ")
            append(if (porcOk) getString(R.string.stg_key_present) else getString(R.string.stg_no_key))
            append(" • Vosk: ")
            append(if (voskOk) getString(R.string.stg_model_loaded) else getString(R.string.stg_model_missing))
            append(getString(R.string.stg_engine_device_suffix))
            append(if (deviceOk) getString(R.string.stg_available) else getString(R.string.stg_unavailable))
        }
    }

    private fun refreshModelState() {
        val dir = VoskEngine.modelDir(this)
        val ready = File(dir, "am").isDirectory
        tvModelState.text = if (ready) {
            getString(R.string.stg_model_path, dir.absolutePath)
        } else {
            getString(R.string.stg_model_missing_note)
        }
    }

    private fun save() {
        val typedKey = edApiKey.text.toString().trim()
        if (typedKey.isNotBlank()) {
            // One field is enough: the key's shape picks the endpoint and the model.
            val provider = KeyShape.detect(typedKey)
            if (settings.baseUrl.isBlank() || settings.baseUrl == Settings.DEFAULT_BASE_URL ||
                settings.baseUrl == KeyShape.OPENAI.baseUrl || settings.baseUrl == KeyShape.GEMINI.baseUrl
            ) {
                settings.baseUrl = provider.baseUrl
                settings.model = provider.model
                edBaseUrl.setText(provider.baseUrl)
                edModel.setText(provider.model)
            }
        }
        settings.baseUrl = edBaseUrl.text.toString()
        settings.apiKey = edApiKey.text.toString()
        settings.model = edModel.text.toString()
        settings.speechLang = edLang.text.toString().ifBlank { "ar-EG" }
        settings.porcupineKey = edPorcupineKey.text.toString()
        settings.wakeWords = edWakeWords.text.toString().ifBlank { getString(R.string.stg_wake_words_default) }
        settings.batteryFloor = edBatteryFloor.text.toString().toIntOrNull() ?: 15
        settings.offlineMode = if (swLocalOnly.isChecked) "local_only" else "local_first"
        settings.replyMode = if (swVoice.isChecked) "both" else "text"
        settings.engine = if (swOnDevice.isChecked) "on_device" else "cloud"
        settings.alwaysArabic = swAlwaysArabic.isChecked
        settings.wakeEnabled = swWake.isChecked
        settings.wakeChime = swWakeChime.isChecked
        settings.wakeEngine = if (swPorcupine.isChecked) "porcupine" else "vosk"
        settings.pauseOnScreenOff = swPauseScreenOff.isChecked
        settings.wakeSensitivity = seekSensitivity.progress / 100f
        settings.ocrWhileLive = swOcrLive.isChecked
        settings.sendFrameToVisionModel = swVision.isChecked
        val seconds = edCooldown.text.toString().replace(",", ".").toFloatOrNull() ?: 1.8f
        settings.micCooldownMs = (seconds * 1000).toInt().coerceIn(1500, 2000)
    }

    private fun fillFromSettings() {
        edBaseUrl.setText(settings.baseUrl)
        edModel.setText(settings.model)
        edLang.setText(settings.speechLang)
        edWakeWords.setText(settings.wakeWords)
        swVoice.isChecked = settings.replyMode != "text"
        swLocalOnly.isChecked = settings.offlineMode == "local_only"
        swAlwaysArabic.isChecked = settings.alwaysArabic
        swOcrLive.isChecked = settings.ocrWhileLive
        swVision.isChecked = settings.sendFrameToVisionModel
        edCooldown.setText(String.format(java.util.Locale.US, "%.1f", settings.micCooldownMs / 1000f))
    }

    private fun refreshRules() {
        val store = AliasRuleStore(this)
        val rules = store.all()
        rulesList.removeAllViews()
        if (rules.isEmpty()) {
            val empty = TextView(this)
            empty.setTextAppearance(R.style.Text_Kino_Caption)
            empty.setTextColor(getColor(R.color.text_secondary))
            empty.text = getString(R.string.stg_no_rules)
            rulesList.addView(empty)
            return
        }
        for (rule in rules) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = android.view.Gravity.CENTER_VERTICAL
            row.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            val label = TextView(this)
            label.setTextAppearance(R.style.Text_Kino_Body)
            label.textSize = 15f
            label.setTextColor(getColor(R.color.text_primary))
            label.text = "«${rule.said}» ← ${rule.tool}"
            row.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            val del = MaterialButton(this)
            del.text = getString(R.string.stg_delete)
            del.textSize = 13f
            del.setTextColor(getColor(R.color.text_secondary))
            del.backgroundTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.surface_raised))
            del.setOnClickListener {
                store.remove(rule.id)
                refreshRules()
            }
            row.addView(del)
            rulesList.addView(row)
        }
    }

    private fun writeBackup(uri: Uri): String {
        return try {
            val json = Backup.export(this)
            contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                ?: return getString(R.string.stg_cant_write_file)
            getString(R.string.stg_backup_saved, json.length / 1024)
        } catch (t: Throwable) {
            getString(R.string.stg_export_failed, t.message.toString())
        }
    }

    private fun readBackup(uri: Uri): String {
        return try {
            val text = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: return getString(R.string.stg_cant_read_file)
            val report = Backup.import(this, text)
            report.message
        } catch (t: Throwable) {
            getString(R.string.stg_import_failed, t.message.toString())
        }
    }

    private fun testConnection() {
        save()
        tvTestResult.text = getString(R.string.stg_testing)
        tvTestResult.setTextColor(getColor(R.color.text_secondary))
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val client = ChatClient(settings.baseUrl, settings.apiKey, settings.model)
                    val reply = client.ping()
                    getString(R.string.stg_connected, reply.take(120))
                } catch (e: Exception) {
                    getString(R.string.stg_failed, e.message.toString())
                }
            }
            tvTestResult.text = result
            tvTestResult.setTextColor(
                getColor(if (result.startsWith(getString(R.string.stg_ok_prefix))) R.color.success else R.color.danger)
            )
        }
    }

    private fun downloadModel() {
        tvModelState.text = getString(R.string.stg_downloading)
        lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) { downloadAndUnzip() }
            if (error == null) {
                refreshModelState()
                refreshWakeInfo()
            } else {
                tvModelState.text = getString(R.string.stg_download_failed, error)
            }
        }
    }

    private fun downloadAndUnzip(): String? {
        val target = VoskEngine.modelDir(this)
        val zip = File(filesDir, "vosk-model.zip")
        return try {
            val conn = URL(VoskEngine.MODEL_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 120000
            conn.instanceFollowRedirects = true
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                FileOutputStream(zip).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        done += read
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct && pct % 5 == 0) {
                                lastPct = pct
                                runOnUiThread { tvModelState.text = getString(R.string.stg_downloading_pct, pct) }
                            }
                        }
                    }
                }
            }
            conn.disconnect()

            if (target.exists()) target.deleteRecursively()
            target.mkdirs()
            ZipInputStream(zip.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name
                    val cut = name.indexOf('/')
                    val rel = if (cut >= 0) name.substring(cut + 1) else ""
                    if (rel.isBlank()) continue
                    val outFile = File(target, rel)
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            val buf = ByteArray(64 * 1024)
                            var n: Int
                            while (true) {
                                n = zis.read(buf)
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
            zip.delete()
            if (File(target, "am").isDirectory) null else getString(R.string.stg_model_no_am)
        } catch (e: Exception) {
            getString(R.string.stg_error_prefix, e.message.toString())
        }
    }
}
