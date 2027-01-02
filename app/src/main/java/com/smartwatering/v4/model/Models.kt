package com.smartwatering.v4.model

/**
 * 界面体验模式：默认简单模式（面向日常用户），可一键切换至专家模式（面向调试维护）
 */
enum class UiMode(val label: String) {
    SIMPLE("简单"),
    EXPERT("专家")
}

/**
 * 简单模式浇水方式预设（仅定义通电秒数/间歇/次数/冷却，绝无虚构 mL）
 */
data class WaterPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val pulseOnSec: Double,
    val pulsePauseSec: Int,
    val pulseCount: Int,
    val cooldownSec: Int
)

val WATER_PRESETS: List<WaterPreset> = listOf(
    WaterPreset(
        id = "light",
        title = "小盆轻浇",
        subtitle = "1.5s × 2 次，间隔 5s，冷却 60s",
        pulseOnSec = 1.5,
        pulsePauseSec = 5,
        pulseCount = 2,
        cooldownSec = 60
    ),
    WaterPreset(
        id = "standard",
        title = "标准间歇",
        subtitle = "2.0s × 3 次，间隔 5s，冷却 60s",
        pulseOnSec = 2.0,
        pulsePauseSec = 5,
        pulseCount = 3,
        cooldownSec = 60
    ),
    WaterPreset(
        id = "deep",
        title = "大盆深浇",
        subtitle = "4.0s × 4 次，间隔 6s，冷却 120s",
        pulseOnSec = 4.0,
        pulsePauseSec = 6,
        pulseCount = 4,
        cooldownSec = 120
    )
)

/**
 * 微信推送平台 ID 映射（严格与固件 SmartWatering.ino / web_ui.h 保持一致）：
 * 0 = 关闭, 1 = PushPlus, 2 = Server酱 (Turbo)
 */
val WX_PROVIDER_OPTIONS: List<Pair<Int, String>> = listOf(
    0 to "关闭",
    2 to "Server酱",
    1 to "PushPlus"
)

/**
 * 数据新鲜度（严格遵循 V4 交接文档与主策略审核红线）
 */
enum class Freshness(val label: String) {
    FRESH("实时在线"),
    STALE("数据略旧"),
    EXPECTED_SLEEP("预计深睡"),
    OFFLINE("离线失联")
}

/**
 * 通道运行态：必须以 state 判定是否出水；pausing 期虽 pumping=true，但非出水期且仍保持跨通道互锁。
 */
enum class ChannelState(val wireValue: String, val label: String) {
    IDLE("idle", "待机"),
    PUMPING("pumping", "出水中"),
    PAUSING("pausing", "间歇中");

    companion object {
        fun fromWire(value: String?): ChannelState = when (value?.lowercase()) {
            "pumping" -> PUMPING
            "pausing" -> PAUSING
            else -> IDLE
        }
    }
}

/**
 * 命令状态机（严禁把 START 超时后盲目重发，严禁离线 START 入队补发）
 */
enum class CmdStatus(val label: String) {
    IN_FLIGHT("发送中"),
    ACKED("已确认"),
    DEDUPLICATED("已去重"),
    REJECTED("已拒绝"),
    UNCONFIRMED("未确认"),
    CANCELLED_OFFLINE("离线已取消"),
    EXPIRED("已过期")
}

/**
 * 数据源连接模式
 */
enum class ConnectionMode(val label: String, val shortLabel: String) {
    SANDBOX("内置 V4 验收沙盒（非实机）", "沙盒演练"),
    DIRECT_LAN("局域网直连 ESP32", "局域网直连"),
    BACKEND_V4("V4 后台网关 (:8090)", "V4 后台")
}

/**
 * 浇水事件来源标注（区分设备补传真实事件与后台快照推断）
 */
enum class EventSourceTag(val label: String) {
    DEVICE_EVENT("设备事件"),
    SNAPSHOT_INFERRED("快照推断")
}

/**
 * V4 硬件只读引脚映射信息（供 UI 提示与拓扑速查表复用）
 */
data class HardwarePinInfo(
    val channelId: Int,
    val title: String,
    val soilInput: String,
    val pumpDrive: String,
    val terminalAndDiode: String,
    val locationNote: String,
    val defaultInstalled: Boolean
)

object V4HardwareSpec {
    const val HW_VERSION = "V4"
    const val DEFAULT_FW_FALLBACK = "V2"
    const val RELAY_NOTE = "GPIO14 控制单一 3.3V 继电器（跳帽 H），经 COM/NO 同时给土壤与 Y5230 液位传感器供 5V。无需每路继电器开关。"
    const val J6_NOTE = "J6 复用 GPIO5 / 6 / 12 / 13，仅作调试引出，不算第 4 通道。"
    const val DIODE_NOTE = "D1 / D2 / D3 续流二极管：色环端（K）朝左接 +5V，无色环端（A）接 PUMPn_NEG。"
    const val WATER_SENSOR_NOTE = "GPIO15 读 Y5230 数字液位（双 10kΩ 分压），仅区分有水/缺水，无水位百分比；分压后高电平余量较小，极性与带载待实测。"
    const val BATTERY_NOTE = "GPIO7 读 J7 电池电压（双 100kΩ 分压 + 100nF 滤波），直接使用固件 batVolt / batPct，严禁二次乘分压系数。无泵电流与充电状态反馈。"
    const val BOARD_NOTE = "4 层 PCB 95×80mm；外壳前上排左→右 J3/J4/J5，前下排 J9(泵3)/J8(泵2)；面对后侧左 J11/右 J10。"

    val channels: List<HardwarePinInfo> = listOf(
        HardwarePinInfo(
            channelId = 1,
            title = "CH1 · 正面主泵",
            soilInput = "J3 / GPIO4",
            pumpDrive = "GPIO11 → 正面 U2",
            terminalAndDiode = "J5 / D1",
            locationNote = "主板正面，首装默认已安装且启用（自动关闭）",
            defaultInstalled = true
        ),
        HardwarePinInfo(
            channelId = 2,
            title = "CH2 · 背面备用 1",
            soilInput = "J10 / GPIO5",
            pumpDrive = "GPIO12 → 背面 U4",
            terminalAndDiode = "J8 / D2",
            locationNote = "泵驱动位于主板背面，焊接安装后再打开「硬件已安装」",
            defaultInstalled = false
        ),
        HardwarePinInfo(
            channelId = 3,
            title = "CH3 · 背面备用 2",
            soilInput = "J11 / GPIO6",
            pumpDrive = "GPIO13 → 背面 U5",
            terminalAndDiode = "J9 / D3",
            locationNote = "泵驱动位于主板背面，焊接安装后再打开「硬件已安装」",
            defaultInstalled = false
        )
    )

    fun pinInfoOf(channelId: Int): HardwarePinInfo =
        channels.firstOrNull { it.channelId == channelId } ?: channels.first()
}

/**
 * 单个通道完整状态与配置（严格分离 installed / enabled / autoMode 三态）
 */
data class ChannelSnapshot(
    val id: Int,
    val customName: String = defaultName(id),
    val installed: Boolean = (id == 1),
    val enabled: Boolean = (id == 1),
    val autoMode: Boolean = false,
    val raw: Int = 2600,
    val moisturePct: Int = 24,
    val thresholdPct: Int = 35,
    val pulseOnSec: Double = 2.0,
    val pulsePauseSec: Int = 5,
    val pulseCount: Int = 3,
    val cooldownSec: Int = 60,
    val dryRaw: Int = 3000,
    val wetRaw: Int = 1300,
    val state: ChannelState = ChannelState.IDLE,
    val pumping: Boolean = false,
    val currentPulse: Int = 0,
    val totalPulses: Int = 0,
    val remainingMs: Long = 0L,
    val cooldownRemainingSec: Int = 0
) {
    /** 通道是否处于占用态（pumping 与 pausing 均视为忙碌，绝不漏判间歇期） */
    val isBusy: Boolean get() = state != ChannelState.IDLE || pumping

    companion object {
        fun defaultName(id: Int): String = when (id) {
            1 -> "分区 1（主花盆）"
            2 -> "分区 2（备用）"
            3 -> "分区 3（备用）"
            else -> "分区 $id"
        }
    }
}

/**
 * 设备快照（hwVersion 与 fwVersion 严格分离；无 mL / 水位% / 泵电流 / 充电状态）
 */
data class DeviceSnapshot(
    val deviceId: String,
    val hwVersion: String = V4HardwareSpec.HW_VERSION,
    val fwVersion: String = V4HardwareSpec.DEFAULT_FW_FALLBACK,
    val systemHold: Boolean = false,
    val apiAuthEnabled: Boolean = false,
    val rtcClockSec: Long = 0L,
    val latestEventId: Long = 0L,
    val uptimeSec: Long = 0L,
    val cpuMhz: Int = 240,
    val ip: String = "",
    val wifiMode: String = "STA",
    val ssid: String = "",
    val pumpActiveLow: Boolean = false,
    val waterGuardEnabled: Boolean = false,
    val waterWetHigh: Boolean = true,
    val waterPinHigh: Boolean = true,
    val waterIsWet: Boolean = true,
    val waterLowLatched: Boolean = false,
    val batGuardEnabled: Boolean = false,
    val batLowLatched: Boolean = false,
    val batVolt: Double = 3.92,
    val batPct: Int = 78,
    val batLowVolt: Double = 3.30,
    val batCalFactor: Double = 2.00,
    val wxProvider: Int = 0,
    val wxHasToken: Boolean = false,
    val ledEnabled: Boolean = true,
    val ledBrightness: Int = 35,
    val ledStatusColor: String = "#0F766E",
    val ledWaterColor: String = "#38BDF8",
    val ledWaterSpeed: Int = 2,
    val deepSleepEnabled: Boolean = false,
    val sleepIntervalMin: Int = 30,
    val onlineWindowMin: Int = 5,
    val onlineRemainSec: Int = 0,
    val activePump: Int = 0,
    val supportsEventsApi: Boolean = true,
    val supportsSystemHoldApi: Boolean = true,
    val supportsTelemetryApi: Boolean = true,
    val lastSuccessEpochMs: Long = 0L,
    val channels: List<ChannelSnapshot> = emptyList()
)

/**
 * 设备注册信息（以 deviceId 为永久主键，不用 IP 当主键）
 */
data class DeviceProfile(
    val deviceId: String,
    val name: String,
    val mode: ConnectionMode,
    val lanBaseUrl: String = "http://192.168.31.188",
    val backendBaseUrl: String = "http://192.168.31.100:8090",
    val apiToken: String = "",
    val hwVersion: String = V4HardwareSpec.HW_VERSION,
    val fwVersion: String = V4HardwareSpec.DEFAULT_FW_FALLBACK,
    val isActive: Boolean = false,
    val lastSeenEpochMs: Long = 0L,
    val pollIntervalSec: Int = 3
)

/**
 * 浇水事件（支持 eventId 幂等补传；仅记录通电秒数/毫秒，绝无 mL）
 */
data class WateringEvent(
    val eventId: Long,
    val deviceId: String,
    val channelId: Int,
    val source: String,
    val tag: EventSourceTag,
    val rtcSec: Long,
    val epochMs: Long,
    val actualOnMs: Long,
    val endReason: String,
    val faultFlags: Int
) {
    val hasWaterLowFault: Boolean get() = (faultFlags and 1) != 0
    val hasBatLowFault: Boolean get() = (faultFlags and 2) != 0
}

/**
 * 遥测采样点（历史折线图使用）
 */
data class TelemetrySample(
    val id: Long = 0L,
    val deviceId: String,
    val channelId: Int, // 0 = 设备级(电池电压), 1..3 = 通道湿度
    val epochMs: Long,
    val raw: Int,
    val moisturePct: Int?,
    val batVolt: Double?,
    val isOnline: Boolean
)

/**
 * 命令审计记录（严禁写入 wxToken / apiToken 等凭据）
 */
data class CommandAudit(
    val commandId: String,
    val deviceId: String,
    val channelId: Int,
    val action: String,
    val status: CmdStatus,
    val httpCode: Int?,
    val summary: String,
    val createdEpochMs: Long,
    val updatedEpochMs: Long,
    val ttlSec: Int? = null
)

/**
 * onlineRemainSec 单调锚点（防止轮询 GET /api/status 意外刷新倒计时）
 */
data class OnlineCountdownAnchor(
    val deviceId: String,
    val anchorWallMs: Long,
    val anchorRemainSec: Int,
    val lastUptimeSec: Long
)

/**
 * 整轮预计通电与总耗时摘要（严格只算秒数，绝无 mL）
 */
data class CycleSummary(
    val totalOnSec: Double,
    val totalPauseSec: Int,
    val totalDurationSec: Double,
    val pulseCount: Int
)

/**
 * 启泵阻断判定结果
 */
data class StartGuardResult(
    val allowed: Boolean,
    val reasons: List<String> = emptyList()
) {
    val primaryReason: String get() = reasons.firstOrNull().orEmpty()
}

/**
 * 8 大验收场景枚举（内置沙盒演练面板）
 */
enum class AcceptanceScenario(val title: String, val description: String) {
    SINGLE_FIRST_INSTALL("1. 单路首装默认", "CH1 已装启用(自动关)，CH2/3 未装未启，验证默认安全边界"),
    THREE_CHANNEL_READY("2. 三路装齐待命", "CH1~CH3 全部已装启用，可按 1→2→3 串行评估"),
    PAUSE_INTERLOCK("3. 间歇期互锁演练", "启动 CH1 进入 pausing 期（pumping=true），验证 CH2/3 被互锁阻断"),
    DUPLICATE_CMD_409("4. 同路重入与幂等去重", "演示同 commandId 去重(200 deduplicated)与同路重入拦截(409)"),
    WATER_LOW_LATCH("5. 缺水锁与恢复", "触发 waterLowLatched=true，演示禁启并模拟持续有水 2s 恢复"),
    BATTERY_LOW_LATCH("6. 低电锁保护", "拉低电压触发 batLowLatched=true（保护启用），演示阻断启泵"),
    OFFLINE_SYNC_EVENTS("7. 离线失联与事件补传", "断开模拟网络→离线启泵 CANCELLED_OFFLINE→恢复后按 eventId 幂等补传"),
    EXPIRED_CMD_AND_HOLD("8. 过期命令与持久停机锁", "演示 ttlSec=0 拒执行(409)，以及 stop_all 与 systemHold 差异")
}

/**
 * 上线自动同步与推送状态摘要
 */
data class AutoSyncState(
    val isSyncing: Boolean = false,
    val lastSyncEpochMs: Long = 0L,
    val lastSyncedEvents: Int = 0,
    val lastSyncedTelemetry: Int = 0,
    val lastPushEpochMs: Long = 0L,
    val lastSummary: String = ""
)

/**
 * 局域网自动发现或手动 IP 探测到的 ESP32 设备信息（用户确认后再绑定）
 */
data class DiscoveredDevice(
    val deviceId: String,
    val ip: String,
    val baseUrl: String,
    val hwVersion: String,
    val fwVersion: String,
    val ssid: String,
    val wifiMode: String,
    val discoveredBy: String
)

/**
 * AP 热点配网扫描到的周围 Wi-Fi 网络
 */
data class WifiScanNetwork(
    val ssid: String,
    val rssi: Int,
    val secure: Boolean
)
