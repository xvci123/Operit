package com.ai.assistance.operit.ui.hermes

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ai.assistance.operit.core.plugins.node.HermesEngine
import com.ai.assistance.operit.core.plugins.node.HermesSessionClient
import com.ai.assistance.operit.core.plugins.node.HermesStreamClient
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

sealed interface HermesItem {
    val id: Int

    data class FromUser(override val id: Int, val text: String) : HermesItem
    data class Reply(override val id: Int, val text: String) : HermesItem
    data class Thought(override val id: Int, val text: String) : HermesItem
    data class Tool(
        override val id: Int,
        val name: String,
        val args: String,
        val result: String,
        val failed: Boolean,
        val done: Boolean
    ) : HermesItem

    data class Note(override val id: Int, val text: String, val bad: Boolean) : HermesItem
}

class HermesChat(val sessionId: String) {

    val items = mutableStateListOf<HermesItem>()

    var busy by mutableStateOf(false)
        private set

    private val counter = AtomicInteger(1)
    private val main = Handler(Looper.getMainLooper())
    private var stream: HermesStreamClient? = null

    private var sawText = false
    private var sawThought = false

    private fun nextId() = counter.getAndIncrement()

    private fun ui(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
    }

    fun say(text: String) {
        items.add(HermesItem.FromUser(nextId(), text))
    }

    fun note(text: String, bad: Boolean = false) {
        items.add(HermesItem.Note(nextId(), text, bad))
    }

    fun send(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy) return
        if (!HermesSessionClient.isReady()) {
            note(if (HermesEngine.isRunning()) "引擎还在启动，稍等一下" else "引擎没有在跑", bad = true)
            return
        }

        say(text)
        busy = true
        sawText = false
        sawThought = false

        val started = HermesSessionClient.startTurn(
            sessionId = sessionId,
            text = text,
            onEvent = { event -> onEvent(event) },
            onDone = { reason -> ui { finish(reason) } }
        )
        if (!started) {
            busy = false
            note("消息没有发出去：通道未建立", bad = true)
            return
        }

        stream?.stop()
        stream = HermesStreamClient(sessionId, HermesEngine.streamPort()) { kind, delta ->
            ui { onDelta(kind, delta) }
        }.also { it.start() }
    }

    fun cancel() {
        if (!busy) return
        HermesSessionClient.cancelTurn(sessionId)
        finish("已停下")
    }

    private fun finish(reason: String) {
        if (!busy) return
        busy = false
        stream?.stop()
        stream = null
        if (reason.isNotEmpty()) note(reason)
    }

    private fun onDelta(kind: String, delta: String) {
        if (delta.isEmpty()) return
        when (kind) {
            "text" -> {
                sawText = true
                appendReply(delta)
            }

            "reasoning" -> {
                sawThought = true
                appendThought(delta)
            }
        }
    }

    private fun onEvent(event: JSONObject) = ui {
        val data = event.optJSONObject("data")
        when (event.optString("type")) {
            "assistant/attempt" -> {
                sawText = false
                sawThought = false
            }

            "assistant/message" -> appendMessage(data?.opt("message"))

            "tool/call" -> {
                val callId = data?.optString("callId").orEmpty()
                val name = data?.optString("name").orEmpty().ifEmpty { "tool" }
                items.add(
                    HermesItem.Tool(
                        id = nextId(),
                        name = name,
                        args = shortJson(data?.opt("arguments")),
                        result = "",
                        failed = false,
                        done = false
                    )
                )
                if (callId.isNotEmpty()) openCalls[callId] = items.lastIndex
            }

            "tool/result" -> {
                val callId = data?.optString("toolCallId").orEmpty()
                    .ifEmpty { data?.optString("callId").orEmpty() }
                val message = data?.optJSONObject("message")
                val body = toolText(message)
                val failed = message?.optBoolean("isError", false) == true
                val index = openCalls.remove(callId) ?: items.indexOfLast { it is HermesItem.Tool && !it.done }
                if (index >= 0) {
                    val cur = items.getOrNull(index)
                    if (cur is HermesItem.Tool) {
                        items[index] = cur.copy(result = body, failed = failed, done = true)
                    }
                } else if (body.isNotEmpty()) {
                    items.add(HermesItem.Tool(nextId(), "tool", "", body, failed, true))
                }
            }

            "llm/retry" -> {
                val retry = data?.optInt("retry", 0) ?: 0
                val max = data?.optInt("maxRetries", 0) ?: 0
                if (retry > 0 && max > 0) note("模型请求重试 $retry/$max")
            }

            "turn/end" -> {
                val reasonObj = data?.optJSONObject("reason")
                val kind = reasonObj?.optString("kind").orEmpty()
                val detail = reasonObj?.optString("message").orEmpty()
                    .ifEmpty { reasonObj?.optString("error").orEmpty() }
                val tip = when (kind) {
                    "", "completed" -> ""
                    "aborted" -> "已中止"
                    "max-tokens" -> "输出到长度上限了"
                    "error" -> "请求失败" + if (detail.isNotEmpty()) "：$detail" else ""
                    else -> "回合结束：$kind"
                }
                finish(tip)
            }
        }
    }

    private fun appendReply(delta: String) {
        val last = items.lastOrNull()
        if (last is HermesItem.Reply) {
            items[items.lastIndex] = last.copy(text = last.text + delta)
        } else {
            items.add(HermesItem.Reply(nextId(), delta))
        }
    }

    private fun appendThought(delta: String) {
        val last = items.lastOrNull()
        if (last is HermesItem.Thought) {
            items[items.lastIndex] = last.copy(text = last.text + delta)
        } else {
            items.add(HermesItem.Thought(nextId(), delta))
        }
    }

    private fun appendMessage(message: Any?) {
        if (sawText) return
        val text = when (message) {
            is JSONObject -> blocksToText(message.opt("content"))
            is JSONArray -> blocksToText(message)
            is String -> message
            else -> ""
        }
        if (text.isNotEmpty()) appendReply(text)
    }

    private fun blocksToText(content: Any?): String {
        val arr = content as? JSONArray ?: return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val block = arr.optJSONObject(i) ?: continue
            if (block.optString("type") == "text") sb.append(block.optString("text"))
        }
        return sb.toString()
    }

    private fun toolText(message: JSONObject?): String {
        if (message == null) return ""
        val text = blocksToText(message.opt("content"))
        if (text.isNotEmpty()) return text
        return message.optString("text")
    }

    private fun shortJson(raw: Any?): String {
        val text = when (raw) {
            is JSONObject -> raw.toString()
            is String -> raw
            else -> return ""
        }
        val flat = text.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
        return if (flat.length > 240) flat.take(240) + "…" else flat
    }

    private val openCalls = HashMap<String, Int>()
}
