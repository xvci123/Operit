package com.ai.assistance.operit.core.plugins.node

import android.content.Context
import com.ai.assistance.operit.util.AppLogger
import org.json.JSONObject
import java.io.File

/**
 * 配置的写入侧。读用 HermesConfig，写用这里。
 * 写完会同步到私有目录，重启引擎后生效。
 */
object HermesSettingsStore {

    private const val TAG = "HermesSettings"

    fun snapshot(context: Context): JSONObject {
        val v = HermesConfig.load(context)
        return JSONObject().apply {
            put("apiKey", v.apiKey)
            put("model", v.model)
            put("androidPermission", v.androidPermission)
            put("dshMode", v.dshMode)
            put("engineAutostart", v.autostart)
            put("uiMode", v.uiMode)
            put("baseUrl", v.baseUrl)
        }
    }

    /** 返回是否写成功。 */
    fun save(context: Context, values: JSONObject): Boolean {
        val text = values.toString(2) + "\n"
        var ok = false

        runCatching {
            val own = File(context.filesDir, "hermes/config.json")
            own.parentFile?.mkdirs()
            own.writeText(text)
            ok = true
        }.onFailure { AppLogger.e(TAG, "写私有配置失败", it) }

        runCatching {
            val ext = HermesConfig.file(context)
            if (ext.parentFile?.exists() == true || ext.parentFile?.mkdirs() == true) {
                ext.writeText(text)
                ok = true
            }
        }.onFailure { AppLogger.w(TAG, "写外部配置失败（权限可能没给）", it) }

        HermesConfig.invalidate()

        if (ok) {
            val key = values.optString("apiKey").trim()
            if (key.length >= 20) runCatching { writeCredentials(context, key) }
        }
        return ok
    }

    fun setKey(context: Context, key: String): Boolean {
        val v = snapshot(context)
        v.put("apiKey", key.trim())
        return save(context, v)
    }

    fun setBaseUrl(context: Context, url: String): Boolean {
        val v = snapshot(context)
        v.put("baseUrl", url.trim())
        return save(context, v)
    }

    fun setModel(context: Context, model: String): Boolean {
        val v = snapshot(context)
        v.put("model", model.trim())
        return save(context, v)
    }

    fun setPermission(context: Context, level: String): Boolean {
        val v = snapshot(context)
        v.put("androidPermission", level)
        return save(context, v)
    }

    fun setMode(context: Context, mode: String): Boolean {
        val v = snapshot(context)
        v.put("dshMode", mode)
        return save(context, v)
    }

    /** 用户在界面填的密钥直接落到凭证文件，引擎不用重启就能读到。 */
    private fun writeCredentials(context: Context, key: String) {
        val home = File(context.filesDir, "hermes/dsh-home")
        home.mkdirs()
        File(home, ".credentials.yaml").writeText(
            "version: 1\nrefs:\n  DEEPSEEK_API_KEY: " + key.trim() + "\n"
        )
    }
}
