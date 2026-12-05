package com.ai.assistance.operit.ui.hermes

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.plugins.node.HermesPluginStore

private val Blue = Color(0xFF4D8DFF)
private val BlueHi = Color(0xFF7FB0FF)
private val BlueDeep = Color(0xFF132038)
private val BlueLo = Color(0xFF2A4B85)
private val BgPage = Color(0xFF0B0C0E)
private val BgCard = Color(0xFF111316)
private val BgRaise = Color(0xFF181A1E)
private val Line = Color(0xFF25282D)
private val LineStrong = Color(0xFF33373D)
private val T1 = Color(0xFFECEEF2)
private val T2 = Color(0xFFA2A8B2)
private val T3 = Color(0xFF6A7079)
private val T4 = Color(0xFF454A52)
private val Ok = Color(0xFF3FB27F)

/**
 * 插件页。
 *
 * 三块：已启用 / 已停用 / 引擎状态。顶部一行说明插件从哪来。
 * 开关是即时生效的，但引擎要重启才会真正装载，所以底部给一个重启按钮。
 */
@Composable
fun HermesPluginScreen(
        plugins: List<HermesPluginStore.Plugin>,
        engineRunning: Boolean,
        onToggle: (String, Boolean) -> Unit,
        onRestart: () -> Unit
) {
    val enabled = plugins.filter { it.enabled }
    val disabled = plugins.filter { !it.enabled }

    LazyColumn(
            modifier = Modifier.fillMaxSize().background(BgPage),
            contentPadding =
                    androidx.compose.foundation.layout.PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = 96.dp
                    ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { PluginHeader(engineRunning, onRestart) }

        if (plugins.isEmpty()) {
            item { EmptyHint() }
        }

        if (enabled.isNotEmpty()) {
            item { GroupTitle("已启用 · ${enabled.size}") }
            items(enabled, key = { it.name }) { p ->
                PluginRow(p, onToggle)
            }
        }

        if (disabled.isNotEmpty()) {
            item { GroupTitle("已停用 · ${disabled.size}") }
            items(disabled, key = { it.name }) { p ->
                PluginRow(p, onToggle)
            }
        }
    }
}

@Composable
private fun PluginHeader(engineRunning: Boolean, onRestart: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                    modifier =
                            Modifier.size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (engineRunning) Ok else T4)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                    text = if (engineRunning) "引擎运行中" else "引擎未运行",
                    fontSize = 13.sp,
                    color = T2,
                    fontFamily = FontFamily.Monospace
            )
            Spacer(Modifier.weight(1f))
            Box(
                    modifier =
                            Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(BlueDeep)
                                    .border(1.dp, BlueLo, RoundedCornerShape(999.dp))
                                    .clickable { onRestart() }
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text("重启引擎", fontSize = 12.5.sp, color = BlueHi, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
                text = "插件放在 Download/Hermes/plugins/ 下，每个目录一个插件。开关改动后重启引擎生效。",
                fontSize = 12.sp,
                color = T3,
                lineHeight = 18.sp
        )
    }
}

@Composable
private fun GroupTitle(text: String) {
    Text(
            text = text,
            fontSize = 11.sp,
            color = T4,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun EmptyHint() {
    Column(
            modifier =
                    Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(BgCard)
                            .border(1.dp, Line, RoundedCornerShape(16.dp))
                            .padding(24.dp)
    ) {
        Text("还没有插件", fontSize = 15.sp, color = T1, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Text(
                text = "在手机 Download/Hermes/plugins/ 建一个文件夹，里面放 package.json 和 index.mjs，就成了一个插件。",
                fontSize = 12.5.sp,
                color = T2,
                lineHeight = 19.sp
        )
        Spacer(Modifier.height(12.dp))
        Box(
                modifier =
                        Modifier.clip(RoundedCornerShape(10.dp))
                                .background(BgRaise)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                    text = "plugins/\n  my-plugin/\n    package.json\n    index.mjs",
                    fontSize = 11.5.sp,
                    color = T3,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun PluginRow(
        plugin: HermesPluginStore.Plugin,
        onToggle: (String, Boolean) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)

    Column(
            modifier =
                    Modifier.fillMaxWidth()
                            .clip(shape)
                            .background(BgCard)
                            .border(1.dp, Line, shape)
                            .clickable { expanded = !expanded }
                            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                    modifier =
                            Modifier.size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(BgRaise)
                                    .border(1.dp, Line, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
            ) {
                Text(
                        text = plugin.name.firstOrNull()?.uppercase() ?: "?",
                        fontSize = 14.sp,
                        color = if (plugin.enabled) Blue else T3,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                        text = plugin.name,
                        fontSize = 14.5.sp,
                        color = if (plugin.enabled) T1 else T2,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                )
                Text(
                        text = buildString {
                            if (plugin.version.isNotEmpty()) append("v${plugin.version} · ")
                            append(formatSize(plugin.sizeBytes))
                            if (plugin.entry.isNotEmpty()) append(" · ${plugin.entry}")
                        },
                        fontSize = 11.5.sp,
                        color = T3,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            HermesSwitch(
                    checked = plugin.enabled,
                    onChange = { onToggle(plugin.name, it) }
            )
        }

        if (plugin.description.isNotEmpty() && expanded) {
            Spacer(Modifier.height(10.dp))
            Text(
                    text = plugin.description,
                    fontSize = 12.5.sp,
                    color = T2,
                    lineHeight = 19.sp
            )
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Box(
                    modifier =
                            Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(BgPage)
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                        text =
                                buildString {
                                    append("目录  ")
                                    append(plugin.dir.absolutePath)
                                    append("\n")
                                    if (plugin.author.isNotEmpty()) {
                                        append("作者  ")
                                        append(plugin.author)
                                        append("\n")
                                    }
                                    append("入口  ")
                                    append(plugin.entry)
                                },
                        fontSize = 11.5.sp,
                        color = T3,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp
                )
            }
        }
    }
}

/**
 * 开关。圆点用弹簧滑过去，比线性更有手感。
 */
@Composable
private fun HermesSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val offset by
            animateFloatAsState(
                    targetValue = if (checked) 18f else 0f,
                    animationSpec = tween(durationMillis = 200),
                    label = "switch"
            )
    Box(
            modifier =
                    Modifier.width(42.dp)
                            .height(25.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (checked) Blue else BgRaise)
                            .border(
                                    1.dp,
                                    if (checked) Blue else LineStrong,
                                    RoundedCornerShape(999.dp)
                            )
                            .clickable { onChange(!checked) },
            contentAlignment = Alignment.CenterStart
    ) {
        Box(
                modifier =
                        Modifier.offset(x = (3 + offset).dp, y = 0.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color.White)
        )
    }
}

private fun formatSize(bytes: Long): String =
        when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            else -> String.format("%.1f MB", bytes / 1048576.0)
        }
