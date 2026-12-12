package com.ai.assistance.operit.core.plugins.node

import android.content.Context
import com.ai.assistance.operit.core.hermes.HermesAccessibilityService
import com.ai.assistance.operit.core.tools.AIToolHandler
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.util.AppLogger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class HermesMcpBridge(private val context: Context, private val port: Int) {

    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    fun start(): Int {
        return try {
            val s = try {
                ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
            } catch (_: Throwable) {
                ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
            }
            serverSocket = s
            running = true
            val actual = s.localPort
            Thread({
                while (running) {
                    val sock = try {
                        s.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    Thread({ serve(sock) }, "hermes-mcp").start()
                }
            }, "hermes-mcp-accept").start()
            android.util.Log.i(TAG, "手机能力通道 127.0.0.1:$actual")
            AppLogger.i(TAG, "手机能力通道 127.0.0.1:$actual")
            actual
        } catch (t: Throwable) {
            android.util.Log.e(TAG, "手机能力通道启动失败", t)
            AppLogger.e(TAG, "手机能力通道启动失败", t)
            -1
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
    }

    private fun serve(sock: Socket) {
        try {
            sock.soTimeout = 60000
            val input = sock.getInputStream()
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty()
            if (requestLine.isEmpty()) return
            val method = requestLine.split(" ").getOrNull(0).orEmpty()
            val contentLength = lines.firstOrNull { it.lowercase().startsWith("content-length:") }
                ?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0
            val body = if (contentLength > 0) readBody(input, contentLength) else ""

            if (method != "POST") {
                respond(sock.getOutputStream(), 405, "text/plain", "POST only")
                return
            }
            val out = if (body.trimStart().startsWith("[")) {
                val arr = JSONArray(body)
                val res = JSONArray()
                for (i in 0 until arr.length()) {
                    val r = handleOne(arr.optJSONObject(i))
                    if (r != null) res.put(r)
                }
                if (res.length() == 0) null else res.toString()
            } else {
                handleOne(JSONObject(body))
            }
            if (out == null) respond(sock.getOutputStream(), 202, "application/json", "")
            else respond(sock.getOutputStream(), 200, "application/json", out)
        } catch (t: Throwable) {
            AppLogger.e(TAG, "连接异常", t)
        } finally {
            runCatching { sock.close() }
        }
    }

    private fun handleOne(req: JSONObject?): String? {
        if (req == null) return null
        val method = req.optString("method")
        if (!req.has("id")) return null
        val id = req.opt("id")
        return when (method) {
            "initialize" -> {
                val v = req.optJSONObject("params")?.optString("protocolVersion").orEmpty()
                ok(id, JSONObject().apply {
                    put("protocolVersion", if (v.isNotBlank()) v else "2024-11-05")
                    put("capabilities", JSONObject().put("tools", JSONObject()))
                    put("serverInfo", JSONObject().apply {
                        put("name", "phone")
                        put("version", "1.0.0")
                    })
                })
            }

            "ping" -> ok(id, JSONObject())

            "tools/list" -> ok(id, JSONObject().put("tools", buildToolSchemas()))

            "tools/call" -> {
                val p = req.optJSONObject("params")
                val name = p?.optString("name").orEmpty()
                val args = p?.optJSONObject("arguments") ?: JSONObject()
                val text = callPhoneTool(name, args)
                ok(id, JSONObject().apply {
                    put("content", JSONArray().put(JSONObject().apply {
                        put("type", "text")
                        put("text", text)
                    }))
                    put("isError", false)
                })
            }

            else -> err(id, -32601, "unknown method: " + method)
        }
    }

    private fun buildToolSchemas(): JSONArray {
        val arr = JSONArray()
        for (t in PHONE_TOOLS) {
            val props = JSONObject()
            val required = JSONArray()
            for (p in t.params) {
                props.put(p.name, JSONObject().apply {
                    put("type", p.type)
                    put("description", p.description)
                })
                if (p.required) required.put(p.name)
            }
            arr.put(JSONObject().apply {
                put("name", t.name)
                put("description", t.description)
                put("inputSchema", JSONObject().apply {
                    put("type", "object")
                    put("properties", props)
                    put("required", required)
                    put("additionalProperties", false)
                })
            })
        }
        return arr
    }

    private fun callPhoneTool(name: String, args: JSONObject): String {
        if (name.isBlank()) return "缺少工具名"
        if (PHONE_TOOLS.none { it.name == name }) {
            return "没有这个手机工具：$name"
        }
        // 先走自己的无障碍服务，不依赖任何配套应用
        val own = HermesAccessibilityService.isReady()
        if (own) {
            val direct = runCatching { callDirect(name, args) }.getOrNull()
            if (direct != null) return direct
        }
        val params = ArrayList<ToolParameter>()
        args.keys().forEach { k ->
            val v = args.opt(k)
            params.add(ToolParameter(k, if (v == null || v == JSONObject.NULL) "" else v.toString()))
        }
        val handler = AIToolHandler.getInstance(context)
        handler.registerDefaultTools()
        return try {
            val r = handler.executeTool(AITool(name = name, parameters = params))
            val body = r.result.toString()
            if (r.success) body.take(6000) else "失败：" + (r.error ?: body.take(2000))
        } catch (t: Throwable) {
            "调用异常：" + t.javaClass.simpleName + " / " + (t.message ?: "")
        }
    }

    /** 用进程内的无障碍服务直接干活。服务没开时返回 null，交给旧路径。 */
    private fun callDirect(name: String, args: JSONObject): String? {
        val a = HermesAccessibilityService
        return when (name) {
            "get_page_info" -> {
                val text = a.dumpScreen()
                if (text.isBlank()) null
                else "{"app":\"" + a.currentPackage() + "\",\"activity\":\"" +
                    a.currentActivity() + "\",\"screen\":\"" + escape(text) + "\"}"
            }

            "tap" -> {
                val x = args.optInt("x", -1)
                val y = args.optInt("y", -1)
                if (x < 0 || y < 0) "失败：缺少坐标"
                else if (a.click(x, y)) "已点击 ($x,$y)" else "失败：点击没生效"
            }

            "swipe" -> {
                val x1 = args.optInt("x1", -1)
                val y1 = args.optInt("y1", -1)
                val x2 = args.optInt("x2", -1)
                val y2 = args.optInt("y2", -1)
                val d = args.optLong("duration", 300L)
                if (x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0) "失败：缺少坐标"
                else if (a.swipe(x1, y1, x2, y2, d)) "已滑动" else "失败：滑动没生效"
            }

            "capture_screenshot" -> {
                val path = args.optString("file_path").ifEmpty {
                    File(context.filesDir, "hermes/shots/shot-" + System.currentTimeMillis() + ".png").absolutePath
                }
                if (a.screenshot(path)) "已截图：$path" else "失败：截图没成功"
            }

            "start_app" -> {
                val pkg = args.optString("package_name")
                if (pkg.isBlank()) "失败：缺少包名"
                else {
                    val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                    if (intent == null) "失败：没有这个应用 $pkg"
                    else {
                        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        "已打开 $pkg"
                    }
                }
            }

            "list_installed_apps" -> {
                val withSystem = args.optBoolean("include_system", false)
                val list = mutableListOf<String>()
                context.packageManager.getInstalledApplications(0).forEach { info ->
                    val isSystem = (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                    if (withSystem || !isSystem) {
                        val label = runCatching { context.packageManager.getApplicationLabel(info).toString() }.getOrDefault(info.packageName)
                        list.add(label + "|" + info.packageName)
                    }
                }
                list.sort()
                "共 ${list.size} 个：\n" + list.joinToString("\n")
            }

            "send_notification" -> {
                val title = args.optString("title").ifEmpty { "Hermes" }
                val message = args.optString("message")
                val nm = context.getSystemService(android.app.NotificationManager::class.java)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    val ch = android.app.NotificationChannel(
                        "hermes_agent", "Hermes 助手", android.app.NotificationManager.IMPORTANCE_DEFAULT
                    )
                    nm.createNotificationChannel(ch)
                }
                val n = android.app.Notification.Builder(context, "hermes_agent")
                    .setContentTitle(title)
                    .setContentText(message)
                    .setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setAutoCancel(true)
                    .build()
                nm.notify(System.currentTimeMillis().toInt(), n)
                "已发通知"
            }

            "get_notifications" -> {
                val limit = args.optInt("limit", 20)
                val list = com.ai.assistance.operit.core.hermes.HermesNotificationListener.recent(limit)
                if (list.isEmpty()) "通知栏是空的，或者还没给通知使用权"
                else list.joinToString("\n")
            }

            else -> null
        }
    }

    private fun escape(text: String): String =
        text.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "")
            .replace("\t", " ")

    private fun ok(id: Any?, result: JSONObject): String =
        JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result)
        }.toString()

    private fun err(id: Any?, code: Int, message: String): String =
        JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("error", JSONObject().apply {
                put("code", code)
                put("message", message)
            })
        }.toString()

    private fun readHead(input: InputStream): String? {
        val sb = StringBuilder()
        var a = 0
        var b = 0
        var c = 0
        var d = 0
        while (true) {
            val v = input.read()
            if (v < 0) return if (sb.isEmpty()) null else sb.toString()
            sb.append(v.toChar())
            a = b
            b = c
            c = d
            d = v
            if (a == 13 && b == 10 && c == 13 && d == 10) break
            if (sb.length > 65536) break
        }
        return sb.toString()
    }

    private fun readBody(input: InputStream, length: Int): String {
        val buf = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(buf, read, length - read)
            if (n < 0) break
            read += n
        }
        return String(buf, 0, read, Charsets.UTF_8)
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 " + code + " OK\r\nContent-Type: " + type + "\r\nContent-Length: " +
            bytes.size + "\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        if (bytes.isNotEmpty()) out.write(bytes)
        out.flush()
    }

    private data class Param(val name: String, val type: String, val description: String, val required: Boolean)

    private data class PhoneTool(val name: String, val description: String, val params: List<Param>)

    companion object {
        private const val TAG = "HermesMcp"
        const val PORT = 8788

        private val PHONE_TOOLS = listOf(
            PhoneTool(
                "get_page_info",
                "读取当前屏幕上的所有文字和控件坐标。操作手机的第一步：先看再点。",
                listOf(Param("format", "string", "可选，输出格式", false))
            ),
            PhoneTool(
                "tap",
                "点击屏幕上的一个坐标点或控件。",
                listOf(
                    Param("x", "number", "横坐标", true),
                    Param("y", "number", "纵坐标", true)
                )
            ),
            PhoneTool(
                "swipe",
                "在屏幕上滑动。",
                listOf(
                    Param("x1", "number", "起点横坐标", true),
                    Param("y1", "number", "起点纵坐标", true),
                    Param("x2", "number", "终点横坐标", true),
                    Param("y2", "number", "终点纵坐标", true),
                    Param("duration", "number", "滑动时长（毫秒）", false)
                )
            ),
            PhoneTool(
                "capture_screenshot",
                "给当前屏幕截图。",
                listOf(Param("file_path", "string", "保存路径", false))
            ),
            PhoneTool(
                "start_app",
                "打开手机上的一个应用。",
                listOf(Param("package_name", "string", "应用包名，如 com.android.settings", true))
            ),
            PhoneTool(
                "list_installed_apps",
                "列出手机上已安装的应用。",
                listOf(Param("include_system", "boolean", "是否包含系统应用", false))
            ),
            PhoneTool(
                "get_notifications",
                "读取通知栏里的通知。",
                listOf(Param("limit", "number", "最多返回几条", false))
            ),
            PhoneTool(
                "send_notification",
                "发一条通知到通知栏。",
                listOf(
                    Param("title", "string", "通知标题", true),
                    Param("message", "string", "通知内容", true)
                )
            )
        )
    }
}
