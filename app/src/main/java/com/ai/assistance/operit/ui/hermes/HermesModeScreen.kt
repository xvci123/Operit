package com.ai.assistance.operit.ui.hermes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.plugins.node.HermesModeStore

private val Blue = Color(0xFF4D8DFF)
private val BlueHi = Color(0xFF7FB0FF)
private val BlueDeep = Color(0xFF132038)
private val BlueLo = Color(0xFF2A4B85)
private val BgPage = Color(0xFF0B0C0E)
private val BgCard = Color(0xFF111316)
private val BgRaise = Color(0xFF181A1E)
private val Line = Color(0xFF25282D)
private val T1 = Color(0xFFECEEF2)
private val T2 = Color(0xFFA2A8B2)
private val T3 = Color(0xFF6A7079)
private val T4 = Color(0xFF454A52)
private val Ok = Color(0xFF3FB27F)

@Composable
fun HermesModeScreen(
        current: String,
        pending: String?,
        engineRunning: Boolean,
        onPick: (String) -> Unit,
        onApply: () -> Unit
) {
    val dirty = pending != null && pending != current

    LazyColumn(
            modifier = Modifier.fillMaxSize().background(BgPage),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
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
                }
                Spacer(Modifier.height(10.dp))
                Text(
                        text = "模式决定 AI 能做到哪一步。切换后需要重启引擎才生效。",
                        fontSize = 12.sp,
                        color = T3,
                        lineHeight = 18.sp
                )
            }
        }

        items(HermesModeStore.MODES.size) { i ->
            val m = HermesModeStore.MODES[i]
            ModeRow(
                    mode = m,
                    selected = (pending ?: current) == m.id,
                    applied = current == m.id,
                    onClick = { onPick(m.id) }
            )
        }

        if (dirty) {
            item {
                Spacer(Modifier.height(8.dp))
                Box(
                        modifier =
                                Modifier.fillMaxWidth()
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Blue)
                                        .clickable { onApply() },
                        contentAlignment = Alignment.Center
                ) {
                    Text(
                            text = "重启引擎以应用",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF04101F)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeRow(
        mode: HermesModeStore.Mode,
        selected: Boolean,
        applied: Boolean,
        onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)

    Row(
            modifier =
                    Modifier.fillMaxWidth()
                            .clip(shape)
                            .background(if (selected) BlueDeep else BgCard)
                            .border(1.dp, if (selected) BlueLo else Line, shape)
                            .clickable { onClick() }
                            .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
                modifier =
                        Modifier.size(20.dp)
                                .clip(CircleShape)
                                .border(
                                        2.dp,
                                        if (selected) Blue else T4,
                                        CircleShape
                                ),
                contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(Blue))
            }
        }
        Spacer(Modifier.width(13.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                        text = mode.title,
                        fontSize = 14.5.sp,
                        color = if (selected) T1 else T2,
                        fontWeight = FontWeight.Medium
                )
                if (applied) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                            text = "当前",
                            fontSize = 10.5.sp,
                            color = BlueHi,
                            fontFamily = FontFamily.Monospace,
                            modifier =
                                    Modifier.clip(RoundedCornerShape(999.dp))
                                            .background(BgRaise)
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                    text = mode.desc,
                    fontSize = 12.sp,
                    color = T3,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 2.dp)
            )
        }
        Text(
                text = mode.id,
                fontSize = 10.sp,
                color = T4,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(start = 8.dp)
        )
    }
}
