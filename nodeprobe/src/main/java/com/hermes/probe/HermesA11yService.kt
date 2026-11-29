package com.hermes.probe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 无障碍服务：这是"手"的真正来源。
 *
 * 有了它才能做三件事：
 *   1. 读当前屏幕上有哪些文字、按钮、它们的坐标
 *   2. 在指定坐标点一下（dispatchGesture，真的会动）
 *   3. 从 A 滑到 B、按返回
 *
 * 注意：必须在系统设置 → 无障碍 里手动打开（安卓的安全设计，任何 App 都一样）。
 */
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
        // 我们只按需读取，不做常驻监听
    }

    override fun onInterrupt() {}

    /** 把当前屏幕上的文字和坐标读出来（给模型看的"屏幕内容"）。 */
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

    /** 在坐标上点一下。 */
    fun tap(x: Int, y: Int): Boolean {
        val path = Path()
        path.moveTo(x.toFloat(), y.toFloat())
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** 按返回。 */
    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    /** 从 (x1,y1) 滑到 (x2,y2)。 */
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
