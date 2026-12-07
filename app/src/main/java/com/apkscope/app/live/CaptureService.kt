package com.apkscope.app.live

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.apkscope.app.analysis.LiveEvent

/**
 * Local-only live capture for the app the user selects: screen changes and taps.
 * Typed text and password fields are never recorded.
 */
class CaptureService : AccessibilityService() {

    private var lastScreen = ""
    private val handler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        LiveStore.serviceConnected = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        LiveStore.serviceConnected = false
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || !LiveStore.capturing) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return
        val target = LiveStore.targetPackage
        if (target.isNotBlank() && pkg != target) return

        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val cls = e.className?.toString() ?: return
                lastScreen = cls
                add("SCREEN", cls, "opened")
                handler.postDelayed({ snapshot(cls) }, 700)
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> add("TAP", lastScreen, describe(e.source))
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> add("LONG-TAP", lastScreen, describe(e.source))
        }
    }

    private fun add(kind: String, screen: String, target: String) {
        val list = LiveStore.events
        if (list.size >= 1500) list.removeAt(0)
        list.add(LiveEvent(System.currentTimeMillis(), kind, screen, target))
    }

    private fun describe(n: AccessibilityNodeInfo?): String {
        if (n == null) return "(unknown view)"
        val cls = n.className?.toString()?.substringAfterLast('.') ?: "View"
        val id = n.viewIdResourceName?.substringAfter(":id/") ?: ""
        val text = when {
            n.isPassword -> "•••"
            n.isEditable -> n.hintText?.toString() ?: ""
            else -> n.text?.toString() ?: n.contentDescription?.toString() ?: childText(n, 0) ?: ""
        }
        val sb = StringBuilder(cls)
        if (id.isNotBlank()) sb.append(" #").append(id)
        if (text.isNotBlank()) sb.append(" “").append(text.take(80)).append('”')
        return sb.toString()
    }

    private fun childText(n: AccessibilityNodeInfo, depth: Int): String? {
        if (depth > 2) return null
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            if (!c.isEditable && !c.isPassword) {
                val t = c.text?.toString() ?: c.contentDescription?.toString()
                if (!t.isNullOrBlank()) return t
            }
            val deeper = childText(c, depth + 1)
            if (deeper != null) return deeper
        }
        return null
    }

    private fun snapshot(screen: String) {
        val root = rootInActiveWindow ?: return
        if (LiveStore.targetPackage.isNotBlank() && root.packageName?.toString() != LiveStore.targetPackage) return
        val out = LinkedHashSet<String>()
        var budget = 500
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (budget-- <= 0 || depth > 25 || out.size >= 200) return
            if (n.isVisibleToUser && (n.isClickable || n.isEditable || n.isCheckable)) {
                out.add(describe(n) + if (n.isClickable) " [click]" else "")
            }
            for (i in 0 until n.childCount) {
                val c = n.getChild(i) ?: continue
                walk(c, depth + 1)
            }
        }
        walk(root, 0)
        if (out.isNotEmpty()) LiveStore.screens[screen] = out.toList()
    }
}
