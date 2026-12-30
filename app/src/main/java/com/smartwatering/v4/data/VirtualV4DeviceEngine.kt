package com.smartwatering.v4.data

import com.smartwatering.v4.model.AcceptanceScenario
import com.smartwatering.v4.model.ChannelSnapshot
import com.smartwatering.v4.model.ChannelState
import com.smartwatering.v4.model.DeviceSnapshot
import com.smartwatering.v4.model.EventSourceTag
import com.smartwatering.v4.model.V4HardwareSpec
import com.smartwatering.v4.model.WateringEvent
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * 沙盒 API 返回封装
 */
data class SimApiResponse(
    val httpCode: Int,
    val ok: Boolean,
    val message: String,
    val deduplicated: Boolean = false,
    val rawSampled: Int? = null,
    val systemHold: Boolean? = null
)

/**
 * 内置 V4 验收沙盒引擎（纯 Kotlin，无 Android 依赖）。
 * - 默认加载单泵首装状态（CH1 installed=true, enabled=true, autoMode=false；CH2/3 未装未启）
 * - 严格模拟 V4 / FW V2.4 契约：commandId 去重、同路重入 409、过期命令 409、缺水/低电/持久停机锁、
 *   离线丢包与恢复后 eventId 幂等补传、deepSleep 在线窗口倒计时。
 * - 绝不包含任何 Wi-Fi 密码或推送 Token。
 */
class VirtualV4DeviceEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    val deviceId: String = "WS3-SIM-V40001"

    private var offlineSimulated: Boolean = false
    private var lastCommandIdDeduplicatedCount: Int = 0
    private val processedCommands = LinkedHashMap<String, SimApiResponse>()
    private val eventRing = ArrayList<WateringEvent>()
    private var nextEventId: Long = 1001L
    private var uptimeBaseSec: Long = 180L
    private var bootClockMs: Long = clockMs()
    private var onlineRemainAnchorSec: Int = 0
    private var onlineAnchorMs: Long = clockMs()
    private var lastTickMs: Long = clockMs()
    private var activeScenario: AcceptanceScenario = AcceptanceScenario.SINGLE_FIRST_INSTALL
    private var lastScenarioHint: String = "当前为内置 V4 验收沙盒（非实机），首装默认仅启用正面 CH1。"

    private var snapshot: DeviceSnapshot = buildDefaultSnapshot()
    private var activeStageRemainMs: Long = 0L
    private var activeCycleAccumOnMs: Long = 0L
    private var activeCycleSource: String = "manual"

    init {
        seedInitialEvents()
    }

    private fun buildDefaultSnapshot(): DeviceSnapshot {
        val now = clockMs()
        return DeviceSnapshot(
            deviceId = deviceId,
            hwVersion = V4HardwareSpec.HW_VERSION,
            fwVersion = "V2.4-sim",
            systemHold = false,
            apiAuthEnabled = false,
            rtcClockSec = now / 1000L,
            latestEventId = nextEventId - 1,
            uptimeSec = uptimeBaseSec,
            cpuMhz = 240,
            ip = "192.168.31.188",
            wifiMode = "STA",
            ssid = "SIM-LAB-WLAN",
            pumpActiveLow = false,
            waterGuardEnabled = true,
            waterWetHigh = true,
            waterPinHigh = true,
            waterIsWet = true,
            waterLowLatched = false,
            batGuardEnabled = true,
            batLowLatched = false,
            batVolt = 3.94,
            batPct = 80,
            batLowVolt = 3.30,
            batCalFactor = 2.00,
            wxProvider = 0,
            wxHasToken = false,
            ledEnabled = true,
            ledBrightness = 35,
            ledStatusColor = "#0F766E",
            ledWaterColor = "#38BDF8",
            ledWaterSpeed = 2,
            deepSleepEnabled = false,
            sleepIntervalMin = 30,
            onlineWindowMin = 5,
            onlineRemainSec = 0,
            activePump = 0,
            supportsEventsApi = true,
            supportsSystemHoldApi = true,
            lastSuccessEpochMs = now,
            channels = listOf(
                ChannelSnapshot(
                    id = 1,
                    customName = "阳台龟背竹",
                    installed = true,
                    enabled = true,
                    autoMode = false,
                    raw = 2480,
                    moisturePct = 31,
                    thresholdPct = 35,
                    pulseOnSec = 2.0,
                    pulsePauseSec = 5,
                    pulseCount = 3,
                    cooldownSec = 60,
                    dryRaw = 3000,
                    wetRaw = 1300
                ),
                ChannelSnapshot(
                    id = 2,
                    customName = "窗台薄荷（备用）",
                    installed = false,
                    enabled = false,
                    autoMode = false,
                    raw = 2960,
                    moisturePct = 2,
                    thresholdPct = 35,
                    pulseOnSec = 2.0,
                    pulsePauseSec = 5,
                    pulseCount = 3,
                    cooldownSec = 60,
                    dryRaw = 3000,
                    wetRaw = 1300
                ),
                ChannelSnapshot(
                    id = 3,
                    customName = "书桌多肉（备用）",
                    installed = false,
                    enabled = false,
                    autoMode = false,
                    raw = 2980,
                    moisturePct = 1,
                    thresholdPct = 25,
                    pulseOnSec = 1.5,
                    pulsePauseSec = 6,
                    pulseCount = 2,
                    cooldownSec = 120,
                    dryRaw = 3000,
                    wetRaw = 1300
                )
            )
        )
    }

    private fun seedInitialEvents() {
        eventRing.clear()
        val now = clockMs()
        val e1 = WateringEvent(
            eventId = nextEventId++,
            deviceId = deviceId,
            channelId = 1,
            source = "manual",
            tag = EventSourceTag.DEVICE_EVENT,
            rtcSec = (now - 3 * 3600_000L) / 1000L,
            epochMs = now - 3 * 3600_000L,
            actualOnMs = 6000L,
            endReason = "completed",
            faultFlags = 0
        )
        val e2 = WateringEvent(
            eventId = nextEventId++,
            deviceId = deviceId,
            channelId = 1,
            source = "auto",
            tag = EventSourceTag.DEVICE_EVENT,
            rtcSec = (now - 48 * 60_000L) / 1000L,
            epochMs = now - 48 * 60_000L,
            actualOnMs = 4000L,
            endReason = "completed",
            faultFlags = 0
        )
        eventRing.add(e1)
        eventRing.add(e2)
        snapshot = snapshot.copy(latestEventId = nextEventId - 1)
    }

    fun isOfflineSimulated(): Boolean = offlineSimulated
    fun getActiveScenario(): AcceptanceScenario = activeScenario
    fun getScenarioHint(): String = lastScenarioHint

    /** 推进模拟时间（处理 pumping -> pausing -> idle 状态转移与冷却递减） */
    @Synchronized
    fun advanceState() {
        val now = clockMs()
        val dtMs = max(0L, now - lastTickMs)
        lastTickMs = now
        if (dtMs == 0L) return

        val updatedChannels = snapshot.channels.toMutableList()
        val activeId = snapshot.activePump

        // 冷却递减
        val dtSec = (dtMs / 1000L).toInt()
        if (dtSec > 0) {
            for (i in updatedChannels.indices) {
                val ch = updatedChannels[i]
                if (!ch.isBusy && ch.cooldownRemainingSec > 0) {
                    updatedChannels[i] = ch.copy(
                        cooldownRemainingSec = max(0, ch.cooldownRemainingSec - dtSec)
                    )
                }
            }
        }

        // 处理正在运行或间歇的通道
        var newActivePump = activeId
        if (activeId in 1..3) {
            val idx = updatedChannels.indexOfFirst { it.id == activeId }
            if (idx >= 0) {
                var ch = updatedChannels[idx]
                var remain = activeStageRemainMs - dtMs
                if (ch.state == ChannelState.PUMPING) {
                    val onDelta = min(dtMs, max(0L, activeStageRemainMs))
                    activeCycleAccumOnMs += onDelta
                }
                while (remain <= 0L && ch.state != ChannelState.IDLE) {
                    if (ch.state == ChannelState.PUMPING) {
                        if (ch.currentPulse < ch.totalPulses) {
                            // 进入 pausing 间歇期（pumping 布尔值仍为 true，遵循 V4 固件语义）
                            val pauseMs = ch.pulsePauseSec * 1000L
                            ch = ch.copy(
                                state = ChannelState.PAUSING,
                                pumping = true,
                                moisturePct = min(98, ch.moisturePct + 5)
                            )
                            remain += pauseMs
                        } else {
                            // 本轮完成
                            appendEvent(ch.id, activeCycleSource, activeCycleAccumOnMs, "completed")
                            ch = ch.copy(
                                state = ChannelState.IDLE,
                                pumping = false,
                                currentPulse = 0,
                                totalPulses = 0,
                                remainingMs = 0L,
                                cooldownRemainingSec = ch.cooldownSec,
                                moisturePct = min(98, ch.moisturePct + 8),
                                raw = max(ch.wetRaw, ch.raw - 260)
                            )
                            newActivePump = 0
                            remain = 0L
                        }
                    } else if (ch.state == ChannelState.PAUSING) {
                        val nextPulse = ch.currentPulse + 1
                        val onMs = (ch.pulseOnSec * 1000.0).toLong()
                        ch = ch.copy(
                            state = ChannelState.PUMPING,
                            pumping = true,
                            currentPulse = nextPulse
                        )
                        remain += onMs
                    }
                }
                if (ch.state != ChannelState.IDLE) {
                    activeStageRemainMs = max(0L, remain)
                    ch = ch.copy(remainingMs = activeStageRemainMs)
                } else {
                    activeStageRemainMs = 0L
                    activeCycleAccumOnMs = 0L
                }
                updatedChannels[idx] = ch
            }
        }

        val uptime = uptimeBaseSec + max(0L, (now - bootClockMs) / 1000L)
        val onlineRem = if (snapshot.deepSleepEnabled) {
            val elapsed = max(0L, (now - onlineAnchorMs) / 1000L).toInt()
            max(0, onlineRemainAnchorSec - elapsed)
        } else 0

        snapshot = snapshot.copy(
            uptimeSec = uptime,
            rtcClockSec = now / 1000L,
            onlineRemainSec = onlineRem,
            activePump = newActivePump,
            latestEventId = nextEventId - 1,
            channels = updatedChannels
        )
    }

    private fun appendEvent(channelId: Int, source: String, actualOnMs: Long, endReason: String) {
        val now = clockMs()
        val faultFlags = (if (snapshot.waterLowLatched) 1 else 0) or (if (snapshot.batLowLatched) 2 else 0)
        eventRing.add(
            WateringEvent(
                eventId = nextEventId++,
                deviceId = deviceId,
                channelId = channelId,
                source = source,
                tag = EventSourceTag.DEVICE_EVENT,
                rtcSec = now / 1000L,
                epochMs = now,
                actualOnMs = max(0L, actualOnMs),
                endReason = endReason,
                faultFlags = faultFlags
            )
        )
        if (eventRing.size > 100) {
            eventRing.removeAt(0)
        }
    }

    /** 模拟 GET /api/status（绝不刷新 onlineRemainSec 锚点） */
    @Synchronized
    fun getStatus(): DeviceSnapshot? {
        advanceState()
        if (offlineSimulated) return null
        val now = clockMs()
        snapshot = snapshot.copy(lastSuccessEpochMs = now)
        return snapshot
    }

    /** 获取增量事件（模拟 GET /api/events?afterId=） */
    @Synchronized
    fun getEvents(afterId: Long): List<WateringEvent>? {
        advanceState()
        if (offlineSimulated) return null
        return eventRing.filter { it.eventId > afterId }
    }

    /** 模拟 POST /api/pump（支持 commandId 幂等去重、ttlSec/expiresAt 过期拦截、同路重入 409） */
    @Synchronized
    fun postPump(
        channelId: Int,
        action: String,
        commandId: String,
        ttlSec: Int? = 30,
        expiresAtEpochSec: Long? = null,
        source: String = "manual"
    ): SimApiResponse {
        advanceState()
        if (offlineSimulated) {
            return SimApiResponse(503, false, "沙盒模拟离线：无法连接设备")
        }
        if (channelId !in 1..3) {
            return SimApiResponse(400, false, "通道 id 必须为 1、2 或 3")
        }

        // 1. commandId 去重
        if (commandId.isNotBlank() && processedCommands.containsKey(commandId)) {
            lastCommandIdDeduplicatedCount++
            val old = processedCommands[commandId]!!
            return old.copy(
                httpCode = 200,
                ok = true,
                deduplicated = true,
                message = "重复 commandId（已去重，未重复启泵）"
            )
        }

        // 2. 过期命令拦截
        val nowSec = clockMs() / 1000L
        if ((ttlSec != null && ttlSec <= 0) || (expiresAtEpochSec != null && expiresAtEpochSec <= nowSec)) {
            val resp = SimApiResponse(409, false, "命令已过期，拒绝执行")
            if (commandId.isNotBlank()) processedCommands[commandId] = resp
            return resp
        }

        val idx = snapshot.channels.indexOfFirst { it.id == channelId }
        val ch = snapshot.channels[idx]

        if (action == "stop") {
            if (ch.isBusy) {
                appendEvent(channelId, activeCycleSource, activeCycleAccumOnMs, "stopped_by_user")
                val updated = snapshot.channels.toMutableList()
                updated[idx] = ch.copy(
                    state = ChannelState.IDLE,
                    pumping = false,
                    currentPulse = 0,
                    totalPulses = 0,
                    remainingMs = 0L,
                    cooldownRemainingSec = ch.cooldownSec
                )
                snapshot = snapshot.copy(activePump = 0, channels = updated, latestEventId = nextEventId - 1)
                activeStageRemainMs = 0L
                activeCycleAccumOnMs = 0L
            }
            val resp = SimApiResponse(200, true, "已停止 CH$channelId")
            if (commandId.isNotBlank()) processedCommands[commandId] = resp
            return resp
        }

        if (action != "start") {
            return SimApiResponse(400, false, "action 必须为 start 或 stop")
        }

        // 3. 启动安全校验（模拟 V4 固件严格校验）
        val failMsg: String? = when {
            !ch.installed -> "CH$channelId 硬件未安装，拒绝启动"
            !ch.enabled -> "CH$channelId 未启用，拒绝启动"
            snapshot.systemHold -> "持久停机锁已开启，拒绝启动"
            snapshot.waterLowLatched -> "缺水保护已自锁，拒绝启动"
            snapshot.batLowLatched -> "低电保护已自锁，拒绝启动"
            ch.isBusy -> "CH$channelId 正在运行或间歇中（409 同路重入拦截）"
            snapshot.activePump != 0 && snapshot.activePump != channelId ->
                "CH${snapshot.activePump} 占用中（跨通道互锁）"
            ch.cooldownRemainingSec > 0 -> "CH$channelId 冷却中（剩 ${ch.cooldownRemainingSec}s）"
            else -> null
        }
        if (failMsg != null) {
            val resp = SimApiResponse(409, false, failMsg)
            if (commandId.isNotBlank()) processedCommands[commandId] = resp
            return resp
        }

        // 开始一轮脉冲
        val onMs = (ch.pulseOnSec * 1000.0).toLong()
        val updated = snapshot.channels.toMutableList()
        updated[idx] = ch.copy(
            state = ChannelState.PUMPING,
            pumping = true,
            currentPulse = 1,
            totalPulses = ch.pulseCount,
            remainingMs = onMs
        )
        activeStageRemainMs = onMs
        activeCycleAccumOnMs = 0L
        activeCycleSource = source
        snapshot = snapshot.copy(activePump = channelId, channels = updated)
        val resp = SimApiResponse(200, true, "已启动 CH$channelId（共 ${ch.pulseCount} 次脉冲）")
        if (commandId.isNotBlank()) processedCommands[commandId] = resp
        return resp
    }

    /** 模拟 POST /api/stop_all（停止所有泵并记录冷却，但不改变 autoMode 或 systemHold） */
    @Synchronized
    fun postStopAll(): SimApiResponse {
        advanceState()
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线：无法下发急停")
        val updated = snapshot.channels.map { ch ->
            if (ch.isBusy) {
                appendEvent(ch.id, activeCycleSource, activeCycleAccumOnMs, "stop_all")
                ch.copy(
                    state = ChannelState.IDLE,
                    pumping = false,
                    currentPulse = 0,
                    totalPulses = 0,
                    remainingMs = 0L,
                    cooldownRemainingSec = ch.cooldownSec
                )
            } else ch
        }
        activeStageRemainMs = 0L
        activeCycleAccumOnMs = 0L
        snapshot = snapshot.copy(activePump = 0, channels = updated, latestEventId = nextEventId - 1)
        return SimApiResponse(200, true, "已急停全部水泵（未改动 autoMode 与 systemHold）")
    }

    /** 模拟 POST /api/system_hold（持久停机维护锁，开启时同时停泵） */
    @Synchronized
    fun postSystemHold(enabled: Boolean): SimApiResponse {
        advanceState()
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线：无法切换停机锁")
        val updated = if (enabled) {
            snapshot.channels.map { ch ->
                if (ch.isBusy) {
                    appendEvent(ch.id, activeCycleSource, activeCycleAccumOnMs, "system_hold")
                    ch.copy(
                        state = ChannelState.IDLE,
                        pumping = false,
                        currentPulse = 0,
                        totalPulses = 0,
                        remainingMs = 0L,
                        cooldownRemainingSec = ch.cooldownSec
                    )
                } else ch
            }
        } else snapshot.channels
        if (enabled) {
            activeStageRemainMs = 0L
            activeCycleAccumOnMs = 0L
        }
        snapshot = snapshot.copy(
            systemHold = enabled,
            activePump = if (enabled) 0 else snapshot.activePump,
            channels = updated,
            latestEventId = nextEventId - 1
        )
        return SimApiResponse(
            200,
            true,
            if (enabled) "已开启持久停机锁（禁止手动与自动启泵）" else "已解除持久停机锁",
            systemHold = enabled
        )
    }

    @Synchronized
    fun postChannelConfig(
        channelId: Int,
        installed: Boolean? = null,
        enabled: Boolean? = null,
        autoMode: Boolean? = null,
        thresholdPct: Int? = null,
        pulseOnSec: Double? = null,
        pulsePauseSec: Int? = null,
        pulseCount: Int? = null,
        cooldownSec: Int? = null,
        customName: String? = null
    ): SimApiResponse {
        advanceState()
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线")
        val idx = snapshot.channels.indexOfFirst { it.id == channelId }
        if (idx < 0) return SimApiResponse(400, false, "无效通道 id")
        val old = snapshot.channels[idx]
        val newInstalled = installed ?: old.installed
        val newEnabled = if (!newInstalled) false else (enabled ?: old.enabled)
        val newAuto = if (!newEnabled) false else (autoMode ?: old.autoMode)
        var newState = old.state
        var newPumping = old.pumping
        var newRem = old.remainingMs
        var newActive = snapshot.activePump
        if (!newEnabled && old.isBusy) {
            appendEvent(channelId, activeCycleSource, activeCycleAccumOnMs, "channel_disabled")
            newState = ChannelState.IDLE
            newPumping = false
            newRem = 0L
            newActive = 0
            activeStageRemainMs = 0L
            activeCycleAccumOnMs = 0L
        }
        val updated = snapshot.channels.toMutableList()
        updated[idx] = old.copy(
            customName = customName?.takeIf { it.isNotBlank() } ?: old.customName,
            installed = newInstalled,
            enabled = newEnabled,
            autoMode = newAuto,
            thresholdPct = (thresholdPct ?: old.thresholdPct).coerceIn(5, 90),
            pulseOnSec = (round((pulseOnSec ?: old.pulseOnSec).coerceIn(0.5, 30.0) * 10.0) / 10.0),
            pulsePauseSec = (pulsePauseSec ?: old.pulsePauseSec).coerceIn(1, 60),
            pulseCount = (pulseCount ?: old.pulseCount).coerceIn(1, 20),
            cooldownSec = (cooldownSec ?: old.cooldownSec).coerceIn(10, 3600),
            state = newState,
            pumping = newPumping,
            remainingMs = newRem
        )
        snapshot = snapshot.copy(channels = updated, activePump = newActive, latestEventId = nextEventId - 1)
        return SimApiResponse(200, true, "已更新 CH$channelId 配置")
    }

    @Synchronized
    fun postCalibrate(channelId: Int, type: String): SimApiResponse {
        advanceState()
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线")
        val idx = snapshot.channels.indexOfFirst { it.id == channelId }
        if (idx < 0) return SimApiResponse(400, false, "无效通道 id")
        val old = snapshot.channels[idx]
        val sampledRaw = if (type == "dry") 3020 + channelId * 15 else 1280 + channelId * 12
        val updated = snapshot.channels.toMutableList()
        updated[idx] = if (type == "dry") {
            old.copy(dryRaw = sampledRaw, raw = sampledRaw, moisturePct = 0)
        } else {
            old.copy(wetRaw = sampledRaw, raw = sampledRaw, moisturePct = 100)
        }
        snapshot = snapshot.copy(channels = updated)
        return SimApiResponse(200, true, "CH$channelId ${if (type == "dry") "干值" else "湿值"}校准完成", rawSampled = sampledRaw)
    }

    @Synchronized
    fun postSystemSettings(
        pumpActiveLow: Boolean? = null,
        waterGuardEnabled: Boolean? = null,
        waterWetHigh: Boolean? = null,
        batGuardEnabled: Boolean? = null,
        batLowVolt: Double? = null,
        batCalFactor: Double? = null
    ): SimApiResponse {
        advanceState()
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线")
        val wg = waterGuardEnabled ?: snapshot.waterGuardEnabled
        val bg = batGuardEnabled ?: snapshot.batGuardEnabled
        snapshot = snapshot.copy(
            pumpActiveLow = pumpActiveLow ?: snapshot.pumpActiveLow,
            waterGuardEnabled = wg,
            waterWetHigh = waterWetHigh ?: snapshot.waterWetHigh,
            waterLowLatched = if (!wg) false else snapshot.waterLowLatched,
            batGuardEnabled = bg,
            batLowVolt = (batLowVolt ?: snapshot.batLowVolt).coerceIn(2.8, 4.0),
            batCalFactor = (batCalFactor ?: snapshot.batCalFactor).coerceIn(1.0, 5.0),
            batLowLatched = if (!bg) false else snapshot.batLowLatched
        )
        return SimApiResponse(200, true, "已更新系统保护与极性参数")
    }

    @Synchronized
    fun postPowerSettings(
        deepSleepEnabled: Boolean? = null,
        sleepIntervalMin: Int? = null,
        onlineWindowMin: Int? = null
    ): SimApiResponse {
        advanceState()
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线")
        val ds = deepSleepEnabled ?: snapshot.deepSleepEnabled
        val win = (onlineWindowMin ?: snapshot.onlineWindowMin).coerceIn(1, 30)
        if (ds) {
            onlineRemainAnchorSec = win * 60
            onlineAnchorMs = clockMs()
        } else {
            onlineRemainAnchorSec = 0
        }
        snapshot = snapshot.copy(
            deepSleepEnabled = ds,
            sleepIntervalMin = (sleepIntervalMin ?: snapshot.sleepIntervalMin).coerceIn(5, 120),
            onlineWindowMin = win,
            onlineRemainSec = if (ds) onlineRemainAnchorSec else 0
        )
        return SimApiResponse(200, true, "已更新电源与深睡设置")
    }

    @Synchronized
    fun postExtendOnline(): SimApiResponse {
        advanceState()
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线")
        val addSec = snapshot.onlineWindowMin * 60
        onlineRemainAnchorSec = addSec
        onlineAnchorMs = clockMs()
        snapshot = snapshot.copy(deepSleepEnabled = true, onlineRemainSec = addSec)
        return SimApiResponse(200, true, "在线窗口已续期至 ${snapshot.onlineWindowMin} 分钟")
    }

    @Synchronized
    fun postSleepNow(): SimApiResponse {
        advanceState()
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线")
        if (!snapshot.deepSleepEnabled) return SimApiResponse(400, false, "未启用深睡，无法立即休眠")
        if (snapshot.activePump != 0) return SimApiResponse(409, false, "当前有水泵运行/间歇，禁止休眠")
        onlineRemainAnchorSec = 0
        snapshot = snapshot.copy(onlineRemainSec = 0)
        return SimApiResponse(200, true, "已请求设备进入深睡（沙盒模拟）")
    }

    @Synchronized
    fun postLedSettings(
        enabled: Boolean,
        brightness: Int,
        statusColor: String,
        waterColor: String,
        waterSpeed: Int
    ): SimApiResponse {
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线")
        snapshot = snapshot.copy(
            ledEnabled = enabled,
            ledBrightness = brightness.coerceIn(5, 100),
            ledStatusColor = statusColor,
            ledWaterColor = waterColor,
            ledWaterSpeed = waterSpeed.coerceIn(1, 3)
        )
        return SimApiResponse(200, true, "已更新 WS2812 灯效设置")
    }

    @Synchronized
    fun postWechatSettings(provider: Int, tokenProvided: Boolean): SimApiResponse {
        if (offlineSimulated) return SimApiResponse(503, false, "沙盒模拟离线")
        // 沙盒绝不保存或回显任何 Token 字符串，仅更新 wxHasToken 标记
        snapshot = snapshot.copy(
            wxProvider = provider.coerceIn(0, 2),
            wxHasToken = if (tokenProvided) true else snapshot.wxHasToken
        )
        return SimApiResponse(200, true, "已更新微信提醒配置（Token 仅脱敏标记）")
    }

    /** 恢复缺水/低电环境（模拟持续有水 2s 或换电） */
    @Synchronized
    fun simulateRecoverWater() {
        snapshot = snapshot.copy(
            waterIsWet = true,
            waterPinHigh = snapshot.waterWetHigh,
            waterLowLatched = false
        )
        lastScenarioHint = "已模拟有水持续 2s，缺水自锁已解除。"
    }

    @Synchronized
    fun simulateRecoverBattery() {
        snapshot = snapshot.copy(
            batVolt = 4.02,
            batPct = 88,
            batLowLatched = false
        )
        lastScenarioHint = "已模拟电池电压恢复至 4.02V，低电自锁已解除。"
    }

    @Synchronized
    fun setOfflineSimulated(offline: Boolean) {
        offlineSimulated = offline
        if (!offline) {
            snapshot = snapshot.copy(lastSuccessEpochMs = clockMs())
        }
    }

    /** 在离线状态下插入一条模拟设备端自动浇水事件，用于演示重连后幂等补传 */
    @Synchronized
    fun simulateOfflineAutoEvent(channelId: Int = 1, actualOnMs: Long = 6000L): WateringEvent {
        val now = clockMs()
        val ev = WateringEvent(
            eventId = nextEventId++,
            deviceId = deviceId,
            channelId = channelId,
            source = "auto",
            tag = EventSourceTag.DEVICE_EVENT,
            rtcSec = now / 1000L,
            epochMs = now,
            actualOnMs = actualOnMs,
            endReason = "completed",
            faultFlags = 0
        )
        eventRing.add(ev)
        snapshot = snapshot.copy(latestEventId = nextEventId - 1)
        return ev
    }

    /**
     * 一键切换 8 大验收场景
     */
    @Synchronized
    fun applyScenario(scenario: AcceptanceScenario): String {
        activeScenario = scenario
        offlineSimulated = false
        activeStageRemainMs = 0L
        activeCycleAccumOnMs = 0L
        processedCommands.clear()
        val base = buildDefaultSnapshot()

        val message = when (scenario) {
            AcceptanceScenario.SINGLE_FIRST_INSTALL -> {
                snapshot = base
                "已载入场景 1：CH1 首装启用（自动关），CH2/CH3 未装未启。"
            }

            AcceptanceScenario.THREE_CHANNEL_READY -> {
                snapshot = base.copy(
                    deepSleepEnabled = true,
                    onlineWindowMin = 5,
                    onlineRemainSec = 285,
                    channels = base.channels.map {
                        it.copy(installed = true, enabled = true, autoMode = (it.id == 1), cooldownRemainingSec = 0)
                    }
                )
                onlineRemainAnchorSec = 285
                onlineAnchorMs = clockMs()
                "已载入场景 2：三路全部已装启用，并演示深睡在线倒计时。"
            }

            AcceptanceScenario.PAUSE_INTERLOCK -> {
                val chs = base.channels.map {
                    if (it.id == 1) {
                        it.copy(
                            installed = true,
                            enabled = true,
                            state = ChannelState.PAUSING,
                            pumping = true,
                            currentPulse = 1,
                            totalPulses = 3,
                            remainingMs = 4500L
                        )
                    } else {
                        it.copy(installed = true, enabled = true)
                    }
                }
                activeStageRemainMs = 4500L
                activeCycleAccumOnMs = 2000L
                snapshot = base.copy(activePump = 1, channels = chs)
                "已载入场景 3：CH1 正处于 pausing 间歇期（pumping=true），请观察 CH1 显示芥末黄「间歇中」且 CH2/3 被互锁阻断。"
            }

            AcceptanceScenario.DUPLICATE_CMD_409 -> {
                snapshot = base.copy(
                    channels = base.channels.map { it.copy(installed = true, enabled = true) }
                )
                val first = postPump(1, "start", commandId = "demo-cmd-dup-001", ttlSec = 30)
                val dup = postPump(1, "start", commandId = "demo-cmd-dup-001", ttlSec = 30)
                val reentry = postPump(1, "start", commandId = "demo-cmd-new-002", ttlSec = 30)
                "场景 4 已执行：首启(${first.httpCode}) → 同 commandId 去重(${dup.httpCode}, dedup=${dup.deduplicated}) → 新 commandId 同路重入(${reentry.httpCode}: ${reentry.message})。"
            }

            AcceptanceScenario.WATER_LOW_LATCH -> {
                snapshot = base.copy(
                    waterGuardEnabled = true,
                    waterIsWet = false,
                    waterPinHigh = !base.waterWetHigh,
                    waterLowLatched = true
                )
                "已载入场景 5：水箱缺水并触发 waterLowLatched 自锁，全部启泵已阻断。可在总览点击「模拟有水恢复」。"
            }

            AcceptanceScenario.BATTERY_LOW_LATCH -> {
                snapshot = base.copy(
                    batGuardEnabled = true,
                    batVolt = 3.16,
                    batPct = 8,
                    batLowLatched = true
                )
                "已载入场景 6：电池电压 3.16V 低于阈值 3.30V，触发 batLowLatched 自锁，全部启泵已阻断。"
            }

            AcceptanceScenario.OFFLINE_SYNC_EVENTS -> {
                snapshot = base.copy(
                    deepSleepEnabled = true,
                    sleepIntervalMin = 30,
                    onlineRemainSec = 0
                )
                val ev = simulateOfflineAutoEvent(channelId = 1, actualOnMs = 6000L)
                offlineSimulated = true
                "已载入场景 7：设备模拟离线，且已在离线期间生成设备事件 #${ev.eventId}（通电 6s）。恢复模拟联网后将自动幂等补传！"
            }

            AcceptanceScenario.EXPIRED_CMD_AND_HOLD -> {
                snapshot = base.copy(
                    channels = base.channels.map {
                        it.copy(installed = true, enabled = true, autoMode = (it.id == 1))
                    }
                )
                val expired = postPump(1, "start", commandId = "demo-expired-001", ttlSec = 0)
                postSystemHold(true)
                "场景 8 已执行：ttlSec=0 过期命令被拒(${expired.httpCode}: ${expired.message})，并已开启 systemHold 持久停机锁（与 stop_all 不同，自动模式也被锁定）。"
            }
        }
        lastScenarioHint = message
        return message
    }
}
