package com.ai.assistance.operit.core.plugins.node

import android.content.Context
import com.ai.assistance.operit.core.tools.AIToolHandler
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.util.AppLogger
import org.json.JSONArray
import org.json.JSONObject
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
                    } catch (t: Throwable) {
                        break
                    }
                    Thread({ serve(sock) }, "hermes-mcp").start()
                }
            }, "hermes-mcp-accept").start()
            android.util.Log.i(TAG, "MCP 监听 127.0.0.1:$actual")
            AppLogger.i(TAG, "MCP 监听 127.0.0.1:$actual")
            actual
        } catch (t: Throwable) {
            android.util.Log.e(TAG, "MCP 启动失败", t)
            AppLogger.e(TAG, "MCP 启动失败", t)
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
            AppLogger.e(TAG, "MCP 连接异常", t)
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
                        put("name", "operit")
                        put("version", "0.1.0")
                    })
                })
            }

            "ping" -> ok(id, JSONObject())

            "tools/list" -> ok(id, JSONObject().put("tools", JSONArray().apply {
                put(toolSchema("operit_tools_list", "列出这台手机侧可调用的全部工具名与用途。", emptyList()))
                put(
                    toolSchema(
                        "operit_tool_call",
                        "调用手机侧的某个工具。name 来自 operit_tools_list，args 是该工具参数的 JSON 对象。",
                        listOf("name")
                    )
                )
            }))

            "tools/call" -> {
                val p = req.optJSONObject("params")
                val name = p?.optString("name").orEmpty()
                val args = p?.optJSONObject("arguments") ?: JSONObject()
                val text = when (name) {
                    "operit_tools_list" -> listTools()
                    "operit_tool_call" -> callTool(args)
                    else -> "没有这个工具：" + name
                }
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

    private fun toolSchema(name: String, desc: String, required: List<String>): JSONObject {
        val props = JSONObject()
        if (name == "operit_tool_call") {
            props.put("name", JSONObject().apply {
                put("type", "string")
                put("description", "工具名")
            })
            props.put("args", JSONObject().apply {
                put("type", "object")
                put("description", "该工具的参数对象")
            })
        }
        return JSONObject().apply {
            put("name", name)
            put("description", desc)
            put("inputSchema", JSONObject().apply {
                put("type", "object")
                put("properties", props)
                put("required", JSONArray(required))
                put("additionalProperties", false)
            })
        }
    }

    private fun listTools(): String {
        val handler = AIToolHandler.getInstance(context)
        handler.registerDefaultTools()
        val sb = StringBuilder()
        handler.getAllToolNames().forEach { n ->
            val d = runCatching { handler.getToolDescription(n) }.getOrDefault("")
            sb.append(n).append("  ").append(d.take(80)).append('\n')
        }
        return sb.toString()
    }

    private fun callTool(args: JSONObject): String {
        val name = args.optString("name").trim()
        if (name.isEmpty()) return "需要 name 参数"
        val argObj = args.optJSONObject("args") ?: JSONObject()
        val params = ArrayList<ToolParameter>()
        argObj.keys().forEach { k ->
            val v = argObj.opt(k)
            params.add(ToolParameter(k, if (v == null || v == JSONObject.NULL) "" else v.toString()))
        }
        val handler = AIToolHandler.getInstance(context)
        handler.registerDefaultTools()
        return try {
            val r = handler.executeTool(AITool(name = name, parameters = params))
            val body = r.result.toString()
            "success=" + r.success + "\n" + (r.error ?: "") + "\n" + body.take(6000)
        } catch (t: Throwable) {
            "调用失败：" + t.javaClass.simpleName + " / " + (t.message ?: "")
        }
    }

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

    companion object {
        private const val TAG = "HermesMcp"
        const val PORT = 8788
    }
}
