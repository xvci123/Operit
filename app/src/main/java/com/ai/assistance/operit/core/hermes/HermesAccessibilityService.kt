package com.ai.assistance.operit.core.hermes

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.ai.assistance.operit.util.AppLogger
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Hermes 自己的无障碍服务。
 * 不依赖任何配套应用，读屏、点按、滑动、截图都在进程内完成。
 */
class HermesAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        runCatching {
            serviceInfo = serviceInfo.apply {
                eventTypes = AccessibilityEvent.TYPES_ALL_MASK
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
                flags = flags or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
                notificationTimeout = 100
            }
        }
        AppLogger.i(TAG, "无障碍服务已连接")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {
        AppLogger.i(TAG, "无障碍服务被打断")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrEmpty()) lastPackage = pkg
        val cls = event?.className?.toString()
        if (!cls.isNullOrEmpty() && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            lastActivity = cls
        }
    }

    companion object {
        private const val TAG = "HermesA11y"

        @Volatile
        private var instance: HermesAccessibilityService? = null

        @Volatile
        private var lastPackage: String = ""

        @Volatile
        private var lastActivity: String = ""

        fun isReady(): Boolean = instance != null

        fun currentPackage(): String = lastPackage

        fun currentActivity(): String = lastActivity

        /** 把当前屏幕的控件树整理成可读文本。 */
        fun dumpScreen(): String {
            val svc = instance ?: return ""
            val root = svc.rootInActiveWindow ?: return ""
            val sb = StringBuilder()
            val rect = Rect()
            try {
                walk(root, sb, 0, rect)
            } finally {
                runCatching { root.recycle() }
            }
            return sb.toString()
        }

        private fun walk(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int, rect: Rect) {
            if (node == null || depth > 40) return
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val id = node.viewIdResourceName.orEmpty()
            val clickable = node.isClickable
            val editable = node.isEditable
            val scrollable = node.isScrollable
            val checkable = node.isCheckable
            val checked = node.isChecked

            val meaningful = text.isNotEmpty() || desc.isNotEmpty() || clickable || editable || scrollable
            if (meaningful) {
                node.getBoundsInScreen(rect)
                val cx = rect.centerX()
                val cy = rect.centerY()
                val indent = "  ".repeat(minOf(depth, 8))
                sb.append(indent)
                if (text.isNotEmpty()) sb.append("\"").append(text).append("\"")
                if (desc.isNotEmpty()) {
                    if (text.isNotEmpty()) sb.append(" ")
                    sb.append("[").append(desc).append("]")
                }
                if (text.isEmpty() && desc.isEmpty()) {
                    sb.append(if (editable) "输入框" else if (scrollable) "列表" else "按钮")
                }
                val tags = mutableListOf<String>()
                if (clickable) tags.add("可点击")
                if (editable) tags.add("可输入")
                if (scrollable) tags.add("可滚动")
                if (checkable) tags.add(if (checked) "已勾选" else "未勾选")
                if (id.isNotEmpty()) tags.add(id.substringAfterLast('/'))
                if (tags.isNotEmpty()) sb.append("  (").append(tags.joinToString(" ")).append(")")
                sb.append("  坐标=(").append(cx).append(",").append(cy).append(")")
                sb.append('\n')
            }

            val count = node.childCount
            for (i in 0 until count) {
                val child = node.getChild(i) ?: continue
                try {
                    walk(child, sb, if (meaningful) depth + 1 else depth, rect)
                } finally {
                    runCatching { child.recycle() }
                }
            }
        }

        fun click(x: Int, y: Int): Boolean {
            val svc = instance ?: return false
            return gesture(svc, x, y, x, y, 60L)
        }

        fun longPress(x: Int, y: Int): Boolean {
            val svc = instance ?: return false
            return gesture(svc, x, y, x, y, 700L)
        }

        fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, duration: Long): Boolean {
            val svc = instance ?: return false
            return gesture(svc, x1, y1, x2, y2, duration.coerceIn(50L, 3000L))
        }

        private fun gesture(
            svc: HermesAccessibilityService,
            x1: Int,
            y1: Int,
            x2: Int,
            y2: Int,
            duration: Long
        ): Boolean {
            val path = Path().apply {
                moveTo(x1.toFloat(), y1.toFloat())
                if (x1 != x2 || y1 != y2) lineTo(x2.toFloat(), y2.toFloat())
            }
            val desc = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
                .build()
            return svc.dispatchGesture(desc, null, null)
        }

        fun globalAction(actionId: Int): Boolean {
            val svc = instance ?: return false
            return svc.performGlobalAction(actionId)
        }

        /** 往当前焦点输入框里打字。 */
        fun typeText(text: String): Boolean {
            val svc = instance ?: return false
            val root = svc.rootInActiveWindow ?: return false
            try {
                val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
                try {
                    return focus.performAction(
                        AccessibilityNodeInfo.ACTION_SET_TEXT,
                        android.os.Bundle().apply {
                            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                        }
                    )
                } finally {
                    runCatching { focus.recycle() }
                }
            } finally {
                runCatching { root.recycle() }
            }
        }

        fun screenshot(path: String): Boolean {
            val svc = instance ?: return false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
            val holder = AtomicReference<android.graphics.Bitmap?>(null)
            val done = java.util.concurrent.CountDownLatch(1)
            svc.takeScreenshot(
                android.view.Display.DEFAULT_DISPLAY,
                { runnable -> runnable.run() },
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        runCatching {
                            val hb = result.hardwareBuffer
                            val cs = result.colorSpace
                            val soft = android.graphics.Bitmap.wrapHardwareBuffer(hb, cs)
                                ?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                            runCatching { hb.close() }
                            holder.set(soft)
                        }
                        done.countDown()
                    }

                    override fun onFailure(errorCode: Int) {
                        AppLogger.w(TAG, "截图失败 code=$errorCode")
                        done.countDown()
                    }
                }
            )
            if (!done.await(5, java.util.concurrent.TimeUnit.SECONDS)) return false
            val bmp = holder.get() ?: return false
            val saved = runCatching {
                val out = File(path)
                out.parentFile?.mkdirs()
                FileOutputStream(out).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                true
            }.getOrDefault(false)
            runCatching { bmp.recycle() }
            return saved
        }
    }
}
