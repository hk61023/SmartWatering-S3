package com.smartwatering.v4.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwatering.v4.domain.SafetyRules
import com.smartwatering.v4.model.ChannelSnapshot
import com.smartwatering.v4.model.StartGuardResult
import com.smartwatering.v4.model.UiMode
import com.smartwatering.v4.model.V4HardwareSpec
import com.smartwatering.v4.model.WATER_PRESETS
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.TabularNumStyle
import kotlin.math.abs
import kotlin.math.round

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelSheet(
    uiMode: UiMode,
    channel: ChannelSnapshot,
    guard: StartGuardResult,
    isDirty: Boolean,
    onDirtyChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onSave: (
        customName: String,
        installed: Boolean,
        enabled: Boolean,
        autoMode: Boolean,
        thresholdPct: Int,
        pulseOnSec: Double,
        pulsePauseSec: Int,
        pulseCount: Int,
        cooldownSec: Int
    ) -> Unit,
    onCalibrate: (type: String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pin = V4HardwareSpec.pinInfoOf(channel.id)

    // 使用 remember(channel.id) 防止编辑期间轮询覆盖（dirty 防覆盖保护）
    var customName by remember(channel.id) { mutableStateOf(channel.customName) }
    var installed by remember(channel.id) { mutableStateOf(channel.installed) }
    var enabled by remember(channel.id) { mutableStateOf(channel.enabled) }
    var autoMode by remember(channel.id) { mutableStateOf(channel.autoMode) }
    var thresholdPct by remember(channel.id) { mutableIntStateOf(channel.thresholdPct) }
    var pulseOnSec by remember(channel.id) { mutableDoubleStateOf(channel.pulseOnSec) }
    var pulsePauseSec by remember(channel.id) { mutableIntStateOf(channel.pulsePauseSec) }
    var pulseCount by remember(channel.id) { mutableIntStateOf(channel.pulseCount) }
    var cooldownSec by remember(channel.id) { mutableIntStateOf(channel.cooldownSec) }
    var showFineTune by remember(channel.id) { mutableStateOf(false) }

    val cycle = SafetyRules.computeCycleSummary(pulseOnSec, pulsePauseSec, pulseCount)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BraunColors.CardWhite
    ) {
        if (uiMode == UiMode.SIMPLE) {
            // ================= 简单模式：4 项清晰区块 =================
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "设置「${channel.customName}」",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = BraunColors.Ink
                    )
                    if (isDirty) {
                        StatusPill("未保存", BraunColors.MustardSoft, BraunColors.MustardDark)
                    }
                }

                // ① 花盆名称
                OutlinedTextField(
                    value = customName,
                    onValueChange = {
                        customName = it
                        onDirtyChanged(true)
                    },
                    label = { Text("① 花盆名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // ② 湿度低于 X% 自动浇水
                BraunCard(backgroundColor = BraunColors.CardSubtle, contentPadding = 12.dp) {
                    Text(
                        text = "② 湿度低于 $thresholdPct% 自动浇水",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = BraunColors.Ink
                    )
                    Text(
                        text = "向右调更高，花盆更早浇水；向左调更耐旱。",
                        fontSize = 11.sp,
                        color = BraunColors.Muted
                    )
                    Slider(
                        value = thresholdPct.toFloat(),
                        onValueChange = {
                            thresholdPct = it.toInt()
                            onDirtyChanged(true)
                        },
                        valueRange = 5f..90f,
                        steps = 84,
                        colors = SliderDefaults.colors(
                            thumbColor = BraunColors.PineGreen,
                            activeTrackColor = BraunColors.PineGreen
                        )
                    )
                }

                // ③ 每次浇水方式（三档快捷预设卡片 + 可折叠微调）
                BraunCard(backgroundColor = BraunColors.CardSubtle, contentPadding = 12.dp) {
                    Text(
                        text = "③ 每次浇水方式",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = BraunColors.Ink
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        WATER_PRESETS.forEach { preset ->
                            val isSelected = abs(pulseOnSec - preset.pulseOnSec) < 0.05 &&
                                pulsePauseSec == preset.pulsePauseSec &&
                                pulseCount == preset.pulseCount &&
                                cooldownSec == preset.cooldownSec
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        pulseOnSec = preset.pulseOnSec
                                        pulsePauseSec = preset.pulsePauseSec
                                        pulseCount = preset.pulseCount
                                        cooldownSec = preset.cooldownSec
                                        onDirtyChanged(true)
                                    },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) BraunColors.PineGreenSoft else BraunColors.CardWhite,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) BraunColors.PineGreen else BraunColors.Border
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = preset.title,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) BraunColors.PineGreenDark else BraunColors.Ink
                                        )
                                        Text(
                                            text = preset.subtitle,
                                            style = TabularNumStyle.copy(fontSize = 11.5.sp, color = BraunColors.Muted)
                                        )
                                    }
                                    if (isSelected) {
                                        StatusPill("已选", BraunColors.PineGreen, BraunColors.CardWhite)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "共浇 ${SafetyRules.formatDurationSec(cycle.totalOnSec)}，总耗时约 ${SafetyRules.formatDurationSec(cycle.totalDurationSec)}",
                        style = TabularNumStyle.copy(
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BraunColors.PineGreenDark
                        )
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showFineTune = !showFineTune }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("微调浇水时间与次数", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = BraunColors.Muted)
                        Icon(
                            if (showFineTune) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = BraunColors.Muted
                        )
                    }
                    AnimatedVisibility(visible = showFineTune) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                            SliderParam(
                                label = "每次浇水秒数",
                                valueText = SafetyRules.formatDurationSec(pulseOnSec),
                                value = pulseOnSec.toFloat(),
                                range = 0.5f..30f,
                                steps = 294
                            ) {
                                pulseOnSec = round(it * 10.0) / 10.0
                                onDirtyChanged(true)
                            }
                            SliderParam(
                                label = "每次间隔吸收",
                                valueText = "${pulsePauseSec}秒",
                                value = pulsePauseSec.toFloat(),
                                range = 1f..60f,
                                steps = 58
                            ) {
                                pulsePauseSec = it.toInt()
                                onDirtyChanged(true)
                            }
                            SliderParam(
                                label = "一共浇几次",
                                valueText = "$pulseCount 次",
                                value = pulseCount.toFloat(),
                                range = 1f..20f,
                                steps = 18
                            ) {
                                pulseCount = it.toInt()
                                onDirtyChanged(true)
                            }
                            SliderParam(
                                label = "浇完休息时间",
                                valueText = "${cooldownSec}秒",
                                value = cooldownSec.toFloat(),
                                range = 10f..3600f,
                                steps = 0
                            ) {
                                cooldownSec = (it.toInt() / 10 * 10).coerceIn(10, 3600)
                                onDirtyChanged(true)
                            }
                        }
                    }
                }

                // ④ 两步傻瓜校准（不展示 ADC raw）
                BraunCard(backgroundColor = BraunColors.CardSubtle, contentPadding = 12.dp) {
                    Text(
                        text = "④ 探头干湿校准",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = BraunColors.Ink
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "如果感觉百分比不准，按下面两步各点一次即可：",
                        fontSize = 11.sp,
                        color = BraunColors.Muted
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onCalibrate("dry") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("① 探头放空气/干土点此", fontSize = 12.5.sp, color = BraunColors.Ink)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { onCalibrate("wet") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("② 探头插湿土点此", fontSize = 12.5.sp, color = BraunColors.PineGreenDark)
                    }
                }

                // 底部：立即浇水 / 停止 + 保存
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onStart,
                        enabled = guard.allowed,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (guard.allowed) "立即浇水" else guard.primaryReason, fontSize = 12.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onStop,
                        border = BorderStroke(1.dp, BraunColors.AlertRed),
                        modifier = Modifier.weight(0.6f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("停止", fontSize = 12.5.sp, color = BraunColors.AlertRed)
                    }
                }

                Button(
                    onClick = {
                        onSave(customName, installed, enabled, autoMode, thresholdPct, pulseOnSec, pulsePauseSec, pulseCount, cooldownSec)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Text("保存", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        } else {
            // ================= 专家模式：完整参数与硬件接线提示 =================
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "CH${channel.id} 分区配置与校准",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = BraunColors.Ink
                        )
                        Text(
                            text = "${pin.soilInput} · ${pin.pumpDrive} · ${pin.terminalAndDiode} · 当前 raw ${channel.raw}",
                            style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.Muted)
                        )
                    }
                    if (isDirty) {
                        StatusPill("有未保存修改", BraunColors.MustardSoft, BraunColors.MustardDark)
                    }
                }

                // 第 2/3 路背面接线强提示
                if (channel.id >= 2) {
                    BraunCard(
                        backgroundColor = BraunColors.MustardSoft,
                        borderColor = BraunColors.Mustard,
                        contentPadding = 10.dp
                    ) {
                        Text(
                            text = "V4 背面驱动接线强提示（CH${channel.id}）",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = BraunColors.MustardDark
                        )
                        Text(
                            text = "${pin.locationNote}\n${V4HardwareSpec.DIODE_NOTE}\n${V4HardwareSpec.J6_NOTE}",
                            fontSize = 11.sp,
                            color = BraunColors.Ink
                        )
                    }
                }

                OutlinedTextField(
                    value = customName,
                    onValueChange = {
                        customName = it
                        onDirtyChanged(true)
                    },
                    label = { Text("自定义分区名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // 三态独立开关
                BraunCard(backgroundColor = BraunColors.CardSubtle, contentPadding = 10.dp) {
                    ToggleRow(
                        title = "硬件已安装 (installed)",
                        subtitle = "独立于固件 enabled；确认已焊好探头与泵再打开",
                        checked = installed
                    ) {
                        installed = it
                        if (!it) {
                            enabled = false
                            autoMode = false
                        }
                        onDirtyChanged(true)
                    }
                    HorizontalDivider(color = BraunColors.Border, modifier = Modifier.padding(vertical = 4.dp))
                    ToggleRow(
                        title = "通道已启用 (enabled)",
                        subtitle = "关闭运行中通道会立即终止当轮",
                        checked = enabled,
                        toggleEnabled = installed
                    ) {
                        enabled = it
                        if (!it) autoMode = false
                        onDirtyChanged(true)
                    }
                    HorizontalDivider(color = BraunColors.Border, modifier = Modifier.padding(vertical = 4.dp))
                    ToggleRow(
                        title = "自动浇水 (autoMode)",
                        subtitle = "由设备端按 1→2→3 串行评估，严格低于阈值触发",
                        checked = autoMode,
                        toggleEnabled = installed && enabled
                    ) {
                        autoMode = it
                        onDirtyChanged(true)
                    }
                }

                // 阈值与脉冲参数（严格对齐 V4 文档范围）
                SliderParam(
                    label = "干燥阈值 (5–90%)",
                    valueText = "< $thresholdPct%",
                    value = thresholdPct.toFloat(),
                    range = 5f..90f,
                    steps = 84
                ) {
                    thresholdPct = it.toInt()
                    onDirtyChanged(true)
                }
                SliderParam(
                    label = "单次出水 (0.5–30s，步长 0.1s)",
                    valueText = SafetyRules.formatDurationSec(pulseOnSec),
                    value = pulseOnSec.toFloat(),
                    range = 0.5f..30f,
                    steps = 294
                ) {
                    pulseOnSec = round(it * 10.0) / 10.0
                    onDirtyChanged(true)
                }
                SliderParam(
                    label = "间歇时间 (1–60s)",
                    valueText = "${pulsePauseSec}s",
                    value = pulsePauseSec.toFloat(),
                    range = 1f..60f,
                    steps = 58
                ) {
                    pulsePauseSec = it.toInt()
                    onDirtyChanged(true)
                }
                SliderParam(
                    label = "脉冲次数 (1–20 次)",
                    valueText = "$pulseCount 次",
                    value = pulseCount.toFloat(),
                    range = 1f..20f,
                    steps = 18
                ) {
                    pulseCount = it.toInt()
                    onDirtyChanged(true)
                }
                SliderParam(
                    label = "冷却时间 (10–3600s)",
                    valueText = "${cooldownSec}s",
                    value = cooldownSec.toFloat(),
                    range = 10f..3600f,
                    steps = 0
                ) {
                    cooldownSec = (it.toInt() / 10 * 10).coerceIn(10, 3600)
                    onDirtyChanged(true)
                }

                // 整轮秒数摘要（绝无 mL）
                BraunCard(
                    backgroundColor = BraunColors.PineGreenSoft,
                    borderColor = BraunColors.PineGreen,
                    contentPadding = 10.dp
                ) {
                    Text(
                        text = "整轮预计：通电 ${SafetyRules.formatDurationSec(cycle.totalOnSec)} + 间歇 ${cycle.totalPauseSec}s = 总约 ${SafetyRules.formatDurationSec(cycle.totalDurationSec)}",
                        style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = BraunColors.PineGreenDark)
                    )
                    Text(
                        text = "无流量计标定，本 App 仅记录与展示泵通电秒数，不虚构毫升数。",
                        fontSize = 10.5.sp,
                        color = BraunColors.Ink
                    )
                }

                // 干湿校准（显示 dryRaw / wetRaw / raw）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onCalibrate("dry") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("干值校准 (${channel.dryRaw})", style = TabularNumStyle.copy(fontSize = 12.sp))
                    }
                    OutlinedButton(
                        onClick = { onCalibrate("wet") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("湿值校准 (${channel.wetRaw})", style = TabularNumStyle.copy(fontSize = 12.sp))
                    }
                }

                // 手动启停 + 保存
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onStart,
                        enabled = guard.allowed,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (guard.allowed) "手动启一轮" else guard.primaryReason, fontSize = 11.5.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onStop,
                        border = BorderStroke(1.dp, BraunColors.AlertRed),
                        modifier = Modifier.weight(0.6f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("停止", fontSize = 12.sp, color = BraunColors.AlertRed)
                    }
                }

                Button(
                    onClick = {
                        onSave(customName, installed, enabled, autoMode, thresholdPct, pulseOnSec, pulsePauseSec, pulseCount, cooldownSec)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Text("保存并下发通道配置", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    toggleEnabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (toggleEnabled) BraunColors.Ink else BraunColors.Muted)
            Text(subtitle, fontSize = 10.5.sp, color = BraunColors.Muted)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = toggleEnabled)
    }
}

@Composable
private fun SliderParam(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = BraunColors.Ink)
            Text(
                valueText,
                style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = BraunColors.PineGreenDark)
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = BraunColors.PineGreen,
                activeTrackColor = BraunColors.PineGreen
            )
        )
    }
}
