package com.hermes.probe

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.zip.ZipInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 把每一步直接显示在屏幕上（不依赖日志系统）。 */
class ProbeActivity : Activity() {

    private lateinit var out: TextView
    private val lines = StringBuilder()

    /** 完整原始日志（屏幕会截断，导出要走这份）。 */
    private val rawLog = StringBuilder()

    /** 只往报告里写完整原文（屏幕显示用截断版就行）。 */
    private fun rawFull(line: String) {
        if (rawLog.length < 6_000_000) rawLog.append(line).append('\n')
    }

    companion object {
        @Volatile var keepAlive: Any? = null
    }

    /** 只在本次运行内存里存在的密钥（从输入框来），不落盘、不进安装包。 */
    private var typedKey: String = ""

    private fun say(line: String, toReport: Boolean = true) {
        Log.i("PROBE", line)
        if (toReport && rawLog.length < 4_000_000) rawLog.append(line).append('\n')
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        runOnUiThread {
            lines.append(ts).append("  ").append(line).append('\n')
            out.text = lines.toString()
        }
        try {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Operit")
            if (!dir.exists()) dir.mkdirs()
            File(dir, "probe-node.log").appendText("$ts  $line\n")
        } catch (_: Throwable) {
        }
    }


    /**
     * 密钥来源（按顺序找）：
     *   1. 手机上下载目录里的 hermes-key.txt —— 换密钥不用重新编译装包
     *   2. 环境变量 HERMES_KEY
     *   3. 占位符（能验证协议，但模型会拒绝）
     */
    private fun apiKey(): String {
        if (typedKey.isNotEmpty()) {
            say("密钥：输入框（${typedKey.length} 位）")
            return typedKey
        }
        val cands = ArrayList<File>()
        try {
            cands.add(
                File(
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "919191978"),
                    "hermes-key.txt"
                )
            )
        } catch (_: Throwable) {
        }
        try {
            getExternalFilesDir(null)?.let { cands.add(File(it, "hermes-key.txt")) }
        } catch (_: Throwable) {
        }
        cands.add(File(filesDir, "hermes-key.txt"))
        for (f in cands) {
            try {
                if (!f.exists()) {
                    say("密钥文件：没有 " + f.absolutePath)
                    continue
                }
                val k = f.readText().trim().lines().firstOrNull().orEmpty().trim()
                if (k.isNotEmpty()) {
                    say("密钥：读到了 " + f.absolutePath)
                    return k
                }
            } catch (t: Throwable) {
                say("密钥文件：读不了 " + f.absolutePath + "（" + t.javaClass.simpleName + "）")
            }
        }
        val env = System.getenv("HERMES_KEY")
        if (!env.isNullOrBlank()) {
            say("密钥：环境变量")
            return env
        }
        say("密钥：占位符（只验协议，模型会拒绝）")
        return "sk-placeholder"
    }


    // ============ 手机能力（MCP 工具）第一步：不需要额外授权就能用的 ============

    private var mcp: McpServer? = null
    private val mcpPort = 8723

    private fun schemaObj(props: org.json.JSONObject, required: List<String>): org.json.JSONObject =
        org.json.JSONObject().apply {
            put("type", "object")
            put("properties", props)
            put("required", org.json.JSONArray(required))
            put("additionalProperties", false)
        }

    private fun strProp(desc: String): org.json.JSONObject =
        org.json.JSONObject().apply {
            put("type", "string")
            put("description", desc)
        }

    /** 起 MCP 服务器，把手机能力交出去。 */
    private fun startPhoneTools() {
        val tools = ArrayList<McpServer.ToolDef>()

        tools.add(
            McpServer.ToolDef(
                "device_info",
                "读取这台手机的基本信息：品牌型号、安卓版本、屏幕分辨率、可用存储、内存。",
                schemaObj(org.json.JSONObject(), emptyList())
            ) {
                val dm = resources.displayMetrics
                val act = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
                val mi = android.app.ActivityManager.MemoryInfo()
                act.getMemoryInfo(mi)
                val sf = android.os.StatFs(filesDir.absolutePath)
                val freeMb = sf.availableBytes / 1024 / 1024
                val totalMb = sf.totalBytes / 1024 / 1024
                buildString {
                    appendLine("品牌型号：${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                    appendLine("安卓版本：${android.os.Build.VERSION.RELEASE}（API ${android.os.Build.VERSION.SDK_INT}）")
                    appendLine("CPU 架构：${android.os.Build.SUPPORTED_ABIS.joinToString()}")
                    appendLine("屏幕：${dm.widthPixels}x${dm.heightPixels}，密度 ${dm.densityDpi}")
                    appendLine("可用内存：${mi.availMem / 1024 / 1024} MB / 共 ${mi.totalMem / 1024 / 1024} MB")
                    append("应用私有空间：可用 ${freeMb} MB / 共 ${totalMb} MB")
                }
            }
        )

        tools.add(
            McpServer.ToolDef(
                "list_apps",
                "列出这台手机上可以打开的应用（应用名 + 包名），最多 80 个。",
                schemaObj(org.json.JSONObject(), emptyList())
            ) {
                val pm = packageManager
                val launchable = pm.getInstalledApplications(0)
                    .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
                val sb = StringBuilder("可启动应用 ${launchable.size} 个：\n")
                launchable.take(80).forEach { ai ->
                    val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(ai.packageName)
                    sb.append("· ").append(label).append("  (").append(ai.packageName).append(")\n")
                }
                sb.toString()
            }
        )

        tools.add(
            McpServer.ToolDef(
                "launch_app",
                "打开一个应用（真的要让它出现在屏幕上）。参数 package 是包名，例如 com.tencent.mm。",
                schemaObj(org.json.JSONObject().apply { put("package", strProp("应用包名")) }, listOf("package"))
            ) { args ->
                val pkg = args.optString("package").trim()
                if (pkg.isEmpty()) {
                    "需要 package 参数"
                } else {
                    val intent = packageManager.getLaunchIntentForPackage(pkg)
                    if (intent == null) {
                        "没有这个应用，或者它没有可启动的界面：$pkg"
                    } else {
                        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        runOnUiThread { runCatching { startActivity(intent) } }
                        "已发出启动请求：$pkg"
                    }
                }
            }
        )

        tools.add(
            McpServer.ToolDef(
                "run_command",
                "在这台手机上执行一条 shell 命令（手机自带的 sh，不是电脑的 bash）。返回退出码和输出。",
                schemaObj(org.json.JSONObject().apply {
                    put("command", strProp("要执行的命令"))
                }, listOf("command"))
            ) { args ->
                val cmd = args.optString("command")
                if (cmd.isBlank()) "需要 command 参数" else runShell(cmd)
            }
        )

        tools.add(
            McpServer.ToolDef(
                "clipboard",
                "读或写手机剪贴板。action=get 读取，action=set 写入（需要 text 参数）。",
                schemaObj(org.json.JSONObject().apply {
                    put("action", strProp("get 或 set"))
                    put("text", strProp("action=set 时要写入的文字"))
                }, listOf("action"))
            ) { args ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                when (args.optString("action")) {
                    "get" -> cm.primaryClip?.getItemAt(0)?.coerceToText(this@ProbeActivity)?.toString()
                        ?: "（剪贴板是空的）"
                    "set" -> {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("hermes", args.optString("text")))
                        "已写入剪贴板"
                    }
                    else -> "action 只能是 get 或 set"
                }
            }
        )

        tools.add(
            McpServer.ToolDef(
                "notify",
                "在手机通知栏弹一条通知。",
                schemaObj(org.json.JSONObject().apply {
                    put("title", strProp("通知标题"))
                    put("text", strProp("通知内容"))
                }, listOf("title"))
            ) { args ->
                val nm = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    val ch = android.app.NotificationChannel("hermes", "Hermes", android.app.NotificationManager.IMPORTANCE_DEFAULT)
                    nm.createNotificationChannel(ch)
                }
                val n = android.app.Notification.Builder(this@ProbeActivity, "hermes")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(args.optString("title"))
                    .setContentText(args.optString("text"))
                    .build()
                nm.notify(1001, n)
                "已发出通知"
            }
        )


        tools.add(
            McpServer.ToolDef(
                "read_screen",
                "读取当前屏幕上所有可见文字、按钮和它们的坐标。想点哪里之前先用它看一眼。",
                schemaObj(org.json.JSONObject(), emptyList())
            ) {
                val a = HermesA11yService.instance
                if (a == null) {
                    "无障碍服务没开。当前系统里已启用的无障碍服务：" + enabledA11yList() +
                        "（如果这里没有 Node Probe，请到 设置 → 快捷与辅助 → 无障碍 → 已下载的服务 打开它）"
                } else {
                    a.dumpScreen()
                }
            }
        )

        tools.add(
            McpServer.ToolDef(
                "tap",
                "在屏幕坐标 (x,y) 上点一下。坐标来自 read_screen 读到的 @ 后面的两个数字。",
                schemaObj(org.json.JSONObject().apply {
                    put("x", org.json.JSONObject().put("type", "integer").put("description", "横坐标"))
                    put("y", org.json.JSONObject().put("type", "integer").put("description", "纵坐标"))
                }, listOf("x", "y"))
            ) { args ->
                val a = HermesA11yService.instance
                val x = args.optInt("x", -1)
                val y = args.optInt("y", -1)
                if (a == null) {
                    "无障碍服务没开，无法点按。"
                } else if (x < 0 || y < 0) {
                    "需要 x 和 y 两个坐标"
                } else if (a.tap(x, y)) {
                    "已在 ($x,$y) 点了一下"
                } else {
                    "点按被系统拒绝"
                }
            }
        )

        tools.add(
            McpServer.ToolDef(
                "swipe",
                "从一点滑到另一点，例如往下翻页。",
                schemaObj(org.json.JSONObject().apply {
                    put("x1", org.json.JSONObject().put("type", "integer"))
                    put("y1", org.json.JSONObject().put("type", "integer"))
                    put("x2", org.json.JSONObject().put("type", "integer"))
                    put("y2", org.json.JSONObject().put("type", "integer"))
                    put("ms", org.json.JSONObject().put("type", "integer").put("description", "滑动耗时毫秒，默认 300"))
                }, listOf("x1", "y1", "x2", "y2"))
            ) { args ->
                val a = HermesA11yService.instance
                if (a == null) {
                    "无障碍服务没开，无法滑动。"
                } else {
                    val ok = a.swipe(
                        args.optInt("x1"), args.optInt("y1"),
                        args.optInt("x2"), args.optInt("y2"),
                        args.optLong("ms", 300L)
                    )
                    if (ok) "已滑动" else "滑动被系统拒绝"
                }
            }
        )

        tools.add(
            McpServer.ToolDef(
                "press_back",
                "按一次系统的返回键。",
                schemaObj(org.json.JSONObject(), emptyList())
            ) {
                val a = HermesA11yService.instance
                if (a == null) "无障碍服务没开" else if (a.back()) "已按返回" else "返回键被系统拒绝"
            }
        )

        mcp = McpServer(mcpPort, tools) { line -> say(line) }
        mcp?.start()
    }

    /** 跑一条手机 shell 命令，带超时。 */
    private fun runShell(cmd: String): String {
        return try {
            val pb = ProcessBuilder("/system/bin/sh", "-c", cmd)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            // 关掉 stdin：否则像 pwd/id 这种命令可能一直等输入，永远不退出
            try {
                proc.outputStream.close()
            } catch (_: Throwable) {
            }
            val done = java.util.concurrent.CountDownLatch(1)
            val sb = StringBuilder()
            Thread {
                try {
                    proc.inputStream.bufferedReader().forEachLine { if (sb.length < 20000) sb.appendLine(it) }
                } catch (_: Throwable) {
                } finally {
                    done.countDown()
                }
            }.start()
            done.await(20, java.util.concurrent.TimeUnit.SECONDS)
            val exited = proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            if (!exited) {
                proc.destroyForcibly()
                return "命令 20 秒没结束，已强制终止\n" + sb.toString().take(2000)
            }
            val code = proc.exitValue()
            "退出码=$code\n" + sb.toString().take(8000)
        } catch (t: Throwable) {
            "执行异常：" + t.javaClass.simpleName + " / " + (t.message ?: "")
        }
    }

    /** 把 assets 里的依赖库复制到私有目录，返回该目录。
     *
     * 安装包本身塞不进软链接，所以包里只存每个库的唯一真实文件，
     * 其余的“名字”（libz.so.1 这类）写在 links.txt 里，这里现建软链接。
     * 这样同一个 33MB 的 ICU 数据只占一份，不再一个名字存一份。
     */
    private fun prepareLibs(): File {
        val dst = File(filesDir, "termux/lib").apply { mkdirs() }
        val names = assets.list("termux/lib").orEmpty().filter { it != "links.txt" }
        var copied = 0
        names.forEach { n ->
            val out = File(dst, n)
            if (!out.exists() || out.length() == 0L) {
                assets.open("termux/lib/$n").use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                copied++
            }
        }
        var links = 0
        var linkFail = 0
        try {
            val man = File(dst, "links.txt")
            if (!man.exists()) {
                assets.open("termux/lib/links.txt").use { i -> man.outputStream().use { o -> i.copyTo(o) } }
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
                        } catch (t: Throwable) {
                            // 建不了软链接就退回复制（只为不卡住流程）
                            try {
                                target.copyTo(link, overwrite = true)
                                linkFail++
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            say("软链接失败：" + t.message)
        }
        say("依赖库 ${names.size} 个（新解 ${copied}，软链接 ${links}，退回拷贝 ${linkFail}）")
        // 根证书：安卓的根证书库 Node/OpenSSL 读不到，得自己放一份
        try {
            val ca = File(dst.parentFile, "cacert.pem")
            if (!ca.exists() || ca.length() < 1000) {
                assets.open("termux/cacert.pem").use { i -> ca.outputStream().use { o -> i.copyTo(o) } }
            }
            say("CA 证书 " + ca.length() + " 字节")
        } catch (t: Throwable) {
            say("CA 证书：没有（" + t.javaClass.simpleName + "），HTTPS 会失败")
        }
        return dst
    }

    /** 直接执行 Node 二进制，打印版本。 */
    private fun runNodeExe() {
        try {
            val libDir = prepareLibs()
            val exe = File(applicationInfo.nativeLibraryDir, "libnodebin.so")
            say("可执行文件：" + exe.absolutePath + " exists=" + exe.exists())
            val pb = ProcessBuilder(exe.absolutePath, "--version")
            pb.environment()["LD_LIBRARY_PATH"] = libDir.absolutePath + ":" + applicationInfo.nativeLibraryDir
            pb.environment()["HOME"] = filesDir.absolutePath
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val outText = proc.inputStream.bufferedReader().readText().trim()
            val code = proc.waitFor()
            say("退出码=$code")
            outText.split("\n").forEach { line ->
                var i = 0
                while (i < line.length) {
                    val end = minOf(i + 40, line.length)
                    say("  " + line.substring(i, end))
                    i = end
                }
            }
        } catch (e: Throwable) {
            say("执行异常：" + e.javaClass.simpleName + " / " + e.message)
        }
    }


    /** 解开 assets 里的 DSHA 核心包（只解一次）。 */
    private fun unzipDsh(): File {
        val dst = File(filesDir, "dsh")
        val marker = File(dst, "dsh/lib/bin.js")
        // 版本戳：换了内容就必须重解，否则一直跑旧副本
        val stamp = File(dst, ".hermes-pack-version")
        val want = "v" + packageManager.getPackageInfo(packageName, 0).lastUpdateTime
        if (marker.exists() && stamp.exists() && stamp.readText().trim() == want) {
            say("DSHA 已解开（同版本，跳过）")
            return dst
        }
        if (dst.exists()) {
            say("旧副本版本不同，删除重解 ...")
            dst.deleteRecursively()
            dst.mkdirs()
        }
        say("解压 DSHA 核心包 ...")
        val t0 = System.currentTimeMillis()
        ZipInputStream(assets.open("dsh/dsh-core.zip")).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                val out = File(dst, e.name)
                if (e.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o -> zis.copyTo(o) }
                }
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        stamp.writeText(want)
        say("解压耗时 " + ((System.currentTimeMillis() - t0) / 1000) + " 秒，bin.js=" + marker.exists())
        return dst
    }

    /** 用 Node 26 跑 DSHA 的入口（先只看版本/帮助）。 */
    private fun runDsh(args: List<String>) {
        try {
            val libDir = prepareLibs()
            val exe = File(applicationInfo.nativeLibraryDir, "libnodebin.so")
            val root = unzipDsh()
            val bin = File(root, "dsh/lib/bin.js")
            val cmd = mutableListOf(exe.absolutePath, bin.absolutePath)
            cmd.addAll(args)
            say("执行：" + args.joinToString(" "))
            val pb = ProcessBuilder(cmd)
            pb.directory(root)
            applyEnv(pb)
            pb.environment()["HOME"] = filesDir.absolutePath
            pb.environment()["DSH_HOME"] = File(filesDir, "dsh-home").absolutePath
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val outText = proc.inputStream.bufferedReader().readText()
            val code = proc.waitFor()
            say("DSH 退出码=" + code)
            outText.split("\n").take(60).forEach { line ->
                var i = 0
                while (i < line.length) {
                    val end = minOf(i + 40, line.length)
                    say("  " + line.substring(i, end)); i = end
                }
            }
        } catch (e: Throwable) {
            say("DSH 执行异常：" + e.javaClass.simpleName + " / " + e.message)
        }
    }



    /** 系统里有没有认到我们声明的无障碍服务（证明声明本身是对的）。 */
    private fun declaredA11yServices(): String {
        return try {
            val it = android.content.Intent("android.accessibilityservice.AccessibilityService")
            val list = packageManager.queryIntentServices(it, 0)
            if (list.isEmpty()) {
                "（系统里没有任何无障碍服务声明！）"
            } else {
                list.joinToString("、") { r -> r.serviceInfo.packageName + "/" + r.serviceInfo.name }
            }
        } catch (t: Throwable) {
            "（查询失败：" + t.javaClass.simpleName + "）"
        }
    }

    /** 读系统设置里"已启用的无障碍服务"，用来判断到底有没有开。 */
    private fun enabledA11yList(): String {
        return try {
            val v = android.provider.Settings.Secure.getString(
                contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            if (v.isBlank()) "（一个都没启用）" else v
        } catch (t: Throwable) {
            "（读不到：" + t.javaClass.simpleName + "）"
        }
    }

    /** 从一条事件行里抽出有用信息（解析失败就跳过，不报错）。 */
    private fun reportLine(line: String): String? {
        val js = line.removePrefix("<<").trim()
        if (!js.startsWith("{")) return null
        return try {
            val o = org.json.JSONObject(js)
            val ev = o.optJSONObject("params")?.optJSONObject("event") ?: return null
            val type = ev.optString("type")
            val data = ev.optJSONObject("data")
            when (type) {
                "tool/call" -> "工具调用：" + data?.optString("name").orEmpty() +
                    "  参数=" + data?.optString("arguments").orEmpty().take(300)

                "tool/result" -> {
                    val msg = data?.optJSONObject("message")
                    val content = msg?.optJSONArray("content")
                    val t = StringBuilder()
                    if (content != null) for (i in 0 until content.length()) {
                        val c = content.optJSONObject(i) ?: continue
                        // 不猜结构：只要是文字就拿出来；不是文字就把整块压缩贴出
                        val txt = c.optString("text")
                        if (txt.isNotEmpty()) t.append(txt).append('\n')
                        else t.append(c.toString()).append('\n')
                    }
                    if (t.isEmpty()) {
                        // 兜底：把整个 data 压平，宁可难看也不丢信息
                        "工具返回(原始)：" + data.toString().replace("\\n", " ").take(1200)
                    } else {
                        "工具返回：" + t.toString().trim().take(1500)
                    }
                }

                "assistant/message" -> {
                    val content = data?.optJSONObject("message")?.optJSONArray("content")
                    val t = StringBuilder()
                    if (content != null) for (i in 0 until content.length()) {
                        val c = content.optJSONObject(i) ?: continue
                        when (c.optString("type")) {
                            "text" -> t.append(c.optString("text"))
                            "tool-call" -> t.append("[要调用 ").append(c.optString("name")).append("] ")
                        }
                    }
                    if (t.isEmpty()) null else "模型说：" + t.toString().take(2000)
                }

                else -> null
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** 生成一份精简报告：只保留排查需要的东西。 */
    private fun buildReport(): String {
        val sb = StringBuilder()
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        sb.append("=== Hermes 探针报告 ").append(ts).append(" ===\n")
        rawLog.lineSequence().forEach { raw ->
            val l = raw.trim()
            if (l.isEmpty()) return@forEach
            if (l.startsWith("<<")) {
                val r = reportLine(l)
                if (r != null) sb.append(r).append('\n')
                return@forEach
            }
            val keep = l.contains("v26.13.1") || l.contains("网络自检") || l.contains("命令自检") ||
                l.contains("MCP 已监听") || l.contains("MCP 初始化") || l.contains("MCP 调用") ||
                l.contains("无障碍服务") || l.contains("密钥：") || l.contains("模型：") ||
                l.contains("DSH 退出码") || l.contains("握手成功") || l.contains("模型答复") ||
                l.contains("!! 错误") || l.contains("异常") || l.contains("failed to import") ||
                l.contains("did not activate") || l.contains("没收到文字")
            if (keep) sb.append(l.take(600)).append('\n')
        }
        sb.append("=== 报告结束 ===\n")
        return sb.toString()
    }

    /** 一键导出：只复制到剪贴板，不写文件（免得留一堆 txt 要删）。 */
    private fun exportReport() {
        val text = buildReport()
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("hermes-report", text))
            say("已复制到剪贴板（" + text.length + " 字），直接粘出来即可")
        } catch (t: Throwable) {
            say("复制失败：" + t.javaClass.simpleName + " / " + (t.message ?: ""))
        }
    }

    /** node 子进程统一的环境：库路径 + 根证书（缺一样就连不上模型） */
    private fun applyEnv(pb: ProcessBuilder) {
        val libDir = File(filesDir, "termux/lib")
        val env = pb.environment()
        env["LD_LIBRARY_PATH"] = libDir.absolutePath + ":" + applicationInfo.nativeLibraryDir
        val ca = File(filesDir, "termux/cacert.pem")
        if (ca.exists()) {
            env["SSL_CERT_FILE"] = ca.absolutePath
            env["NODE_EXTRA_CA_CERTS"] = ca.absolutePath
        }
        // DSHA 的 bash 工具写死了 argv ["bash","-c",...]。
        // 安卓 10+ 不允许执行 App 私有目录里的文件（execve EACCES），
        // 所以不能"放个 bash 入口"，只能在打包时把它改成读 DSH_SHELL。
        env["DSH_SHELL"] = "/system/bin/sh"
        env["PATH"] = "/system/bin:/system/xbin"
        // Termux 版 node 把临时目录编译成了 com.termux 的路径（不存在），
        // 不指过来的话 DSHA 的 spill / 临时文件都会 ENOENT
        val tmpDir = File(filesDir, "tmp").apply { mkdirs() }
        env["TMPDIR"] = tmpDir.absolutePath
        env["TMP"] = tmpDir.absolutePath
        env["TEMP"] = tmpDir.absolutePath
        // 没有界面就没有人点"同意"，审批放行为 never；真正的闸由我们自己的策略层管
        env["DSH_PERMISSION_MODE"] = "danger-full-access"
    }

    /** 先自己验一遍 shell 通不通（省得模型报错还要猜是不是环境问题）。 */
    private fun shellProbe() {
        try {
            val exe = File(applicationInfo.nativeLibraryDir, "libnodebin.so")
            val js = File(filesDir, "shellprobe.js")
            js.writeText(
                "const cp = require('node:child_process');\n" +
                "function run(cmd){ try { return 'ok >> ' + cp.execFileSync('/system/bin/sh',['-c',cmd],{encoding:'utf8',timeout:15000}).trim().split('\\n').join(' | '); } catch(e){ return 'fail >> ' + (e.message||e); } }\n" +
                "console.log('PATH=' + process.env.PATH);\n" +
                "console.log('sh -c echo: ' + run('echo hi; uname -m'));\n" +
                "console.log('ls /sdcard: ' + run('ls /sdcard | head -4'));\n"
            )
            val pb = ProcessBuilder(exe.absolutePath, js.absolutePath)
            applyEnv(pb)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val text = proc.inputStream.bufferedReader().readText().trim()
            proc.waitFor()
            text.lines().filter { it.isNotBlank() }.take(4).forEach { say("命令自检：" + it.take(180)) }
        } catch (t: Throwable) {
            say("命令自检异常：" + t.javaClass.simpleName + " / " + t.message)
        }
    }

    /** 先用 node 直接打一次 HTTPS，确认这台手机上的网络到底通不通（省得靠猜）。 */
    private fun netProbe() {
        try {
            val libDir = prepareLibs()
            val exe = File(applicationInfo.nativeLibraryDir, "libnodebin.so")
            val js = "const tls=require('tls');console.log('roots='+(tls.rootCertificates?tls.rootCertificates.length:0));" +
                "const t=Date.now();" +
                "require('https').get('https://api.deepseek.com/',r=>{" +
                "console.log('NET ok status='+r.statusCode+' '+(Date.now()-t)+'ms');r.resume();process.exit(0)})" +
                ".on('error',e=>{let x='';try{if(e.cert){x=' subj='+(e.cert.subject&&e.cert.subject.CN)+' iss='+(e.cert.issuer&&e.cert.issuer.CN)+' san='+(e.cert.subjectaltname||'')}}catch(_){}" +
                "console.log('NET fail code='+e.code+x+' msg='+e.message);process.exit(1)});" +
                "setTimeout(()=>{console.log('NET timeout 15s');process.exit(2)},15000);"
            val pb = ProcessBuilder(exe.absolutePath, "-e", js)
            applyEnv(pb)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val text = proc.inputStream.bufferedReader().readText().trim()
            proc.waitFor()
            text.lines().filter { it.isNotBlank() }.take(3).forEach { say("网络自检：" + it.take(200)) }
        } catch (t: Throwable) {
            say("网络自检异常：" + t.javaClass.simpleName + " / " + t.message)
        }
    }

    /** 启动 DSHA 的 sdk-minimal 配置，走 JSON-RPC 握手并问一句。 */
    private fun runDshSession(key: String, model: String) {
        try {
            val libDir = prepareLibs()
            val exe = File(applicationInfo.nativeLibraryDir, "libnodebin.so")
            val root = File(filesDir, "dsh")
            val bin = File(root, "dsh/lib/bin.js")
            val work = File(filesDir, "workspace").apply { mkdirs() }
            val home = File(filesDir, "dsh-home").apply { mkdirs() }
            ensureProfile()
            diagShim(root)
            say("== 启动 DSHA 会话（profile=hermes）==")
            val pb = ProcessBuilder(exe.absolutePath, "--expose-internals", bin.absolutePath, "--profile", "hermes")
            pb.directory(root)
            applyEnv(pb)
            val env = pb.environment()
            env["HOME"] = filesDir.absolutePath
            env["DSH_HOME"] = home.absolutePath
            env["DEEPSEEK_API_KEY"] = key
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val writer = proc.outputStream.bufferedWriter()
            val reader = proc.inputStream.bufferedReader()

            fun send(line: String) { writer.write(line + "\n"); writer.flush() }
            val sid = "probe-" + System.currentTimeMillis()
            send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"provider":"deepseek-official","model":"$model","cwd":"${work.absolutePath}"}}""")

            val deadline = System.currentTimeMillis() + 60000
            var sawAny = false
            var gotInit = false
            var reply = StringBuilder()
            var lastError = ""

            // 从事件 JSON 里粗略抠出 "text":"..." 片段（够看清楚回复就行）
            fun grabText(line: String, into: StringBuilder) {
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
                                't' -> { sb.append(' '); j += 2; continue }
                                'u' -> {
                                    val hex = line.substring(j + 2, minOf(j + 6, line.length))
                                    runCatching { sb.append(hex.toInt(16).toChar()) }
                                    j += 6
                                    continue
                                }
                                '"', '\\', '/' -> { sb.append(n.toString()); j += 2; continue }
                                else -> { j += 2; continue }
                            }
                        }
                        if (c == '"') break
                        sb.append(c)
                        j++
                    }
                    into.append(sb)
                    i = line.indexOf("\"text\":\"", j)
                }
            }
            while (System.currentTimeMillis() < deadline) {
                val line = reader.readLine()
                if (line == null) {
                    say("stdout 结束，退出码=" + proc.waitFor())
                    break
                }
                sawAny = true
                if (line.isBlank()) continue
                val isAssistant = line.contains("assistant/")
                rawFull("<< " + line)
                say("<< " + line.take(if (isAssistant) 6000 else 220), toReport = false)
                if (isAssistant) grabText(line, reply)
                if (line.contains("\"error\"") || line.contains("error:")) {
                    val e = line.substringAfter("\"error\"", "").take(300)
                    if (e.isNotBlank() && e != lastError) { lastError = e; say("  !! 错误：" + e) }
                }
                if (!gotInit && line.contains("\"id\":1")) {
                    gotInit = true
                    say("== 握手成功，发一句话 ==")
                    send("""{"jsonrpc":"2.0","id":2,"method":"session/prompt","params":{"sessionId":"$sid","contentBlocks":[{"type":"text","text":"用 phone 上的工具做一次真实点按测试：1) launch_app 打开 com.android.settings 2) read_screen 3) 用 tap 点一下屏幕上方那个「搜索设置项」所在的位置（坐标从第 2 步读到的来）4) 再 read_screen，看是不是出现了搜索输入框或光标 5) press_back 返回。把每一步的真实返回贴给我，并说明第 4 步和第 2 步有什么不同。"}]}}""")
                }
                if (line.contains("\"id\":2")) { say("== 已投递 prompt ==") }
            }
            if (!sawAny) say("（没有任何输出）")
            proc.destroy()
            val text = reply.toString().trim()
            say("== 模型答复 ==")
            if (text.isEmpty()) say("（没收到文字。若是密钥问题，上面 !! 错误 那行会有原因）") else say(text)
            say("== 会话演示结束 ==")
        } catch (e: Throwable) {
            say("会话异常：" + e.javaClass.simpleName + " / " + e.message)
        }
    }


    /** 现场生成一个 dsh profile（sdk-minimal 组合）。 */
    private fun ensureProfile(): File {
        val prof = File(File(filesDir, "dsh-home"), "profiles/hermes")
        prof.mkdirs()
        File(prof, "package.json").writeText(
            // 与上游 sdk 预设一致：base（完整工具集）+ sdk-app（stdio JSON-RPC 外壳）
            """{"name":"dsh-profile-hermes","private":true,"dependencies":{},""" +
            """"dsh":{"profile":{"bundles":["@deepseek-ai/dsh-base","@deepseek-ai/dsh-sdk-app"]}}}"""
        )
        File(prof, "cordis.yml").writeText("[]\n")
        // 把 DSHA 自带的 mcp-client 插件插进来，连我们起的手机工具服务器
        File(prof, "cordis.patch.yml").writeText(
            """
            - insert:
                - id: phone-tools
                  name: '@deepseek-ai/dsh-mcp-client'
                  config:
                    transport: streamable-http
                    serverName: phone
                    url: http://127.0.0.1:$mcpPort/mcp
                    toolCallTimeoutMs: 30000
            """.trimIndent() + "\n"
        )
        // 让模块解析能看到我们的包目录
        val nm = File(prof, "node_modules")
        nm.mkdirs()
        return prof
    }


    /** 诊断：设备上那份替身文件到底是什么内容、加载后返回什么。 */
    private fun diagShim(root: File) {
        val shim = File(root, "dsh/node_modules/node-addon-require-builtin-android-arm64/index.js")
        say("替身存在=" + shim.exists() + " 大小=" + shim.length())
        if (shim.exists()) {
            val tailLines = shim.readLines().filter { it.isNotBlank() }.takeLast(6)
            tailLines.forEach { say("  文件|" + it.take(80)) }
        }
        try {
            val libDir = prepareLibs()
            val exe = File(applicationInfo.nativeLibraryDir, "libnodebin.so")
            val js = "const p='" + shim.absolutePath + "';" +
                     "try{const m=require(p);" +
                     "console.log('KEYS='+Object.keys(m).join(','));" +
                     "console.log('INFO='+JSON.stringify((m.getNativeBindingInfo||m.getBindingInfo||function(){return 'none'})()));" +
                     "}catch(e){console.log('ERR='+e.message)}"
            val pb = ProcessBuilder(exe.absolutePath, "-e", js)
            applyEnv(pb)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText().trim()
            proc.waitFor()
            out.split("\n").take(8).forEach { say("  运行|" + it.take(90)) }
        } catch (e: Throwable) {
            say("诊断异常：" + e.message)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#0D0E10"))
        root.setPadding(28, 70, 28, 28)

        // 密钥输入框：只在内存里用，不落盘、不进安装包
        val keyIn = android.widget.EditText(this)
        keyIn.hint = "把密钥粘这里（只本次运行使用，不写进 App）"
        keyIn.setTextColor(Color.parseColor("#E8EAED"))
        keyIn.setHintTextColor(Color.parseColor("#8A8F98"))
        keyIn.textSize = 13f
        keyIn.setSingleLine()
        // 密码样式：界面上显示成圆点，读屏也读不到明文（上一轮它把密钥读进了报告）
        keyIn.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        root.addView(keyIn)

        // 模型名也做成可改：DeepSeek 那边改名字不用重编译
        val modelIn = android.widget.EditText(this)
        modelIn.setText("deepseek-v4-flash")
        modelIn.setHint("模型名（deepseek-v4-flash / deepseek-v4-pro）")
        modelIn.setTextColor(Color.parseColor("#E8EAED"))
        modelIn.setHintTextColor(Color.parseColor("#8A8F98"))
        modelIn.textSize = 13f
        modelIn.setSingleLine()
        root.addView(modelIn)

        val btnRow = LinearLayout(this)
        btnRow.orientation = LinearLayout.HORIZONTAL
        val btn = android.widget.Button(this)
        btn.text = "用这个密钥问一句"
        btnRow.addView(btn)
        val exportBtn = android.widget.Button(this)
        exportBtn.text = "复制关键日志"
        btnRow.addView(exportBtn)
        root.addView(btnRow)
        exportBtn.setOnClickListener { exportReport() }

        val a11yBtn = android.widget.Button(this)
        a11yBtn.text = "① 打开无障碍设置（开读屏）"
        root.addView(a11yBtn)
        a11yBtn.setOnClickListener {
            try {
                startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                say("已跳到无障碍设置页：找到「已下载的服务 / 已安装的服务」里的 Node Probe，打开它")
            } catch (t: Throwable) {
                say("跳转失败，请手动去 设置 → 快捷与辅助 → 无障碍")
            }
        }

        out = TextView(this)
        out.setTextColor(Color.parseColor("#E8EAED"))
        out.textSize = 13f
        out.setTextIsSelectable(true)
        val sv = ScrollView(this)
        sv.addView(out)
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        say("== probe 启动 ==")
        runNodeExe()
        netProbe()
        shellProbe()
        startPhoneTools()
        say("本机声明的无障碍服务：" + declaredA11yServices())
        say(
            "无障碍服务：" + (if (HermesA11yService.instance != null) {
                "已开启（读屏/点按可用）"
            } else {
                "未连接 —— 系统里已启用的是：" + enabledA11yList()
            })
        )

        btn.setOnClickListener {
            val k = keyIn.text.toString().trim()
            if (!k.startsWith("sk-")) {
                say("密钥看着不对（一般以 sk- 开头），但你也可以直接点，让它自己报错")
            }
            typedKey = k
            val m = modelIn.text.toString().trim().ifEmpty { "deepseek-v4-flash" }
            say("模型：" + m)
            btn.isEnabled = false
            Thread {
                runDshSession(k, m)
                runOnUiThread { btn.isEnabled = true }
            }.start()
        }

        // 自动跑：先看版本；有密钥就顺手问一句，没有就等按钮
        Thread {
            runDsh(listOf("--version"))
            val k = apiKey()
            if (k.startsWith("sk-") && k != "sk-placeholder") {
                runDshSession(k, "deepseek-v4-flash")
            } else {
                say("（没有可用密钥：在上面输入框粘贴密钥，再点按钮）")
            }
        }.start()
    }
}
