package com.ai.assistance.operit.core.plugins.node

import android.content.Context
import com.ai.assistance.operit.core.chat.plugins.MessageProcessingController
import com.ai.assistance.operit.core.chat.plugins.MessageProcessingExecution
import com.ai.assistance.operit.core.chat.plugins.MessageProcessingHookParams
import com.ai.assistance.operit.core.chat.plugins.MessageProcessingPlugin
import com.ai.assistance.operit.util.AppLogger
import com.ai.assistance.operit.util.stream.Stream
import com.ai.assistance.operit.util.stream.stream
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

class HermesChatPlugin : MessageProcessingPlugin {

    override val id: String = "hermes-dsh-session"

    override suspend fun createExecutionIfMatched(params: MessageProcessingHookParams): MessageProcessingExecution? {
        if (!HermesSessionClient.isReady()) {
            if (HermesEngine.isRunning()) {
                params.onNonFatalError("DSHA 引擎还在启动，请稍后再试")
            } else {
                params.onNonFatalError("DSHA 引擎未运行，本次由 Operit 原有模型回答")
            }
            return null
        }
        val chatId = params.chatId
        val text = params.messageContent
        if (text.isBlank()) return null

        val sessionId = HermesSessionClient.conversationKey(chatId)
        val controller = TurnController(sessionId)
        val done = CompletableDeferred<String>()

        HermesEventRenderer.reset()

        val started = HermesSessionClient.startTurn(
            sessionId = sessionId,
            text = text,
            onEvent = { event -> controller.onEvent(event) },
            onDone = { reason -> done.complete(reason) }
        )
        if (!started) return null

        val streamClient = HermesStreamClient(
            sessionId = sessionId,
            port = HermesEngine.streamPort(),
            onDelta = { kind, t -> controller.onDelta(kind, t) }
        )
        streamClient.start()

        AppLogger.i(TAG, "已交给 DSHA：session=$sessionId")

        val stream: Stream<String> = stream {
            val deadline = System.currentTimeMillis() + TURN_TIMEOUT_MS
            var lastActivity = System.currentTimeMillis()
            var killed = false
            while (System.currentTimeMillis() < deadline) {
                val chunk = controller.poll(200)
                if (chunk != null) {
                    emit(chunk)
                    lastActivity = System.currentTimeMillis()
                    continue
                }
                if (done.isCompleted) break
                if (controller.isTurnEnded()) break
                if (!HermesEngine.isRunning() || !HermesSessionClient.isReady()) {
                    killed = true
                    break
                }
                if (System.currentTimeMillis() - lastActivity > IDLE_TIMEOUT_MS) {
                    killed = true
                    break
                }
            }
            if (killed) {
                emit("\n\n（连接已中断：DSHA 引擎被系统终止或长时间无响应）")
            }
            while (true) {
                val chunk = controller.poll(0) ?: break
                emit(chunk)
            }
            controller.finish()
            streamClient.stop()
            val reason = done.getCompleted()
            if (reason.isNotEmpty()) emit("\n\n（$reason）")
        }

        return MessageProcessingExecution(controller, stream)
    }

    private class TurnController(private val sessionId: String) : MessageProcessingController {

        private val pending = java.util.concurrent.LinkedBlockingQueue<String>()
        private val closed = AtomicBoolean(false)
        private val openToolIds = java.util.Collections.synchronizedSet(HashSet<String>())

        fun onEvent(event: JSONObject) {
            if (closed.get()) return
            val type = event.optString("type")
            val data = event.optJSONObject("data")
            when (type) {
                "turn/end" -> {
                    turnEnded = true
                    val reasonObj = data?.optJSONObject("reason")
                    val kind = reasonObj?.optString("kind").orEmpty()
                    if (kind.isNotEmpty() && kind != "completed") {
                        val detail = reasonObj?.optString("message").orEmpty()
                            .ifEmpty { reasonObj?.optString("error").orEmpty() }
                            .ifEmpty { reasonObj?.opt("cause")?.toString().orEmpty() }
                        val tip = when (kind) {
                            "error" -> "模型请求失败" + if (detail.isNotEmpty()) "：$detail" else "（可能是密钥或网络问题）"
                            "aborted" -> "已中止"
                            "max-tokens" -> "输出超出长度上限"
                            else -> "回合结束：$kind"
                        }
                        pending.offer("\n\n（$tip）")
                    }
                }

                "llm/retry" -> {
                    val retry = data?.optInt("retry", 0) ?: 0
                    val max = data?.optInt("maxRetries", 0) ?: 0
                    if (retry > 0 && max > 0) {
                        pending.offer("\n（模型请求重试 $retry/$max）")
                    }
                }

                "assistant/message", "assistant/attempt" -> {
                    val message = data?.opt("message")
                    if (type == "assistant/attempt") {
                        streamedText = false
                        streamedReasoning = false
                    }
                    appendAssistant(message)
                }

                "tool/call" -> {
                    val callId = data?.optString("callId").orEmpty()
                    val name = data?.optString("name").orEmpty()
                    val args = parseArgs(data?.opt("arguments"))
                    closeThinking()
                    if (callId.isNotEmpty()) openToolIds.add(callId)
                    pending.offer(HermesEventRenderer.toolOpen(callId, name, args))
                }

                "tool/result" -> {
                    val callId = data?.optString("toolCallId").orEmpty()
                        .ifEmpty { data?.optString("callId").orEmpty() }
                    val message = data?.optJSONObject("message")
                    val text = extractToolText(message)
                    val isError = message?.optBoolean("isError", false) == true ||
                        data?.opt("error") != null && data?.opt("error") != org.json.JSONObject.NULL
                    if (callId.isNotEmpty()) openToolIds.remove(callId)
                    pending.offer(HermesEventRenderer.toolResultText(callId, text, isError))
                }
            }
        }

        private fun appendAssistant(message: Any?) {
            when (message) {
                is JSONObject -> {
                    val content = message.opt("content")
                    if (content is org.json.JSONArray) {
                        for (i in 0 until content.length()) {
                            val block = content.opt(i)
                            if (block is JSONObject) appendBlock(block)
                        }
                    }
                }

                is org.json.JSONArray -> {
                    for (i in 0 until message.length()) {
                        val block = message.opt(i)
                        if (block is JSONObject) appendBlock(block)
                    }
                }
            }
        }

        fun onDelta(kind: String, text: String) {
            if (closed.get()) return
            when (kind) {
                "text" -> {
                    closeThinking()
                    streamedText = true
                    pending.offer(HermesEventRenderer.text(text))
                }

                "reasoning" -> {
                    if (!thinkingOpen) {
                        thinkingOpen = true
                        pending.offer(HermesEventRenderer.thinkingOpen())
                    }
                    streamedReasoning = true
                    pending.offer(text)
                }
            }
        }

        private fun appendBlock(block: JSONObject) {
            when (block.optString("type")) {
                "text" -> {
                    val t = block.optString("text")
                    if (t.isNotEmpty() && !streamedText) {
                        closeThinking()
                        pending.offer(HermesEventRenderer.text(t))
                    }
                }

                "reasoning" -> {
                    val t = block.optString("text")
                    if (t.isNotEmpty() && !streamedReasoning) thinkBuffer.append(t)
                }

                "tool-call" -> closeThinking()
            }
        }

        private fun parseArgs(raw: Any?): JSONObject? = when (raw) {
            is JSONObject -> raw
            is String -> runCatching { JSONObject(raw) }.getOrNull()
            else -> null
        }

        private fun extractToolText(message: JSONObject?): String {
            if (message == null) return ""
            val content = message.opt("content")
            if (content is org.json.JSONArray) {
                val sb = StringBuilder()
                for (i in 0 until content.length()) {
                    val block = content.opt(i)
                    if (block is JSONObject && block.optString("type") == "text") {
                        sb.append(block.optString("text"))
                    }
                }
                return sb.toString()
            }
            return message.optString("text")
        }

        private val thinkBuffer = StringBuilder()

        @Volatile
        private var streamedText = false

        @Volatile
        private var streamedReasoning = false

        @Volatile
        private var thinkingOpen = false

        private fun closeThinking() {
            if (thinkingOpen) {
                pending.offer(HermesEventRenderer.thinkingClose())
                thinkingOpen = false
                thinkBuffer.setLength(0)
                return
            }
            if (thinkBuffer.isEmpty()) return
            pending.offer(HermesEventRenderer.thinkingOpen())
            pending.offer(thinkBuffer.toString())
            pending.offer(HermesEventRenderer.thinkingClose())
            thinkBuffer.setLength(0)
        }

        fun poll(waitMs: Long): String? {
            return if (waitMs <= 0) pending.poll() else pending.poll(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        }

        fun finish() {
            closeThinking()
        }

        @Volatile
        private var turnEnded = false

        fun isTurnEnded(): Boolean = turnEnded

        override fun cancel() {
            if (closed.compareAndSet(false, true)) {
                HermesSessionClient.cancelTurn(sessionId)
            }
        }
    }

    companion object {
        private const val TAG = "HermesChat"
        private const val TURN_TIMEOUT_MS = 600_000L
        private const val IDLE_TIMEOUT_MS = 120_000L
    }
}
