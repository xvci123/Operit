package com.ai.assistance.operit.core.plugins.node

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import com.ai.assistance.operit.util.AppLogger
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Hermes 引擎：在主 App 里把真正的 DSHA 跑起来。
 *
 * 这一套是从探针（nodeprobe）里验证通过的实现搬过来的，和之前那套
 * "在进程内加载 libnode 18" 完全不同：
 *  - Node 是**外部进程**（Termux 的 Node 26 可执行文件），不是 JNI 加载
 *  - DSHA 是 npm 包解压后跑它自己的 bin.js
 *  - 一切安卓差异都在打包阶段打过补丁（flock / 硬链接 / bash 路径）
 *
 * 纪律：任何失败只写日志与状态文件，绝不抛到 App 主流程。
 */
object HermesEngine {

    private const val TAG = "HermesEngine"
    private const val PROFILE = "hermes"
    private const val SESSION_TIMEOUT_MS = 90_000L

    private val log = StringBuilder()

    @Volatile
    private var booted = false

    @Volatile
    private var process: Process? = null

    fun statusText(): String = synchronized(log) { log.toString() }

    fun isRunning(): Boolean = process?.isAlive == true

    /** 一次性启动；重复调用无副作用。 */
    fun boot(context: Context) {
        if (booted) return
        booted = true
        val app = context.applicationContext
        try {
            note(app, "== 引擎启动 ==")
            val libDir = prepareLibs(app)
            extractDsh(app) { s -> note(app, s) }
            ensureProfile(app)
            runSession(app, libDir)
        } catch (t: Throwable) {
            note(app, "引擎异常：" + t.javaClass.simpleName + " / " + (t.message ?: ""))
            AppLogger.e(TAG, "引擎异常", t)
        }
    }

    // ---------------- 环境准备 ----------------

    /**
     * 依赖库：只存唯一真实文件，其余名字在运行时建软链接。
     * （安装包塞不进软链接，ICU 那个 33MB 的数据曾经被存了三遍）
     */
    private fun prepareLibs(context: Context): File {
        val dst = File(context.filesDir, "hermes/lib").apply { mkdirs() }
        val names = context.assets.list("termux/lib").orEmpty().filter { it != "links.txt" }
        var copied = 0
        names.forEach { n ->
            val out = File(dst, n)
            if (!out.exists() || out.length() == 0L) {
                context.assets.open("termux/lib/$n").use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                copied++
            }
        }
        var links = 0
        try {
            val man = File(dst, "links.txt")
            if (!man.exists()) {
                context.assets.open("termux/lib/links.txt").use { i -> man.outputStream().use { o -> i.copyTo(o) } }
            }
            man.forEachLine { line ->
                val p = line.split('\t')
                if (p.size == 2) {
                    val link = File(dst, p[0])
                    val target = File(dst, p[1])
                    if (target.exists() && !link.exists()) {
                        try {
                            java.nio.file.Files.createSymbolicLink(link.toPath(), target.toPath())
                            links++
                        } catch (_: Throwable) {
                            runCatching { target.copyTo(link, overwrite = true) }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            note(context, "软链接失败：" + t.javaClass.simpleName)
        }
        // 根证书：安卓的根证书库 Node/OpenSSL 读不到，必须自备
        try {
            val ca = File(context.filesDir, "hermes/cacert.pem")
            if (!ca.exists() || ca.length() < 1000) {
                context.assets.open("termux/cacert.pem").use { i -> ca.outputStream().use { o -> i.copyTo(o) } }
            }
        } catch (t: Throwable) {
            note(context, "CA 证书缺失：" + t.javaClass.simpleName)
        }
        note(context, "依赖库 $names.size 个（新解 $copied，软链接 $links）")
        return dst
    }

    /** 解压 DSHA 核心包（带版本戳，换包才会重解）。 */
    private fun extractDsh(context: Context, onLog: (String) -> Unit) {
        val dst = File(context.filesDir, "hermes/dsh")
        val stamp = File(context.filesDir, "hermes/dsh.stamp")
        val want = try {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        } catch (t: Throwable) {
            "0"
        }
        val marker = File(dst, "dsh/lib/bin.js")
        if (marker.exists() && stamp.exists() && stamp.readText().trim() == want) {
            onLog("DSHA 已解开（同版本，跳过）")
            return
        }
        dst.deleteRecursively()
        dst.mkdirs()
        val t0 = System.currentTimeMillis()
        context.assets.open("dsh/dsh-core.zip").use { input ->
            ZipInputStream(input.buffered()).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    val out = File(dst, e.name)
                    if (e.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { o -> zis.copyTo(o) }
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
        }
        stamp.writeText(want)
        onLog("解压 DSHA 核心包耗时 " + ((System.currentTimeMillis() - t0) / 1000) + " 秒")
    }

    /** dsh profile：与上游 sdk 预设一致（base 完整工具集 + sdk-app 的 JSON-RPC 外壳）。 */
    private fun ensureProfile(context: Context) {
        val prof = File(File(context.filesDir, "hermes/dsh-home"), "profiles/$PROFILE")
        prof.mkdirs()
        File(prof, "package.json").writeText(
            """{"name":"dsh-profile-$PROFILE","private":true,"dependencies":{},""" +
                """"dsh":{"profile":{"bundles":["@deepseek-ai/dsh-base","@deepseek-ai/dsh-sdk-app"]}}}"""
        )
        File(prof, "cordis.yml").writeText("[]\n")
        File(prof, "cordis.patch.yml").writeText("[]\n")
        File(prof, "node_modules").mkdirs()
    }

    /** 密钥：先用开发期的明文文件，正式版要换成 Keystore。 */
    private fun apiKey(context: Context): String {
        val cands = ArrayList<File>()
        context.getExternalFilesDir(null)?.let { cands.add(File(it, "hermes-key.txt")) }
        cands.add(File(context.filesDir, "hermes-key.txt"))
        for (f in cands) {
            try {
                if (!f.exists()) continue
                val k = f.readText().trim().lines().firstOrNull().orEmpty().trim()
                if (k.isNotEmpty()) return k
            } catch (_: Throwable) {
            }
        }
        return "sk-placeholder"
    }

    private fun applyEnv(pb: ProcessBuilder, libDir: File, context: Context) {
        val env = pb.environment()
        env["LD_LIBRARY_PATH"] = libDir.absolutePath + ":" + context.applicationInfo.nativeLibraryDir
        val ca = File(context.filesDir, "hermes/cacert.pem")
        if (ca.exists()) {
            env["SSL_CERT_FILE"] = ca.absolutePath
            env["NODE_EXTRA_CA_CERTS"] = ca.absolutePath
        }
        // DSHA 的 bash 工具在打包阶段已改成读 DSH_SHELL；安卓上直接用系统 sh
        env["DSH_SHELL"] = "/system/bin/sh"
        env["PATH"] = "/system/bin:/system/xbin"
        // Termux 版 node 把临时目录编译成了 com.termux 路径，必须改指
        val tmp = File(context.filesDir, "hermes/tmp").apply { mkdirs() }
        env["TMPDIR"] = tmp.absolutePath
        env["TMP"] = tmp.absolutePath
        env["TEMP"] = tmp.absolutePath
        env["HOME"] = context.filesDir.absolutePath
        env["DSH_HOME"] = File(context.filesDir, "hermes/dsh-home").absolutePath
        env["DSH_PERMISSION_MODE"] = "danger-full-access"
    }

    // ---------------- 跑会话 ----------------

    private fun runSession(context: Context, libDir: File) {
        val exe = File(context.applicationInfo.nativeLibraryDir, "libnodebin.so")
        if (!exe.exists()) {
            note(context, "找不到 node 可执行文件：" + exe.absolutePath)
            return
        }
        val root = File(context.filesDir, "hermes/dsh")
        val bin = File(root, "dsh/lib/bin.js")
        val work = File(context.filesDir, "hermes/workspace").apply { mkdirs() }
        ensureProfile(context)

        val key = apiKey(context)
        note(context, "密钥：" + if (key.startsWith("sk-") && key != "sk-placeholder") "已读到" else "占位符（无法真正对话）")

        val pb = ProcessBuilder(exe.absolutePath, "--expose-internals", bin.absolutePath, "--profile", PROFILE)
        pb.directory(root)
        applyEnv(pb, libDir, context)
        pb.environment()["DEEPSEEK_API_KEY"] = key
        pb.redirectErrorStream(true)
        val proc = pb.start()
        process = proc
        val writer = proc.outputStream.bufferedWriter()
        val reader = proc.inputStream.bufferedReader()
        fun send(line: String) {
            writer.write(line + "\n")
            writer.flush()
        }

        val sid = "hermes-" + System.currentTimeMillis()
        send(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"provider":"deepseek-official",""" +
                """"model":"deepseek-v4-flash","cwd":"${work.absolutePath}","sessionId":"$sid"}}"""
        )

        val deadline = System.currentTimeMillis() + SESSION_TIMEOUT_MS
        var gotInit = false
        val reply = StringBuilder()
        var toolCalls = 0
        while (System.currentTimeMillis() < deadline) {
            val line = reader.readLine() ?: run {
                note(context, "引擎 stdout 结束")
                return
            }
            if (line.isBlank()) continue
            if (!gotInit && line.contains("\"id\":1")) {
                gotInit = true
                note(context, "握手成功")
                send(
                    """{"jsonrpc":"2.0","id":2,"method":"session/prompt","params":{"sessionId":"$sid",""" +
                        """"contentBlocks":[{"type":"text","text":"用一句话说明你现在的运行环境（操作系统、能不能执行命令）。"}]}}"""
                )
            }
            if (line.contains("\"type\":\"tool/call\"")) toolCalls++
            if (line.contains("assistant/message") || line.contains("assistant/attempt")) {
                var i = line.indexOf("\"text\":\"")
                while (i >= 0) {
                    var j = i + 8
                    val sb = StringBuilder()
                    while (j < line.length) {
                        val c = line[j]
                        if (c == '\\') {
                            val n = line.getOrNull(j + 1)
                            when (n) {
                                'n' -> { sb.append('\n'); j += 2; continue }
                                '"', '\\', '/' -> { sb.append(n); j += 2; continue }
                                else -> { j += 2; continue }
                            }
                        }
                        if (c == '"') break
                        sb.append(c)
                        j++
                    }
                    reply.append(sb)
                    i = line.indexOf("\"text\":\"", j)
                }
            }
            if (line.contains("\"id\":2") || line.contains("turn/end")) {
                // 拿到回答就收工，但**不杀进程**：引擎要常驻
                break
            }
        }
        val text = reply.toString().trim()
        note(
            context,
            "会话完成：工具调用 $toolCalls 次；回答=" + (if (text.isEmpty()) "（空，可能是密钥问题）" else text.take(400))
        )
        note(context, "引擎进程存活=" + proc.isAlive + "（常驻中）")
        synchronized(log) { writeStatus(context) }
    }

    // ---------------- 状态落盘（方便外部排查） ----------------

    fun note(context: Context, line: String) {
        AppLogger.i(TAG, line)
        synchronized(log) {
            log.append(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())).append("  ").append(line).append('\n')
            writeStatus(context)
        }
    }

    private fun writeStatus(context: Context) {
        val text = statusText()
        runCatching {
            File(context.filesDir, "hermes-status.txt").writeText(text)
        }
        runCatching {
            context.getExternalFilesDir(null)?.let { File(it, "hermes-status.txt").writeText(text) }
        }
        runCatching {
            val name = "hermes-status.txt"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/919191978")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }
        }
    }
}
