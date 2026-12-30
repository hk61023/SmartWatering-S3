package com.smartwatering.v4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwatering.v4.domain.ColorUtils
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.TabularNumStyle
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 安全解析 `#RRGGBB` 颜色字符串，非法时回退至默认颜色。
 */
fun parseHexColorSafe(hex: String, fallback: Color = BraunColors.PineGreen): Color {
    val rgb = ColorUtils.parseHexToRgb(hex) ?: return fallback
    return Color(red = rgb.first, green = rgb.second, blue = rgb.third)
}

/**
 * 选色行组件：展示标签、圆形灯珠预览与“点击选色”提示；简单模式隐藏 HEX 文本。
 */
@Composable
fun LedColorSwatchRow(
    label: String,
    hex: String,
    showHex: Boolean = false,
    onClick: () -> Unit
) {
    val color = parseHexColorSafe(hex)
    val normalized = ColorUtils.normalizeHex(hex) ?: "#0F766E"
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(10.dp),
        color = BraunColors.CardSubtle,
        border = BorderStroke(1.dp, BraunColors.Border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(1.5.dp, BraunColors.BorderStrong, CircleShape)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = BraunColors.Ink
                    )
                    if (showHex) {
                        Text(
                            text = normalized,
                            style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.Muted)
                        )
                    }
                }
            }
            Text(
                text = "点击选色",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = BraunColors.PineGreen
            )
        }
    }
}

/**
 * WS2812 可视化调色盘弹窗（360° HSV 彩色圆盘 + 明度滑块 + 8 精选预设色块）。
 */
@Composable
fun LedColorPickerDialog(
    title: String,
    initialHex: String,
    showHexField: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val initHsv = remember(initialHex) { ColorUtils.hexToHsv(initialHex) }
    var hue by remember { mutableFloatStateOf(initHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initHsv[1]) }
    var value by remember { mutableFloatStateOf(initHsv[2].coerceIn(0.2f, 1.0f)) }

    val currentHex = ColorUtils.hsvToHex(hue, saturation, value)
    val currentColor = parseHexColorSafe(currentHex)

    var hexInput by remember(currentHex) { mutableStateOf(currentHex) }

    val hueWheelColors = remember {
        listOf(
            Color(0xFFFF0000), // 0°   红
            Color(0xFFFFFF00), // 60°  黄
            Color(0xFF00FF00), // 120° 绿
            Color(0xFF00FFFF), // 180° 青
            Color(0xFF0000FF), // 240° 蓝
            Color(0xFFFF00FF), // 300° 洋红
            Color(0xFFFF0000)  // 360° 红
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BraunColors.CardWhite,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 顶部大号发光圆点实时预览
                Box(
                    modifier = Modifier.size(34.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(currentColor.copy(alpha = 0.28f))
                    )
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(currentColor)
                            .border(1.5.dp, Color.White, CircleShape)
                    )
                }
                Column {
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = BraunColors.Ink
                    )
                    Text(
                        text = if (showHexField) currentHex else "拖动色盘挑选喜欢的灯光颜色",
                        style = TabularNumStyle.copy(fontSize = 11.5.sp, color = BraunColors.Muted)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 360° HSV 彩色圆盘（支持点击与拖拽实时拾色）
                Box(
                    modifier = Modifier
                        .size(206.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, BraunColors.BorderStrong, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        modifier = Modifier
                            .size(206.dp)
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val radius = min(size.width, size.height) / 2f
                                    val dx = offset.x - center.x
                                    val dy = offset.y - center.y
                                    val dist = hypot(dx, dy).coerceAtMost(radius)
                                    val angleDeg = (atan2(dy, dx) * 180.0 / PI).toFloat()
                                    hue = (angleDeg + 360f) % 360f
                                    saturation = (dist / radius).coerceIn(0f, 1f)
                                }
                            }
                            .pointerInput(Unit) {
                                detectDragGestures { change, _ ->
                                    change.consume()
                                    val offset = change.position
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val radius = min(size.width, size.height) / 2f
                                    val dx = offset.x - center.x
                                    val dy = offset.y - center.y
                                    val dist = hypot(dx, dy).coerceAtMost(radius)
                                    val angleDeg = (atan2(dy, dx) * 180.0 / PI).toFloat()
                                    hue = (angleDeg + 360f) % 360f
                                    saturation = (dist / radius).coerceIn(0f, 1f)
                                }
                            }
                    ) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = min(size.width, size.height) / 2f

                        // 极坐标色相环
                        drawCircle(
                            brush = Brush.sweepGradient(hueWheelColors, center = center),
                            radius = radius,
                            center = center
                        )
                        // 径向白 → 透明（饱和度渐变）
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White, Color.White.copy(alpha = 0f)),
                                center = center,
                                radius = radius
                            ),
                            radius = radius,
                            center = center
                        )
                        // 明度叠加（仅当 V < 1）
                        if (value < 0.999f) {
                            drawCircle(
                                color = Color.Black.copy(alpha = (1f - value).coerceIn(0f, 0.8f)),
                                radius = radius,
                                center = center
                            )
                        }

                        // 取色指示圆环（白色描边 + 深色外环提高辨识度）
                        val rad = (hue * PI / 180.0).toFloat()
                        val indicatorDist = saturation * radius
                        val indicatorCenter = Offset(
                            x = center.x + cos(rad) * indicatorDist,
                            y = center.y + sin(rad) * indicatorDist
                        )
                        drawCircle(
                            color = currentColor,
                            radius = 10.dp.toPx(),
                            center = indicatorCenter
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 10.dp.toPx(),
                            center = indicatorCenter,
                            style = Stroke(width = 2.8.dp.toPx())
                        )
                        drawCircle(
                            color = BraunColors.Ink.copy(alpha = 0.45f),
                            radius = 11.4.dp.toPx(),
                            center = indicatorCenter,
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }

                // 明度滑块（0.2..1.0）
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("色彩明度", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = BraunColors.Ink)
                        Text(
                            "${(value * 100).toInt()}%",
                            style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BraunColors.PineGreenDark)
                        )
                    }
                    Slider(
                        value = value,
                        onValueChange = { value = it.coerceIn(0.2f, 1.0f) },
                        valueRange = 0.2f..1.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = BraunColors.PineGreen,
                            activeTrackColor = BraunColors.PineGreen
                        )
                    )
                }

                // 8 个常用精选预设色块（2 行 × 4 个）
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("精选灯色", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = BraunColors.Muted)
                    val rows = ColorUtils.LED_PRESETS.chunked(4)
                    rows.forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            rowPresets.forEach { preset ->
                                val presetColor = parseHexColorSafe(preset.hex)
                                val selected = currentHex.equals(preset.hex, ignoreCase = true)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            val hsv = ColorUtils.hexToHsv(preset.hex)
                                            hue = hsv[0]
                                            saturation = hsv[1]
                                            value = hsv[2].coerceIn(0.2f, 1.0f)
                                        }
                                        .padding(vertical = 4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(presetColor)
                                            .border(
                                                width = if (selected) 2.5.dp else 1.dp,
                                                color = if (selected) BraunColors.Ink else BraunColors.BorderStrong,
                                                shape = CircleShape
                                            )
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = preset.name,
                                        fontSize = 10.sp,
                                        color = if (selected) BraunColors.Ink else BraunColors.Muted,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }

                // 仅专家模式显示 #RRGGBB 输入框
                if (showHexField) {
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            hexInput = raw
                            val norm = ColorUtils.normalizeHex(raw)
                            if (norm != null) {
                                val hsv = ColorUtils.hexToHsv(norm)
                                hue = hsv[0]
                                saturation = hsv[1]
                                value = hsv[2].coerceIn(0.2f, 1.0f)
                            }
                        },
                        label = { Text("HEX 色值（#RRGGBB）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(currentHex) },
                colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("确定使用")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = BraunColors.Muted)
            }
        }
    )
}
