package ai.maytark.kinobot

/**
 * Every «تحكم كامل» action is checked here before it runs.
 *
 * This file has no Android imports on purpose: the decision is a pure function of the
 * exclusion list and the action, so the whole enforcement path runs as a plain JVM test.
 * A denied action is denied before the node is touched — the service never taps first and
 * checks afterwards.
 */
enum class ControlCategory(val label: String, val detail: String) {
    BANKS("البنوك والمدفوعات", "أي تطبيق بنك أو محفظة أو دفع"),
    PHOTOS("الصور والملفات", "معرض الصور ومدير الملفات"),
    CAMERA("الكاميرا", "الكاميرا والتصوير"),
    CONTACTS("رسائل لأشخاص معيّنين", "رسالة أو مكالمة للأشخاص اللي تختاريهم"),
    APPS("تطبيقات معيّنة", "التطبيقات اللي تختاريها بالاسم"),
    MONEY("أي حاجة فيها فلوس", "أي شاشة فيها مبلغ أو تحويل أو دفع")
}

enum class ControlAction { TAP, LONG_PRESS, TYPE, SCROLL, READ_SCREEN, NAVIGATE, LAUNCH_APP }

/** What she is willing to allow. Everything is excluded until she unchecks it. */
data class ControlExclusions(
    val excluded: Set<ControlCategory> = ControlCategory.entries.toSet(),
    val blockedContacts: Set<String> = emptySet(),
    val blockedPackages: Set<String> = emptySet()
) {
    fun isExcluded(c: ControlCategory): Boolean = excluded.contains(c)

    fun withCategory(c: ControlCategory, blocked: Boolean): ControlExclusions {
        val next = LinkedHashSet(excluded)
        if (blocked) next.add(c) else next.remove(c)
        return copy(excluded = next)
    }

    fun withContact(value: String, blocked: Boolean): ControlExclusions {
        val next = LinkedHashSet(blockedContacts)
        if (blocked) next.add(value) else next.remove(value)
        return copy(blockedContacts = next)
    }

    fun withPackage(value: String, blocked: Boolean): ControlExclusions {
        val next = LinkedHashSet(blockedPackages)
        if (blocked) next.add(value) else next.remove(value)
        return copy(blockedPackages = next)
    }

    companion object {
        fun allExcluded(): ControlExclusions = ControlExclusions()
    }
}

data class ActionRequest(
    val packageName: String,
    val action: ControlAction,
    val appLabel: String = "",
    val visibleText: String = "",
    val contact: String? = null,
    val amount: String? = null
)

object Policy {

    sealed class Decision {
        object Allow : Decision()
        data class Deny(val category: ControlCategory?, val reason: String) : Decision()
    }

    const val SELF = "ai.maytark.kinobot"

    /** Packages that are banks, wallets or payment apps, before any heuristics. */
    private val BANK_PACKAGES = setOf(
        "com.combankegypt.combank", "com.cib.eg", "com.nbe.android", "com.qnbeasy",
        "com.banquemisr.www", "com.alexbank", "com.banquemisr.mobile", "com.egybank",
        "com.vodafone.cash", "com.etisalat.cash", "com.orange.cash", "com.valu.mobile",
        "com.fawry", "com.fawrypay", "com.instapay", "eg.com.instapay",
        "com.paypal.android.p2pmobile", "com.venmo", "com.squareup.cash",
        "com.revolut.revolut", "com.wise", "com.binance.dev", "com.coinbase.android",
        "com.google.android.apps.walletnfcrel", "com.samsung.android.spay",
        "com.stcpay", "com.mada.pay", "com.easypaisa", "com.paytm"
    )

    private val BANK_WORDS = listOf(
        "bank", "banking", "wallet", "payment", "payments", "paymob", "instapay", "fawry",
        "cash", "mada", "visa", "mastercard", "paypal", "venmo", "binance", "coinbase",
        "revolut", "wise", "cib", "nbe", "qnb", "banque", "misr", "alexbank", "hsbc",
        "stcpay", "easypaisa", "paytm", "upi"
    )

    private val BANK_LABEL_WORDS = listOf("بنك", "محفظه", "محفظة", "مصرف", "دفع", "فلوس", "تحويل")

    private val CAMERA_WORDS = listOf("camera", "كاميرا")

    private val PHOTO_WORDS = listOf("photos", "gallery", "gallery3d", "filemanager", "files", "documentsui", "media")

    private val MONEY_WORDS = listOf(
        "جنيه", "ج.م", "ريال", "دولار", "درهم", "يورو", "egp", "usd", "sar", "aed", "eur",
        "egp", "$", "£", "€", "تحويل", "مبلغ", "ادفع", "دفع", "رصيد", "سعر", "فاتورة",
        "transfer", "amount", "total", "price", "invoice", "checkout", "pay"
    )

    private val MONEY_ACTIONS = listOf("ادفع", "تحويل", "ارسل", "أرسل", "confirm", "تاكيد", "تأكيد", "pay", "send money")

    fun check(ex: ControlExclusions, req: ActionRequest): Decision {
        val pkg = req.packageName.trim()
        if (pkg == SELF) return Decision.Allow

        // Fail closed: an action on a screen we cannot name is not run.
        if (pkg.isEmpty() && req.action != ControlAction.NAVIGATE) {
            return Decision.Deny(null, "مش عارف التطبيق اللي على الشاشة، فمش هعمل حاجة.")
        }

        if (ex.isExcluded(ControlCategory.BANKS) && isBank(pkg, req)) {
            return deny(ControlCategory.BANKS, "«${labelFor(pkg, req)}» بيتبعت للبنوك والمدفوعات، وده من اللي قفلتيه.")
        }
        if (ex.isExcluded(ControlCategory.MONEY) && mentionsMoney(req)) {
            return deny(ControlCategory.MONEY, "الشاشة دي فيها فلوس أو مبلغ، وده من اللي قفلتيه.")
        }
        if (ex.isExcluded(ControlCategory.CAMERA) && isCamera(pkg, req)) {
            return deny(ControlCategory.CAMERA, "«${labelFor(pkg, req)}» تبع الكاميرا، وده من اللي قفلتيه.")
        }
        if (ex.isExcluded(ControlCategory.PHOTOS) && isPhotos(pkg, req)) {
            return deny(ControlCategory.PHOTOS, "«${labelFor(pkg, req)}» تبع الصور والملفات، وده من اللي قفلتيه.")
        }
        if (ex.isExcluded(ControlCategory.CONTACTS) && touchesBlockedContact(ex, req)) {
            return deny(ControlCategory.CONTACTS, "الشخص ده في قايمة اللي قفلتيهم، فمش هبعتله ولا هكلمه.")
        }
        if (ex.isExcluded(ControlCategory.APPS) && ex.blockedPackages.contains(pkg)) {
            return deny(ControlCategory.APPS, "«${labelFor(pkg, req)}» في التطبيقات اللي قفلتيها.")
        }
        return Decision.Allow
    }

    private fun deny(category: ControlCategory?, detail: String): Decision =
        Decision.Deny(category, "مقفول: $detail")

    private fun labelFor(pkg: String, req: ActionRequest): String =
        req.appLabel.ifBlank { pkg.ifBlank { "الشاشة" } }

    fun isBank(pkg: String, req: ActionRequest): Boolean {
        val p = pkg.lowercase()
        if (BANK_PACKAGES.any { p == it || p.startsWith("$it.") }) return true
        if (BANK_WORDS.any { p.contains(it) }) return true
        val label = req.appLabel.lowercase()
        if (BANK_LABEL_WORDS.any { label.contains(it) }) return true
        return false
    }

    fun isCamera(pkg: String, req: ActionRequest): Boolean {
        val p = pkg.lowercase()
        if (CAMERA_WORDS.any { p.contains(it) }) return true
        return req.appLabel.lowercase().let { l -> CAMERA_WORDS.any { l.contains(it) } }
    }

    fun isPhotos(pkg: String, req: ActionRequest): Boolean {
        val p = pkg.lowercase()
        if (PHOTO_WORDS.any { p.contains(it) }) return true
        return req.appLabel.lowercase().let { l -> PHOTO_WORDS.any { l.contains(it) } }
    }

    fun mentionsMoney(req: ActionRequest): Boolean {
        if (!req.amount.isNullOrBlank()) return true
        val text = (req.visibleText + " " + req.appLabel).lowercase()
        if (text.isBlank()) return false
        if (MONEY_WORDS.any { text.contains(it) }) return true
        return Regex("\\d+([.,]\\d{1,2})?").containsMatchIn(text) &&
            MONEY_ACTIONS.any { text.contains(it) }
    }

    fun touchesBlockedContact(ex: ControlExclusions, req: ActionRequest): Boolean {
        val contact = req.contact?.trim().orEmpty()
        if (contact.isEmpty()) return false
        val digits = contact.filter { it.isDigit() }
        for (blocked in ex.blockedContacts) {
            val b = blocked.trim()
            if (b.isEmpty()) continue
            if (b.equals(contact, ignoreCase = true)) return true
            val bd = b.filter { it.isDigit() }
            if (digits.length >= 7 && bd.length >= 7 &&
                (digits.endsWith(bd.takeLast(9)) || bd.endsWith(digits.takeLast(9)))
            ) return true
        }
        return false
    }
}
