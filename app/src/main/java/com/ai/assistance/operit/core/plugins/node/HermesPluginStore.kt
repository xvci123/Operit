package com.ai.assistance.operit.core.plugins.node

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 用户插件仓库。
 *
 * 插件放在 Download/Hermes/plugins/<名字>/ 下，每个目录是一个普通 npm 包：
 * 要么带 package.json（main 指向入口），要么直接放 index.mjs / index.js。
 * 引擎启动时把启用的插件装进 profile 的 node_modules 并写进 cordis.patch.yml。
 *
 * 停用状态记在 filesDir/hermes/plugins-disabled.txt，一行一个名字。
 * 这样不污染用户的插件目录，也不需要给每个插件写元数据文件。
 */
object HermesPluginStore {

    data class Plugin(
        val name: String,
        val dir: File,
        val version: String,
        val description: String,
        val author: String,
        val entry: String,
        val enabled: Boolean,
        val sizeBytes: Long
    )

    private const val DISABLED_FILE = "hermes/plugins-disabled.txt"
    private val NAME_RE = Regex("^[a-z0-9][a-z0-9._-]*$")

    fun root(): File =
        File(android.os.Environment.getExternalStorageDirectory(), "Download/Hermes/plugins")

    private fun disabledFile(context: Context) = File(context.filesDir, DISABLED_FILE)

    fun disabledNames(context: Context): Set<String> {
        val f = disabledFile(context)
        if (!f.isFile) return emptySet()
        return runCatching { f.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }
            .getOrDefault(emptySet())
    }

    private fun writeDisabled(context: Context, names: Set<String>) {
        runCatching {
            val f = disabledFile(context)
            f.parentFile?.mkdirs()
            f.writeText(names.joinToString("\n"))
        }
    }

    fun setEnabled(context: Context, name: String, enabled: Boolean) {
        val cur = disabledNames(context).toMutableSet()
        if (enabled) cur.remove(name) else cur.add(name)
        writeDisabled(context, cur)
    }

    /** 入口文件：优先 package.json 的 main，其次 index.mjs / index.js。 */
    fun entryOf(dir: File): File? {
        val manifest = File(dir, "package.json")
        if (manifest.isFile) {
            val main = runCatching { JSONObject(manifest.readText()).optString("main") }
                .getOrNull().orEmpty().ifEmpty { "index.js" }
            val f = File(dir, main)
            if (f.isFile) return f
        }
        File(dir, "index.mjs").let { if (it.isFile) return it }
        File(dir, "index.js").let { if (it.isFile) return it }
        return null
    }

    fun list(context: Context): List<Plugin> {
        val root = root()
        if (!root.isDirectory) return emptyList()
        val disabled = disabledNames(context)
        val dirs = root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }.orEmpty()
        return dirs.mapNotNull { d ->
            val name = d.name
            if (!NAME_RE.matches(name)) return@mapNotNull null
            val entry = entryOf(d) ?: return@mapNotNull null
            val manifest = File(d, "package.json")
            var version = ""
            var desc = ""
            var author = ""
            if (manifest.isFile) {
                runCatching {
                    val o = JSONObject(manifest.readText())
                    version = o.optString("version")
                    desc = o.optString("description")
                    author = o.optJSONObject("author")?.optString("name")
                        ?: o.optString("author")
                }
            }
            Plugin(
                name = name,
                dir = d,
                version = version,
                description = desc,
                author = author,
                entry = entry.name,
                enabled = name !in disabled,
                sizeBytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            )
        }.sortedBy { it.name }
    }

    /** 生成要追加进 cordis.patch.yml 的条目，只含启用的插件。 */
    fun patchEntries(context: Context): String {
        val sb = StringBuilder()
        var count = 0
        for (p in list(context)) {
            if (!p.enabled) continue
            sb.append("    - id: user-").append(p.name).append("\n")
            sb.append("      name: '").append(p.name).append("'\n")
            count++
        }
        if (count > 0) sb.insert(0, "")
        return sb.toString()
    }

    fun enabledCount(context: Context): Int = list(context).count { it.enabled }
}
