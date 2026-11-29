package com.hermes.probe

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * 极简 MCP 服务器（Streamable HTTP 传输）。
 *
 * 为什么自己写：安卓上要跑的是 DSHA（它有现成的 dsh-mcp-client），
 * 我们这边只需要一个"插座"——把手机能力按 MCP 规范交出去。
 * 协议只有三个方法：initialize / tools/list / tools/call。
 *
 * 只监听 127.0.0.1，外面连不进来。
 */
class McpServer(
    private val port: Int,
    private val tools: List<ToolDef>,
    private val log: (String) -> Unit
) {

    /** 一个工具：名字、说明、参数表、真正干活的方法。 */
    class ToolDef(
        val name: String,
        val description: String,
        val schema: JSONObject,
        val exec: (JSONObject) -> String
    )

    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    fun start(): Boolean {
        return try {
            val s = ServerSocket(port, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = s
            running = true
            Thread({
                while (running) {
                    val sock = try {
                        s.accept()
                    } catch (t: Throwable) {
                        if (running) log("MCP accept 异常：" + t.javaClass.simpleName)
                        break
                    }
                    Thread({ serve(sock) }, "mcp-conn").start()
                }
            }, "mcp-accept").start()
            log("MCP 已监听 127.0.0.1:$port（工具 ${tools.size} 个）")
            true
        } catch (t: Throwable) {
            log("MCP 启动失败：" + t.javaClass.simpleName + " / " + t.message)
            false
        }
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
    }

    private fun serve(sock: Socket) {
        try {
            sock.soTimeout = 30000
            val input = sock.getInputStream()
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty()
            val method = requestLine.split(" ").getOrNull(0).orEmpty()
            val contentType = lines.firstOrNull { it.lowercase().startsWith("content-type:") }
                ?.substringAfter(":")?.trim()?.lowercase().orEmpty()
            val contentLength = lines.firstOrNull { it.lowercase().startsWith("content-length:") }
                ?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0

            val body = if (contentLength > 0) readBody(input, contentLength) else ""

            if (requestLine.isEmpty()) return

            if (method != "POST") {
                // 不需要 SSE 长连接，直接告诉对方只能用 POST
                respond(sock.getOutputStream(), 405, "text/plain", "只支持 POST")
                return
            }

            // 有的客户端会一次性发一批（json-rpc batch）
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

            if (out == null) {
                // 只有通知，没有要回的
                respond(sock.getOutputStream(), 202, "application/json", "")
            } else {
                respond(sock.getOutputStream(), 200, "application/json", out)
            }
            if (contentType.isEmpty()) {
                // 有些客户端不带 content-type，按 JSON 处理即可
            }
        } catch (t: Throwable) {
            log("MCP 连接异常：" + t.javaClass.simpleName + " / " + (t.message ?: ""))
        } finally {
            try {
                sock.close()
            } catch (_: Throwable) {
            }
        }
    }

    /** 处理一条 JSON-RPC。返回 null 表示这是通知（不需要回）。 */
    private fun handleOne(req: JSONObject?): String? {
        if (req == null) return null
        val method = req.optString("method")
        val hasId = req.has("id")
        val id = req.opt("id")

        if (!hasId) {
            // notifications/initialized 之类，不用回
            return null
        }

        return when (method) {
            "initialize" -> {
                val wantVersion = req.optJSONObject("params")?.optString("protocolVersion").orEmpty()
                val ver = if (wantVersion.isNotBlank()) wantVersion else "2024-11-05"
                log("MCP 初始化：客户端=$ver")
                ok(id, JSONObject().apply {
                    put("protocolVersion", ver)
                    put("capabilities", JSONObject().put("tools", JSONObject()))
                    put("serverInfo", JSONObject().apply {
                        put("name", "hermes-phone")
                        put("version", "0.1.0")
                    })
                })
            }

            "ping" -> ok(id, JSONObject())

            "tools/list" -> ok(id, JSONObject().put("tools", JSONArray().apply {
                tools.forEach { t ->
                    put(JSONObject().apply {
                        put("name", t.name)
                        put("description", t.description)
                        put("inputSchema", t.schema)
                    })
                }
            }))

            "tools/call" -> {
                val p = req.optJSONObject("params")
                val name = p?.optString("name").orEmpty()
                val args = p?.optJSONObject("arguments") ?: JSONObject()
                val def = tools.firstOrNull { it.name == name }
                if (def == null) {
                    err(id, -32602, "没有这个工具：$name")
                } else {
                    log("MCP 调用：$name")
                    val text = try {
                        def.exec(args)
                    } catch (t: Throwable) {
                        "执行失败：" + t.javaClass.simpleName + " / " + (t.message ?: "")
                    }
                    ok(id, JSONObject().apply {
                        put("content", JSONArray().put(JSONObject().apply {
                            put("type", "text")
                            put("text", text)
                        }))
                        put("isError", false)
                    })
                }
            }

            else -> err(id, -32601, "不认识的方法：$method")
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
        var last4 = IntArray(4)
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            sb.append(b.toChar())
            last4[0] = last4[1]
            last4[1] = last4[2]
            last4[2] = last4[3]
            last4[3] = b
            if (last4[0] == 13 && last4[1] == 10 && last4[2] == 13 && last4[3] == 10) break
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
        val head = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(if (code == 200) "OK" else "OK").append("\r\n")
            append("Content-Type: ").append(type).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.UTF_8))
        if (bytes.isNotEmpty()) out.write(bytes)
        out.flush()
    }
}
