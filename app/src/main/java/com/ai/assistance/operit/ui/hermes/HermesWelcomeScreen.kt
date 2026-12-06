package com.ai.assistance.operit.ui.hermes

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import kotlinx.coroutines.delay

private val BgDeep = Color(0xFF07080A)
private val Card = Color(0xFF111316)
private val CardLine = Color(0xFF25282D)
private val Blue = Color(0xFF4D8DFF)
private val BlueHi = Color(0xFF7FB0FF)
private val T1 = Color(0xFFECEEF2)
private val T2 = Color(0xFFA2A8B2)
private val T3 = Color(0xFF6A7079)
private val T4 = Color(0xFF454A52)

/**
 * 开屏欢迎页。
 *
 * 三件事按 90ms 错开上浮：鲸鱼 → 标题 → 三条能力 → 按钮。
 * 顺序是刻意的：先给品牌落点，再给"它能干什么"，最后才出现唯一可点的按钮，
 * 避免用户还没看懂就被按钮吸引着乱点。
 */
@Composable
fun HermesWelcomeScreen(onStart: () -> Unit) {
    val mark = remember { Animatable(0f) }
    val title = remember { Animatable(0f) }
    val steps = remember { Animatable(0f) }
    val action = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        mark.animateTo(1f, tween(700))
        title.animateTo(1f, tween(520))
        delay(60)
        steps.animateTo(1f, tween(560))
        delay(80)
        action.animateTo(1f, tween(460))
    }

    Box(
            modifier =
                    Modifier.fillMaxSize()
                            .background(BgDeep)
                            .background(
                                    Brush.radialGradient(
                                            colors =
                                                    listOf(
                                                            Color(0x384D8DFF),
                                                            Color(0x00000000)
                                                    )
                                    )
                            )
    ) {
        Column(
                modifier =
                        Modifier.fillMaxSize()
                                .padding(horizontal = 28.dp)
                                .padding(top = 72.dp, bottom = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.weight(0.6f))

            Image(
                    painter = painterResource(R.drawable.ic_hermes_foreground),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier =
                            Modifier.size(160.dp)
                                    .graphicsLayer {
                                        alpha = mark.value
                                        scaleX = 0.86f + mark.value * 0.14f
                                        scaleY = 0.86f + mark.value * 0.14f
                                    }
            )

            Spacer(Modifier.height(18.dp))

            Text(
                    text = "HERMES",
                    fontSize = 27.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = T1,
                    letterSpacing = 7.sp,
                    modifier =
                            Modifier.graphicsLayer {
                                alpha = title.value
                                translationY = (1f - title.value) * 14f
                            }
            )

            Spacer(Modifier.height(10.dp))

            Text(
                    text = "一个真正会动手的 AI",
                    fontSize = 13.sp,
                    color = T2,
                    textAlign = TextAlign.Center,
                    modifier =
                            Modifier.graphicsLayer {
                                alpha = title.value
                                translationY = (1f - title.value) * 14f
                            }
            )

            Spacer(Modifier.height(36.dp))

            Column(
                    modifier =
                            Modifier.fillMaxWidth()
                                    .graphicsLayer {
                                        alpha = steps.value
                                        translationY = (1f - steps.value) * 16f
                                    },
                    verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                CapabilityRow("01", "工具调用", "读写文件、执行命令、联网搜索")
                CapabilityRow("02", "操控手机", "看屏幕、点按、打开应用")
                CapabilityRow("03", "加载插件", "能力可扩展，装什么有什么")
            }

            Spacer(Modifier.weight(1f))

            Box(
                    modifier =
                            Modifier.fillMaxWidth()
                                    .height(50.dp)
                                    .graphicsLayer { alpha = action.value }
                                    .background(Blue, RoundedCornerShape(999.dp))
                                    .clickable(
                                            enabled = action.value > 0.9f,
                                            onClick = onStart
                                    ),
                    contentAlignment = Alignment.Center
            ) {
                Text(
                        text = "开始",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF04101F)
                )
            }

            Spacer(Modifier.height(14.dp))

            Text(
                    text = "v1.0 · 首次启动",
                    fontSize = 11.sp,
                    color = T4,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.graphicsLayer { alpha = action.value }
            )
        }
    }
}

@Composable
private fun CapabilityRow(num: String, title: String, desc: String) {
    Row(
            modifier =
                    Modifier.fillMaxWidth()
                            .background(Card, RoundedCornerShape(16.dp))
                            .border(1.dp, CardLine, RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.Top
    ) {
        Text(
                text = num,
                fontSize = 11.sp,
                color = Blue,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(top = 2.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(text = title, fontSize = 14.sp, color = T1, fontWeight = FontWeight.Medium)
            Text(text = desc, fontSize = 11.5.sp, color = T3, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
