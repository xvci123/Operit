package com.ai.assistance.operit.core.plugins.node

import org.json.JSONArray
import org.json.JSONObject

object HermesEventRenderer {

    private val toolCallIds = HashMap<String, String>()

    fun reset() {
        toolCallIds.clear()
    }

    fun toolOpen(callId: String, name: String, args: JSONObject?): String {
        toolCallIds[callId] = name
        val sb = StringBuilder()
        sb.append("\n<tool name=\"").append(escape(name)).append("\">")
        if (args != null) {
            val keys = args.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = args.opt(k)
                sb.append("\n<param name=\"").append(escape(k)).append("\">")
                sb.append(escape(valueText(v)))
                sb.append("</param>")
            }
        }
        sb.append("\n</tool>\n")
        return sb.toString()
    }

    fun toolClose(callId: String, result: JSONObject?): String {
        val name = toolCallIds.remove(callId) ?: "tool"
        val text = extractResultText(result)
        val sb = StringBuilder()
        sb.append("\n<tool_result name=\"").append(escape(name)).append("\">\n")
        sb.append(escape(text))
        sb.append("\n</tool_result>\n")
        return sb.toString()
    }

    fun thinkingOpen(): String = "\n<think>\n"

    fun thinkingClose(): String = "\n</think>\n"

    fun text(value: String): String = value

    private fun extractResultText(result: JSONObject?): String {
        if (result == null) return ""
        val content = result.opt("content")
        if (content is JSONArray) {
            val sb = StringBuilder()
            for (i in 0 until content.length()) {
                val item = content.opt(i)
                if (item is JSONObject && item.optString("type") == "text") {
                    sb.append(item.optString("text"))
                }
            }
            if (sb.isNotEmpty()) return sb.toString()
        }
        val direct = result.optString("text")
        if (direct.isNotEmpty()) return direct
        val isError = result.optBoolean("isError", false)
        val body = result.toString()
        return if (isError) "出错：$body" else body
    }

    private fun valueText(v: Any?): String = when (v) {
        null, JSONObject.NULL -> ""
        is JSONObject -> v.toString()
        is JSONArray -> v.toString()
        else -> v.toString()
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
