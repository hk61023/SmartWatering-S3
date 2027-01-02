package com.smartwatering.v4.ui

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwatering.v4.model.UiMode
import com.smartwatering.v4.model.WX_PROVIDER_OPTIONS
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.TabularNumStyle
import kotlin.math.round

@Composable
fun SettingsScreen(
    state: MainUiState,
    onSaveSystem: (
        pumpActiveLow: Boolean,
        waterGuardEnabled: Boolean,
        waterWetHigh: Boolean,
        batGuardEnabled: Boolean,
        batLowVolt: Double,
        batCalFactor: Double
    ) -> Unit,
    onSavePower: (deepSleepEnabled: Boolean, sleepIntervalMin: Int, onlineWindowMin: Int) -> Unit,
    onSaveLed: (enabled: Boolean, brightness: Int, statusColor: String, waterColor: String, waterSpeed: Int) -> Unit,
    onSaveWechat: (provider: Int, tokenInput: String) -> Unit,
    onTestWechat: () -> Unit,
    onUpdatePollInterval: (Int) -> Unit,
    onExportCsv: () -> String,
    onToggleAutoPushOnSync: (Boolean) -> Unit = {}
) {
    val ctx = LocalContext.current
    val isSimple = state.uiMode == UiMode.SIMPLE
    val snap = state.snapshot
    val devKey = state.activeDevice?.deviceId ?: "none"

    var pumpActiveLow by remember(devKey, snap?.pumpActiveLow) { mutableStateOf(snap?.pumpActiveLow ?: false) }
    var waterGuardEnabled by remember(devKey, snap?.waterGuardEnabled) { mutableStateOf(snap?.waterGuardEnabled ?: false) }
    var waterWetHigh by remember(devKey, snap?.waterWetHigh) { mutableStateOf(snap?.waterWetHigh ?: true) }
    var batGuardEnabled by remember(devKey, snap?.batGuardEnabled) { mutableStateOf(snap?.batGuardEnabled ?: false) }
    var batLowVolt by remember(devKey, snap?.batLowVolt) { mutableDoubleStateOf(snap?.batLowVolt ?: 3.30) }
    var batCalFactor by remember(devKey, snap?.batCalFactor) { mutableDoubleStateOf(snap?.batCalFactor ?: 2.00) }

    var deepSleepEnabled by remember(devKey, snap?.deepSleepEnabled) { mutableStateOf(snap?.deepSleepEnabled ?: false) }
    var sleepIntervalMin by remember(devKey, snap?.sleepIntervalMin) { mutableIntStateOf(snap?.sleepIntervalMin ?: 30) }
    var onlineWindowMin by remember(devKey, snap?.onlineWindowMin) { mutableIntStateOf(snap?.onlineWindowMin ?: 5) }

    var ledEnabled by remember(devKey, snap?.ledEnabled) { mutableStateOf(snap?.ledEnabled ?: true) }
    var ledBrightness by remember(devKey, snap?.ledBrightness) { mutableIntStateOf(snap?.ledBrightness ?: 35) }
    var ledStatusColor by remember(devKey, snap?.ledStatusColor) { mutableStateOf(snap?.ledStatusColor ?: "#0F766E") }
    var ledWaterColor by remember(devKey, snap?.ledWaterColor) { mutableStateOf(snap?.ledWaterColor ?: "#38BDF8") }
    var ledWaterSpeed by remember(devKey, snap?.ledWaterSpeed) { mutableIntStateOf(snap?.ledWaterSpeed ?: 2) }

    var wxProvider by remember(devKey, snap?.wxProvider) { mutableIntStateOf(snap?.wxProvider ?: 0) }
    // 严禁回显或持久化 wxToken：每次仅允许掩码输入，留空不改，提交后立即清空输入框
    var wxTokenInput by remember(devKey) { mutableStateOf("") }
    var pollIntervalSec by remember(devKey, state.activeDevice?.pollIntervalSec) {
        mutableIntStateOf(state.activeDevice?.pollIntervalSec ?: 3)
    }

    // 控制当前打开哪一个调色盘弹窗（null / "status" / "water"）
    var pickingLedTarget by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BraunColors.BgWarmGray),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isSimple) {
            // ================= 简单模式：4 张清爽卡片 =================
            item {
                SectionHeader(title = "偏好设置", subtitle = "所有密钥信息仅用于发送提醒，不会在手机上明文保存")
            }

            // ① 安全保护
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text("① 安全保护", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingSwitch("缺水自动停泵", "检测到水箱没水时停止浇水，避免空转", waterGuardEnabled) {
                        waterGuardEnabled = it
                    }
                    HorizontalDivider(color = BraunColors.Border, modifier = Modifier.padding(vertical = 4.dp))
                    SettingSwitch("低电自动停泵", "电量低于保护电压时自动停泵保护电池", batGuardEnabled) {
                        batGuardEnabled = it
                    }
                    Text(
                        text = "当前低电保护电压：${String.format("%.2f", batLowVolt)}V（如需调整可切到专家模式）",
                        style = TabularNumStyle.copy(fontSize = 11.5.sp, color = BraunColors.Muted),
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                    )
                    Button(
                        onClick = { onSaveSystem(pumpActiveLow, waterGuardEnabled, waterWetHigh, batGuardEnabled, batLowVolt, batCalFactor) },
                        colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("保存安全保护")
                    }
                }
            }

            // ② WS2812 状态灯（可视化调色盘）
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text("② WS2812 状态灯", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingSwitch("开启指示灯", "关闭后机身保持无光", ledEnabled) { ledEnabled = it }
                    Text(
                        text = "亮度：$ledBrightness%",
                        style = TabularNumStyle.copy(fontSize = 12.sp, color = BraunColors.Ink)
                    )
                    Slider(
                        value = ledBrightness.toFloat(),
                        onValueChange = { ledBrightness = it.toInt().coerceIn(5, 100) },
                        valueRange = 5f..100f,
                        colors = SliderDefaults.colors(thumbColor = BraunColors.PineGreen, activeTrackColor = BraunColors.PineGreen)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    LedColorSwatchRow(
                        label = "待机状态灯色",
                        hex = ledStatusColor,
                        showHex = false,
                        onClick = { pickingLedTarget = "status" }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LedColorSwatchRow(
                        label = "浇水提示灯色",
                        hex = ledWaterColor,
                        showHex = false,
                        onClick = { pickingLedTarget = "water" }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("呼吸快慢", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = BraunColors.Ink)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(1 to "慢", 2 to "中", 3 to "快").forEach { (speed, label) ->
                            val selected = ledWaterSpeed == speed
                            Button(
                                onClick = { ledWaterSpeed = speed },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selected) BraunColors.PineGreen else BraunColors.CardSubtle,
                                    contentColor = if (selected) Color.White else BraunColors.Ink
                                ),
                                border = BorderStroke(1.dp, if (selected) BraunColors.PineGreen else BraunColors.Border),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { onSaveLed(ledEnabled, ledBrightness, ledStatusColor, ledWaterColor, ledWaterSpeed) },
                        colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("保存状态灯")
                    }
                }
            }

            // ③ 微信提醒
            item {
                BraunCard(contentPadding = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("③ 微信提醒", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                        StatusPill(
                            text = if (snap?.wxHasToken == true) "已设置密钥" else "未设置",
                            bg = if (snap?.wxHasToken == true) BraunColors.PineGreenSoft else BraunColors.DisabledBg,
                            fg = if (snap?.wxHasToken == true) BraunColors.PineGreenDark else BraunColors.Muted
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        WX_PROVIDER_OPTIONS.forEach { (id, label) ->
                            val selected = wxProvider == id
                            OutlinedButton(
                                onClick = { wxProvider = id },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) BraunColors.PineGreen else BraunColors.Border),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (selected) "✓ $label" else label,
                                    fontSize = 11.5.sp,
                                    color = if (selected) BraunColors.PineGreen else BraunColors.Ink
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = wxTokenInput,
                        onValueChange = { wxTokenInput = it },
                        label = { Text("SendKey（留空不改）") },
                        placeholder = { Text("输入新密钥，提交后自动清空") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingSwitch(
                        title = "连上时自动推送同步汇总",
                        subtitle = "连上设备自动检查未推送记录与监测数据并推送微信（需配置密钥）",
                        checked = state.autoPushOnSync,
                        onChange = onToggleAutoPushOnSync
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                onSaveWechat(wxProvider, wxTokenInput)
                                wxTokenInput = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("保存提醒")
                        }
                        OutlinedButton(
                            onClick = onTestWechat,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(0.8f)
                        ) {
                            Text("发送测试")
                        }
                    }
                }
            }

            // ④ 省电休眠（总开关 + 30 / 60 / 120 分钟快捷选择）
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text("④ 省电休眠", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingSwitch("开启省电休眠", "使用电池供电时建议开启，按设定间隔醒来检查土壤", deepSleepEnabled) {
                        deepSleepEnabled = it
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("唤醒检查间隔", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = BraunColors.Ink)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(30 to "30分钟", 60 to "60分钟", 120 to "120分钟").forEach { (minVal, label) ->
                            val selected = sleepIntervalMin == minVal
                            Button(
                                onClick = { sleepIntervalMin = minVal },
                                enabled = deepSleepEnabled,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selected) BraunColors.PineGreen else BraunColors.CardSubtle,
                                    contentColor = if (selected) Color.White else BraunColors.Ink
                                ),
                                border = BorderStroke(1.dp, if (selected) BraunColors.PineGreen else BraunColors.Border),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { onSavePower(deepSleepEnabled, sleepIntervalMin, onlineWindowMin) },
                        colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("保存省电设置")
                    }
                }
            }
        } else {
            // ================= 专家模式：完整参数 + 可视化调色盘 =================
            item {
                SectionHeader(
                    title = "系统设置与脱敏导出",
                    subtitle = "所有凭据字段（wxToken / apiToken）绝不回显、绝不写入明文日志或 CSV"
                )
            }

            // 1. 保护与极性
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text("保护与触发极性", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingSwitch("泵低电平有效 (pumpActiveLow)", "V4 XY-MOS 为高电平驱动，通常保持关闭", pumpActiveLow) {
                        pumpActiveLow = it
                    }
                    HorizontalDivider(color = BraunColors.Border, modifier = Modifier.padding(vertical = 4.dp))
                    SettingSwitch("缺水保护 (waterGuardEnabled)", "关闭时总览明确显灰态「保护未启用」", waterGuardEnabled) {
                        waterGuardEnabled = it
                    }
                    SettingSwitch("有水为高电平 (waterWetHigh)", "Y5230 经双 10kΩ 分压，极性待实测确认", waterWetHigh) {
                        waterWetHigh = it
                    }
                    HorizontalDivider(color = BraunColors.Border, modifier = Modifier.padding(vertical = 4.dp))
                    SettingSwitch("低电保护 (batGuardEnabled)", "关闭时总览明确显灰态「保护未启用」", batGuardEnabled) {
                        batGuardEnabled = it
                    }
                    Text(
                        "低电阈值: ${String.format("%.2f", batLowVolt)} V（2.80–4.00V）",
                        style = TabularNumStyle.copy(fontSize = 12.sp, color = BraunColors.Ink)
                    )
                    Slider(
                        value = batLowVolt.toFloat(),
                        onValueChange = { batLowVolt = round(it * 20.0) / 20.0 },
                        valueRange = 2.8f..4.0f,
                        colors = SliderDefaults.colors(thumbColor = BraunColors.PineGreen, activeTrackColor = BraunColors.PineGreen)
                    )
                    Text(
                        "固件电压分压系数 (仅下发设备端，App 不二次乘算): ${String.format("%.2f", batCalFactor)}",
                        style = TabularNumStyle.copy(fontSize = 11.5.sp, color = BraunColors.Muted)
                    )
                    Slider(
                        value = batCalFactor.toFloat(),
                        onValueChange = { batCalFactor = round(it * 20.0) / 20.0 },
                        valueRange = 1.0f..5.0f,
                        colors = SliderDefaults.colors(thumbColor = BraunColors.PineGreen, activeTrackColor = BraunColors.PineGreen)
                    )
                    Button(
                        onClick = { onSaveSystem(pumpActiveLow, waterGuardEnabled, waterWetHigh, batGuardEnabled, batLowVolt, batCalFactor) },
                        colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("保存保护与极性设置")
                    }
                }
            }

            // 2. Deep Sleep
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text("Deep Sleep 电源策略", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingSwitch("启用定时深睡", "启用后仅唤醒窗口内开放 HTTP，其余时间显示「预计深睡」", deepSleepEnabled) {
                        deepSleepEnabled = it
                    }
                    Text(
                        "唤醒间隔: $sleepIntervalMin 分钟（5–120）",
                        style = TabularNumStyle.copy(fontSize = 12.sp)
                    )
                    Slider(
                        value = sleepIntervalMin.toFloat(),
                        onValueChange = { sleepIntervalMin = (it.toInt() / 5 * 5).coerceIn(5, 120) },
                        valueRange = 5f..120f,
                        colors = SliderDefaults.colors(thumbColor = BraunColors.PineGreen, activeTrackColor = BraunColors.PineGreen)
                    )
                    Text(
                        "在线窗口: $onlineWindowMin 分钟（1–30）",
                        style = TabularNumStyle.copy(fontSize = 12.sp)
                    )
                    Slider(
                        value = onlineWindowMin.toFloat(),
                        onValueChange = { onlineWindowMin = it.toInt().coerceIn(1, 30) },
                        valueRange = 1f..30f,
                        colors = SliderDefaults.colors(thumbColor = BraunColors.PineGreen, activeTrackColor = BraunColors.PineGreen)
                    )
                    Button(
                        onClick = { onSavePower(deepSleepEnabled, sleepIntervalMin, onlineWindowMin) },
                        colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("保存 Deep Sleep 设置")
                    }
                }
            }

            // 3. 单颗 WS2812 灯效（同样使用可视化调色盘，并展示 HEX）
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text("单颗 WS2812 状态灯 (GPIO48)", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingSwitch("启用指示灯", "关闭后静默无光", ledEnabled) { ledEnabled = it }
                    Text(
                        "亮度: $ledBrightness%（5–100）",
                        style = TabularNumStyle.copy(fontSize = 12.sp)
                    )
                    Slider(
                        value = ledBrightness.toFloat(),
                        onValueChange = { ledBrightness = it.toInt().coerceIn(5, 100) },
                        valueRange = 5f..100f,
                        colors = SliderDefaults.colors(thumbColor = BraunColors.PineGreen, activeTrackColor = BraunColors.PineGreen)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    LedColorSwatchRow(
                        label = "待机状态色",
                        hex = ledStatusColor,
                        showHex = true,
                        onClick = { pickingLedTarget = "status" }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LedColorSwatchRow(
                        label = "浇水呼吸色",
                        hex = ledWaterColor,
                        showHex = true,
                        onClick = { pickingLedTarget = "water" }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "浇水呼吸速度: 档位 $ledWaterSpeed（1=慢 2=中 3=快）",
                        style = TabularNumStyle.copy(fontSize = 12.sp)
                    )
                    Slider(
                        value = ledWaterSpeed.toFloat(),
                        onValueChange = { ledWaterSpeed = it.toInt().coerceIn(1, 3) },
                        valueRange = 1f..3f,
                        steps = 1,
                        colors = SliderDefaults.colors(thumbColor = BraunColors.PineGreen, activeTrackColor = BraunColors.PineGreen)
                    )
                    Button(
                        onClick = { onSaveLed(ledEnabled, ledBrightness, ledStatusColor, ledWaterColor, ledWaterSpeed) },
                        colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("保存 WS2812 灯效")
                    }
                }
            }

            // 4. 微信提醒
            item {
                BraunCard(contentPadding = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("微信提醒配置", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        StatusPill(
                            text = if (snap?.wxHasToken == true) "设备已存 Token（不回显）" else "未配置 Token",
                            bg = if (snap?.wxHasToken == true) BraunColors.PineGreenSoft else BraunColors.DisabledBg,
                            fg = if (snap?.wxHasToken == true) BraunColors.PineGreenDark else BraunColors.Muted
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        WX_PROVIDER_OPTIONS.forEach { (id, label) ->
                            OutlinedButton(
                                onClick = { wxProvider = id },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (wxProvider == id) "✓ $label" else label,
                                    fontSize = 11.5.sp,
                                    color = if (wxProvider == id) BraunColors.PineGreen else BraunColors.Ink
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = wxTokenInput,
                        onValueChange = { wxTokenInput = it },
                        label = { Text("新 wxToken（留空不改）") },
                        placeholder = { Text("掩码输入 · 提交即清空且不落盘") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingSwitch(
                        title = "上线自动推送未同步记录与监测数据",
                        subtitle = "App 连上设备时自动检查未推送记录并触发微信汇总推送",
                        checked = state.autoPushOnSync,
                        onChange = onToggleAutoPushOnSync
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                onSaveWechat(wxProvider, wxTokenInput)
                                wxTokenInput = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = BraunColors.PineGreen),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("保存配置")
                        }
                        OutlinedButton(
                            onClick = onTestWechat,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(0.8f)
                        ) {
                            Text("发送测试")
                        }
                    }
                }
            }

            // 5. 轮询周期 & 导出脱敏 CSV
            item {
                BraunCard(contentPadding = 14.dp) {
                    Text("App 轮询与脱敏报表", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "前台轮询间隔: ${pollIntervalSec}s（建议 3s；注意 FRESH 阈值为 <=6s）",
                        style = TabularNumStyle.copy(fontSize = 12.sp)
                    )
                    Slider(
                        value = pollIntervalSec.toFloat(),
                        onValueChange = { pollIntervalSec = it.toInt().coerceIn(2, 15) },
                        valueRange = 2f..15f,
                        steps = 12,
                        colors = SliderDefaults.colors(thumbColor = BraunColors.PineGreen, activeTrackColor = BraunColors.PineGreen)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { onUpdatePollInterval(pollIntervalSec) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("应用轮询周期")
                        }
                        Button(
                            onClick = {
                                val csv = onExportCsv()
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/csv"
                                    putExtra(Intent.EXTRA_SUBJECT, "WaterS3-V4-脱敏审计报表.csv")
                                    putExtra(Intent.EXTRA_TEXT, csv)
                                }
                                ctx.startActivity(Intent.createChooser(sendIntent, "导出脱敏 CSV"))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = BraunColors.Ink),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("导出脱敏 CSV")
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(10.dp)) }
    }

    // WS2812 可视化调色盘弹窗
    if (pickingLedTarget != null) {
        val isStatus = pickingLedTarget == "status"
        LedColorPickerDialog(
            title = if (isStatus) "选择待机状态灯色" else "选择浇水提示灯色",
            initialHex = if (isStatus) ledStatusColor else ledWaterColor,
            showHexField = !isSimple,
            onDismiss = { pickingLedTarget = null },
            onConfirm = { newHex ->
                if (isStatus) ledStatusColor = newHex else ledWaterColor = newHex
                pickingLedTarget = null
            }
        )
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = BraunColors.Ink)
            Text(subtitle, fontSize = 10.5.sp, color = BraunColors.Muted)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
