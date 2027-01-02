package com.smartwatering.v4.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwatering.v4.model.TelemetrySample
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.TabularNumStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * 纯函数图表数学工具（无 Compose 依赖，便于 JUnit 单测验证分段留白与轴刻度）。
 */
object TelemetryChartMath {

    /**
     * 将采样点按在线状态与最大允许时间间隔拆分成多个连续段：
     * - 离线点 (`!isOnline`) 或 null 值直接断开；
     * - 相邻有效点间隔超过 `maxGapMs` 时也断开留白不连线。
     */
    fun buildSegments(
        samples: List<TelemetrySample>,
        valueSelector: (TelemetrySample) -> Float?,
        maxGapMs: Long
    ): List<List<Pair<Long, Float>>> {
        if (samples.isEmpty()) return emptyList()
        val sorted = samples.sortedBy { it.epochMs }
        val segments = mutableListOf<MutableList<Pair<Long, Float>>>()
        var current: MutableList<Pair<Long, Float>>? = null
        var lastEpoch = 0L

        for (s in sorted) {
            val v = if (s.isOnline) valueSelector(s) else null
            if (v == null || v.isNaN() || v.isInfinite()) {
                if (!current.isNullOrEmpty()) {
                    segments.add(current)
                    current = null
                }
                continue
            }
            if (current != null && maxGapMs > 0L && (s.epochMs - lastEpoch) > maxGapMs) {
                segments.add(current)
                current = null
            }
            if (current == null) {
                current = mutableListOf()
            }
            current.add(s.epochMs to v)
            lastEpoch = s.epochMs
        }
        if (!current.isNullOrEmpty()) {
            segments.add(current)
        }
        return segments
    }

    /** 生成从 minVal 到 maxVal 的等距 Y 轴刻度（默认 5 档）。 */
    fun computeYAxisTicks(minVal: Float, maxVal: Float, steps: Int = 4): List<Float> {
        val safeSteps = steps.coerceAtLeast(1)
        val span = maxVal - minVal
        return (0..safeSteps).map { i -> minVal + span * (i.toFloat() / safeSteps.toFloat()) }
    }

    /** 按真实时间窗口生成均匀 X 轴时间刻度。 */
    fun computeXAxisTicks(windowStartMs: Long, windowEndMs: Long, tickCount: Int = 5): List<Long> {
        if (windowEndMs <= windowStartMs) return listOf(windowStartMs)
        val safeCount = tickCount.coerceAtLeast(2)
        val span = windowEndMs - windowStartMs
        return (0 until safeCount).map { i ->
            windowStartMs + (span * i) / (safeCount - 1)
        }
    }
}

@Composable
fun EnhancedLineChart(
    samples: List<TelemetrySample>,
    minVal: Float,
    maxVal: Float,
    thresholdVal: Float,
    thresholdLabel: String,
    windowHours: Int,
    unitSuffix: String,
    valueFormatter: (Float) -> String,
    lineColor: Color,
    thresholdColor: Color = BraunColors.Mustard,
    valueSelector: (TelemetrySample) -> Float?
) {
    val textMeasurer = rememberTextMeasurer()
    val gridColor = BraunColors.Border
    val axisColor = BraunColors.BorderStrong
    val labelColor = BraunColors.Muted
    val bgSubtle = BraunColors.CardSubtle

    val validPoints = remember(samples) {
        samples
            .filter { it.isOnline }
            .mapNotNull { s -> valueSelector(s)?.let { s.epochMs to it } }
            .sortedBy { it.first }
    }

    val nowMs = remember(samples, windowHours) {
        val maxSampleTs = validPoints.maxOfOrNull { it.first } ?: System.currentTimeMillis()
        maxOf(System.currentTimeMillis(), maxSampleTs)
    }
    val windowStartMs = nowMs - windowHours.coerceAtLeast(1) * 3600_000L
    val maxGapMs = remember(windowHours) {
        when {
            windowHours <= 1 -> 4 * 60_000L
            windowHours <= 6 -> 15 * 60_000L
            windowHours <= 24 -> 45 * 60_000L
            else -> 6 * 3600_000L
        }
    }

    val segments = remember(samples, maxGapMs) {
        TelemetryChartMath.buildSegments(samples, valueSelector, maxGapMs)
    }
    val yTicks = remember(minVal, maxVal) {
        TelemetryChartMath.computeYAxisTicks(minVal, maxVal, steps = 4)
    }
    val xTicks = remember(windowStartMs, nowMs) {
        TelemetryChartMath.computeXAxisTicks(windowStartMs, nowMs, tickCount = 5)
    }

    val timeAxisFmt = remember(windowHours) {
        SimpleDateFormat(if (windowHours >= 48) "MM/dd" else "HH:mm", Locale.CHINA)
    }
    val tooltipTimeFmt = remember {
        SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
    }

    var selectedPoint by remember(samples, windowHours) { mutableStateOf<Pair<Long, Float>?>(null) }

    val latestVal = validPoints.lastOrNull()?.second
    val maxMeasured = validPoints.maxOfOrNull { it.second }
    val minMeasured = validPoints.minOfOrNull { it.second }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 顶部统计摘要行（触摸时切换显示选中点的精确时间与数值）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(bgSubtle)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectedPoint != null) {
                val (ts, v) = selectedPoint!!
                Text(
                    text = "选中 ${tooltipTimeFmt.format(Date(ts))}",
                    style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.Muted)
                )
                Text(
                    text = "${valueFormatter(v)}$unitSuffix",
                    style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = lineColor)
                )
            } else {
                ChartStatChip("最新", latestVal?.let { "${valueFormatter(it)}$unitSuffix" } ?: "--", lineColor)
                ChartStatChip("最高", maxMeasured?.let { "${valueFormatter(it)}$unitSuffix" } ?: "--", BraunColors.Ink)
                ChartStatChip("最低", minMeasured?.let { "${valueFormatter(it)}$unitSuffix" } ?: "--", BraunColors.Muted)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (validPoints.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bgSubtle),
                contentAlignment = Alignment.Center
            ) {
                Text("当前时间窗内暂无有效采样数据", fontSize = 12.sp, color = BraunColors.Muted)
            }
            return@Column
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(192.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(bgSubtle)
                .pointerInput(validPoints, windowStartMs, nowMs) {
                    val leftPadPx = 46.dp.toPx()
                    val rightPadPx = 12.dp.toPx()
                    fun pickNearest(touchX: Float) {
                        val plotW = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
                        val normX = ((touchX - leftPadPx) / plotW).coerceIn(0f, 1f)
                        val targetTs = windowStartMs + ((nowMs - windowStartMs) * normX).toLong()
                        selectedPoint = validPoints.minByOrNull { abs(it.first - targetTs) }
                    }
                    detectTapGestures(
                        onTap = { pos ->
                            if (selectedPoint != null && abs(pos.x - leftPadPx) < 1f) {
                                selectedPoint = null
                            } else {
                                pickNearest(pos.x)
                            }
                        }
                    )
                }
                .pointerInput(validPoints, windowStartMs, nowMs) {
                    val leftPadPx = 46.dp.toPx()
                    val rightPadPx = 12.dp.toPx()
                    detectHorizontalDragGestures(
                        onDragEnd = { },
                        onHorizontalDrag = { change, _ ->
                            val plotW = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
                            val normX = ((change.position.x - leftPadPx) / plotW).coerceIn(0f, 1f)
                            val targetTs = windowStartMs + ((nowMs - windowStartMs) * normX).toLong()
                            selectedPoint = validPoints.minByOrNull { abs(it.first - targetTs) }
                        }
                    )
                }
        ) {
            val leftPad = 46.dp.toPx()
            val rightPad = 12.dp.toPx()
            val topPad = 12.dp.toPx()
            val bottomPad = 26.dp.toPx()

            val plotLeft = leftPad
            val plotRight = size.width - rightPad
            val plotTop = topPad
            val plotBottom = size.height - bottomPad
            val plotW = (plotRight - plotLeft).coerceAtLeast(1f)
            val plotH = (plotBottom - plotTop).coerceAtLeast(1f)
            val valSpan = (maxVal - minVal).coerceAtLeast(0.01f)
            val timeSpan = (nowMs - windowStartMs).coerceAtLeast(1L).toFloat()

            fun mapX(ts: Long): Float =
                plotLeft + (((ts - windowStartMs).toFloat() / timeSpan).coerceIn(0f, 1f)) * plotW

            fun mapY(v: Float): Float =
                plotTop + (1f - ((v - minVal) / valSpan).coerceIn(0f, 1f)) * plotH

            val axisLabelStyle = TextStyle(
                color = labelColor,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium
            )

            // 1. 左侧 Y 轴标尺 & 水平虚线网格
            yTicks.forEach { tick ->
                val y = mapY(tick)
                drawLine(
                    color = gridColor,
                    start = Offset(plotLeft, y),
                    end = Offset(plotRight, y),
                    strokeWidth = 1f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                )
                val txt = "${valueFormatter(tick)}$unitSuffix"
                val measured = textMeasurer.measure(txt, axisLabelStyle)
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        (plotLeft - measured.size.width - 5.dp.toPx()).coerceAtLeast(2f),
                        (y - measured.size.height / 2f).coerceIn(0f, size.height - measured.size.height)
                    )
                )
            }

            // Y 轴 & X 轴实线
            drawLine(axisColor, Offset(plotLeft, plotTop), Offset(plotLeft, plotBottom), strokeWidth = 1.4f)
            drawLine(axisColor, Offset(plotLeft, plotBottom), Offset(plotRight, plotBottom), strokeWidth = 1.4f)

            // 2. 底部 X 轴时间刻度与标签
            xTicks.forEachIndexed { idx, tickTs ->
                val x = mapX(tickTs)
                drawLine(
                    color = axisColor,
                    start = Offset(x, plotBottom),
                    end = Offset(x, plotBottom + 4.dp.toPx()),
                    strokeWidth = 1.2f
                )
                val txt = timeAxisFmt.format(Date(tickTs))
                val measured = textMeasurer.measure(txt, axisLabelStyle)
                val tx = when (idx) {
                    0 -> plotLeft
                    xTicks.lastIndex -> (plotRight - measured.size.width).coerceAtLeast(plotLeft)
                    else -> (x - measured.size.width / 2f).coerceIn(plotLeft, plotRight - measured.size.width)
                }
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(tx, plotBottom + 6.dp.toPx())
                )
            }

            // 3. 阈值参考线 + 右侧胶囊标签
            val thY = mapY(thresholdVal)
            drawLine(
                color = thresholdColor,
                start = Offset(plotLeft, thY),
                end = Offset(plotRight, thY),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 6f), 0f)
            )
            val thStyle = TextStyle(
                color = thresholdColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
            val thMeasured = textMeasurer.measure(thresholdLabel, thStyle)
            val badgeW = thMeasured.size.width + 8.dp.toPx()
            val badgeH = thMeasured.size.height + 3.dp.toPx()
            val badgeX = (plotRight - badgeW - 2.dp.toPx()).coerceAtLeast(plotLeft)
            val badgeY = (thY - badgeH - 2.dp.toPx()).coerceAtLeast(plotTop)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.88f),
                topLeft = Offset(badgeX, badgeY),
                size = Size(badgeW, badgeH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )
            drawText(
                textLayoutResult = thMeasured,
                topLeft = Offset(badgeX + 4.dp.toPx(), badgeY + 1.5.dp.toPx())
            )

            // 4. 分段绘制平滑 Cubic Bezier 曲线与柔和垂直渐变填充
            segments.forEach { seg ->
                if (seg.size == 1) {
                    val p = Offset(mapX(seg[0].first), mapY(seg[0].second))
                    drawCircle(Color.White, radius = 5.5f, center = p)
                    drawCircle(lineColor, radius = 3.8f, center = p)
                    return@forEach
                }
                val pts = seg.map { (ts, v) -> Offset(mapX(ts), mapY(v)) }
                val linePath = Path().apply {
                    moveTo(pts.first().x, pts.first().y)
                    for (i in 0 until pts.lastIndex) {
                        val p0 = pts[i]
                        val p1 = pts[i + 1]
                        val cx = (p0.x + p1.x) / 2f
                        cubicTo(
                            cx, p0.y.coerceIn(plotTop, plotBottom),
                            cx, p1.y.coerceIn(plotTop, plotBottom),
                            p1.x, p1.y
                        )
                    }
                }
                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(pts.last().x, plotBottom)
                    lineTo(pts.first().x, plotBottom)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0.0f)),
                        startY = plotTop,
                        endY = plotBottom
                    )
                )
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                val drawAllDots = pts.size <= 16
                pts.forEachIndexed { idx, p ->
                    if (drawAllDots || idx == 0 || idx == pts.lastIndex) {
                        drawCircle(Color.White, radius = 5.2f, center = p)
                        drawCircle(lineColor, radius = 3.4f, center = p)
                    }
                }
            }

            // 5. 触摸垂直十字准星高亮
            selectedPoint?.let { (ts, v) ->
                val sx = mapX(ts)
                val sy = mapY(v)
                drawLine(
                    color = lineColor.copy(alpha = 0.55f),
                    start = Offset(sx, plotTop),
                    end = Offset(sx, plotBottom),
                    strokeWidth = 1.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                )
                drawCircle(Color.White, radius = 8f, center = Offset(sx, sy))
                drawCircle(lineColor, radius = 5.5f, center = Offset(sx, sy))
            }
        }
    }
}

@Composable
private fun ChartStatChip(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, fontSize = 10.5.sp, color = BraunColors.Muted)
        Text(
            text = value,
            style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = color)
        )
    }
}
