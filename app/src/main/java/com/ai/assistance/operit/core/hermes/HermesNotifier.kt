package com.ai.assistance.operit.core.hermes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * 手机上的通知：任务跑完或者出错时提醒一下。
 * 只在 App 不在前台时弹，免得正在看着还被弹。
 */
object HermesNotifier {

    private const val CHANNEL_ID = "hermes_tasks"
    private const val NOTIFY_ID = 8900

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Hermes 任务",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "后台任务完成或出错时提醒"
            setShowBadge(true)
        }
        nm.createNotificationChannel(ch)
    }

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /** 一轮对话结束了。reason 为空表示正常完成。 */
    fun turnDone(context: Context, reason: String) {
        if (!canNotify(context)) return
        val ok = reason.isEmpty()
        val title = if (ok) "Hermes 说完了" else "Hermes 那边出错了"
        val body = if (ok) "点开看看回复" else reason
        notify(context, title, body, ok)
    }

    fun notify(context: Context, title: String, body: String, ok: Boolean = true) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pending = if (intent != null) {
            PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else null

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }

        val n = builder
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setSmallIcon(
                if (ok) android.R.drawable.stat_notify_chat
                else android.R.drawable.stat_notify_error
            )
            .setAutoCancel(true)
            .apply { if (pending != null) setContentIntent(pending) }
            .build()

        runCatching { nm.notify(NOTIFY_ID, n) }
    }

    fun clear(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFY_ID)
        }
    }
}
