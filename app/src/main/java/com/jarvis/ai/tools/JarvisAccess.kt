package com.jarvis.ai.tools

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Presses a button for you, but ONLY when JARVIS has just been asked to (for example "send this WhatsApp message").
 * It reads nothing, stores nothing and ignores every screen the rest of the time.
 */
class JarvisAccess : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (System.currentTimeMillis() > sendUntil) return
        val pkg = event?.packageName?.toString() ?: return
        if (!pkg.startsWith("com.whatsapp")) return
        val root = rootInActiveWindow ?: return
        val buttons = root.findAccessibilityNodeInfosByViewId("$pkg:id/send") +
            root.findAccessibilityNodeInfosByText("Send")
        val send = buttons.firstOrNull { it.isClickable && it.isEnabled } ?: return
        sendUntil = 0
        send.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    /** The visible text of the current screen, only when the user asks. */
    fun readScreen(): String {
        val root = rootInActiveWindow ?: return "I could not see the screen."
        val out = StringBuilder()
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || out.length > 3000 || depth > 25) return
            if (node.isVisibleToUser) {
                val t = node.text?.toString() ?: node.contentDescription?.toString()
                if (!t.isNullOrBlank()) out.append(t.trim()).append('\n')
            }
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
        }
        walk(root, 0)
        return out.toString().trim().ifEmpty { "There is no readable text on this screen." }.take(3000)
    }

    /** Clicks the first button on the current screen whose text or description matches. */
    fun press(labels: List<String>): Boolean {
        val root = rootInActiveWindow ?: return false
        for (label in labels) {
            for (node in root.findAccessibilityNodeInfosByText(label)) {
                var target: AccessibilityNodeInfo? = node
                while (target != null && !target.isClickable) target = target.parent
                if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
        }
        return false
    }

    companion object {
        @Volatile var instance: JarvisAccess? = null
        @Volatile private var sendUntil = 0L

        /** Allows one automatic press of WhatsApp's Send button during the next 30 seconds. */
        fun armSend() { sendUntil = System.currentTimeMillis() + 30_000 }

        fun enabled(context: Context): Boolean {
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(context, JarvisAccess::class.java).flattenToString()
            return list.split(':').any { it.equals(me, true) }
        }

        fun screenText(): String = instance?.readScreen() ?: "The JARVIS accessibility helper is off. Turn it on in the Settings tab."

        fun pressOnScreen(labels: List<String>): Boolean = instance?.press(labels) ?: false
    }
}
