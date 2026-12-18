package com.ai.assistance.operit.ui.hermes

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.hermes.HermesAccessibilityService

private val P = HermesTokens.Palette

/**
 * 首次打开的引导：先选权限档，再填密钥，然后进主界面。
 */
@Composable
fun HermesOnboardingScreen(
    onSetPermission: (String) -> Unit,
    onSaveKey: (String) -> Unit,
    onFinish: () -> Unit
) {
    var step by remember { mutableStateOf(0) }
    var level by remember { mutableStateOf("ACCESSIBILITY") }
    var key by remember { mutableStateOf("") }
    var accessible by remember { mutableStateOf(true) }

    val context = LocalContext.current

    LaunchedEffect(step) {
        if (step == 0) accessible = HermesAccessibilityService.isReady()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(P.bg)
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(64.dp))
        Text(
            text = if (step == 0) "先选一个权限档" else "填一下密钥",
            color = P.text,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (step == 0) "决定 AI 能对手机做到哪一步，之后随时能在设置里改"
            else "去 platform.deepseek.com 申请一个，填进去就能开始说话",
            color = P.textMuted,
            fontSize = 13.sp
        )
        Spacer(Modifier.height(28.dp))

        if (step == 0) {
            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                OnboardChoice(
                    title = "无障碍",
                    desc = "能看屏、点按、滑屏（推荐）",
                    on = level == "ACCESSIBILITY",
                    onClick = { level = "ACCESSIBILITY" }
                )
                OnboardChoice(
                    title = "Root",
                    desc = "加上跑命令的能力，手机得先 root",
                    on = level == "ROOT",
                    onClick = { level = "ROOT" }
                )
                OnboardChoice(
                    title = "普通",
                    desc = "只能聊天，碰不了手机",
                    on = level == "STANDARD",
                    onClick = { level = "STANDARD" }
                )
            }

            Spacer(Modifier.height(18.dp))

            if (level == "ACCESSIBILITY") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(if (accessible) P.success else P.danger, CircleShape)
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = if (accessible) "无障碍服务已开" else "还没开无障碍服务",
                        color = if (accessible) P.textSecondary else P.textMuted,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "去开启",
                        color = P.primary,
                        fontSize = 12.5.sp,
                        modifier = Modifier
                            .clickable {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(P.surface, RoundedCornerShape(12.dp))
                    .border(1.dp, P.outline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 13.dp)
            ) {
                if (key.isEmpty()) {
                    Text(text = "sk-...", color = P.textFaint, fontSize = 14.sp)
                }
                BasicTextField(
                    value = key,
                    onValueChange = { key = it },
                    singleLine = true,
                    textStyle = TextStyle(color = P.text, fontSize = 14.sp),
                    cursorBrush = SolidColor(P.primary),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "可以先跳过，之后在设置里填",
                color = P.textFaint,
                fontSize = 11.5.sp
            )
        }

        Spacer(Modifier.weight(1f))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(P.primary, RoundedCornerShape(14.dp))
                .clickable {
                    if (step == 0) {
                        onSetPermission(level)
                        step = 1
                    } else {
                        if (key.trim().length >= 20) onSaveKey(key.trim())
                        onFinish()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (step == 0) "下一步" else "开始用",
                color = P.bg,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (step == 1) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clickable { onFinish() },
                contentAlignment = Alignment.Center
            ) {
                Text(text = "跳过", color = P.textFaint, fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun OnboardChoice(title: String, desc: String, on: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (on) P.primaryDeep else P.surface, RoundedCornerShape(12.dp))
            .border(1.dp, if (on) P.primaryLine else P.outline, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 13.dp),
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
