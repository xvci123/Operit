package com.ai.assistance.operit.ui.hermes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send

private val P = HermesTokens.Palette

@Composable
fun HermesMainScreen(
    chat: HermesChat,
    engineAlive: Boolean,
    channelReady: Boolean,
    onRestart: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }

    LaunchedEffect(chat.items.size) {
        if (chat.items.isNotEmpty()) {
            listState.animateScrollToItem(chat.items.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(P.bg)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        HermesTopBar(
            engineAlive = engineAlive,
            channelReady = channelReady,
            busy = chat.busy,
            onRestart = onRestart,
            onOpenSettings = onOpenSettings
        )

        Box(modifier = Modifier.weight(1f)) {
            if (chat.items.isEmpty()) {
                HermesIdle(channelReady = channelReady)
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(chat.items, key = { it.id }) { item -> HermesItemRow(item) }
                }
            }
        }

        HermesComposer(
            draft = draft,
            busy = chat.busy,
            enabled = channelReady,
            onDraftChange = { draft = it },
            onSend = {
                val text = draft
                draft = ""
                chat.send(text)
            },
            onStop = { chat.cancel() }
        )
    }
}

@Composable
private fun HermesTopBar(
    engineAlive: Boolean,
    channelReady: Boolean,
    busy: Boolean,
    onRestart: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val dotColor = when {
        channelReady -> P.success
        engineAlive -> P.primary
        else -> P.danger
    }
    val label = when {
        channelReady -> if (busy) "运行中" else "就绪"
        engineAlive -> "启动中"
        else -> "未启动"
    }

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(dotColor, CircleShape)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Hermes",
                color = P.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.4.sp
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = label,
                color = P.textMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp)
            )
            Spacer(Modifier.width(14.dp))
            Text(
                text = "设置",
                color = P.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier
                    .clickable { onOpenSettings() }
                    .padding(vertical = 8.dp, horizontal = 6.dp)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(P.outline.copy(alpha = 0.55f))
        )
    }
}

@Composable
private fun HermesIdle(channelReady: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (channelReady) "直接说要做的事" else "正在把引擎接起来",
            color = P.textSecondary,
            fontSize = 15.sp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (channelReady) "它能读屏、点按、装插件、写文件" else "第一次要准备运行环境，大约 20 秒",
            color = P.textFaint,
            fontSize = 12.5.sp
        )
    }
}

@Composable
private fun HermesItemRow(item: HermesItem) {
    when (item) {
        is HermesItem.FromUser -> BoxWithConstraints(Modifier.fillMaxWidth()) {
            val bubbleLimit = maxWidth * 0.86f
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = item.text,
                    color = P.text,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier
                        .widthIn(max = bubbleLimit)
                        .background(P.primaryDeep, RoundedCornerShape(18.dp))
                        .border(1.dp, P.primaryLine.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 15.dp, vertical = 11.dp)
                )
            }
        }

        is HermesItem.Reply -> Text(
            text = item.text,
            color = P.text,
            fontSize = 15.5.sp,
            lineHeight = 24.sp,
            modifier = Modifier.fillMaxWidth()
        )

        is HermesItem.Thought -> Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(4.dp)
                    .background(P.outlineStrong, CircleShape)
            )
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                    text = "思考",
                    color = P.textFaint,
                    fontSize = 10.5.sp,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.text,
                    color = P.textMuted,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    maxLines = 12,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        is HermesItem.Tool -> HermesToolCard(item)

        is HermesItem.Note -> Text(
            text = item.text,
            color = if (item.bad) P.danger else P.textFaint,
            fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth(),
            lineHeight = 18.sp
        )

        is HermesItem.Todo -> HermesTodoCard(item)

        is HermesItem.Compact -> HermesCompactLine(item)

        is HermesItem.Usage -> HermesUsageBar(item)

        is HermesItem.Title -> Text(
            text = "「" + item.title + "」",
            color = P.textFaint,
            fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth()
        )

        is HermesItem.Ask -> HermesAskCard(item)

        is HermesItem.Deliverable -> HermesDeliverableCard(item)
    }
}

@Composable
private fun HermesTodoCard(item: HermesItem.Todo) {
    var open by remember(item.id) { mutableStateOf(true) }
    val doneCount = item.lines.count { it.done }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(P.surface, RoundedCornerShape(14.dp))
            .border(1.dp, P.outline.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
            .clickable { open = !open }
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "待办",
                color = P.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$doneCount/${item.lines.size}",
                color = P.textFaint,
                fontSize = 11.5.sp
            )
        }

        AnimatedVisibility(visible = open) {
            Column(modifier = Modifier.padding(top = 9.dp)) {
                item.lines.forEach { line ->
                    Row(
                        modifier = Modifier.padding(vertical = 3.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 5.dp)
                                .size(6.dp)
                                .background(
                                    if (line.done) P.success else P.outlineStrong,
                                    CircleShape
                                )
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            text = line.text,
                            color = if (line.done) P.textFaint else P.textSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HermesCompactLine(item: HermesItem.Compact) {
    val text = when (item.phase) {
        "start" -> "正在整理上下文…"
        "prune" -> item.detail.ifEmpty { "裁掉了旧工具结果" }
        "summary" -> "上下文已压缩" + if (item.detail.isNotEmpty()) "：" + item.detail.take(120) else ""
        else -> "上下文整理完成"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .background(if (item.phase == "start") P.primary else P.textFaint, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            color = P.textFaint,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun HermesUsageBar(item: HermesItem.Usage) {
    val ratio = if (item.total > 0) (item.used.toFloat() / item.total.toFloat()).coerceIn(0f, 1f) else 0f
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "上下文",
                color = P.textFaint,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (item.total > 0) "${item.used} / ${item.total}" else "${item.used}",
                color = P.textFaint,
                fontSize = 11.sp
            )
        }
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(P.outline, CircleShape)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .height(3.dp)
                    .background(
                        if (ratio > 0.8f) P.danger else P.primary,
                        CircleShape
                    )
            )
        }
    }
}

@Composable
private fun HermesAskCard(item: HermesItem.Ask) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (item.answered) P.surface else P.primaryDeep,
                RoundedCornerShape(14.dp)
            )
            .border(
                1.dp,
                if (item.answered) P.outline else P.primaryLine,
                RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(if (item.answered) P.textFaint else P.primary, CircleShape)
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = item.title,
                color = P.text,
                fontSize = 13.5.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (item.answered) "已处理" else "等你拍板",
                color = if (item.answered) P.textFaint else P.primary,
                fontSize = 11.sp
            )
        }
        if (item.detail.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.detail,
                color = P.textMuted,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun HermesDeliverableCard(item: HermesItem.Deliverable) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(P.surface, RoundedCornerShape(14.dp))
            .border(1.dp, P.outline.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = "产出了 ${item.paths.size} 个文件",
            color = P.textSecondary,
            fontSize = 13.sp
        )
        Spacer(Modifier.height(8.dp))
        item.paths.take(8).forEach { path ->
            Text(
                text = path,
                color = P.textMuted,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun HermesToolCard(item: HermesItem.Tool) {
    var open by remember(item.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(P.surface, RoundedCornerShape(14.dp))
            .border(1.dp, P.outline.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
            .clickable { open = !open }
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(
                        when {
                            !item.done -> P.primary
                            item.failed -> P.danger
                            else -> P.success
                        },
                        CircleShape
                    )
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = item.name,
                color = P.textSecondary,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (!item.done) "执行中" else if (item.failed) "失败" else "完成",
                color = P.textFaint,
                fontSize = 11.sp
            )
        }

        if (item.args.isNotEmpty() && !open) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.args,
                color = P.textFaint,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        AnimatedVisibility(visible = open) {
            Column {
                if (item.args.isNotEmpty()) {
                    Spacer(Modifier.height(9.dp))
                    Text(
                        text = item.args,
                        color = P.textMuted,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp
                    )
                }
                if (item.result.isNotEmpty()) {
                    Spacer(Modifier.height(9.dp))
                    Text(
                        text = item.result,
                        color = if (item.failed) P.danger.copy(alpha = 0.85f) else P.textMuted,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun HermesComposer(
    draft: String,
    busy: Boolean,
    enabled: Boolean,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(P.bg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(P.outline.copy(alpha = 0.55f))
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(P.surface, RoundedCornerShape(20.dp))
                    .border(1.dp, P.outline, RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                if (draft.isEmpty()) {
                    Text(
                        text = if (enabled) "说点什么" else "等引擎就绪",
                        color = P.textFaint,
                        fontSize = 15.sp
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    enabled = enabled,
                    textStyle = TextStyle(
                        color = P.text,
                        fontSize = 15.sp,
                        lineHeight = 21.sp
                    ),
                    cursorBrush = SolidColor(P.primary),
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.width(10.dp))

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(
                        if (busy) P.surfaceHigh else if (enabled) P.primary else P.surfaceHigh,
                        CircleShape
                    )
                    .clickable(enabled = busy || (enabled && draft.isNotBlank())) {
                        if (busy) onStop() else onSend()
                    },
                contentAlignment = Alignment.Center
            ) {
                if (busy) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(P.text, RoundedCornerShape(2.dp))
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Send,
                        contentDescription = "发送",
                        tint = if (enabled) P.bg else P.textFaint,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}
