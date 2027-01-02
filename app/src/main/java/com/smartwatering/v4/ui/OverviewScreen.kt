package com.smartwatering.v4.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwatering.v4.domain.SafetyRules
import com.smartwatering.v4.model.ChannelSnapshot
import com.smartwatering.v4.model.ChannelState
import com.smartwatering.v4.model.ConnectionMode
import com.smartwatering.v4.model.DeviceSnapshot
import com.smartwatering.v4.model.Freshness
import com.smartwatering.v4.model.StartGuardResult
import com.smartwatering.v4.model.UiMode
import com.smartwatering.v4.model.V4HardwareSpec
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.TabularNumStyle

@Composable
fun OverviewScreen(
    state: MainUiState,
    evaluateCanStart: (ChannelSnapshot) -> StartGuardResult,
    onManualRefresh: () -> Unit,
    onSwitchModeQuick: (ConnectionMode) -> Unit,
    onStartChannel: (Int) -> Unit,
    onStopChannel: (Int) -> Unit,
    onStopAll: () -> Unit,
    onToggleSystemHold: (Boolean) -> Unit,
    onExtendOnline: () -> Unit,
    onSleepNow: () -> Unit,
    onOpenChannelSheet: (Int) -> Unit,
    onToggleSimpleAuto: (Int, Boolean) -> Unit,
    onSetChannelInstalled: (Int, Boolean) -> Unit,
    onGoDevicesTab: () -> Unit,
    onOpenProvisioning: (initialTab: Int) -> Unit = {}
) {
    if (state.uiMode == UiMode.SIMPLE) {
        SimpleOverviewContent(
            state = state,
            evaluateCanStart = evaluateCanStart,
            onManualRefresh = onManualRefresh,
            onStartChannel = onStartChannel,
            onStopChannel = onStopChannel,
            onStopAll = onStopAll,
            onOpenChannelSheet = onOpenChannelSheet,
            onToggleSimpleAuto = onToggleSimpleAuto,
            onSetChannelInstalled = onSetChannelInstalled,
            onGoDevicesTab = onGoDevicesTab,
            onOpenProvisioning = onOpenProvisioning
        )
    } else {
        ExpertOverviewContent(
            state = state,
            evaluateCanStart = evaluateCanStart,
            onManualRefresh = onManualRefresh,
            onSwitchModeQuick = onSwitchModeQuick,
            onStartChannel = onStartChannel,
            onStopChannel = onStopChannel,
            onStopAll = onStopAll,
            onToggleSystemHold = onToggleSystemHold,
            onSleepNow = onSleepNow,
            onOpenChannelSheet = onOpenChannelSheet,
            onGoDevicesTab = onGoDevicesTab
        )
    }
}

// =====================================================================
// 简单模式总览
// =====================================================================

@Composable
private fun SimpleOverviewContent(
    state: MainUiState,
    evaluateCanStart: (ChannelSnapshot) -> StartGuardResult,
    onManualRefresh: () -> Unit,
    onStartChannel: (Int) -> Unit,
    onStopChannel: (Int) -> Unit,
    onStopAll: () -> Unit,
    onOpenChannelSheet: (Int) -> Unit,
    onToggleSimpleAuto: (Int, Boolean) -> Unit,
    onSetChannelInstalled: (Int, Boolean) -> Unit,
    onGoDevicesTab: () -> Unit,
    onOpenProvisioning: (initialTab: Int) -> Unit
) {
    val active = state.activeDevice
    val snap = state.snapshot
    val isHoldActive = (snap?.systemHold == true) || state.localSystemHoldFallback
    var showAddPotDialog by remember { mutableStateOf(false) }

    val allChannels = snap?.channels?.sortedBy { it.id }.orEmpty()
    val installedChannels = allChannels.filter { it.installed }
    val uninstalledExtra = allChannels.filter { it.id in 2..3 && !it.installed }

    val (badgeLabel, badgeBg, badgeFg, badgeDot) = when (state.freshness) {
        Freshness.FRESH -> listOf("在线", BraunColors.PineGreenSoft, BraunColors.PineGreenDark, BraunColors.PineGreen)
        Freshness.STALE -> listOf("连接较弱", BraunColors.MustardSoft, BraunColors.MustardDark, BraunColors.Mustard)
        Freshness.EXPECTED_SLEEP -> listOf("休眠省电中", BraunColors.DisabledBg, BraunColors.Ink, BraunColors.Muted)
        Freshness.OFFLINE -> listOf("未连接", BraunColors.AlertRedSoft, BraunColors.AlertRed, BraunColors.AlertRed)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BraunColors.BgWarmGray),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 顶栏：仅保留设备名、通俗在线徽章与刷新按钮
        item {
            BraunCard(contentPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = active?.name ?: "我的智能浇花器",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = BraunColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        StatusPill(
                            text = badgeLabel as String,
                            bg = badgeBg as Color,
                            fg = badgeFg as Color,
                            dotColor = badgeDot as Color,
                            modifier = Modifier.clickable { onGoDevicesTab() }
                        )
                    }
                    IconButton(onClick = onManualRefresh) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "刷新",
                            tint = BraunColors.PineGreen
                        )
                    }
                }
                if (snap?.deepSleepEnabled == true && (state.freshness == Freshness.FRESH || state.freshness == Freshness.STALE)) {
                    Spacer(modifier = Modifier.height(10.dp))
                    SleepCountdownSlimBar(
                        remainSec = state.onlineRemainDisplaySec,
                        onlineWindowMin = snap.onlineWindowMin,
                        justExtended = state.tickerNowMs < state.onlineAutoExtendedBannerUntilMs
                    )
                }
            }
        }

        // 离线简洁提示
        if (state.freshness != Freshness.FRESH) {
            item {
                BraunCard(
                    backgroundColor = if (state.freshness == Freshness.OFFLINE) BraunColors.AlertRedSoft else BraunColors.MustardSoft,
                    borderColor = if (state.freshness == Freshness.OFFLINE) BraunColors.AlertRed else BraunColors.Mustard,
                    contentPadding = 12.dp
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = if (state.freshness == Freshness.OFFLINE) BraunColors.AlertRed else BraunColors.MustardDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (snap == null) {
                                    "当前未连接设备，请确认手机与浇花器在同一 Wi-Fi，或通过配网/自动搜索绑定。"
                                } else {
                                    "当前未连接设备，以下为上次数据（不代表水泵已停止）"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (state.freshness == Freshness.OFFLINE) BraunColors.AlertRed else BraunColors.MustardDark
                            )
                            if (snap == null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { onOpenProvisioning(0) },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, BraunColors.PineGreen),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text("去配网 / 自动搜索绑定", fontSize = 11.5.sp, color = BraunColors.PineGreenDark, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 安全锁提醒（仅当激活时显示）
        if (isHoldActive || snap?.waterLowLatched == true || snap?.batLowLatched == true) {
            item {
                BraunCard(
                    backgroundColor = BraunColors.AlertRedSoft,
                    borderColor = BraunColors.AlertRed,
                    contentPadding = 12.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isHoldActive) {
                            Text(
                                text = "已开启维护停机锁，暂时禁止浇水（可切到「专家」模式解除）",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BraunColors.AlertRed
                            )
                        }
                        if (snap?.waterLowLatched == true) {
                            Text(
                                text = "水箱缺水保护已触发，请加水后恢复",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BraunColors.AlertRed
                            )
                        }
                        if (snap?.batLowLatched == true) {
                            Text(
                                text = "电池电量过低保护已触发，请及时充电或换电",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BraunColors.AlertRed
                            )
                        }
                    }
                }
            }
        }

        // 简化水箱与电池状态卡（绝不显示水位%/充电电流/mL，未开保护仍灰态不显绿色正常）
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SimpleWaterCard(snap, Modifier.weight(1f))
                SimpleBatteryCard(snap, Modifier.weight(1f))
            }
        }

        // 仅渲染已安装花盆卡片
        if (installedChannels.isNotEmpty()) {
            items(installedChannels.size) { index ->
                val ch = installedChannels[index]
                val guard = evaluateCanStart(ch)
                SimplePotCard(
                    channel = ch,
                    guard = guard,
                    isFresh = state.freshness == Freshness.FRESH,
                    lastSuccessEpochMs = snap?.lastSuccessEpochMs ?: 0L,
                    tickerNowMs = state.tickerNowMs,
                    onClick = { onOpenChannelSheet(ch.id) },
                    onToggleAuto = { wantAuto -> onToggleSimpleAuto(ch.id, wantAuto) },
                    onStart = { onStartChannel(ch.id) },
                    onStop = { onStopChannel(ch.id) }
                )
            }
        } else if (snap != null) {
            item {
                BraunCard(contentPadding = 16.dp) {
                    Text(
                        text = "尚未添加花盆，点击下方按钮添加扩展花盆",
                        fontSize = 13.sp,
                        color = BraunColors.Muted
                    )
                }
            }
        }

        // 折叠未安装的 2/3 路到简洁「+ 添加扩展花盆」卡片
        if (uninstalledExtra.isNotEmpty()) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showAddPotDialog = true },
                    shape = RoundedCornerShape(14.dp),
                    color = BraunColors.CardSubtle,
                    border = BorderStroke(1.dp, BraunColors.BorderStrong)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            tint = BraunColors.PineGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "添加扩展花盆（第 ${uninstalledExtra.joinToString(" / ") { it.id.toString() }} 路）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BraunColors.PineGreenDark
                        )
                    }
                }
            }
        }

        // 底部清晰的「全部紧急停泵」按钮（始终可点）
        item {
            Spacer(modifier = Modifier.height(2.dp))
            Button(
                onClick = onStopAll,
                colors = ButtonDefaults.buttonColors(containerColor = BraunColors.AlertRed),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("全部紧急停泵", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }

    if (showAddPotDialog) {
        AlertDialog(
            onDismissRequest = { showAddPotDialog = false },
            containerColor = BraunColors.CardWhite,
            title = {
                Text("添加扩展花盆", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = BraunColors.Ink)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "请确认已接好对应探头与水泵，再开启对应扩展花盆：",
                        fontSize = 12.5.sp,
                        color = BraunColors.Muted
                    )
                    uninstalledExtra.forEach { ch ->
                        OutlinedButton(
                            onClick = {
                                onSetChannelInstalled(ch.id, true)
                                showAddPotDialog = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BraunColors.PineGreen),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = BraunColors.PineGreen)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "启用第 ${ch.id} 路花盆（${ch.customName}）",
                                fontSize = 13.sp,
                                color = BraunColors.PineGreenDark
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddPotDialog = false }) {
                    Text("取消", color = BraunColors.Muted)
                }
            }
        )
    }
}

@Composable
private fun SimpleWaterCard(snap: DeviceSnapshot?, modifier: Modifier = Modifier) {
    val guardOn = snap?.waterGuardEnabled == true
    val (statusText, statusBg, statusFg) = when {
        snap == null -> Triple("未知", BraunColors.DisabledBg, BraunColors.Muted)
        !guardOn -> Triple("保护未开启", BraunColors.DisabledBg, BraunColors.Muted)
        snap.waterLowLatched || !snap.waterIsWet -> Triple("缺水", BraunColors.AlertRedSoft, BraunColors.AlertRed)
        else -> Triple("有水", BraunColors.PineGreenSoft, BraunColors.PineGreenDark)
    }
    BraunCard(modifier = modifier, contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = BraunColors.PineGreen, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("水箱", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BraunColors.Muted)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = when {
                snap == null -> "--"
                !guardOn -> "保护未开启"
                snap.waterIsWet -> "有水"
                else -> "缺水"
            },
            fontSize = if (snap != null && !guardOn) 15.sp else 20.sp,
            fontWeight = FontWeight.Bold,
            color = when {
                snap == null || !guardOn -> BraunColors.Muted
                !snap.waterIsWet -> BraunColors.AlertRed
                else -> BraunColors.Ink
            }
        )
        Spacer(modifier = Modifier.height(6.dp))
        StatusPill(text = statusText, bg = statusBg, fg = statusFg)
    }
}

@Composable
private fun SimpleBatteryCard(snap: DeviceSnapshot?, modifier: Modifier = Modifier) {
    val guardOn = snap?.batGuardEnabled == true
    val (badgeText, badgeBg, badgeFg) = when {
        snap == null -> Triple("未知", BraunColors.DisabledBg, BraunColors.Muted)
        !guardOn -> Triple("保护未开启", BraunColors.DisabledBg, BraunColors.Muted)
        snap.batLowLatched -> Triple("电量过低", BraunColors.AlertRedSoft, BraunColors.AlertRed)
        snap.batVolt < snap.batLowVolt -> Triple("建议充电", BraunColors.MustardSoft, BraunColors.MustardDark)
        else -> Triple("保护已开启", BraunColors.PineGreenSoft, BraunColors.PineGreenDark)
    }
    BraunCard(modifier = modifier, contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.BatteryStd, contentDescription = null, tint = BraunColors.PineGreen, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("电池", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BraunColors.Muted)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MonoMetricText(
                value = if (snap != null) "${snap.batPct}" else "--",
                unit = "%",
                valueSizeSp = 20
            )
            if (snap != null) {
                Text(
                    text = String.format("%.2fV", snap.batVolt),
                    style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = BraunColors.Muted),
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        StatusPill(text = badgeText, bg = badgeBg, fg = badgeFg)
    }
}

@Composable
private fun SimplePotCard(
    channel: ChannelSnapshot,
    guard: StartGuardResult,
    isFresh: Boolean,
    lastSuccessEpochMs: Long,
    tickerNowMs: Long,
    onClick: () -> Unit,
    onToggleAuto: (Boolean) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val probeAbnormalLow = channel.installed && channel.raw in 1..820 && channel.wetRaw >= 1050
    val liveRemMs = SafetyRules.computeTickAdjustedRemainingMs(channel.remainingMs, lastSuccessEpochMs, tickerNowMs)
    val liveCooldownSec = SafetyRules.computeTickAdjustedCooldownSec(channel.cooldownRemainingSec, lastSuccessEpochMs, tickerNowMs)
    val plainStatus = when {
        channel.state == ChannelState.PUMPING -> "正在浇水…"
        channel.state == ChannelState.PAUSING -> "等待土壤吸收…"
        probeAbnormalLow -> "请检查探头接线"
        liveCooldownSec > 0 -> "冷却休息中"
        channel.moisturePct < channel.thresholdPct -> "偏干待浇水"
        else -> "湿润适宜"
    }
    val (statusBg, statusFg, statusDot) = when {
        channel.state == ChannelState.PUMPING -> Triple(BraunColors.PineGreenSoft, BraunColors.PineGreenDark, BraunColors.PineGreen)
        channel.state == ChannelState.PAUSING -> Triple(BraunColors.MustardSoft, BraunColors.MustardDark, BraunColors.Mustard)
        probeAbnormalLow -> Triple(BraunColors.MustardSoft, BraunColors.MustardDark, BraunColors.Mustard)
        liveCooldownSec > 0 -> Triple(BraunColors.DisabledBg, BraunColors.Muted, BraunColors.Muted)
        channel.moisturePct < channel.thresholdPct -> Triple(BraunColors.MustardSoft, BraunColors.MustardDark, BraunColors.Mustard)
        else -> Triple(BraunColors.PineGreenSoft, BraunColors.PineGreenDark, BraunColors.PineGreen)
    }
    val summary = SafetyRules.computeCycleSummary(channel.pulseOnSec, channel.pulsePauseSec, channel.pulseCount)

    BraunCard(
        borderColor = when (channel.state) {
            ChannelState.PUMPING -> BraunColors.PineGreen
            ChannelState.PAUSING -> BraunColors.Mustard
            ChannelState.IDLE -> BraunColors.BorderStrong
        },
        borderWidth = if (channel.isBusy) 1.5.dp else 1.dp,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = channel.customName,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                color = BraunColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(text = plainStatus, bg = statusBg, fg = statusFg, dotColor = statusDot)
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoMetricText(value = "${channel.moisturePct}", unit = "%", valueSizeSp = 32, unitSizeSp = 14)
                Column(modifier = Modifier.padding(bottom = 4.dp)) {
                    Text(
                        text = "低于 ${channel.thresholdPct}% 自动浇水",
                        style = TabularNumStyle.copy(fontSize = 12.sp, color = BraunColors.Muted)
                    )
                    Text(
                        text = "每次共浇 ${SafetyRules.formatDurationSec(summary.totalOnSec)}",
                        style = TabularNumStyle.copy(fontSize = 11.5.sp, color = BraunColors.PineGreenDark)
                    )
                }
            }
            Icon(Icons.Rounded.Tune, contentDescription = "设置", tint = BraunColors.Muted, modifier = Modifier.size(20.dp))
        }

        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { (channel.moisturePct / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = if (probeAbnormalLow || channel.moisturePct < channel.thresholdPct) BraunColors.Mustard else BraunColors.PineGreen,
            trackColor = BraunColors.DisabledBg
        )

        if (probeAbnormalLow) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "读数异常偏低，探头可能未接好或未供电",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = BraunColors.MustardDark
            )
        }

        if (channel.isBusy) {
            Spacer(modifier = Modifier.height(8.dp))
            val stageTotalMs = if (channel.state == ChannelState.PAUSING) {
                channel.pulsePauseSec.coerceAtLeast(1) * 1000f
            } else {
                (channel.pulseOnSec.coerceAtLeast(0.5) * 1000.0).toFloat()
            }
            val stageProgress = (1f - (liveRemMs / stageTotalMs)).coerceIn(0f, 1f)
            Text(
                text = "第 ${channel.currentPulse}/${channel.totalPulses} 次 · 剩余约 ${SafetyRules.formatDurationSec(liveRemMs / 1000.0)}",
                style = TabularNumStyle.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (channel.state == ChannelState.PAUSING) BraunColors.MustardDark else BraunColors.PineGreenDark
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { stageProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = if (channel.state == ChannelState.PAUSING) BraunColors.Mustard else BraunColors.PineGreen,
                trackColor = BraunColors.DisabledBg
            )
        } else if (liveCooldownSec > 0) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "还需休息 ${liveCooldownSec} 秒后可再次浇水",
                style = TabularNumStyle.copy(fontSize = 11.5.sp, color = BraunColors.Muted)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 自动浇水开关
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(BraunColors.CardSubtle)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "自动浇水",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = BraunColors.Ink
            )
            Switch(
                checked = channel.autoMode,
                enabled = isFresh,
                onCheckedChange = onToggleAuto
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 立即浇水 & 停止
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onStart,
                enabled = guard.allowed,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BraunColors.PineGreen,
                    disabledContainerColor = BraunColors.DisabledBg,
                    disabledContentColor = BraunColors.DisabledText
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1.3f)
                    .height(40.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (guard.allowed) "立即浇水" else guard.primaryReason,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onStop,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, BraunColors.AlertRed),
                modifier = Modifier
                    .weight(0.7f)
                    .height(40.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = null, tint = BraunColors.AlertRed, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text("停止", fontSize = 12.5.sp, color = BraunColors.AlertRed, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// =====================================================================
// 专家模式总览（移除用户侧沙盒芯片与沙盒模拟按钮）
// =====================================================================

@Composable
private fun ExpertOverviewContent(
    state: MainUiState,
    evaluateCanStart: (ChannelSnapshot) -> StartGuardResult,
    onManualRefresh: () -> Unit,
    onSwitchModeQuick: (ConnectionMode) -> Unit,
    onStartChannel: (Int) -> Unit,
    onStopChannel: (Int) -> Unit,
    onStopAll: () -> Unit,
    onToggleSystemHold: (Boolean) -> Unit,
    onSleepNow: () -> Unit,
    onOpenChannelSheet: (Int) -> Unit,
    onGoDevicesTab: () -> Unit
) {
    val active = state.activeDevice
    val snap = state.snapshot
    val isHoldActive = (snap?.systemHold == true) || state.localSystemHoldFallback

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BraunColors.BgWarmGray),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 顶部状态头：硬件/固件版本分离 + 新鲜度 + 连接模式切换角标
        item {
            BraunCard(contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = active?.name ?: "WaterS3 控制器",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = BraunColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "HW: ${snap?.hwVersion ?: V4HardwareSpec.HW_VERSION} | FW: ${snap?.fwVersion ?: V4HardwareSpec.DEFAULT_FW_FALLBACK} · ${active?.deviceId ?: "-"}",
                            style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.Muted),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onManualRefresh) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "刷新状态",
                            tint = BraunColors.PineGreen
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FreshnessPill(state.freshness)
                    StatusPill(
                        text = active?.mode?.shortLabel ?: "未配置",
                        bg = BraunColors.CardSubtle,
                        fg = BraunColors.Ink,
                        borderColor = BraunColors.BorderStrong,
                        modifier = Modifier.clickable { onGoDevicesTab() }
                    )
                    if (snap?.deepSleepEnabled == true) {
                        StatusPill(
                            text = "在线剩 ${SafetyRules.formatCountdown(state.onlineRemainDisplaySec)}",
                            bg = BraunColors.CardSubtle,
                            fg = BraunColors.Ink,
                            borderColor = BraunColors.Border
                        )
                    }
                }

                // 数据源切换条（仅局域网直连 / V4 后台，不暴露沙盒）
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ModeQuickChip("局域网直连", active?.mode == ConnectionMode.DIRECT_LAN, Modifier.weight(1f)) {
                        onSwitchModeQuick(ConnectionMode.DIRECT_LAN)
                    }
                    ModeQuickChip("V4 后台 (:8090)", active?.mode == ConnectionMode.BACKEND_V4, Modifier.weight(1f)) {
                        onSwitchModeQuick(ConnectionMode.BACKEND_V4)
                    }
                }

                if (snap?.deepSleepEnabled == true) {
                    Spacer(modifier = Modifier.height(10.dp))
                    SleepCountdownSlimBar(
                        remainSec = state.onlineRemainDisplaySec,
                        onlineWindowMin = snap.onlineWindowMin,
                        justExtended = state.tickerNowMs < state.onlineAutoExtendedBannerUntilMs
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onSleepNow,
                        enabled = (snap.activePump == 0) && state.freshness == Freshness.FRESH,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("立即休眠", fontSize = 12.sp)
                    }
                }
            }
        }

        // 离线 / 故障告警横幅
        if (state.freshness != Freshness.FRESH) {
            item {
                BraunCard(
                    backgroundColor = if (state.freshness == Freshness.OFFLINE) BraunColors.AlertRedSoft else BraunColors.MustardSoft,
                    borderColor = if (state.freshness == Freshness.OFFLINE) BraunColors.AlertRed else BraunColors.Mustard,
                    contentPadding = 12.dp
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = if (state.freshness == Freshness.OFFLINE) BraunColors.AlertRed else BraunColors.MustardDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "显示最后已知状态（不代表泵已停止）",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (state.freshness == Freshness.OFFLINE) BraunColors.AlertRed else BraunColors.MustardDark
                            )
                            Text(
                                text = state.lastError ?: "离线期间启泵操作将直接取消且绝不入队补发。",
                                fontSize = 11.sp,
                                color = BraunColors.Ink
                            )
                        }
                    }
                }
            }
        }

        if (isHoldActive || snap?.waterLowLatched == true || snap?.batLowLatched == true) {
            item {
                BraunCard(
                    backgroundColor = BraunColors.AlertRedSoft,
                    borderColor = BraunColors.AlertRed,
                    contentPadding = 12.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isHoldActive) {
                            Text(
                                text = if (state.localSystemHoldFallback) "本地持久停机锁已开启（旧固件降级提示）" else "设备持久停机锁 (systemHold) 已开启",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = BraunColors.AlertRed
                            )
                            Text(
                                text = "禁止一切手动与自动启泵，需明确解除后方可恢复。",
                                fontSize = 11.sp,
                                color = BraunColors.Ink
                            )
                        }
                        if (snap?.waterLowLatched == true) {
                            Text(
                                text = "缺水自锁已触发（waterLowLatched=true）：已阻断启泵",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = BraunColors.AlertRed
                            )
                        }
                        if (snap?.batLowLatched == true) {
                            Text(
                                text = "低电自锁已触发（batLowLatched=true）：已阻断启泵",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = BraunColors.AlertRed
                            )
                        }
                    }
                }
            }
        }

        // 全局急停 & 持久停机锁双控（stop_all 始终可点）
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onStopAll,
                    colors = ButtonDefaults.buttonColors(containerColor = BraunColors.AlertRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("全局急停", fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { onToggleSystemHold(!isHoldActive) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isHoldActive) BraunColors.PineGreen else BraunColors.Ink),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Icon(
                        if (isHoldActive) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (isHoldActive) BraunColors.PineGreen else BraunColors.Ink,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (isHoldActive) "解除停机锁" else "持久停机锁",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isHoldActive) BraunColors.PineGreen else BraunColors.Ink
                    )
                }
            }
        }

        // 水箱 & 电池双卡（严禁出现水位%、充电状态、泵电流、mL）
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                WaterTankCard(snap, Modifier.weight(1f))
                BatteryCard(snap, Modifier.weight(1f))
            }
        }

        // 三路浇水分区标题
        item {
            SectionHeader(
                title = "浇水分区（按通道 ID 1 → 2 → 3）",
                subtitle = "点击卡片配置参数、干湿校准与接线说明 · 仅统计通电秒数，无虚构毫升数"
            )
        }

        val sortedChannels = snap?.channels?.sortedBy { it.id }.orEmpty()
        if (sortedChannels.isEmpty()) {
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text(
                        text = "尚未拉取到设备快照，请检查局域网地址或切换至 V4 后台网关。",
                        fontSize = 12.5.sp,
                        color = BraunColors.Muted
                    )
                }
            }
        } else {
            items(sortedChannels.size) { index ->
                val ch = sortedChannels[index]
                val guard = evaluateCanStart(ch)
                ChannelOverviewCard(
                    channel = ch,
                    guard = guard,
                    isStaleOrOffline = state.freshness != Freshness.FRESH,
                    lastSuccessEpochMs = snap?.lastSuccessEpochMs ?: 0L,
                    tickerNowMs = state.tickerNowMs,
                    onClick = { onOpenChannelSheet(ch.id) },
                    onStart = { onStartChannel(ch.id) },
                    onStop = { onStopChannel(ch.id) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }
}

@Composable
private fun ModeQuickChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(30.dp)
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
private fun WaterTankCard(snap: DeviceSnapshot?, modifier: Modifier = Modifier) {
    val enabled = snap?.waterGuardEnabled == true
    val badgeText = if (snap != null) SafetyRules.waterGuardBadgeText(snap) else "未知"
    val (bg, fg) = when {
        snap == null || !enabled -> BraunColors.DisabledBg to BraunColors.Muted
        snap.waterLowLatched -> BraunColors.AlertRedSoft to BraunColors.AlertRed
        !snap.waterIsWet -> BraunColors.MustardSoft to BraunColors.MustardDark
        else -> BraunColors.PineGreenSoft to BraunColors.PineGreenDark
    }
    BraunCard(modifier = modifier, contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = BraunColors.PineGreen, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("共享水箱", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BraunColors.Muted)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = when {
                snap == null -> "--"
                snap.waterIsWet -> "有水"
                else -> "缺水"
            },
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = if (snap?.waterIsWet == false) BraunColors.AlertRed else BraunColors.Ink
        )
        Spacer(modifier = Modifier.height(6.dp))
        StatusPill(text = badgeText, bg = bg, fg = fg)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Y5230 数字液位（无水位%）",
            fontSize = 10.sp,
            color = BraunColors.Muted
        )
    }
}

@Composable
private fun BatteryCard(snap: DeviceSnapshot?, modifier: Modifier = Modifier) {
    val enabled = snap?.batGuardEnabled == true
    val badgeText = if (snap != null) SafetyRules.batGuardBadgeText(snap) else "未知"
    val (bg, fg) = when {
        snap == null || !enabled -> BraunColors.DisabledBg to BraunColors.Muted
        snap.batLowLatched -> BraunColors.AlertRedSoft to BraunColors.AlertRed
        snap.batVolt < snap.batLowVolt -> BraunColors.MustardSoft to BraunColors.MustardDark
        else -> BraunColors.PineGreenSoft to BraunColors.PineGreenDark
    }
    BraunCard(modifier = modifier, contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.BatteryStd, contentDescription = null, tint = BraunColors.PineGreen, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("共享电池", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BraunColors.Muted)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MonoMetricText(
                value = if (snap != null) String.format("%.2f", snap.batVolt) else "--",
                unit = "V",
                valueSizeSp = 20
            )
            if (snap != null) {
                Text(
                    text = "${snap.batPct}%",
                    style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BraunColors.Muted),
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        StatusPill(text = badgeText, bg = bg, fg = fg)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "固件直传 · 无充电状态反馈",
            fontSize = 10.sp,
            color = BraunColors.Muted
        )
    }
}

@Composable
private fun ChannelOverviewCard(
    channel: ChannelSnapshot,
    guard: StartGuardResult,
    isStaleOrOffline: Boolean,
    lastSuccessEpochMs: Long,
    tickerNowMs: Long,
    onClick: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val pin = V4HardwareSpec.pinInfoOf(channel.id)
    val summary = SafetyRules.computeCycleSummary(channel.pulseOnSec, channel.pulsePauseSec, channel.pulseCount)
    val borderColor = when (channel.state) {
        ChannelState.PUMPING -> BraunColors.PineGreen
        ChannelState.PAUSING -> BraunColors.Mustard
        ChannelState.IDLE -> if (!channel.installed) BraunColors.Border else BraunColors.BorderStrong
    }
    val stateBg = when (channel.state) {
        ChannelState.PUMPING -> BraunColors.PineGreenSoft
        ChannelState.PAUSING -> BraunColors.MustardSoft
        ChannelState.IDLE -> BraunColors.CardSubtle
    }
    val stateFg = when (channel.state) {
        ChannelState.PUMPING -> BraunColors.PineGreenDark
        ChannelState.PAUSING -> BraunColors.MustardDark
        ChannelState.IDLE -> BraunColors.Muted
    }
    val stateLabel = if (isStaleOrOffline && channel.isBusy) {
        "最后已知:${channel.state.label}"
    } else {
        SafetyRules.channelStateLabel(channel)
    }

    BraunCard(
        borderColor = borderColor,
        borderWidth = if (channel.isBusy) 1.5.dp else 1.dp,
        backgroundColor = if (channel.installed) BraunColors.CardWhite else BraunColors.CardSubtle,
        onClick = onClick
    ) {
        // 顶行：CH 序号 + 名称 + 状态徽章
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (channel.installed) BraunColors.PineGreen else BraunColors.DisabledBg),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${channel.id}",
                        style = TabularNumStyle.copy(
                            color = if (channel.installed) Color.White else BraunColors.Muted,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = channel.customName,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (channel.installed) BraunColors.Ink else BraunColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pin.soilInput} · ${pin.terminalAndDiode}",
                        style = TabularNumStyle.copy(fontSize = 10.5.sp, color = BraunColors.Muted)
                    )
                }
            }
            StatusPill(
                text = stateLabel,
                bg = stateBg,
                fg = stateFg,
                dotColor = when (channel.state) {
                    ChannelState.PUMPING -> BraunColors.PineGreen
                    ChannelState.PAUSING -> BraunColors.Mustard
                    ChannelState.IDLE -> BraunColors.Muted
                }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 三态分离徽章：installed / enabled / autoMode
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusPill(
                text = if (channel.installed) "已安装" else "未安装",
                bg = if (channel.installed) BraunColors.PineGreenSoft else BraunColors.DisabledBg,
                fg = if (channel.installed) BraunColors.PineGreenDark else BraunColors.Muted
            )
            StatusPill(
                text = if (channel.enabled) "已启用" else "未启用",
                bg = if (channel.enabled) BraunColors.CardSubtle else BraunColors.DisabledBg,
                fg = if (channel.enabled) BraunColors.Ink else BraunColors.Muted,
                borderColor = if (channel.enabled) BraunColors.BorderStrong else null
            )
            StatusPill(
                text = if (channel.autoMode) "自动开" else "自动关",
                bg = if (channel.autoMode) BraunColors.MustardSoft else BraunColors.DisabledBg,
                fg = if (channel.autoMode) BraunColors.MustardDark else BraunColors.Muted
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 湿度与整轮秒数（未安装通道显示 -- 并归零进度条；已安装但探头悬空给出明确提醒）
        val probeAbnormalLow = channel.installed && channel.raw in 1..820 && channel.wetRaw >= 1050
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoMetricText(
                    value = if (channel.installed) "${channel.moisturePct}" else "--",
                    unit = "%",
                    valueSizeSp = 24,
                    color = if (channel.installed) BraunColors.Ink else BraunColors.Muted
                )
                Column(modifier = Modifier.padding(bottom = 2.dp)) {
                    Text(
                        text = if (channel.installed) {
                            "raw ${channel.raw} · 阈值 <${channel.thresholdPct}%"
                        } else {
                            "硬件未安装（引脚悬空 raw ${channel.raw}，不代表湿度）"
                        },
                        style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.Muted)
                    )
                    Text(
                        text = "单轮通电 ${SafetyRules.formatDurationSec(summary.totalOnSec)} / 总约 ${SafetyRules.formatDurationSec(summary.totalDurationSec)}",
                        style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.PineGreenDark)
                    )
                }
            }
            Icon(Icons.Rounded.Tune, contentDescription = "配置", tint = BraunColors.Muted, modifier = Modifier.size(18.dp))
        }

        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { if (channel.installed) (channel.moisturePct / 100f).coerceIn(0f, 1f) else 0f },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = when {
                !channel.installed -> BraunColors.DisabledBg
                probeAbnormalLow || channel.moisturePct < channel.thresholdPct -> BraunColors.Mustard
                else -> BraunColors.PineGreen
            },
            trackColor = BraunColors.DisabledBg
        )

        if (probeAbnormalLow) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "raw ${channel.raw} 远低于湿标定值 ${channel.wetRaw}，探头可能未接或未供电",
                style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = BraunColors.MustardDark)
            )
        }

        // 运行中/间歇中窄进度条与每秒平滑倒计时
        val liveRemMs = SafetyRules.computeTickAdjustedRemainingMs(channel.remainingMs, lastSuccessEpochMs, tickerNowMs)
        val liveCooldownSec = SafetyRules.computeTickAdjustedCooldownSec(channel.cooldownRemainingSec, lastSuccessEpochMs, tickerNowMs)
        if (channel.isBusy) {
            Spacer(modifier = Modifier.height(8.dp))
            val stageTotalMs = if (channel.state == ChannelState.PAUSING) {
                channel.pulsePauseSec.coerceAtLeast(1) * 1000f
            } else {
                (channel.pulseOnSec.coerceAtLeast(0.5) * 1000.0).toFloat()
            }
            val stageProgress = (1f - (liveRemMs / stageTotalMs)).coerceIn(0f, 1f)
            Text(
                text = "第 ${channel.currentPulse}/${channel.totalPulses} 次 · ${if (channel.state == ChannelState.PAUSING) "间歇倒计时" else "出水倒计时"} ${SafetyRules.formatDurationSec(liveRemMs / 1000.0)}",
                style = TabularNumStyle.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (channel.state == ChannelState.PAUSING) BraunColors.MustardDark else BraunColors.PineGreenDark
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { stageProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = if (channel.state == ChannelState.PAUSING) BraunColors.Mustard else BraunColors.PineGreen,
                trackColor = BraunColors.DisabledBg
            )
        } else if (liveCooldownSec > 0) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "冷却剩余 ${liveCooldownSec}s",
                style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.MustardDark)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 启停按钮区（stop 永远可点；start 受 10 项安全规则严控）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onStart,
                enabled = guard.allowed,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BraunColors.PineGreen,
                    disabledContainerColor = BraunColors.DisabledBg,
                    disabledContentColor = BraunColors.DisabledText
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1.3f)
                    .height(38.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (guard.allowed) "启动一轮" else guard.primaryReason,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onStop,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, BraunColors.AlertRed),
                modifier = Modifier
                    .weight(0.7f)
                    .height(38.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = null, tint = BraunColors.AlertRed, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text("停止", fontSize = 12.sp, color = BraunColors.AlertRed, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * 窄倒计时进度条：无操作时平滑递减，到达 0 后设备进入休眠；任意操作自动续期。
 */
@Composable
private fun SleepCountdownSlimBar(
    remainSec: Int,
    onlineWindowMin: Int,
    justExtended: Boolean
) {
    val progress = SafetyRules.computeOnlineWindowProgress(remainSec, onlineWindowMin)
    val barColor = when {
        remainSec <= 10 -> BraunColors.AlertRed
        remainSec < 30 -> BraunColors.Mustard
        else -> BraunColors.PineGreen
    }
    val labelText = if (justExtended) {
        "已自动续期"
    } else {
        "无操作自动休眠倒计时"
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = labelText,
                fontSize = 10.5.sp,
                fontWeight = if (justExtended) FontWeight.SemiBold else FontWeight.Medium,
                color = if (justExtended) BraunColors.PineGreenDark else BraunColors.Muted
            )
            Text(
                text = SafetyRules.formatCountdown(remainSec),
                style = TabularNumStyle.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = barColor
                )
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = barColor,
            trackColor = BraunColors.DisabledBg
        )
    }
}
