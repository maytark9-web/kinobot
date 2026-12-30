package ai.maytark.kinobot

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * «تحكم كامل» — the screen May asked for by name: one button in settings, this screen says
 * plainly what an accessibility service can do, and every capability she does not want is
 * a switch she turns off. Everything is excluded until she unchecks it.
 */
class ControlActivity : AppCompatActivity() {

    private lateinit var store: ControlStore

    private lateinit var tvStatus: TextView
    private lateinit var tvServiceNote: TextView
    private lateinit var tvContacts: TextView
    private lateinit var tvApps: TextView
    private lateinit var swMaster: MaterialSwitch
    private lateinit var swBanks: MaterialSwitch
    private lateinit var swPhotos: MaterialSwitch
    private lateinit var swCamera: MaterialSwitch
    private lateinit var swContacts: MaterialSwitch
    private lateinit var swApps: MaterialSwitch
    private lateinit var swMoney: MaterialSwitch

    private val pickContact = registerForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        if (uri != null) addContact(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_control)
        store = ControlStore.get(this)

        tvStatus = findViewById(R.id.tvControlStatus)
        tvServiceNote = findViewById(R.id.tvServiceNote)
        tvContacts = findViewById(R.id.tvContacts)
        tvApps = findViewById(R.id.tvApps)
        swMaster = findViewById(R.id.swMaster)
        swBanks = findViewById(R.id.swBanks)
        swPhotos = findViewById(R.id.swPhotos)
        swCamera = findViewById(R.id.swCamera)
        swContacts = findViewById(R.id.swContacts)
        swApps = findViewById(R.id.swApps)
        swMoney = findViewById(R.id.swMoney)

        bind()

        swMaster.setOnCheckedChangeListener { _, checked ->
            if (checked && !ControlStatus.serviceEnabled(this)) {
                tvServiceNote.text = "الخدمة لسه مقفولة في إعدادات أندرويد. افتحها من الزرار اللي تحت، وبعدها ارجع هنا."
                openAccessibilitySettings()
                swMaster.isChecked = false
                return@setOnCheckedChangeListener
            }
            store.masterEnabled = checked
            if (checked) store.killed = false
            ControlStatus.refresh(this)
            render()
        }

        bindCategory(swBanks, ControlCategory.BANKS)
        bindCategory(swPhotos, ControlCategory.PHOTOS)
        bindCategory(swCamera, ControlCategory.CAMERA)
        bindCategory(swContacts, ControlCategory.CONTACTS)
        bindCategory(swApps, ControlCategory.APPS)
        bindCategory(swMoney, ControlCategory.MONEY)

        findViewById<MaterialButton>(R.id.btnOpenSystem).setOnClickListener { openAccessibilitySettings() }

        findViewById<MaterialButton>(R.id.btnKill).setOnClickListener {
            store.killed = true
            store.masterEnabled = false
            swMaster.isChecked = false
            ControlStatus.refresh(this)
            render()
            tvServiceNote.text = "التحكم اتقفل. مفيش أي ضغطة هتتنفذ لحد ما تفتحه تاني."
        }

        findViewById<MaterialButton>(R.id.btnPickContact).setOnClickListener { pickContact.launch(null) }

        findViewById<MaterialButton>(R.id.btnPickApps).setOnClickListener { pickApps() }

        findViewById<MaterialButton>(R.id.btnControlSave).setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun bind() {
        val ex = store.exclusions
        swMaster.isChecked = store.masterEnabled
        swBanks.isChecked = ex.isExcluded(ControlCategory.BANKS)
        swPhotos.isChecked = ex.isExcluded(ControlCategory.PHOTOS)
        swCamera.isChecked = ex.isExcluded(ControlCategory.CAMERA)
        swContacts.isChecked = ex.isExcluded(ControlCategory.CONTACTS)
        swApps.isChecked = ex.isExcluded(ControlCategory.APPS)
        swMoney.isChecked = ex.isExcluded(ControlCategory.MONEY)
        renderLists()
    }

    private fun bindCategory(switch: MaterialSwitch, category: ControlCategory) {
        switch.setOnCheckedChangeListener { _, checked ->
            store.exclusions = store.exclusions.withCategory(category, checked)
            render()
        }
    }

    private fun render() {
        tvStatus.text = ControlStatus.summary(this)
        tvStatus.setTextColor(
            getColor(
                if (ControlStatus.serviceEnabled(this) && store.masterEnabled && !store.killed) {
                    R.color.success
                } else {
                    R.color.text_secondary
                }
            )
        )
        val serviceOn = ControlStatus.serviceEnabled(this)
        if (!serviceOn && store.masterEnabled) {
            // The system switched the service off (or he did). Do not keep claiming control.
            store.masterEnabled = false
            swMaster.isChecked = false
        }
        tvServiceNote.text = when {
            !serviceOn ->
                "الخدمة مقفولة في إعدادات أندرويد، فكينو مش قادر يتحكم في أي تطبيق دلوقتي. " +
                    "افتحها من الزرار اللي تحت، وبعدها شغل المفتاح."
            store.killed ->
                "التحكم متوقف بالزرار الأحمر. مفيش أي ضغطة هتتنفذ لحد ما تشغله تاني."
            !store.masterEnabled ->
                "الخدمة شغالة بس التحكم مش مفعّل، فمفيش أي ضغطة أو كتابة."
            else ->
                "التحكم شغال دلوقتي: كينو يقدر يقرا الشاشة، يدوس، ويكتب — " +
                    "والحاجات اللي قفلتها تحت مستثناة."
        }
        renderLists()
    }

    private fun renderLists() {
        val ex = store.exclusions
        tvContacts.text = if (ex.blockedContacts.isEmpty()) {
            "مفيش أشخاص متحددين."
        } else {
            ex.blockedContacts.joinToString("\n") { "• $it" }
        }
        tvApps.text = if (ex.blockedPackages.isEmpty()) {
            "مفيش تطبيقات متحددة."
        } else {
            ex.blockedPackages.joinToString("\n") { pkg -> "• " + appLabel(pkg) }
        }
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (t: Throwable) {
            tvServiceNote.text = "مش قادر أفتح إعدادات الإتاحة على الجهاز ده."
        }
    }

    private fun addContact(uri: Uri) {
        var name = ""
        var number = ""
        try {
            contentResolver.query(uri, arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0).orEmpty()
            }
        } catch (t: Throwable) {
            // The picker grants read access to this one contact; if it fails we still have the uri.
        }
        try {
            val id = uri.lastPathSegment.orEmpty()
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                arrayOf(id),
                null
            )?.use { c ->
                if (c.moveToFirst()) number = c.getString(0).orEmpty()
            }
        } catch (t: Throwable) {
            // No number readable; the name alone is still an exclusion.
        }
        val value = number.ifBlank { name }
        if (value.isBlank()) {
            tvContacts.text = "مش قادر أقرا جهة الاتصال دي."
            return
        }
        store.exclusions = store.exclusions.withContact(value, true)
        swContacts.isChecked = true
        renderLists()
    }

    private fun pickApps() {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = try {
            pm.queryIntentActivities(intent, 0)
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .distinctBy { it.first }
                .sortedBy { it.second }
        } catch (t: Throwable) {
            emptyList()
        }
        if (apps.isEmpty()) {
            tvApps.text = "مش قادر أقرا التطبيقات المثبتة."
            return
        }
        val blocked = store.exclusions.blockedPackages
        val checked = BooleanArray(apps.size) { blocked.contains(apps[it].first) }
        val labels = apps.map { it.second }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("اختار التطبيقات اللي كينو ما يقدرش يستخدمها")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("تمام") { _, _ ->
                var ex = store.exclusions
                for (i in apps.indices) ex = ex.withPackage(apps[i].first, checked[i])
                store.exclusions = ex
                if (checked.any { it }) swApps.isChecked = true
                renderLists()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun appLabel(pkg: String): String = try {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (t: Throwable) {
        pkg
    }
}
