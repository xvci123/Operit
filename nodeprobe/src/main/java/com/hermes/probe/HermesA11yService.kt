package com.hermes.probe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class HermesA11yService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: HermesA11yService? = null
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {}

    fun dumpScreen(): String {
        val root = try {
            rootInActiveWindow
        } catch (t: Throwable) {
            null
        } ?: return "读不到当前界面（可能正在加载，或者当前界面不允许读取）"
        val sb = StringBuilder()
        sb.append("当前应用：").append(root.packageName).append('\n')
        sb.append("元素（文字 @ 坐标[可点]）：\n")
        try {
            walk(root, sb, 0)
        } catch (t: Throwable) {
            sb.append("读取中途出错：").append(t.javaClass.simpleName).append('\n')
        }
        if (sb.length < 80) sb.append("（这个界面上没读到可读文字）")
        return sb.toString()
    }

    private fun walk(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (node == null || sb.length > 8000) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val label = if (text.isNotEmpty()) text else desc
        val clickable = node.isClickable
        if (label.isNotEmpty() || clickable) {
            val r = Rect()
            node.getBoundsInScreen(r)
            sb.append("  ".repeat(minOf(depth, 6)))
            if (label.isNotEmpty()) {
                sb.append('"').append(label.take(60)).append('"')
            } else {
                sb.append("（无文字）")
            }
            sb.append(" @ ").append(r.centerX()).append(',').append(r.centerY())
            if (clickable) sb.append(" 可点")
            sb.append('\n')
        }
        for (i in 0 until node.childCount) {
            walk(node.getChild(i), sb, depth + 1)
        }
    }

    fun tap(x: Int, y: Int): Boolean {
        val path = Path()
        path.moveTo(x.toFloat(), y.toFloat())
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): Boolean {
        val path = Path()
        path.moveTo(x1.toFloat(), y1.toFloat())
        path.lineTo(x2.toFloat(), y2.toFloat())
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceIn(50L, 3000L)))
            .build()
        return dispatchGesture(gesture, null, null)
    }
}
