package com.ai.assistance.operit.core.plugins.node

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.ai.assistance.operit.core.tools.system.AndroidPermissionLevel
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.data.preferences.androidPermissionPreferences
import com.ai.assistance.operit.util.AppLogger
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream

object HermesEngine {

    private const val TAG = "HermesEngine"
    private const val PROFILE = "hermes"
    private const val INIT_TIMEOUT_MS = 60_000L
    private const val KEY_WAIT_STEP_MS = 2_000L
    private const val KEY_WAIT_TOTAL_MS = 60_000L
    private const val PLACEHOLDER_KEY = "sk-placeholder"
    const val STREAM_PORT = 8789
    const val WEB_PORT = 8787
    private const val WEB_TIMEOUT_MS = 120_000L

    private val log = StringBuilder()

    @Volatile
    private var booted = false

    @Volatile
    private var process: Process? = null

    private var bridge: HermesMcpBridge? = null

    private var bridgePort: Int = -1

    private var streamPort: Int = -1

    @Volatile
    private var webUrl: String = ""

    fun webUi(): String = webUrl

    private var statusUri: Uri? = null

    private val bootStamp = SimpleDateFormat("MMdd-HHmmss", Locale.US).format(Date())

    fun statusText(): String = synchronized(log) { log.toString() }

    fun isRunning(): Boolean = process?.isAlive == true

    /**
     * 重启引擎，让插件开关和配置改动生效。
     * 旧进程先杀掉，等它真的退出再重新 boot。
     */
    fun restart(context: Context) {
        val app = context.applicationContext
        Thread({
            runCatching {
                note(app, "== 重启引擎 ==")
                process?.destroy()
                var n = 0
                while (process?.isAlive == true && n < 50) {
                    Thread.sleep(100)
                    n++
                }
                if (process?.isAlive == true) process?.destroyForcibly()
                runCatching { HermesSessionClient.detach() }
                process = null
                booted = false
                Thread.sleep(300)
                boot(app)
            }.onFailure { note(app, "重启失败：" + it.javaClass.simpleName) }
        }, "hermes-engine-restart").start()
    }

    fun boot(context: Context) {
        if (booted) return
        booted = true
        val app = context.applicationContext
        try {
            note(app, "== 引擎启动 ==")
            webUrl = ""
            HermesConfig.ensureTemplate(app)
            applyAndroidPermission(app)
            val libDir = prepareLibs(app)
            extractDsh(app) { s -> note(app, s) }
            applyOverlay(app)
            bridge = HermesMcpBridge(app, HermesMcpBridge.PORT)
            bridgePort = bridge?.start() ?: -1
            note(app, "MCP 端口 " + bridgePort)
            ensureProfile(app)
            // 密钥不再拦住启动：没有密钥也要把引擎拉起来，
            // 界面先出来，用户在设置里填完就能说话。
            val key = apiKey(app)
            if (!usableKey(key)) {
                note(app, "还没有密钥，引擎照常启动（到设置里填好就能对话）")
            }
            runSession(app, libDir, key)
        } catch (t: Throwable) {
            note(app, "引擎异常：" + t.javaClass.simpleName + " / " + (t.message ?: ""))
            AppLogger.e(TAG, "引擎异常", t)
        }
    }

    /**
     * 把 config.json 里的密钥播种到 DSHA 自己的凭证文件。
     * 走凭证文件而不是环境变量：环境变量层是只读且优先级最高，
     * 会把界面上的密钥输入框压成只读。凭证文件可写，界面改完立刻生效。
     */
    private fun seedCredentials(context: Context, key: String) {
        if (!usableKey(key)) return
        val home = File(context.filesDir, "hermes/dsh-home")
        val f = File(home, ".credentials.yaml")
        runCatching {
            if (f.isFile) {
                val text = f.readText()
                if (text.contains("DEEPSEEK_API_KEY")) return@runCatching
            }
            home.mkdirs()
            f.writeText("version: 1\nrefs:\n  DEEPSEEK_API_KEY: " + key.trim() + "\n")
            note(context, "密钥已写入凭证文件（界面可改）")
        }.onFailure { note(context, "凭证文件写入失败：" + it.javaClass.simpleName) }
    }

    /** 把 config.json 里的 androidPermission 写进系统偏好，决定手机工具用哪套实现。 */
    private fun applyAndroidPermission(context: Context) {
        val want = HermesConfig.load(context).androidPermission
        if (want.isEmpty()) return
        if (!HermesConfig.validPermission(want)) return
        val level = AndroidPermissionLevel.fromString(want)
        runCatching {
            val cur = androidPermissionPreferences.getPreferredPermissionLevel()
            if (cur == level) return@runCatching
            kotlinx.coroutines.runBlocking {
                androidPermissionPreferences.savePreferredPermissionLevel(level)
            }
            note(context, "安卓权限级别设为 " + level.name)
        }.onFailure { note(context, "安卓权限级别设置失败：" + it.javaClass.simpleName) }
    }

    /**
     * 覆盖层：把 /sdcard/Download/Hermes/overlay/ 下的文件按相对路径盖到 DSHA 目录上。
     * 这样改插件、改 DSHA 自身的 JS、改配置都不用重新打包 App。
     * 支持一个 OVERRIDE.txt，里面写要删掉的相对路径。
     */
    private fun applyOverlay(context: Context) {
        val root = File(context.filesDir, "hermes/dsh")
        val dir = File(android.os.Environment.getExternalStorageDirectory(), "Download/Hermes/overlay")
        if (!dir.isDirectory) return
        var copied = 0
        var deleted = 0
        val killList = File(dir, "OVERRIDE.txt")
        if (killList.isFile) {
            runCatching {
                killList.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                    .forEach { rel ->
                        val t = File(root, rel)
                        if (t.exists() && t.deleteRecursively()) deleted++
                    }
            }
        }
        dir.walkTopDown().forEach { f ->
            if (!f.isFile) return@forEach
            val rel = f.relativeTo(dir).path
            if (rel == "OVERRIDE.txt") return@forEach
            val dst = File(root, rel)
            runCatching {
                dst.parentFile?.mkdirs()
                f.copyTo(dst, overwrite = true)
                copied++
            }
        }
        if (copied > 0 || deleted > 0) {
            note(context, "覆盖层：盖了 $copied 个文件，删了 $deleted 个")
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
                        if (e.name.endsWith("/bin/rg")) out.setExecutable(true, false)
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
        val bundles = if (HermesConfig.load(context).uiMode == "web") {
            """["@deepseek-ai/dsh-base","@deepseek-ai/dsh-web-app"]"""
        } else {
            """["@deepseek-ai/dsh-base","@deepseek-ai/dsh-sdk-app"]"""
        }
        File(prof, "package.json").writeText(
            """{"name":"dsh-profile-$PROFILE","private":true,"dependencies":{},""" +
                """"dsh":{"profile":{"bundles":$bundles}}}"""
        )
        File(prof, "cordis.yml").writeText("[]\n")
        val listen = if (bridgePort > 0) bridgePort else HermesMcpBridge.PORT
        streamPort = freePort(STREAM_PORT)
        val relay = streamPort
        File(prof, "stream-relay.mjs").writeText(readAsset(context, "hermes/stream-relay.mjs"))
        val userPlugins = installUserPlugins(context, prof)
        File(prof, "cordis.patch.yml").writeText(
            "- insert:\n" +
                "    - id: phone-tools\n" +
                "      name: '@deepseek-ai/dsh-mcp-client'\n" +
                "      config:\n" +
                "        transport: streamable-http\n" +
                "        serverName: phone\n" +
                "        url: http://127.0.0.1:" + listen + "/mcp\n" +
                "        toolCallTimeoutMs: 60000\n" +
                "    - id: stream-relay\n" +
                "      name: './stream-relay.mjs'\n" +
                "      config:\n" +
                "        port: " + relay + "\n" +
                userPlugins +
                "- id: system-prompt\n" +
                "  config:\n" +
                "    includeHarnessIdentity: true\n" +
                "    includeRuntimeContext: true\n" +
                "    personaPrefix: >-\n" +
                "      You are Hermes, an AI assistant running inside an Android app on\n" +
                "      the user's phone. You operate the phone directly when the user\n" +
                "      asks: read the screen, tap and swipe, take screenshots, launch\n" +
                "      apps, and read notifications through the phone tools. Prefer\n" +
                "      doing over explaining.\n" +
                "    personaSuffix: >-\n" +
                "      Your working directory is {{cwd}}. The device is an Android\n" +
                "      phone: /system/bin/sh, no desktop, limited memory.\n"
        )
        File(prof, "node_modules").mkdirs()
        ensureAgentsMd(context)
    }

    /**
     * 写一份全局指令（$DSH_HOME/AGENTS.md）。DSHA 启动时会自动读进上下文，
     * 相当于告诉它"你现在在一台安卓手机上"。
     */
    private fun ensureAgentsMd(context: Context) {
        val home = File(context.filesDir, "hermes/dsh-home")
        val f = File(home, "AGENTS.md")
        if (f.exists()) return
        runCatching {
            home.mkdirs()
            f.writeText(
                "# This device\n\n" +
                    "This is an **Android phone**, not a desktop. You run inside the Hermes app.\n\n" +
                    "- Shell is Android's `/system/bin/sh`: GNU tools are mostly missing, there is no apt,\n" +
                    "  and no sudo unless the user granted root.\n" +
                    "- The working directory is the app workspace. Files outside it may be unreadable.\n" +
                    "- The user reads you on a phone screen: keep answers short and avoid dumping huge output.\n\n" +
                    "## Phone tools (MCP server `phone`)\n\n" +
                    "- `get_page_info` reads the current screen: visible text plus control positions.\n" +
                    "  Always do this before tapping, because positions change between screens.\n" +
                    "- `tap(x, y)` and `swipe(x1, y1, x2, y2, duration)` act on those positions.\n" +
                    "- `capture_screenshot` saves the screen to a file.\n" +
                    "- `start_app(package_name)` and `list_installed_apps` handle apps.\n" +
                    "- `get_notifications` and `send_notification` handle the notification shade.\n\n" +
                    "Read the screen, act, then read it again to confirm the result.\n"
            )
        }
    }

    /** 把用户启用的插件复制进 profile/node_modules，并返回 patch 条目。 */
    private fun installUserPlugins(context: Context, prof: File): String {
        val all = HermesPluginStore.list(context)
        if (all.isEmpty()) return ""
        val nm = File(prof, "node_modules")
        val sb = StringBuilder()
        var ok = 0
        for (p in all) {
            if (!p.enabled) {
                runCatching { File(nm, p.name).deleteRecursively() }
                continue
            }
            val dst = File(nm, p.name)
            val copied = runCatching {
                dst.deleteRecursively()
                p.dir.copyRecursively(dst, overwrite = true)
            }.isSuccess
            if (!copied) {
                note(context, "插件 " + p.name + " 复制失败，跳过")
                continue
            }
            sb.append("    - id: user-").append(p.name).append("\n")
            sb.append("      name: '").append(p.name).append("'\n")
            ok++
        }
        note(context, if (ok > 0) "已装载 $ok 个用户插件（共 ${all.size} 个）" else "没有启用的用户插件")
        return sb.toString()
    }

    private fun readAsset(context: Context, name: String): String =
        context.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun freePort(preferred: Int): Int {
        try {
            java.net.ServerSocket(preferred).use { return it.localPort }
        } catch (_: Throwable) {
        }
        return try {
            java.net.ServerSocket(0).use { it.localPort }
        } catch (_: Throwable) {
            preferred
        }
    }

    fun streamPort(): Int = streamPort

    private fun usableKey(k: String): Boolean {
        val t = k.trim()
        if (t.length < 20) return false
        if (t == PLACEHOLDER_KEY) return false
        if (t.startsWith("sk-placeholder")) return false
        return true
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
                if (usableKey(v)) return v
            }
        }
        return ""
    }

    @Volatile
    private var keySource: String = "无"

    private fun apiKey(context: Context): String {
        val fromConfig = HermesConfig.load(context).apiKey
        if (usableKey(fromConfig)) {
            keySource = "配置文件"
            return fromConfig
        }
        // 用户在设置里改过的密钥：凭证文件优先于其它来源
        val cred = File(File(context.filesDir, "hermes/dsh-home"), ".credentials.yaml")
        if (cred.isFile) {
            runCatching {
                val text = cred.readText()
                val m = Regex("DEEPSEEK_API_KEY:\\s*(\\S+)").find(text)
                val k = m?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (usableKey(k)) {
                    keySource = "凭证文件"
                    return k
                }
            }
        }
        val cands = ArrayList<File>()
        cands.add(File(android.os.Environment.getExternalStorageDirectory(), "Download/Hermes/hermes-key.txt"))
        context.getExternalFilesDir(null)?.let { cands.add(File(it, "hermes-key.txt")) }
        cands.add(File(context.filesDir, "hermes-key.txt"))
        for (f in cands) {
            try {
                if (!f.exists()) continue
                val k = f.readText().trim().lines().firstOrNull().orEmpty().trim()
                if (usableKey(k)) {
                    keySource = "文件 " + f.parentFile?.name + "/" + f.name
                    return k
                }
            } catch (_: Throwable) {
            }
        }
        val fromOperit = operitConfig(context).first
        if (usableKey(fromOperit)) {
            keySource = "Operit 配置"
            return fromOperit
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
        val fileMode = HermesConfig.load(context).dshMode
        val base = HermesConfig.load(context).baseUrl
        if (base.isNotEmpty()) env["DEEPSEEK_BASE_URL"] = base
        env["DSH_PERMISSION_MODE"] =
            if (fileMode.isNotEmpty()) fileMode else HermesModeStore.current(context)
    }

    private fun runWebApp(
        context: Context,
        libDir: File,
        key: String,
        exe: File,
        bin: File,
        work: File
    ) {
        val port = freePort(WEB_PORT)
        val pb = ProcessBuilder(
            exe.absolutePath,
            "--expose-internals",
            bin.absolutePath,
            "--profile",
            PROFILE,
            "--host",
            "127.0.0.1",
            "--port",
            port.toString(),
            "--no-open"
        )
        pb.directory(work)
        seedCredentials(context, key)
        applyEnv(pb, libDir, context)
        pb.redirectErrorStream(true)
        val proc = pb.start()
        process = proc

        val reader = proc.inputStream.bufferedReader()
        Thread({
            try {
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.contains("dsh web:")) {
                        val url = line.substringAfter("dsh web:").trim()
                        if (url.startsWith("http")) {
                            webUrl = url
                            note(context, "界面地址就绪（端口 " + port + "）")
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }, "hermes-web-reader").start()

        val deadline = System.currentTimeMillis() + WEB_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (webUrl.isNotEmpty()) return
            if (!proc.isAlive) {
                note(context, "引擎进程退出，退出码=" + runCatching { proc.exitValue() }.getOrDefault(-1))
                return
            }
            Thread.sleep(300)
        }
        note(context, "界面启动超时（" + (WEB_TIMEOUT_MS / 1000) + " 秒）")
    }

    private fun runSession(context: Context, libDir: File, key: String) {
        val exe = File(context.applicationInfo.nativeLibraryDir, "libnodebin.so")
        if (!exe.exists()) {
            note(context, "找不到 node 可执行文件：" + exe.absolutePath)
            return
        }
        val root = File(context.filesDir, "hermes/dsh")
        val bin = File(root, "dsh/lib/bin.js")
        val work = File(context.filesDir, "hermes/workspace").apply { mkdirs() }
        ensureProfile(context)

        note(
            context,
            "密钥：" + if (usableKey(key)) "已读到（来源 " + keySource + "，长度 " + key.length + "）"
            else "读不到（来源 " + keySource + "，长度 " + key.length + "）"
        )

        if (HermesConfig.load(context).uiMode == "web") {
            runWebApp(context, libDir, key, exe, bin, work)
            return
        }

        val pb = ProcessBuilder(exe.absolutePath, "--expose-internals", bin.absolutePath, "--profile", PROFILE)
        pb.directory(root)
        seedCredentials(context, key)
        applyEnv(pb, libDir, context)
        pb.redirectErrorStream(true)
        val proc = pb.start()
        process = proc

        val reader = proc.inputStream.bufferedReader()
        val queue = java.util.concurrent.LinkedBlockingQueue<String>()
        val handOver = java.util.concurrent.atomic.AtomicBoolean(false)
        val tailLines = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val handshakeReader = Thread({
            try {
                while (!handOver.get()) {
                    val line = reader.readLine() ?: break
                    if (tailLines.size < 20) tailLines.offer(line) else {
                        tailLines.poll()
                        tailLines.offer(line)
                    }
                    if (queue.size < 4000) queue.offer(line)
                }
            } catch (_: Throwable) {
            } finally {
                if (!handOver.get()) queue.offer("__EOF__")
            }
        }, "hermes-handshake-reader")
        handshakeReader.start()

        val writer = proc.outputStream.bufferedWriter()
        fun send(line: String) {
            runCatching {
                writer.write(line)
                writer.write("\n")
                writer.flush()
            }
        }

        val initParams = org.json.JSONObject().apply {
            put("provider", "deepseek-official")
            put("model", HermesConfig.load(context).model.ifEmpty { operitConfig(context).second })
            put("cwd", work.absolutePath)
            put("sessionId", "operit-init")
        }
        send(
            org.json.JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "initialize")
                put("params", initParams)
            }.toString()
        )

        val deadline = System.currentTimeMillis() + INIT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val line = try {
                queue.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                null
            } ?: continue
            if (line == "__EOF__") {
                val code = runCatching { proc.waitFor() }.getOrDefault(-999)
                note(context, "引擎进程退出（握手阶段），退出码=" + code)
                note(context, "最后输出：\n" + tailLines.joinToString("\n").takeLast(1800))
                return
            }
            if (line.isBlank()) continue
            val obj = runCatching { org.json.JSONObject(line) }.getOrNull() ?: continue
            if (obj.optInt("id", -1) == 1) {
                if (obj.has("error")) {
                    note(context, "握手失败：" + obj.optJSONObject("error")?.optString("message").orEmpty())
                    return
                }
                note(context, "握手成功")
                handOver.set(true)
                handshakeReader.join(1500)
                HermesSessionClient.attach(proc, reader, writer)
                note(context, "会话通道已就绪（等待界面提问）")
                return
            }
        }
        note(context, "握手超时：" + (INIT_TIMEOUT_MS / 1000) + " 秒内没收到回应")
    }

    fun note(context: Context, line: String) {
        android.util.Log.i(TAG, line)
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
