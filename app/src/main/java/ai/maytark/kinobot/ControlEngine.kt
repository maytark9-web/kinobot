package ai.maytark.kinobot

/**
 * The only path an accessibility action takes. Find the node, ask [Policy], and only then
 * touch it. A denial returns before any performAction call, which is what makes a blocked
 * package un-tappable even when the node is right there on screen.
 *
 * The driver is an interface so the enforcement can be proven with a fake node in a JVM test.
 */
class ControlResult(
    val ok: Boolean,
    val text: String,
    val denied: Boolean = false
)

interface ControlNode {
    val text: String
    val description: String
    val packageName: String
    val editable: Boolean
    fun tap(): Boolean
    fun longPress(): Boolean
    fun setText(value: String): Boolean
    fun scrollForward(): Boolean
    fun scrollBackward(): Boolean
}

interface ControlDriver {
    fun activePackage(): String?
    fun activeLabel(): String
    fun findNode(query: String): ControlNode?
    fun focusedNode(): ControlNode?
    fun globalAction(name: String): Boolean
    fun hierarchy(): String
    fun launchApp(packageName: String): Boolean
    fun ready(): Boolean
}

class ControlEngine(
    private val driver: ControlDriver,
    private val exclusions: () -> ControlExclusions,
    private val enabled: () -> Boolean
) {

    private fun blocked(): ControlResult? =
        if (!enabled()) {
            ControlResult(false, "التحكم الكامل مقفول دلوقتي. افتحه من الإعدادات ← تحكم كامل.", denied = true)
        } else {
            null
        }

    private fun check(node: ControlNode, action: ControlAction, amount: String? = null, contact: String? = null): ControlResult? {
        val pkg = node.packageName.ifBlank { driver.activePackage().orEmpty() }
        val req = ActionRequest(
            packageName = pkg,
            action = action,
            appLabel = driver.activeLabel(),
            visibleText = node.text + " " + node.description,
            contact = contact,
            amount = amount
        )
        return when (val d = Policy.check(exclusions(), req)) {
            is Policy.Decision.Allow -> null
            is Policy.Decision.Deny -> ControlResult(false, d.reason, denied = true)
        }
    }

    fun readTree(): ControlResult {
        blocked()?.let { return it }
        if (!driver.ready()) return ControlResult(false, "خدمة التحكم مش شغالة.")
        val pkg = driver.activePackage().orEmpty()
        val req = ActionRequest(packageName = pkg, action = ControlAction.READ_SCREEN, appLabel = driver.activeLabel())
        when (val d = Policy.check(exclusions(), req)) {
            is Policy.Decision.Deny -> return ControlResult(false, d.reason, denied = true)
            is Policy.Decision.Allow -> Unit
        }
        val tree = driver.hierarchy()
        return if (tree.isBlank()) {
            ControlResult(false, "الشاشة دي مفيش فيها حاجة مقروءة.")
        } else {
            ControlResult(true, tree)
        }
    }

    fun tapText(query: String, amount: String? = null, contact: String? = null): ControlResult {
        blocked()?.let { return it }
        val node = driver.findNode(query)
            ?: return ControlResult(false, "مش لاقي «$query» على الشاشة.")
        check(node, ControlAction.TAP, amount, contact)?.let { return it }
        return if (node.tap()) {
            ControlResult(true, "دوست على «${query}».")
        } else {
            ControlResult(false, "لقيت «$query» بس مش عارف أدوس عليها.")
        }
    }

    fun longPressText(query: String): ControlResult {
        blocked()?.let { return it }
        val node = driver.findNode(query)
            ?: return ControlResult(false, "مش لاقي «$query» على الشاشة.")
        check(node, ControlAction.LONG_PRESS)?.let { return it }
        return if (node.longPress()) {
            ControlResult(true, "دوست ضغطة طويلة على «${query}».")
        } else {
            ControlResult(false, "مش عارف أدوس ضغطة طويلة على «$query».")
        }
    }

    fun typeText(value: String, into: String? = null, contact: String? = null): ControlResult {
        blocked()?.let { return it }
        val node = if (!into.isNullOrBlank()) driver.findNode(into) else driver.focusedNode()
        if (node == null) {
            return ControlResult(false, if (into.isNullOrBlank()) "مفيش خانة مفتوحة أكتب فيها." else "مش لاقي خانة «$into».")
        }
        if (!node.editable) return ControlResult(false, "العنصر ده مش خانة كتابة.")
        check(node, ControlAction.TYPE, contact = contact)?.let { return it }
        return if (node.setText(value)) {
            ControlResult(true, "كتبت: $value")
        } else {
            ControlResult(false, "مش عارف أكتب في الخانة دي.")
        }
    }

    fun scroll(forward: Boolean = true): ControlResult {
        blocked()?.let { return it }
        val node = driver.focusedNode() ?: driver.findNode("")
        val ok = if (forward) {
            node?.scrollForward() ?: false
        } else {
            node?.scrollBackward() ?: false
        }
        return if (ok) ControlResult(true, "عملت تمرير.") else ControlResult(false, "مفيش حاجة تتمرر هنا.")
    }

    fun navigate(where: String): ControlResult {
        blocked()?.let { return it }
        val name = when (where.lowercase()) {
            "back", "رجوع" -> "back"
            "home", "الرئيسية" -> "home"
            "recents", "المفتوحة" -> "recents"
            else -> return ControlResult(false, "أمر تنقل مش معروف: $where")
        }
        return if (driver.globalAction(name)) ControlResult(true, "تم: $name") else ControlResult(false, "مش قادر أعمل $name")
    }

    fun launchApp(packageName: String, label: String = ""): ControlResult {
        blocked()?.let { return it }
        val req = ActionRequest(
            packageName = packageName,
            action = ControlAction.LAUNCH_APP,
            appLabel = label
        )
        when (val d = Policy.check(exclusions(), req)) {
            is Policy.Decision.Deny -> return ControlResult(false, d.reason, denied = true)
            is Policy.Decision.Allow -> Unit
        }
        return if (driver.launchApp(packageName)) {
            ControlResult(true, "فتحت ${label.ifBlank { packageName }}")
        } else {
            ControlResult(false, "مش قادر أفتح ${label.ifBlank { packageName }}")
        }
    }
}
