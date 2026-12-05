package com.ai.assistance.operit.core.plugins.node

import android.content.Context
import com.ai.assistance.operit.util.AppLogger

object HermesNodeRuntime {

    private const val TAG = "HermesNode"

    @Volatile private var started = false

    fun status(): String = HermesEngine.statusText()

    fun startAsync(context: Context) {
        runCatching { HermesService.start(context) }
        if (started) return
        started = true
        val app = context.applicationContext
        Thread({
            try {
                android.util.Log.i(TAG, "准备启动 Hermes 引擎")
                AppLogger.i(TAG, "准备启动 Hermes 引擎")
                HermesEngine.boot(app)
                android.util.Log.i(TAG, "Hermes 引擎启动流程结束")
                AppLogger.i(TAG, "Hermes 引擎启动流程结束")
            } catch (t: Throwable) {
                android.util.Log.e(TAG, "Hermes 引擎启动失败", t)
                AppLogger.e(TAG, "Hermes 引擎启动失败（已忽略）", t)
            }
        }, "hermes-engine").start()
    }
}
