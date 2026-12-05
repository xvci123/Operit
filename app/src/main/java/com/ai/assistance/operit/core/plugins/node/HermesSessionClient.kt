package com.ai.assistance.operit.core.plugins.node

import android.content.Context
import com.ai.assistance.operit.util.AppLogger
import org.json.JSONObject
import java.io.BufferedWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class HermesTurn(
    val sessionId: String,
    val onEvent: (JSONObject) -> Unit,
    val onDone: (String) -> Unit
) {
    @Volatile
    var finished = false
}

object HermesSessionClient {

    private const val TAG = "HermesSession"

    private val nextId = AtomicInteger(100)

    private val turns = ConcurrentHashMap<String, HermesTurn>()

    @Volatile
    private var writer: BufferedWriter? = null

    @Volatile
    private var ready = false

    private val pendingLines = java.util.concurrent.LinkedBlockingQueue<String>()

    fun isReady(): Boolean = ready

    fun attach(proc: Process, reader: java.io.BufferedReader, w: BufferedWriter) {
        writer = w
        Thread({
            try {
                while (true) {
                    val line = reader.readLine() ?: break
                    dispatch(line)
                }
            } catch (_: Throwable) {
            } finally {
                ready = false
                failAll("引擎输出通道关闭")
            }
        }, "hermes-session-reader").start()
        Thread({
            try {
                while (true) {
                    val line = pendingLines.take()
                    w.write(line)
                    w.write("\n")
                    w.flush()
                }
            } catch (_: Throwable) {
            }
        }, "hermes-session-writer").start()
        ready = true
        AppLogger.i(TAG, "会话通道已建立")
    }

    fun detach() {
        ready = false
        writer = null
        failAll("引擎已停止")
    }

    private fun failAll(reason: String) {
        val snapshot = turns.values.toList()
        turns.clear()
        snapshot.forEach { turn ->
            if (!turn.finished) {
                turn.finished = true
                runCatching { turn.onDone(reason) }
            }
        }
    }

    fun sendRaw(line: String) {
        if (!ready) return
        pendingLines.offer(line)
    }

    fun sendRequest(method: String, params: JSONObject): Int {
        val id = nextId.incrementAndGet()
        val req = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        sendRaw(req.toString())
        return id
    }

    fun startTurn(sessionId: String, text: String, onEvent: (JSONObject) -> Unit, onDone: (String) -> Unit): Boolean {
        if (!ready) return false
        val turn = HermesTurn(sessionId, onEvent, onDone)
        turns[sessionId] = turn
        val params = JSONObject().apply {
            put("sessionId", sessionId)
            put(
                "contentBlocks",
                org.json.JSONArray().put(
                    JSONObject().apply {
                        put("type", "text")
                        put("text", text)
                    }
                )
            )
        }
        sendRequest("session/prompt", params)
        return true
    }

    fun cancelTurn(sessionId: String) {
        val turn = turns.remove(sessionId) ?: return
        if (!turn.finished) {
            turn.finished = true
            runCatching { turn.onDone("已取消") }
        }
    }

    private fun dispatch(line: String) {
        if (line.isBlank()) return
        val obj = try {
            JSONObject(line)
        } catch (_: Throwable) {
            return
        }
        val method = obj.optString("method")
        if (method != "session.event" && method != "session.status") return
        val params = obj.optJSONObject("params") ?: return
        val sessionId = params.optString("sessionId")
        if (sessionId.isEmpty()) return
        val turn = turns[sessionId] ?: return
        if (turn.finished) return
        if (method == "session.status") {
            val status = params.optString("status")
            if (status == "idle" || status == "ready") {
                turns.remove(sessionId)
                turn.finished = true
                runCatching { turn.onDone("") }
            }
            return
        }
        val event = params.optJSONObject("event") ?: return
        runCatching { turn.onEvent(event) }
    }

    fun conversationKey(chatId: String?): String {
        val raw = if (chatId.isNullOrBlank()) "default" else chatId
        return "operit-" + raw
    }
}
