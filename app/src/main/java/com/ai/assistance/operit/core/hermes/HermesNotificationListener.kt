package com.ai.assistance.operit.core.hermes

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.ai.assistance.operit.util.AppLogger

/**
 * 读通知栏。需要用户在系统设置里给通知使用权。
 */
class HermesNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        AppLogger.i(TAG, "通知监听已连接")
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn?.notification ?: return
        val title = n.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = n.extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
        val pkg = sbn.packageName.orEmpty()
        val key = pkg + "|" + title + "|" + text
        if (key.isBlank()) return
        synchronized(seen) {
            if (seen.any { it.startsWith(pkg + "|" + title) }) return
            seen.add(key)
            while (seen.size > 60) seen.removeAt(0)
        }
    }

    companion object {
        private const val TAG = "HermesNotify"

        @Volatile
        private var instance: HermesNotificationListener? = null

        private val seen = mutableListOf<String>()

        fun isReady(): Boolean = instance != null

        fun recent(limit: Int): List<String> {
            val svc = instance ?: return emptyList()
            val out = mutableListOf<String>()
            runCatching {
                svc.activeNotifications?.forEach { sbn ->
                    val n = sbn.notification ?: return@forEach
                    val title = n.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
                    val text = n.extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
                    if (title.isEmpty() && text.isEmpty()) return@forEach
                    out.add(sbn.packageName + "  「" + title + "」 " + text)
                }
            }
            return out.take(limit)
        }
    }
}
