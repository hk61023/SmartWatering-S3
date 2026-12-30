package com.smartwatering.v4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwatering.v4.domain.SafetyRules
import com.smartwatering.v4.model.EventSourceTag
import com.smartwatering.v4.model.TelemetrySample
import com.smartwatering.v4.model.UiMode
import com.smartwatering.v4.model.WateringEvent
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.TabularNumStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    state: MainUiState,
    onChangeFilter: (channelId: Int, hours: Int) -> Unit
) {
    val isSimple = state.uiMode == UiMode.SIMPLE
    val allChannels = state.snapshot?.channels?.sortedBy { it.id }.orEmpty()
    val selectableChannelIds = if (isSimple) {
        val installedIds = allChannels.filter { it.installed }.map { it.id }
        if (installedIds.isNotEmpty()) installedIds else listOf(1)
    } else {
        listOf(1, 2, 3)
    }
    val effectiveChannelId = if (state.historyChannelFilter in selectableChannelIds) {
        state.historyChannelFilter
    } else {
        selectableChannelIds.first()
    }
    val activeCh = allChannels.firstOrNull { it.id == effectiveChannelId }
    val activeChThreshold = activeCh?.thresholdPct ?: 35
    val totalOnSec = remember(state.events) {
        state.events.sumOf { it.actualOnMs } / 1000.0
    }
    val timeFmt = remember {
        SimpleDateFormat(if (isSimple) "MM-dd HH:mm" else "MM-dd HH:mm:ss", Locale.CHINA)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BraunColors.BgWarmGray),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            if (isSimple) {
                SectionHeader(
                    title = "浇水记录与湿度变化",
                    subtitle = "空白段代表当时未连接或休眠省电"
                )
            } else {
                SectionHeader(
                    title = "历史趋势与浇水事件",
                    subtitle = "设备: ${state.activeDevice?.deviceId ?: "-"} · 离线/休眠段留白不连线，仅统计通电秒数"
                )
            }
        }

        // 通道 + 时间窗筛选
        item {
            BraunCard(contentPadding = 12.dp) {
                if (selectableChannelIds.size > 1 || !isSimple) {
                    Text(
                        text = if (isSimple) "选择花盆" else "通道筛选",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = BraunColors.Muted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        selectableChannelIds.forEach { chId ->
                            val label = if (isSimple) {
                                allChannels.firstOrNull { it.id == chId }?.customName ?: "花盆 $chId"
                            } else {
                                "CH$chId"
                            }
                            FilterChip(label, effectiveChannelId == chId, Modifier.weight(1f)) {
                                onChangeFilter(chId, state.historyHoursFilter)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
                Text(
                    text = if (isSimple) "时间范围" else "时间窗",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BraunColors.Muted
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(1 to "1小时", 6 to "6小时", 24 to "24小时", 168 to "7天").forEach { (h, label) ->
                        FilterChip(label, state.historyHoursFilter == h, Modifier.weight(1f)) {
                            onChangeFilter(effectiveChannelId, h)
                        }
                    }
                }
            }
        }

        // 累计通电秒数摘要（绝无 mL）
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BraunCard(modifier = Modifier.weight(1f), contentPadding = 12.dp) {
                    Text(if (isSimple) "累计浇水时长" else "周期累计通电", fontSize = 11.5.sp, color = BraunColors.Muted)
                    Spacer(modifier = Modifier.height(4.dp))
                    MonoMetricText(value = SafetyRules.formatDurationSec(totalOnSec).removeSuffix("s"), unit = "秒", valueSizeSp = 22)
                    if (!isSimple) {
                        Text("无流量标定 · 不显示 mL", fontSize = 10.sp, color = BraunColors.Muted)
                    }
                }
                BraunCard(modifier = Modifier.weight(1f), contentPadding = 12.dp) {
                    Text(if (isSimple) "浇水次数" else "记录事件数", fontSize = 11.5.sp, color = BraunColors.Muted)
                    Spacer(modifier = Modifier.height(4.dp))
                    MonoMetricText(value = "${state.events.size}", unit = "次", valueSizeSp = 22)
                    if (!isSimple) {
                        Text("按 eventId 幂等去重", fontSize = 10.sp, color = BraunColors.Muted)
                    }
                }
            }
        }

        // 湿度折线图（Compose Canvas 原生绘制，离线断点留白）
        item {
            BraunCard(contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isSimple) "${activeCh?.customName ?: "主花盆"} 湿度 (%)" else "CH$effectiveChannelId 土壤湿度 (%)",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isSimple) "自动浇水线 $activeChThreshold%" else "虚线阈值 $activeChThreshold%",
                        style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.MustardDark)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LineChartCanvas(
                    samples = state.historySamples,
                    minVal = 0f,
                    maxVal = 100f,
                    thresholdVal = activeChThreshold.toFloat(),
                    lineColor = BraunColors.PineGreen,
                    valueSelector = { if (it.isOnline) it.moisturePct?.toFloat() else null }
                )
                if (!isSimple) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "共 ${state.historySamples.size} 个采样点 · 空白段表示设备休眠或离线未采集",
                        fontSize = 10.5.sp,
                        color = BraunColors.Muted
                    )
                }
            }
        }

        // 电池电压折线图（直接使用固件 batVolt，绝不二次乘系数）
        item {
            val batLow = state.snapshot?.batLowVolt?.toFloat() ?: 3.30f
            BraunCard(contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isSimple) "电池电压变化 (V)" else "共享电池电压 (V)",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isSimple) "低电提醒线 ${String.format("%.2f", batLow)}V" else "低电阈值 ${String.format("%.2f", batLow)}V",
                        style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.AlertRed)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LineChartCanvas(
                    samples = state.batterySamples,
                    minVal = 3.0f,
                    maxVal = 4.3f,
                    thresholdVal = batLow,
                    lineColor = BraunColors.Ink,
                    thresholdColor = BraunColors.AlertRed,
                    valueSelector = { if (it.isOnline) it.batVolt?.toFloat() else null }
                )
                if (!isSimple) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "直接使用固件 batVolt 返回值（无充电状态与泵电流反馈）",
                        fontSize = 10.5.sp,
                        color = BraunColors.Muted
                    )
                }
            }
        }

        // 浇水事件时间轴
        item {
            if (isSimple) {
                SectionHeader(title = "浇水记录")
            } else {
                SectionHeader(
                    title = "浇水事件时间轴",
                    subtitle = "区分「设备事件 (DEVICE_EVENT)」与「快照推断 (SNAPSHOT_INFERRED)」"
                )
            }
        }

        if (state.events.isEmpty()) {
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text("这段时间内还没有浇水记录", fontSize = 12.5.sp, color = BraunColors.Muted)
                }
            }
        } else {
            items(state.events, key = { "${it.deviceId}-${it.eventId}" }) { ev ->
                if (isSimple) {
                    SimpleEventRowCard(ev, allChannels.firstOrNull { it.id == ev.channelId }?.customName, timeFmt)
                } else {
                    EventRowCard(ev, timeFmt)
                }
            }
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }
}

@Composable
private fun FilterChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(8.dp),
        color = if (selected) BraunColors.PineGreen else BraunColors.CardSubtle,
        border = BorderStroke(1.dp, if (selected) BraunColors.PineGreen else BraunColors.Border)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.White else BraunColors.Ink,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LineChartCanvas(
    samples: List<TelemetrySample>,
    minVal: Float,
    maxVal: Float,
    thresholdVal: Float,
    lineColor: Color,
    thresholdColor: Color = BraunColors.Mustard,
    valueSelector: (TelemetrySample) -> Float?
) {
    val gridColor = BraunColors.Border
    if (samples.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(BraunColors.CardSubtle),
            contentAlignment = Alignment.Center
        ) {
            Text("暂无采样数据", fontSize = 12.sp, color = BraunColors.Muted)
        }
        return
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(BraunColors.CardSubtle)
            .padding(horizontal = 10.dp, vertical = 12.dp)
    ) {
        val w = size.width
        val h = size.height
        val span = (maxVal - minVal).coerceAtLeast(0.1f)

        for (i in 0..4) {
            val y = h * (i / 4f)
            drawLine(color = gridColor, start = Offset(0f, y), end = Offset(w, y), strokeWidth = 1f)
        }

        val thNorm = ((thresholdVal - minVal) / span).coerceIn(0f, 1f)
        val thY = h * (1f - thNorm)
        drawLine(
            color = thresholdColor,
            start = Offset(0f, thY),
            end = Offset(w, thY),
            strokeWidth = 2.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        )

        val denom = (samples.size - 1).coerceAtLeast(1)
        var prev: Offset? = null
        samples.forEachIndexed { idx, s ->
            val v = valueSelector(s)
            if (v == null) {
                prev = null
            } else {
                val x = w * (idx.toFloat() / denom.toFloat())
                val norm = ((v - minVal) / span).coerceIn(0f, 1f)
                val y = h * (1f - norm)
                val cur = Offset(x, y)
                if (prev != null) {
                    drawLine(
                        color = lineColor,
                        start = prev!!,
                        end = cur,
                        strokeWidth = 4f,
                        cap = StrokeCap.Round
                    )
                }
                drawCircle(color = lineColor, radius = 4f, center = cur)
                prev = cur
            }
        }
    }
}

@Composable
private fun SimpleEventRowCard(ev: WateringEvent, potName: String?, fmt: SimpleDateFormat) {
    val sourceLabel = if (ev.source.equals("auto", ignoreCase = true)) "自动" else "手动"
    val isCompleted = ev.endReason.equals("completed", ignoreCase = true)
    val resultLabel = when {
        isCompleted -> "已完成"
        ev.hasWaterLowFault -> "缺水停止"
        ev.hasBatLowFault -> "低电停止"
        else -> "已停止"
    }
    val (resBg, resFg) = when {
        isCompleted -> BraunColors.PineGreenSoft to BraunColors.PineGreenDark
        ev.hasWaterLowFault || ev.hasBatLowFault -> BraunColors.AlertRedSoft to BraunColors.AlertRed
        else -> BraunColors.MustardSoft to BraunColors.MustardDark
    }

    BraunCard(contentPadding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = potName ?: "第 ${ev.channelId} 路花盆",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = BraunColors.Ink
                )
                StatusPill(
                    text = sourceLabel,
                    bg = BraunColors.CardSubtle,
                    fg = BraunColors.Ink,
                    borderColor = BraunColors.Border
                )
                StatusPill(text = resultLabel, bg = resBg, fg = resFg)
            }
            Text(
                text = fmt.format(Date(ev.epochMs)),
                style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.Muted)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "共浇 ${SafetyRules.formatDurationSec(ev.actualOnMs / 1000.0)}",
            style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = BraunColors.PineGreenDark)
        )
    }
}

@Composable
private fun EventRowCard(ev: WateringEvent, fmt: SimpleDateFormat) {
    val isDeviceEvent = ev.tag == EventSourceTag.DEVICE_EVENT
    BraunCard(contentPadding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "CH${ev.channelId}",
                    style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = BraunColors.PineGreenDark)
                )
                StatusPill(
                    text = ev.tag.label,
                    bg = if (isDeviceEvent) BraunColors.PineGreenSoft else BraunColors.MustardSoft,
                    fg = if (isDeviceEvent) BraunColors.PineGreenDark else BraunColors.MustardDark
                )
                StatusPill(
                    text = ev.source,
                    bg = BraunColors.CardSubtle,
                    fg = BraunColors.Muted,
                    borderColor = BraunColors.Border
                )
            }
            Text(
                text = "#${ev.eventId}",
                style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.Muted)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "实际通电 ${SafetyRules.formatDurationSec(ev.actualOnMs / 1000.0)} · 结束: ${ev.endReason}",
                style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = BraunColors.Ink)
            )
            Text(
                text = fmt.format(Date(ev.epochMs)),
                style = TabularNumStyle.copy(fontSize = 10.5.sp, color = BraunColors.Muted)
            )
        }
        if (ev.hasWaterLowFault || ev.hasBatLowFault) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = buildString {
                    append("故障标记: ")
                    if (ev.hasWaterLowFault) append("缺水 ")
                    if (ev.hasBatLowFault) append("低电")
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = BraunColors.AlertRed
            )
        }
    }
}
