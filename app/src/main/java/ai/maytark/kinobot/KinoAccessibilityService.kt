package ai.maytark.kinobot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * The «تحكم كامل» service. It can read the view tree, tap, long-press, type, scroll and
 * navigate — the things an AccessibilityService can really do, including inside banking apps.
 *
 * It does not decide anything. Every action goes through [ControlEngine], which asks [Policy]
 * first and refuses before the node is touched. This class only carries out what the engine
 * already allowed.
 */
class KinoAccessibilityService : AccessibilityService(), ControlDriver {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        connected = true
        runCatching { ControlStatus.refresh(this) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Nothing is recorded here. The service reads the tree only when an action asks for it.
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        connected = false
        runCatching { ControlStatus.refresh(this) }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        connected = false
        runCatching { ControlStatus.refresh(this) }
        super.onDestroy()
    }

    // ------------------------------------------------------------- driver

    override fun ready(): Boolean = instance != null && rootInActiveWindow != null

    override fun activePackage(): String? = rootInActiveWindow?.packageName?.toString()

    override fun activeLabel(): String {
        val pkg = activePackage() ?: return ""
        return try {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (t: Throwable) {
            pkg
        }
    }

    override fun findNode(query: String): ControlNode? {
        val root = rootInActiveWindow ?: return null
        val needle = LocalIntents.normalize(query)
        val matches = ArrayList<InfoNode>()
        walk(root) { info ->
            if (matches.size < 40) {
                val text = info.text?.toString().orEmpty()
                val desc = info.contentDescription?.toString().orEmpty()
                val hay = LocalIntents.normalize("$text $desc")
                if (needle.isBlank()) {
                    if (info.isScrollable) matches.add(InfoNode(info, this))
                } else if (hay.contains(needle) && (info.isVisibleToUser || info.isClickable)) {
                    matches.add(InfoNode(info, this))
                }
            }
        }
        return matches.firstOrNull { it.editable }
            ?: matches.firstOrNull { it.info.isClickable }
            ?: matches.firstOrNull()
    }

    override fun focusedNode(): ControlNode? {
        val root = rootInActiveWindow ?: return null
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null) return InfoNode(focused, this)
        var editable: InfoNode? = null
        walk(root) { info ->
            if (editable == null && info.isEditable) editable = InfoNode(info, this)
        }
        return editable
    }

    override fun globalAction(name: String): Boolean {
        val id = when (name) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        return performGlobalAction(id)
    }

    override fun hierarchy(): String {
        val root = rootInActiveWindow ?: return ""
        val sb = StringBuilder()
        walk(root) { info ->
            if (sb.length < 6000) {
                val text = info.text?.toString()?.trim().orEmpty()
                val desc = info.contentDescription?.toString()?.trim().orEmpty()
                val label = when {
                    text.isNotBlank() && desc.isNotBlank() -> "$text ($desc)"
                    text.isNotBlank() -> text
                    desc.isNotBlank() -> desc
                    else -> ""
                }
                if (label.isNotBlank()) {
                    val kind = when {
                        info.isEditable -> "[خانة] "
                        info.isClickable -> "[زرار] "
                        info.isScrollable -> "[قايمة] "
                        else -> ""
                    }
                    sb.append(kind).append(label).append('\n')
                }
            }
        }
        return sb.toString().trim()
    }

    override fun launchApp(packageName: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** A tap at absolute screen coordinates, for the agent loop. */
    fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** A swipe between two absolute points, for the agent loop. */
    fun swipeAt(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 260))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun tapCenter(info: AccessibilityNodeInfo): Boolean {
        val bounds = Rect()
        info.getBoundsInScreen(bounds)
        if (bounds.width() <= 0 || bounds.height() <= 0) return false
        val path = Path().apply { moveTo(bounds.exactCenterX(), bounds.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun walk(root: AccessibilityNodeInfo, visit: (AccessibilityNodeInfo) -> Unit) {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var guard = 0
        while (queue.isNotEmpty() && guard < 400) {
            guard++
            val node = queue.removeFirst()
            visit(node)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        // Windows beyond the active one (dialogs, keyboards) are read when they hold focus.
        for (window in windows.orEmpty()) {
            if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION) continue
            window.root?.let { queue.add(it) }
        }
        while (queue.isNotEmpty() && guard < 600) {
            guard++
            val node = queue.removeFirst()
            visit(node)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
    }

    private class InfoNode(val info: AccessibilityNodeInfo, private val svc: KinoAccessibilityService) : ControlNode {
        override val text: String get() = info.text?.toString().orEmpty()
        override val description: String get() = info.contentDescription?.toString().orEmpty()
        override val packageName: String get() = info.packageName?.toString().orEmpty()
        override val editable: Boolean
            get() = info.isEditable || (info.className?.toString()?.contains("EditText") == true)

        override fun tap(): Boolean =
            info.performAction(AccessibilityNodeInfo.ACTION_CLICK) || svc.tapCenter(info)

        override fun longPress(): Boolean =
            info.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) || svc.tapCenter(info)

        override fun setText(value: String): Boolean {
            info.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
            if (info.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
            return try {
                val cm = svc.getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("kino", value))
                info.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            } catch (t: Throwable) {
                false
            }
        }

        override fun scrollForward(): Boolean = info.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)

        override fun scrollBackward(): Boolean = info.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
    }

    companion object {
        @Volatile
        var instance: KinoAccessibilityService? = null
            private set

        @Volatile
        var connected: Boolean = false
            private set

        /** The engine the tools use; null when the service is not connected. */
        fun engine(context: android.content.Context): ControlEngine? {
            val svc = instance ?: return null
            val store = ControlStore.get(context)
            return ControlEngine(
                driver = svc,
                exclusions = { store.exclusions },
                enabled = { store.masterEnabled && !store.killed }
            )
        }
    }
}
