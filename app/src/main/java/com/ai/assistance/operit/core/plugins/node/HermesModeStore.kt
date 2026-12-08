package com.ai.assistance.operit.core.plugins.node

import android.content.Context

/**
 * DSHA 模式。
 *
 * 引擎侧对应三档沙箱权限 + 计划模式：
 *   read-only          只读：能看不能改
 *   workspace-write    工作区可写：能改工作区里的文件，碰不了系统
 *   danger-full-access 完全访问：什么都能做（默认）
 *   plan               计划模式：先出方案不动手
 *
 * 通过 DSH_PERMISSION_MODE 环境变量传给引擎，改动后要重启引擎生效。
 */
object HermesModeStore {

    private const val PREFS = "hermes_mode"
    private const val KEY_MODE = "mode"

    const val READ_ONLY = "read-only"
    const val WORKSPACE_WRITE = "workspace-write"
    const val DANGER_FULL = "danger-full-access"
    const val PLAN = "plan"

    data class Mode(
        val id: String,
        val title: String,
        val desc: String
    )

    val MODES = listOf(
        Mode(PLAN, "创造模式", "先出方案再动手，适合想清楚再改的时候"),
        Mode(READ_ONLY, "只读", "能看能查，不能改任何东西"),
        Mode(WORKSPACE_WRITE, "工作区可写", "能改工作区里的文件，碰不了系统"),
        Mode(DANGER_FULL, "完全访问", "什么都能做，包括执行命令和操控手机")
    )

    fun current(context: Context): String {
        val saved = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, DANGER_FULL)
        return if (MODES.any { it.id == saved }) saved!! else DANGER_FULL
    }

    fun set(context: Context, mode: String) {
        if (MODES.none { it.id == mode }) return
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODE, mode)
            .apply()
    }

    fun titleOf(id: String): String = MODES.firstOrNull { it.id == id }?.title ?: "完全访问"
}
