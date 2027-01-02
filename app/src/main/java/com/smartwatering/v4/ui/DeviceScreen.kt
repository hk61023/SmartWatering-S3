package com.smartwatering.v4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwatering.v4.model.CmdStatus
import com.smartwatering.v4.model.CommandAudit
import com.smartwatering.v4.model.ConnectionMode
import com.smartwatering.v4.model.DeviceProfile
import com.smartwatering.v4.model.UiMode
import com.smartwatering.v4.model.V4HardwareSpec
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.TabularNumStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val USER_CONNECTION_MODES = listOf(
    ConnectionMode.DIRECT_LAN,
    ConnectionMode.BACKEND_V4
)

@Composable
fun DeviceScreen(
    state: MainUiState,
    onSelectDevice: (String) -> Unit,
    onDeleteDevice: (String) -> Unit,
    onSaveSimpleConnection: (name: String, lanUrl: String) -> Unit,
    onSaveDevice: (
        deviceId: String,
        name: String,
        mode: ConnectionMode,
        lanUrl: String,
        backendUrl: String,
        token: String
    ) -> Unit,
    onSwitchMode: (ConnectionMode, String, String, String) -> Unit,
    onVerifyUnconfirmed: (CommandAudit) -> Unit,
    onOpenProvisioning: (initialTab: Int) -> Unit = {}
) {
    val active = state.activeDevice
    var showAddDialog by remember { mutableStateOf(false) }

    var simpleNameInput by remember(active?.deviceId, active?.name) {
        mutableStateOf(active?.name ?: WateringViewModel.DEFAULT_DEVICE_NAME)
    }
    var lanUrlInput by remember(active?.deviceId, active?.lanBaseUrl) {
        mutableStateOf(active?.lanBaseUrl ?: WateringViewModel.DEFAULT_LAN_URL)
    }
    var backendUrlInput by remember(active?.deviceId, active?.backendBaseUrl) {
        mutableStateOf(active?.backendBaseUrl ?: WateringViewModel.DEFAULT_BACKEND_URL)
    }
    var apiTokenInput by remember(active?.deviceId) { mutableStateOf("") }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.CHINA) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BraunColors.BgWarmGray),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.uiMode == UiMode.SIMPLE) {
            // ================= 简单模式：配网引导 + 一张主卡片连接我的浇花器 =================
            item {
                SectionHeader(
                    title = "连接我的浇花器",
                    subtitle = "首次使用可连接设备热点配网，或直接自动搜索局域网绑定"
                )
            }
            item {
                BraunCard(
                    backgroundColor = BraunColors.PineGreenSoft,
                    borderColor = BraunColors.PineGreen,
                    contentPadding = 12.dp
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onOpenProvisioning(0) },
                            colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text("热点配网", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { onOpenProvisioning(1) },
                            border = BorderStroke(1.dp, BraunColors.PineGreen),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(16.dp), tint = BraunColors.PineGreenDark)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("自动搜索绑定", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = BraunColors.PineGreenDark)
                        }
                    }
                }
            }
            item {
                BraunCard(contentPadding = 16.dp) {
                    OutlinedTextField(
                        value = simpleNameInput,
                        onValueChange = { simpleNameInput = it },
                        label = { Text("设备名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = lanUrlInput,
                        onValueChange = { lanUrlInput = it },
                        label = { Text("设备地址") },
                        placeholder = { Text("http://192.168.31.188") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("一键填入常用地址", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = BraunColors.Muted)
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "家庭固定 192.168.31.188" to "http://192.168.31.188",
                            "局域网域名 watering.local" to "http://watering.local",
                            "应急热点 192.168.4.1" to "http://192.168.4.1"
                        ).forEach { (label, url) ->
                            val isSelected = lanUrlInput.trim().trimEnd('/').equals(url, ignoreCase = true)
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { lanUrlInput = url },
                                shape = RoundedCornerShape(999.dp),
                                color = if (isSelected) BraunColors.PineGreenSoft else BraunColors.CardSubtle,
                                border = BorderStroke(1.dp, if (isSelected) BraunColors.PineGreen else BraunColors.Border)
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) BraunColors.PineGreenDark else BraunColors.Ink,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = { onSaveSimpleConnection(simpleNameInput, lanUrlInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        Text("测试连接并保存", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            // ================= 专家模式：直连/后台切换、说明、多设备、拓扑与审计 =================
            item {
                SectionHeader(
                    title = "连接数据源与鉴权",
                    subtitle = "以 deviceId 为永久主键，避免用 IP 作为设备身份标识"
                )
            }
            item {
                OutlinedButton(
                    onClick = { onOpenProvisioning(1) },
                    border = BorderStroke(1.dp, BraunColors.PineGreen),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(16.dp), tint = BraunColors.PineGreen)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("热点配网 / 自动搜索 / IP 查找绑定 ESP32", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = BraunColors.PineGreenDark)
                }
            }
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text(
                        text = "当前设备：${active?.deviceId ?: "-"}",
                        style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    BraunCard(
                        backgroundColor = BraunColors.CardSubtle,
                        borderColor = BraunColors.Border,
                        contentPadding = 10.dp
                    ) {
                        Text(
                            text = "三种数据位置说明",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = BraunColors.PineGreenDark
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "• NVS 板载记忆：阈值、脉冲、校准与保护开关保存在 ESP32 机身内，断电不丢。\n" +
                                "• 局域网直连：App 直接请求 ESP32 HTTP API，响应最快，适合家庭 Wi-Fi 内使用。\n" +
                                "• V4 后台中转网关 (:8090)：由局域网/服务端常驻网关采集汇总并中转命令，便于多端查看与历史留存。",
                            fontSize = 10.5.sp,
                            color = BraunColors.Muted,
                            lineHeight = 15.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = lanUrlInput,
                        onValueChange = { lanUrlInput = it },
                        label = { Text("局域网直连地址（如 http://192.168.31.188 或 watering.local）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = backendUrlInput,
                        onValueChange = { backendUrlInput = it },
                        label = { Text("V4 后台网关地址（默认 :8090）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = apiTokenInput,
                        onValueChange = { apiTokenInput = it },
                        label = { Text("可选 X-Api-Token（仅内存会话持有，不落盘）") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        USER_CONNECTION_MODES.forEach { mode ->
                            val selected = active?.mode == mode
                            Button(
                                onClick = { onSwitchMode(mode, lanUrlInput, backendUrlInput, apiTokenInput) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selected) BraunColors.PineGreen else BraunColors.CardSubtle,
                                    contentColor = if (selected) BraunColors.CardWhite else BraunColors.Ink
                                ),
                                border = BorderStroke(1.dp, if (selected) BraunColors.PineGreen else BraunColors.BorderStrong),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                            ) {
                                Text(mode.shortLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 多设备列表 CRUD
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(title = "设备列表 (${state.devices.size})", subtitle = "支持多台 WaterS3 独立管理")
                    OutlinedButton(
                        onClick = { showAddDialog = true },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("添加设备", fontSize = 11.5.sp)
                    }
                }
            }

            items(state.devices, key = { it.deviceId }) { dev ->
                DeviceProfileCard(
                    profile = dev,
                    isCurrent = dev.deviceId == active?.deviceId,
                    onSelect = { onSelectDevice(dev.deviceId) },
                    onDelete = { onDeleteDevice(dev.deviceId) }
                )
            }

            // 只读 V4 接线拓扑速查表
            item {
                SectionHeader(
                    title = "V4 接线拓扑速查表（只读）",
                    subtitle = "以 V4/PinMap.csv 为准，J6 不算第 4 通道"
                )
            }
            item {
                BraunCard(contentPadding = 12.dp) {
                    V4HardwareSpec.channels.forEachIndexed { idx, ch ->
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = "${ch.title}  ·  ${ch.terminalAndDiode}",
                                style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = BraunColors.PineGreenDark)
                            )
                            Text(
                                text = "土壤: ${ch.soilInput}   |   驱动: ${ch.pumpDrive}",
                                style = TabularNumStyle.copy(fontSize = 11.sp, color = BraunColors.Ink)
                            )
                            Text(text = ch.locationNote, fontSize = 10.5.sp, color = BraunColors.Muted)
                        }
                        if (idx < V4HardwareSpec.channels.lastIndex) {
                            HorizontalDivider(color = BraunColors.Border, modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }
                    HorizontalDivider(color = BraunColors.Border, modifier = Modifier.padding(vertical = 6.dp))
                    Text("• ${V4HardwareSpec.J6_NOTE}", fontSize = 10.5.sp, color = BraunColors.Muted)
                    Text("• ${V4HardwareSpec.RELAY_NOTE}", fontSize = 10.5.sp, color = BraunColors.Muted)
                    Text("• ${V4HardwareSpec.DIODE_NOTE}", fontSize = 10.5.sp, color = BraunColors.Muted)
                    Text("• ${V4HardwareSpec.WATER_SENSOR_NOTE}", fontSize = 10.5.sp, color = BraunColors.Muted)
                    Text("• ${V4HardwareSpec.BATTERY_NOTE}", fontSize = 10.5.sp, color = BraunColors.Muted)
                    Text("• ${V4HardwareSpec.BOARD_NOTE}", fontSize = 10.5.sp, color = BraunColors.Muted)
                }
            }

            // 命令审计最近 50 条（含 UNCONFIRMED 复核按钮）
            item {
                SectionHeader(
                    title = "命令审计（最近 ${state.recentCommands.size}/50 条）",
                    subtitle = "脱敏摘要绝不含 Token；UNCONFIRMED 仅复核状态，严禁重发 start"
                )
            }
            if (state.recentCommands.isEmpty()) {
                item {
                    BraunCard(contentPadding = 12.dp) {
                        Text("暂无命令记录", fontSize = 12.sp, color = BraunColors.Muted)
                    }
                }
            } else {
                items(state.recentCommands, key = { it.commandId }) { cmd ->
                    CommandAuditRow(cmd, timeFmt) { onVerifyUnconfirmed(cmd) }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }

    if (showAddDialog) {
        AddDeviceDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { id, name, mode, lan, backend, tok ->
                onSaveDevice(id, name, mode, lan, backend, tok)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun DeviceProfileCard(
    profile: DeviceProfile,
    isCurrent: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    BraunCard(
        borderColor = if (isCurrent) BraunColors.PineGreen else BraunColors.Border,
        borderWidth = if (isCurrent) 1.5.dp else 1.dp,
        contentPadding = 12.dp,
        onClick = onSelect
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(profile.name, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (isCurrent) StatusPill("当前", BraunColors.PineGreenSoft, BraunColors.PineGreenDark)
                }
                Text(
                    text = "${profile.deviceId} · HW:${profile.hwVersion} | FW:${profile.fwVersion}",
                    style = TabularNumStyle.copy(fontSize = 10.5.sp, color = BraunColors.Muted)
                )
                Text(
                    text = "模式: ${profile.mode.shortLabel} · LAN: ${profile.lanBaseUrl}",
                    style = TabularNumStyle.copy(fontSize = 10.5.sp, color = BraunColors.Muted),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = "删除设备", tint = BraunColors.Muted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun CommandAuditRow(
    cmd: CommandAudit,
    fmt: SimpleDateFormat,
    onVerify: () -> Unit
) {
    val (bg, fg) = when (cmd.status) {
        CmdStatus.ACKED, CmdStatus.DEDUPLICATED -> BraunColors.PineGreenSoft to BraunColors.PineGreenDark
        CmdStatus.IN_FLIGHT, CmdStatus.UNCONFIRMED -> BraunColors.MustardSoft to BraunColors.MustardDark
        CmdStatus.REJECTED, CmdStatus.CANCELLED_OFFLINE, CmdStatus.EXPIRED -> BraunColors.AlertRedSoft to BraunColors.AlertRed
    }
    BraunCard(contentPadding = 10.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusPill(cmd.status.label, bg, fg)
                Text(
                    text = "${cmd.action} ${if (cmd.channelId > 0) "CH${cmd.channelId}" else "ALL"}",
                    style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                )
                if (cmd.httpCode != null) {
                    Text(
                        text = "HTTP ${cmd.httpCode}",
                        style = TabularNumStyle.copy(fontSize = 10.5.sp, color = BraunColors.Muted)
                    )
                }
            }
            Text(
                text = fmt.format(Date(cmd.updatedEpochMs)),
                style = TabularNumStyle.copy(fontSize = 10.5.sp, color = BraunColors.Muted)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = cmd.summary, fontSize = 11.sp, color = BraunColors.Ink)
        Text(
            text = "id: ${cmd.commandId}",
            style = TabularNumStyle.copy(fontSize = 10.sp, color = BraunColors.Muted)
        )
        if (cmd.status == CmdStatus.UNCONFIRMED) {
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = onVerify,
                modifier = Modifier.height(30.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
            ) {
                Text("复核状态（仅查 GET /api/status）", fontSize = 10.5.sp, color = BraunColors.PineGreen)
            }
        }
    }
}

@Composable
private fun AddDeviceDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, ConnectionMode, String, String, String) -> Unit
) {
    var deviceId by remember { mutableStateOf("WS3-REAL-001") }
    var name by remember { mutableStateOf("客厅阳台浇水器") }
    var mode by remember { mutableStateOf(ConnectionMode.DIRECT_LAN) }
    var lanUrl by remember { mutableStateOf("http://192.168.31.188") }
    var backendUrl by remember { mutableStateOf("http://192.168.31.100:8090") }
    var token by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加 WaterS3 V4 设备", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = deviceId, onValueChange = { deviceId = it }, label = { Text("deviceId（主键）") }, singleLine = true)
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("备注名称") }, singleLine = true)
                OutlinedTextField(value = lanUrl, onValueChange = { lanUrl = it }, label = { Text("局域网地址") }, singleLine = true)
                OutlinedTextField(value = backendUrl, onValueChange = { backendUrl = it }, label = { Text("后台地址 (:8090)") }, singleLine = true)
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("可选 X-Api-Token（不落盘）") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    USER_CONNECTION_MODES.forEach { m ->
                        OutlinedButton(
                            onClick = { mode = m },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (mode == m) "✓${m.shortLabel}" else m.shortLabel, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(deviceId, name, mode, lanUrl, backendUrl, token) },
                colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen)
            ) {
                Text("保存并切换")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
