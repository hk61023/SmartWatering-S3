package com.smartwatering.v4.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwatering.v4.model.DiscoveredDevice
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.TabularNumStyle

@Composable
fun ProvisioningDialog(
    state: MainUiState,
    initialTab: Int = 0, // 0=热点配网, 1=自动搜索, 2=IP查找
    onDismiss: () -> Unit,
    onCheckApConnection: () -> Unit,
    onScanApWifi: () -> Unit,
    onSubmitApWifi: (ssid: String, password: String) -> Unit,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onProbeManualIp: (String) -> Unit,
    onConfirmBind: (DiscoveredDevice, String) -> Unit
) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(initialTab) }
    var ssidInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var manualIpInput by remember { mutableStateOf("192.168.31.188") }
    var pendingBindDevice by remember { mutableStateOf<DiscoveredDevice?>(null) }
    var pendingBindName by remember { mutableStateOf(WateringViewModel.DEFAULT_DEVICE_NAME) }

    DisposableEffect(Unit) {
        onDispose {
            onStopDiscovery()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(18.dp),
            color = BraunColors.CardWhite,
            tonalElevation = 0.dp,
            border = BorderStroke(1.dp, BraunColors.BorderStrong)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 标题栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "配网与绑定 ESP32",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = BraunColors.Ink
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = BraunColors.Muted)
                    }
                }

                // 三段 Tab
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(BraunColors.BgWarmGray)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    listOf("热点配网", "自动搜索", "IP 查找").forEachIndexed { idx, label ->
                        val selected = tab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) BraunColors.PineGreen else Color.Transparent)
                                .clickable {
                                    tab = idx
                                    if (idx == 1 && !state.isDiscoveringLan) {
                                        onStartDiscovery()
                                    } else if (idx != 1) {
                                        onStopDiscovery()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else BraunColors.Muted
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = BraunColors.Border)

                // 内容区
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (tab) {
                        0 -> {
                            // ================= Tab 0: 类小智热点配网 =================
                            BraunCard(backgroundColor = BraunColors.CardSubtle, contentPadding = 12.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Wifi, contentDescription = null, tint = BraunColors.PineGreen, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("第 1 步：连接设备热点", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = BraunColors.Ink)
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "请打开手机 Wi-Fi 设置，连接到浇花器热点「SmartWatering-S3」，然后返回点击下方检测。",
                                    fontSize = 12.sp,
                                    color = BraunColors.Muted,
                                    lineHeight = 17.sp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = {
                                            runCatching { ctx.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text("打开 Wi-Fi 设置", fontSize = 12.sp)
                                    }
                                    Button(
                                        onClick = onCheckApConnection,
                                        enabled = !state.isApWorking,
                                        colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text("检测热点连接", fontSize = 12.sp)
                                    }
                                }
                                if (!state.apStatusMessage.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = state.apStatusMessage,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (state.apStatusReady) BraunColors.PineGreenDark else BraunColors.MustardDark
                                    )
                                }
                            }

                            BraunCard(backgroundColor = BraunColors.CardSubtle, contentPadding = 12.dp) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("第 2 步：选择或输入家庭 Wi-Fi", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = BraunColors.Ink)
                                    if (state.apStatusReady && !state.apWifiScanNotSupported) {
                                        TextButton(
                                            onClick = onScanApWifi,
                                            enabled = !state.isApWorking,
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("刷新", fontSize = 11.5.sp)
                                        }
                                    }
                                }

                                if (state.apScannedNetworks.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        state.apScannedNetworks.take(8).forEach { net ->
                                            val isSelected = ssidInput == net.ssid
                                            Surface(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { ssidInput = net.ssid },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (isSelected) BraunColors.PineGreenSoft else BraunColors.CardWhite,
                                                border = BorderStroke(1.dp, if (isSelected) BraunColors.PineGreen else BraunColors.Border)
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                        Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(14.dp), tint = BraunColors.PineGreen)
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            text = net.ssid,
                                                            fontSize = 12.5.sp,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        if (net.secure) {
                                                            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(12.dp), tint = BraunColors.Muted)
                                                        }
                                                        Text(
                                                            text = "${net.rssi} dBm",
                                                            style = TabularNumStyle.copy(fontSize = 10.5.sp, color = BraunColors.Muted)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                }

                                OutlinedTextField(
                                    value = ssidInput,
                                    onValueChange = { ssidInput = it },
                                    label = { Text("家庭 Wi-Fi 名称 (SSID)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = passwordInput,
                                    onValueChange = { passwordInput = it },
                                    label = { Text("Wi-Fi 密码（仅发送到设备，不保存）") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(
                                    onClick = {
                                        val pw = passwordInput
                                        passwordInput = "" // 提交即清空，绝不在界面滞留
                                        onSubmitApWifi(ssidInput, pw)
                                    },
                                    enabled = !state.isApWorking && ssidInput.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("发送到浇花器")
                                }
                            }

                            BraunCard(backgroundColor = BraunColors.PineGreenSoft, borderColor = BraunColors.PineGreen, contentPadding = 12.dp) {
                                Text("第 3 步：切回家庭 Wi-Fi 并绑定", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = BraunColors.PineGreenDark)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "配网完成后将手机切回同一家庭 Wi-Fi，点击下方按钮自动搜索并确认绑定设备。",
                                    fontSize = 11.5.sp,
                                    color = BraunColors.Ink
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = {
                                        tab = 1
                                        onStartDiscovery()
                                    },
                                    border = BorderStroke(1.dp, BraunColors.PineGreen),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(16.dp), tint = BraunColors.PineGreen)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("切到「自动搜索」绑定设备", color = BraunColors.PineGreenDark, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        1 -> {
                            // ================= Tab 1: 局域网自动搜索 ESP32 =================
                            val (done, total) = state.discoveryProgress
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (state.isDiscoveringLan) "正在扫描局域网 ($done/$total)…" else "局域网扫描已完成",
                                    style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = BraunColors.Ink)
                                )
                                OutlinedButton(
                                    onClick = {
                                        if (state.isDiscoveringLan) onStopDiscovery() else onStartDiscovery()
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text(if (state.isDiscoveringLan) "停止" else "重新扫描", fontSize = 11.5.sp)
                                }
                            }
                            if (state.isDiscoveringLan) {
                                LinearProgressIndicator(
                                    progress = { (done.toFloat() / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = BraunColors.PineGreen,
                                    trackColor = BraunColors.DisabledBg
                                )
                            }

                            if (state.discoveredDevices.isEmpty()) {
                                BraunCard(backgroundColor = BraunColors.CardSubtle, contentPadding = 14.dp) {
                                    Text(
                                        text = if (state.isDiscoveringLan) "正在探测 watering.local、常用地址与当前网段，请稍候…" else "暂未发现设备。请确认手机与浇花器在同一 Wi-Fi，或尝试「IP 查找」。",
                                        fontSize = 12.sp,
                                        color = BraunColors.Muted
                                    )
                                }
                            } else {
                                state.discoveredDevices.forEach { dev ->
                                    DiscoveredDeviceCard(dev) {
                                        pendingBindDevice = dev
                                        pendingBindName = WateringViewModel.DEFAULT_DEVICE_NAME
                                    }
                                }
                            }
                        }

                        2 -> {
                            // ================= Tab 2: IP 手动定义查找 =================
                            Text(
                                text = "输入浇花器的局域网 IP 或域名（如 192.168.31.188 或 watering.local）：",
                                fontSize = 12.sp,
                                color = BraunColors.Muted
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = manualIpInput,
                                    onValueChange = { manualIpInput = it },
                                    label = { Text("IP / 地址") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = { onProbeManualIp(manualIpInput) },
                                    enabled = !state.isProbingManualIp && manualIpInput.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.height(52.dp)
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("查找")
                                }
                            }
                            if (state.isProbingManualIp) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = BraunColors.PineGreen,
                                    trackColor = BraunColors.DisabledBg
                                )
                            }
                            if (!state.manualProbeError.isNullOrBlank()) {
                                Text(
                                    text = state.manualProbeError,
                                    fontSize = 12.sp,
                                    color = BraunColors.AlertRed,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            state.manualProbeResult?.let { dev ->
                                DiscoveredDeviceCard(dev) {
                                    pendingBindDevice = dev
                                    pendingBindName = WateringViewModel.DEFAULT_DEVICE_NAME
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 用户确认绑定二次弹窗
    pendingBindDevice?.let { dev ->
        AlertDialog(
            onDismissRequest = { pendingBindDevice = null },
            containerColor = BraunColors.CardWhite,
            title = { Text("确认绑定此设备？", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "设备 ID：${dev.deviceId}\n地址：${dev.baseUrl}\n版本：HW ${dev.hwVersion} / FW ${dev.fwVersion}",
                        style = TabularNumStyle.copy(fontSize = 12.sp, color = BraunColors.Ink)
                    )
                    OutlinedTextField(
                        value = pendingBindName,
                        onValueChange = { pendingBindName = it },
                        label = { Text("设备备注名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onConfirmBind(dev, pendingBindName)
                        pendingBindDevice = null
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen)
                ) {
                    Text("确认绑定")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBindDevice = null }) {
                    Text("取消", color = BraunColors.Muted)
                }
            }
        )
    }
}

@Composable
private fun DiscoveredDeviceCard(
    device: DiscoveredDevice,
    onBindClick: () -> Unit
) {
    BraunCard(borderColor = BraunColors.PineGreen, contentPadding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = device.deviceId,
                    style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = BraunColors.Ink),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${device.ip} · HW ${device.hwVersion} / FW ${device.fwVersion}",
                    style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.Muted)
                )
                Spacer(modifier = Modifier.height(4.dp))
                StatusPill(device.discoveredBy, BraunColors.PineGreenSoft, BraunColors.PineGreenDark)
            }
            Button(
                onClick = onBindClick,
                colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text("确认绑定", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
