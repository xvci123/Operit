package com.ai.assistance.operit.core.plugins.node

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

class HermesStreamClient(
    private val sessionId: String,
    private val port: Int,
    private val onDelta: (kind: String, text: String) -> Unit
) {

    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    private var conn: HttpURLConnection? = null

    fun start() {
        if (port <= 0) return
        if (!running.compareAndSet(false, true)) return
        thread = Thread({ loop() }, "hermes-stream").apply { isDaemon = true; start() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { conn?.disconnect() }
        runCatching { thread?.interrupt() }
        thread = null
    }

    private fun loop() {
        try {
            val url = URL("http://127.0.0.1:$port/stream?session=$sessionId")
            val c = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 0
                doInput = true
            }
            conn = c
            if (c.responseCode != 200) return
            val reader = BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8))
            while (running.get()) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) continue
                val obj = runCatching { JSONObject(line) }.getOrNull() ?: continue
                when (obj.optString("kind")) {
                    "text", "reasoning" -> {
                        val t = obj.optString("text")
                        if (t.isNotEmpty()) onDelta(obj.optString("kind"), t)
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}
