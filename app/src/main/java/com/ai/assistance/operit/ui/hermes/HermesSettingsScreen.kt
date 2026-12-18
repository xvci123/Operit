package com.ai.assistance.operit.ui.hermes

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val P = HermesTokens.Palette

data class HermesSettingsState(
    val apiKey: String,
    val model: String,
    val permission: String,
    val mode: String,
    val baseUrl: String = ""
)

@Composable
fun HermesSettingsScreen(
    state: HermesSettingsState,
    engineAlive: Boolean,
    onSaveKey: (String) -> Unit,
    onSaveModel: (String) -> Unit,
    onSaveBaseUrl: (String) -> Unit,
    onSavePermission: (String) -> Unit,
    onSaveMode: (String) -> Unit,
    onRestart: () -> Unit,
    onBack: () -> Unit
) {
    var key by remember(state.apiKey) { mutableStateOf(state.apiKey) }
    var model by remember(state.model) { mutableStateOf(state.model) }
    var baseUrl by remember(state.baseUrl) { mutableStateOf(state.baseUrl) }
    var reveal by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }

    val keyOk = key.trim().length >= 20

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(P.bg)
            .padding(horizontal = 20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "返回",
                color = P.textMuted,
                fontSize = 14.sp,
                modifier = Modifier
                    .clickable { onBack() }
                    .padding(vertical = 8.dp, horizontal = 4.dp)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "设置",
                color = P.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(52.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            GroupTitle("密钥")

            HermesField(
                label = "API Key",
                value = key,
                placeholder = "sk-...",
                secret = !reveal,
                onValueChange = { key = it }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (keyOk) "格式看起来对" else "至少 20 位",
                    color = if (keyOk) P.success else P.textFaint,
                    fontSize = 11.5.sp
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (reveal) "隐藏" else "显示",
                    color = P.primary,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clickable { reveal = !reveal }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                )
            }

            HermesButton(
                text = "保存密钥",
                enabled = keyOk,
                primary = true,
                onClick = {
                    onSaveKey(key.trim())
                    note = "密钥已保存"
                }
            )

            Spacer(Modifier.height(24.dp))
            GroupTitle("模型")

            HermesField(
                label = "模型名",
                value = model,
                placeholder = "deepseek-v4-flash",
                secret = false,
                onValueChange = { model = it }
            )

            HermesField(
                label = "接口地址（留空用官方）",
                value = baseUrl,
                placeholder = "https://api.deepseek.com",
                secret = false,
                onValueChange = { baseUrl = it }
            )

            HermesButton(
                text = "保存接口地址",
                enabled = true,
                primary = false,
                onClick = {
                    onSaveBaseUrl(baseUrl.trim())
                    note = "接口地址已保存"
                }
            )

            HermesButton(
                text = "保存模型",
                enabled = model.isNotBlank(),
                primary = false,
                onClick = {
                    onSaveModel(model.trim())
                    note = "模型已保存"
                }
            )

            Spacer(Modifier.height(24.dp))
            GroupTitle("手机权限")

            HermesChoice(
                options = listOf(
                    Triple("STANDARD", "普通", "只能看，不能操作"),
                    Triple("ACCESSIBILITY", "无障碍", "能看屏、点按、滑屏"),
                    Triple("ROOT", "Root", "全部能力")
                ),
                selected = state.permission,
                onSelect = { onSavePermission(it) }
            )

            Spacer(Modifier.height(24.dp))
            GroupTitle("DSHA 模式")

            HermesChoice(
                options = listOf(
                    Triple("plan", "创造模式", "先出方案再动手"),
                    Triple("read-only", "只读", "能看不能改"),
                    Triple("workspace-write", "工作区可写", "能改工作区"),
                    Triple("danger-full-access", "完全访问", "什么都能做")
                ),
                selected = state.mode,
                onSelect = { onSaveMode(it) }
            )

            Spacer(Modifier.height(28.dp))
            GroupTitle("引擎")

            HermesButton(
                text = "重启引擎（改完配置生效）",
                enabled = true,
                primary = false,
                onClick = {
                    onRestart()
                    note = "正在重启引擎"
                }
            )

            AnimatedVisibility(visible = note.isNotEmpty()) {
                Text(
                    text = note,
                    color = P.textMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun GroupTitle(text: String) {
    Text(
        text = text,
        color = P.textFaint,
        fontSize = 11.sp,
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}

@Composable
private fun HermesField(
    label: String,
    value: String,
    placeholder: String,
    secret: Boolean,
    onValueChange: (String) -> Unit
) {
    Column {
        Text(text = label, color = P.textSecondary, fontSize = 12.5.sp)
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(P.surface, RoundedCornerShape(12.dp))
                .border(1.dp, P.outline, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            if (value.isEmpty()) {
                Text(text = placeholder, color = P.textFaint, fontSize = 14.sp)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = P.text, fontSize = 14.sp),
                cursorBrush = SolidColor(P.primary),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun HermesButton(
    text: String,
    enabled: Boolean,
    primary: Boolean,
    onClick: () -> Unit
) {
    val fill = when {
        !enabled -> P.surfaceHigh
        primary -> P.primary
        else -> P.surface
    }
    val ink = when {
        !enabled -> P.textFaint
        primary -> P.bg
        else -> P.text
    }
    Box(
        modifier = Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .height(44.dp)
            .background(fill, RoundedCornerShape(12.dp))
            .border(1.dp, if (primary && enabled) P.primary else P.outline, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = ink, fontSize = 14.sp)
    }
}

@Composable
private fun HermesChoice(
    options: List<Triple<String, String, String>>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, title, desc) ->
            val on = id == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (on) P.primaryDeep else P.surface, RoundedCornerShape(12.dp))
                    .border(1.dp, if (on) P.primaryLine else P.outline, RoundedCornerShape(12.dp))
                    .clickable { onSelect(id) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(if (on) P.primary else P.outlineStrong, CircleShape)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, color = P.text, fontSize = 14.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(text = desc, color = P.textMuted, fontSize = 11.5.sp)
                }
            }
        }
    }
}
