package com.ai.assistance.operit.core.plugins.node

import android.content.Context
import com.ai.assistance.operit.util.AppLogger

/**
 * Node 运行时入口（历史包袱保留这个对象名，调用点不用改）。
 *
 * 现在的实现是 [HermesEngine]：外部进程跑 Termux 的 Node 26 + 真正的 DSHA，
 * 不再是当年那套"在进程内 JNI 加载 libnode 18"的方式（安卓上跑不通，且多背 49MB）。
 *
 * 三条纪律不变：
 *  - 后台线程启动（引擎会一直阻塞地读 stdout）
 *  - 任何失败只写日志与状态文件，绝不影响 App 正常使用
 *  - 只启动一次
 */
object HermesNodeRuntime {

    private const val TAG = "HermesNode"

    @Volatile private var started = false

    fun status(): String = HermesEngine.statusText()

    fun startAsync(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        Thread({
            try {
                AppLogger.i(TAG, "准备启动 Hermes 引擎")
                HermesEngine.boot(app)
                AppLogger.i(TAG, "Hermes 引擎启动流程结束")
            } catch (t: Throwable) {
                AppLogger.e(TAG, "Hermes 引擎启动失败（已忽略，不影响 App）", t)
            }
        }, "hermes-engine").start()
    }
}
