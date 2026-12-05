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
        val shown = displayName(name)
        val sb = StringBuilder()
        sb.append("\n<tool name=\"").append(escape(shown)).append("\">")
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

    fun toolResultText(callId: String, text: String, isError: Boolean): String {
        val name = displayName(toolCallIds.remove(callId) ?: "tool")
        val status = if (isError) "error" else "success"
        val sb = StringBuilder()
        sb.append("\n<tool_result name=\"").append(escape(name)).append("\" status=\"").append(status).append("\">\n")
        sb.append("<content>\n")
        sb.append(escape(if (text.isBlank()) "（无内容）" else text))
        sb.append("\n</content>\n")
        sb.append("</tool_result>\n")
        return sb.toString()
    }

    private fun displayName(raw: String): String {
        val i = raw.indexOf("__", raw.indexOf("__") + 2)
        return if (raw.startsWith("mcp__") && i > 0) raw.substring(i + 2) else raw
    }

    fun thinkingOpen(): String = "\n<think>\n"

    fun thinkingClose(): String = "\n</think>\n"

    fun text(value: String): String = value

    private fun valueText(v: Any?): String = when (v) {
        null, JSONObject.NULL -> ""
        is JSONObject -> v.toString()
        is JSONArray -> v.toString()
        else -> v.toString()
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
