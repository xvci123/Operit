package com.ai.assistance.operit.core.plugins.node

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.util.AppLogger
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream

object HermesEngine {

    private const val TAG = "HermesEngine"
    private const val PROFILE = "hermes"
    private const val SESSION_TIMEOUT_MS = 180_000L

    private val log = StringBuilder()

    @Volatile
    private var booted = false

    @Volatile
    private var process: Process? = null

    private var bridge: HermesMcpBridge? = null

    private var bridgePort: Int = -1

    private var statusUri: Uri? = null

    private val bootStamp = SimpleDateFormat("MMdd-HHmmss", Locale.US).format(Date())

    fun statusText(): String = synchronized(log) { log.toString() }

    fun isRunning(): Boolean = process?.isAlive == true

    fun boot(context: Context) {
        if (booted) return
        booted = true
        val app = context.applicationContext
        try {
            note(app, "== 引擎启动 ==")
            val libDir = prepareLibs(app)
            extractDsh(app) { s -> note(app, s) }
            bridge = HermesMcpBridge(app, HermesMcpBridge.PORT)
            bridgePort = bridge?.start() ?: -1
            note(app, "MCP 端口 " + bridgePort)
            ensureProfile(app)
            runSession(app, libDir)
        } catch (t: Throwable) {
            note(app, "引擎异常：" + t.javaClass.simpleName + " / " + (t.message ?: ""))
            AppLogger.e(TAG, "引擎异常", t)
        }
    }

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

    private fun ensureProfile(context: Context) {
        val prof = File(File(context.filesDir, "hermes/dsh-home"), "profiles/$PROFILE")
        prof.mkdirs()
        File(prof, "package.json").writeText(
            """{"name":"dsh-profile-$PROFILE","private":true,"dependencies":{},""" +
                """"dsh":{"profile":{"bundles":["@deepseek-ai/dsh-base","@deepseek-ai/dsh-sdk-app"]}}}"""
        )
        File(prof, "cordis.yml").writeText("[]\n")
        val listen = if (bridgePort > 0) bridgePort else HermesMcpBridge.PORT
        File(prof, "cordis.patch.yml").writeText(
            "- insert:\n" +
                "    - id: operit-tools\n" +
                "      name: '@deepseek-ai/dsh-mcp-client'\n" +
                "      config:\n" +
                "        transport: streamable-http\n" +
                "        serverName: operit\n" +
                "        url: http://127.0.0.1:" + listen + "/mcp\n" +
                "        toolCallTimeoutMs: 60000\n"
        )
        File(prof, "node_modules").mkdirs()
    }

    private fun operitConfig(context: Context): Pair<String, String> {
        try {
            val mgr = ModelConfigManager(context)
            val cfg = kotlinx.coroutines.runBlocking { mgr.getModelConfig(ModelConfigManager.DEFAULT_CONFIG_ID) }
            val key = cfg?.apiKey.orEmpty().trim()
            if (key.isNotEmpty()) {
                val model = cfg?.modelName.orEmpty()
                return key to modelOf(model)
            }
        } catch (_: Throwable) {
        }
        val scanned = scanDatastoreKey(context)
        return scanned to "deepseek-v4-flash"
    }

    private fun modelOf(name: String): String =
        if (name.contains("pro", ignoreCase = true)) "deepseek-v4-pro" else "deepseek-v4-flash"

    private fun scanDatastoreKey(context: Context): String {
        val dir = File(context.filesDir, "datastore")
        val files = dir.listFiles() ?: return ""
        val re = Regex("\"apiKey\"\\s*:\\s*\"([^\"]+)\"")
        for (f in files) {
            if (!f.isFile || f.length() > 4_000_000) continue
            val text = try {
                f.readBytes().toString(Charsets.UTF_8)
            } catch (_: Throwable) {
                continue
            }
            for (m in re.findAll(text)) {
                val v = m.groupValues[1].trim()
                if (v.startsWith("sk-") && v.length > 20) return v
            }
        }
        return ""
    }

    private fun apiKey(context: Context): String {
        val fromOperit = operitConfig(context).first
        if (fromOperit.isNotEmpty()) return fromOperit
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
        env["DSH_SHELL"] = "/system/bin/sh"
        env["PATH"] = "/system/bin:/system/xbin"
        val tmp = File(context.filesDir, "hermes/tmp").apply { mkdirs() }
        env["TMPDIR"] = tmp.absolutePath
        env["TMP"] = tmp.absolutePath
        env["TEMP"] = tmp.absolutePath
        env["HOME"] = context.filesDir.absolutePath
        env["DSH_HOME"] = File(context.filesDir, "hermes/dsh-home").absolutePath
        env["DSH_PERMISSION_MODE"] = "danger-full-access"
    }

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
        val queue = java.util.concurrent.LinkedBlockingQueue<String>()
        Thread({
            try {
                proc.inputStream.bufferedReader().forEachLine { line ->
                    if (queue.size < 4000) queue.offer(line)
                }
            } catch (_: Throwable) {
            } finally {
                queue.offer("__EOF__")
            }
        }, "hermes-reader").start()

        fun send(line: String) {
            writer.write(line + "\n")
            writer.flush()
        }

        val sid = "hermes-" + System.currentTimeMillis()
        send(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"provider":"deepseek-official",""" +
                """"model":"${operitConfig(context).second}","cwd":"${work.absolutePath}","sessionId":"$sid"}}"""
        )

        val deadline = System.currentTimeMillis() + SESSION_TIMEOUT_MS
        var gotInit = false
        var prompted = false
        var idle = false
        var lastEventAt = System.currentTimeMillis()
        val reply = StringBuilder()
        var toolCalls = 0
        val names = ArrayList<String>()
        val raw = StringBuilder()
        while (System.currentTimeMillis() < deadline) {
            val line = try {
                queue.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                null
            } ?: continue
            if (line == "__EOF__") {
                note(context, "引擎 stdout 结束")
                return
            }
            if (line.isBlank()) continue
            if (raw.length < 12000) raw.append(line.take(900)).append('\n')

            val obj = try {
                org.json.JSONObject(line)
            } catch (_: Throwable) {
                null
            }
            if (obj == null) continue
            val method = obj.optString("method")
            if (method.isEmpty()) {
                if (!gotInit && obj.optInt("id", -1) == 1) {
                    gotInit = true
                    note(context, "握手成功")
                    val promptJson = org.json.JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("id", 2)
                        put("method", "session/prompt")
                        put(
                            "params",
                            org.json.JSONObject().apply {
                                put("sessionId", sid)
                                put(
                                    "contentBlocks",
                                    org.json.JSONArray().put(
                                        org.json.JSONObject().apply {
                                            put("type", "text")
                                            put("text", askText())
                                        }
                                    )
                                )
                            }
                        )
                    }
                    send(promptJson.toString())
                    note(context, "提问：" + askText().take(200))
                    )
                    prompted = true
                    lastEventAt = System.currentTimeMillis()
                }
                continue
            }
            val params = obj.optJSONObject("params")
            when (method) {
                "session.event" -> {
                    lastEventAt = System.currentTimeMillis()
                    val ev = params?.optJSONObject("event")
                    if (ev != null) {
                        when (val type = ev.optString("type")) {
                            "tool/call" -> {
                                toolCalls++
                                val name = ev.optJSONObject("data")?.optString("name").orEmpty()
                                if (name.isNotEmpty()) names.add(name)
                            }

                            "assistant/message" -> collectText(ev.optJSONObject("data")?.opt("message"), reply)
                            "assistant/attempt" -> collectText(ev.optJSONObject("data")?.opt("message"), reply)
                        }
                    }
                }

                "session.status" -> {
                    lastEventAt = System.currentTimeMillis()
                    val st = params?.optString("status").orEmpty()
                    if (prompted && (st == "idle" || st == "ready")) idle = true
                }
            }
            if (prompted && idle && System.currentTimeMillis() - lastEventAt > 1200) break
            if (prompted && System.currentTimeMillis() - lastEventAt > 25000) break
        }

        val text = reply.toString().trim()
        if (!gotInit) note(context, "会话超时：" + (SESSION_TIMEOUT_MS / 1000) + " 秒内没收到握手回应")
        if (gotInit && !prompted) note(context, "已握手但没发出提问")
        if (names.isNotEmpty()) note(context, "调用链：" + names.joinToString(" -> "))
        note(
            context,
            "会话结束：工具调用 $toolCalls 次；回答=" + (if (text.isEmpty()) "（空）" else text.take(800))
        )
        note(context, "原始报文：\n" + raw)
        note(context, "引擎进程存活=" + proc.isAlive)
    }

    fun note(context: Context, line: String) {
        android.util.Log.i(TAG, line)
        AppLogger.i(TAG, line)
        synchronized(log) {
            log.append(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())).append("  ").append(line).append('\n')
            writeStatus(context)
        }
    }

    private fun askText(): String {
        val fallback = "先列出 operit 服务器提供的手机侧工具，然后挑一个只读的调用一次，把真实结果告诉我。" +
            "注意：读写文件请用你自己的 read/write 工具，不要用 operit 的文件类工具（那套依赖 Shizuku，当前不可用）。"
        val cands = listOf(
            File(android.os.Environment.getExternalStorageDirectory(), "Download/Hermes/hermes-ask.txt"),
            File("/storage/emulated/0/Download/Hermes/hermes-ask.txt")
        )
        for (f in cands) {
            try {
                if (f.isFile) {
                    val t = f.readText().trim()
                    if (t.isNotEmpty()) return t
                }
            } catch (_: Throwable) {
            }
        }
        return fallback
    }

    private fun collectText(node: Any?, out: StringBuilder) {
        when (node) {
            is org.json.JSONArray -> for (i in 0 until node.length()) collectText(node.opt(i), out)
            is org.json.JSONObject -> {
                val type = node.optString("type")
                if (type == "text" || type == "markdown") {
                    val t = node.optString("text")
                    if (t.isNotEmpty()) out.append(t)
                } else if (type != "reasoning") {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k == "text") continue
                        collectText(node.opt(k), out)
                    }
                }
            }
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
        if (!com.ai.assistance.operit.BuildConfig.DEBUG) return
        runCatching {
            if (statusUri == null) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "hermes-" + bootStamp + ".txt")
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, "Download/Hermes")
                }
                statusUri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            }
            statusUri?.let { uri ->
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }
        }
    }
}
