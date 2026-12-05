package com.ai.assistance.operit.core.plugins.node

import com.ai.assistance.operit.util.ChatMarkupRegex
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HermesEventRendererTest {

    @Test
    fun `tool result is parseable by the chat UI`() {
        HermesEventRenderer.reset()
        HermesEventRenderer.toolOpen("c1", "get_page_info", JSONObject())

        val xml = HermesEventRenderer.toolResultText("c1", "屏幕上有 3 个按钮", false)

        val name = ChatMarkupRegex.nameAttr.find(xml)?.groupValues?.getOrNull(1)
        val status = ChatMarkupRegex.statusAttr.find(xml)?.groupValues?.getOrNull(1)
        val content = ChatMarkupRegex.contentTag.find(xml)?.groupValues?.getOrNull(1)?.trim()

        assertEquals("get_page_info", name)
        assertEquals("success", status)
        assertEquals("屏幕上有 3 个按钮", content)
    }

    @Test
    fun `failed tool result carries error status`() {
        HermesEventRenderer.reset()
        HermesEventRenderer.toolOpen("c2", "tap", JSONObject())

        val xml = HermesEventRenderer.toolResultText("c2", "权限不足", true)

        assertEquals("error", ChatMarkupRegex.statusAttr.find(xml)?.groupValues?.getOrNull(1))
        assertEquals("权限不足", ChatMarkupRegex.contentTag.find(xml)?.groupValues?.getOrNull(1)?.trim())
    }

    @Test
    fun `blank tool result still renders a visible content block`() {
        HermesEventRenderer.reset()
        HermesEventRenderer.toolOpen("c3", "swipe", JSONObject())

        val xml = HermesEventRenderer.toolResultText("c3", "   ", false)

        val content = ChatMarkupRegex.contentTag.find(xml)?.groupValues?.getOrNull(1)?.trim()
        assertTrue("空结果也要有内容块，否则界面显示为空", !content.isNullOrEmpty())
    }

    @Test
    fun `tool call includes parameters and survives escaping`() {
        HermesEventRenderer.reset()
        val args = JSONObject().apply {
            put("x", 540)
            put("label", "a<b>&c")
        }

        val xml = HermesEventRenderer.toolOpen("c4", "tap", args)

        val name = ChatMarkupRegex.nameAttr.find(xml)?.groupValues?.getOrNull(1)
        assertEquals("tap", name)
        assertTrue("参数名要出现", xml.contains("name=\"x\""))
        assertTrue("尖括号与 & 必须转义，否则 XML 会被截断", xml.contains("a&lt;b&gt;&amp;c"))
        assertTrue("不能出现未转义的裸标签", !xml.contains("a<b>"))
    }

    @Test
    fun `result without a preceding call still renders`() {
        HermesEventRenderer.reset()

        val xml = HermesEventRenderer.toolResultText("missing", "孤立结果", false)

        assertTrue(xml.contains("<tool_result"))
        assertEquals("孤立结果", ChatMarkupRegex.contentTag.find(xml)?.groupValues?.getOrNull(1)?.trim())
    }
}
