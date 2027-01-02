package com.smartwatering.v4

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartwatering.v4.model.UiMode
import com.smartwatering.v4.ui.ChannelSheet
import com.smartwatering.v4.ui.DeviceScreen
import com.smartwatering.v4.ui.HistoryScreen
import com.smartwatering.v4.ui.OverviewScreen
import com.smartwatering.v4.ui.ProvisioningDialog
import com.smartwatering.v4.ui.SettingsScreen
import com.smartwatering.v4.ui.WateringViewModel
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.WaterS3Theme

class MainActivity : ComponentActivity() {
    private val viewModel: WateringViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WaterS3Theme {
                WaterS3App(viewModel)
            }
        }
    }
}

private data class NavTab(val label: String, val icon: ImageVector)

private val NAV_TABS = listOf(
    NavTab("总览", Icons.Rounded.Dashboard),
    NavTab("历史", Icons.Rounded.History),
    NavTab("设置", Icons.Rounded.Settings),
    NavTab("设备", Icons.Rounded.Devices)
)

@Composable
private fun WaterS3App(vm: WateringViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by remember { mutableIntStateOf(0) }
    var provisioningInitialTab by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        vm.toast.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        containerColor = BraunColors.BgWarmGray,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    containerColor = Color(0xFF18181B),
                    contentColor = Color.White,
                    actionContentColor = Color(0xFFFACC15),
                    shape = RoundedCornerShape(12.dp),
                    action = data.visuals.actionLabel?.let { actionLabel ->
                        {
                            TextButton(onClick = { data.performAction() }) {
                                Text(
                                    text = actionLabel,
                                    color = Color(0xFFFACC15),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                ) {
                    Text(
                        text = data.visuals.message,
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 19.sp
                    )
                }
            }
        },
        topBar = {
            GlobalModeTopBar(
                uiMode = state.uiMode,
                onSelectMode = vm::setUiMode
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = BraunColors.CardWhite,
                tonalElevation = 0.dp
            ) {
                NAV_TABS.forEachIndexed { idx, tab ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = BraunColors.PineGreen,
                            selectedTextColor = BraunColors.PineGreen,
                            indicatorColor = BraunColors.PineGreenSoft,
                            unselectedIconColor = BraunColors.Muted,
                            unselectedTextColor = BraunColors.Muted
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (selectedTab) {
                0 -> OverviewScreen(
                    state = state,
                    evaluateCanStart = vm::evaluateCanStart,
                    onManualRefresh = vm::manualRefresh,
                    onSwitchModeQuick = { mode -> vm.switchConnectionMode(mode) },
                    onStartChannel = vm::startChannel,
                    onStopChannel = vm::stopChannel,
                    onStopAll = vm::stopAll,
                    onToggleSystemHold = vm::toggleSystemHold,
                    onExtendOnline = vm::extendOnlineWindow,
                    onSleepNow = vm::sleepNow,
                    onOpenChannelSheet = vm::openChannelSheet,
                    onToggleSimpleAuto = vm::toggleSimpleAutoMode,
                    onSetChannelInstalled = vm::setChannelInstalled,
                    onGoDevicesTab = { selectedTab = 3 },
                    onOpenProvisioning = { tab ->
                        vm.resetProvisioningMessages()
                        provisioningInitialTab = tab
                    }
                )

                1 -> HistoryScreen(
                    state = state,
                    onChangeFilter = vm::setHistoryFilter,
                    onManualSync = vm::manualSyncAndCheckPush
                )

                2 -> SettingsScreen(
                    state = state,
                    onSaveSystem = vm::saveSystemSettings,
                    onSavePower = vm::savePowerSettings,
                    onSaveLed = vm::saveLedSettings,
                    onSaveWechat = vm::saveWechatSettings,
                    onTestWechat = vm::testWechat,
                    onUpdatePollInterval = vm::updatePollInterval,
                    onExportCsv = vm::buildRedactedCsvExport,
                    onToggleAutoPushOnSync = vm::setAutoPushOnSync
                )

                3 -> DeviceScreen(
                    state = state,
                    onSelectDevice = vm::selectDevice,
                    onDeleteDevice = vm::deleteDevice,
                    onSaveSimpleConnection = vm::saveSimpleConnection,
                    onSaveDevice = { id, name, mode, lan, backend, tok ->
                        vm.addOrUpdateDevice(id, name, mode, lan, backend, tok, activate = true)
                    },
                    onSwitchMode = { mode, lan, backend, tok ->
                        vm.switchConnectionMode(mode, lan, backend, tok)
                    },
                    onVerifyUnconfirmed = vm::verifyUnconfirmedCommand,
                    onOpenProvisioning = { tab ->
                        vm.resetProvisioningMessages()
                        provisioningInitialTab = tab
                    }
                )
            }
        }
    }

    // 配网 / 局域网自动搜索 / IP 查找绑定弹窗
    provisioningInitialTab?.let { initTab ->
        ProvisioningDialog(
            state = state,
            initialTab = initTab,
            onDismiss = { provisioningInitialTab = null },
            onCheckApConnection = vm::checkApHotspotConnection,
            onScanApWifi = vm::scanApWifiNetworks,
            onSubmitApWifi = vm::submitApWifiConfig,
            onStartDiscovery = vm::startLanDiscovery,
            onStopDiscovery = vm::stopLanDiscovery,
            onProbeManualIp = vm::probeManualIp,
            onConfirmBind = vm::bindConfirmedDevice
        )
    }

    // 点击通道卡弹出的配置与校准 Sheet
    val editingId = state.editingChannelId
    val editingChannel = state.snapshot?.channels?.firstOrNull { it.id == editingId }
    if (editingId != null && editingChannel != null) {
        val guard = vm.evaluateCanStart(editingChannel)
        ChannelSheet(
            uiMode = state.uiMode,
            channel = editingChannel,
            guard = guard,
            isDirty = state.isChannelDirty,
            onDirtyChanged = vm::markChannelDirty,
            onDismiss = vm::closeChannelSheet,
            onSave = { name, installed, enabled, auto, th, onSec, pauseSec, count, cd ->
                vm.saveChannelConfig(editingId, name, installed, enabled, auto, th, onSec, pauseSec, count, cd)
            },
            onCalibrate = { type -> vm.calibrateChannel(editingId, type) },
            onStart = { vm.startChannel(editingId) },
            onStop = { vm.stopChannel(editingId) }
        )
    }
}

@Composable
private fun GlobalModeTopBar(
    uiMode: UiMode,
    onSelectMode: (UiMode) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BraunColors.CardWhite)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (uiMode == UiMode.SIMPLE) "智能浇花" else "WaterS3 专家控制",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = BraunColors.Ink
            )
            // 简单 | 专家 胶囊切换器
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = BraunColors.BgWarmGray,
                border = BorderStroke(1.dp, BraunColors.Border)
            ) {
                Row(
                    modifier = Modifier.padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UiMode.values().forEach { mode ->
                        val selected = uiMode == mode
                        Box(
                            modifier = Modifier
                                .height(28.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) BraunColors.PineGreen else Color.Transparent)
                                .clickable { onSelectMode(mode) }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else BraunColors.Muted
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = BraunColors.Border)
    }
}
