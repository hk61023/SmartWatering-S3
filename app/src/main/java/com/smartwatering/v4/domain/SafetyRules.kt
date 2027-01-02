package com.smartwatering.v4.domain

import com.smartwatering.v4.model.ChannelSnapshot
import com.smartwatering.v4.model.CmdStatus
import com.smartwatering.v4.model.CommandAudit
import com.smartwatering.v4.model.CycleSummary
import com.smartwatering.v4.model.DeviceSnapshot
import com.smartwatering.v4.model.Freshness
import com.smartwatering.v4.model.OnlineCountdownAnchor
import com.smartwatering.v4.model.StartGuardResult
import kotlin.math.max
import kotlin.math.round

/**
 * 纯 Kotlin 安全规则引擎（无 Android 依赖，供 JUnit4 全覆盖单测与 UI/ViewModel 共享）。
 */
object SafetyRules {

    const val FRESH_MAX_MS = 6_000L
    const val STALE_MAX_MS = 20_000L
    const val SLEEP_GRACE_SEC = 120L

    /**
     * 计算数据新鲜度 4 态：
     * - <= 6s: FRESH
     * - > 6s 且 <= 20s: STALE
     * - > 20s 且深睡已启用且仍在休眠预期窗口内（sleepIntervalMin + 缓冲）: EXPECTED_SLEEP
     * - 其余（或从未通信）: OFFLINE
     */
    fun computeFreshness(
        lastSuccessEpochMs: Long,
        nowEpochMs: Long,
        deepSleepEnabled: Boolean,
        sleepIntervalMin: Int,
        lastOnlineRemainSec: Int = 0
    ): Freshness {
        if (lastSuccessEpochMs <= 0L) return Freshness.OFFLINE
        val ageMs = max(0L, nowEpochMs - lastSuccessEpochMs)
        return when {
            ageMs <= FRESH_MAX_MS -> Freshness.FRESH
            ageMs <= STALE_MAX_MS -> Freshness.STALE
            deepSleepEnabled && ageMs <= (
                max(0, lastOnlineRemainSec).toLong() +
                    sleepIntervalMin.coerceIn(5, 120).toLong() * 60L +
                    SLEEP_GRACE_SEC
                ) * 1000L -> Freshness.EXPECTED_SLEEP
            else -> Freshness.OFFLINE
        }
    }

    /**
     * 更新 onlineRemainSec 单调锚点：
     * 仅在以下场景重置锚点，避免轮询 GET /api/status 导致倒计时跳变或被“续命”：
     * 1. 尚无锚点或切换了设备
     * 2. forceReset = true（如用户调用 POST /api/extend_online 或修改 onlineWindowMin）
     * 3. uptimeSec 回退（设备发生重启）
     * 4. 设备上报的 onlineRemainSec 显著增大（> 当前预期剩余 + 2s，说明设备端发生真实续期/按键唤醒）
     * 5. 深睡关闭（归零）
     */
    fun updateOnlineAnchor(
        previous: OnlineCountdownAnchor?,
        snapshot: DeviceSnapshot,
        nowWallMs: Long,
        forceReset: Boolean = false
    ): OnlineCountdownAnchor {
        if (!snapshot.deepSleepEnabled) {
            return OnlineCountdownAnchor(
                deviceId = snapshot.deviceId,
                anchorWallMs = nowWallMs,
                anchorRemainSec = 0,
                lastUptimeSec = snapshot.uptimeSec
            )
        }
        if (previous == null || previous.deviceId != snapshot.deviceId || forceReset) {
            return OnlineCountdownAnchor(
                deviceId = snapshot.deviceId,
                anchorWallMs = nowWallMs,
                anchorRemainSec = max(0, snapshot.onlineRemainSec),
                lastUptimeSec = snapshot.uptimeSec
            )
        }
        val uptimeRebooted = snapshot.uptimeSec < previous.lastUptimeSec
        val currentExpected = computeOnlineRemainSec(previous, nowWallMs)
        val significantlyIncreased = snapshot.onlineRemainSec > currentExpected + 2

        return if (uptimeRebooted || significantlyIncreased) {
            OnlineCountdownAnchor(
                deviceId = snapshot.deviceId,
                anchorWallMs = nowWallMs,
                anchorRemainSec = max(0, snapshot.onlineRemainSec),
                lastUptimeSec = snapshot.uptimeSec
            )
        } else {
            previous.copy(lastUptimeSec = snapshot.uptimeSec)
        }
    }

    /**
     * 基于单调锚点计算当前剩余在线窗口秒数（单调递减，绝不被轮询刷新）。
     */
    fun computeOnlineRemainSec(anchor: OnlineCountdownAnchor?, nowWallMs: Long): Int {
        if (anchor == null || anchor.anchorRemainSec <= 0) return 0
        val elapsedSec = max(0L, (nowWallMs - anchor.anchorWallMs) / 1000L)
        return max(0L, anchor.anchorRemainSec.toLong() - elapsedSec).toInt()
    }

    /**
     * 10 项启泵阻断真值表（全部满足才允许启动）：
     * 1. 未安装 (installed == false)
     * 2. 未启用 (enabled == false)
     * 3. 本路忙碌 (state != idle || pumping == true，含 pausing 间歇期)
     * 4. 他路互锁 (activePump != 0 && activePump != id，或他路 state != idle / pumping == true)
     * 5. 冷却中 (cooldownRemainingSec > 0)
     * 6. 缺水自锁 (waterLowLatched == true)
     * 7. 低电自锁 (batLowLatched == true)
     * 8. 持久停机锁 (systemHold == true)
     * 9. 非 FRESH 新鲜度 (freshness != FRESH)
     * 10. 存在在途或未确认命令 (hasBlockingCommand)
     */
    fun canStartChannel(
        snapshot: DeviceSnapshot?,
        channel: ChannelSnapshot?,
        freshness: Freshness,
        recentCommands: List<CommandAudit> = emptyList(),
        localSystemHold: Boolean = false
    ): StartGuardResult {
        val reasons = mutableListOf<String>()
        if (snapshot == null || channel == null) {
            return StartGuardResult(false, listOf("未获取到设备状态"))
        }

        // 1. 未安装
        if (!channel.installed) {
            reasons.add("硬件未安装")
        }
        // 2. 未启用
        if (!channel.enabled) {
            reasons.add("通道未启用")
        }
        // 3. 本路忙碌（含 pausing 期，即使 pumping=true）
        if (channel.isBusy) {
            reasons.add(if (channel.state.wireValue == "pausing") "本路间歇中" else "本路运行中")
        }
        // 4. 他路互锁
        val otherBusyByActive = snapshot.activePump != 0 && snapshot.activePump != channel.id
        val otherBusyByChannel = snapshot.channels.any { it.id != channel.id && it.isBusy }
        if (otherBusyByActive || otherBusyByChannel) {
            val busyId = if (snapshot.activePump != 0 && snapshot.activePump != channel.id) {
                snapshot.activePump
            } else {
                snapshot.channels.firstOrNull { it.id != channel.id && it.isBusy }?.id
            }
            reasons.add(if (busyId != null) "CH$busyId 占用互锁" else "他路占用互锁")
        }
        // 5. 冷却中
        if (channel.cooldownRemainingSec > 0) {
            reasons.add("冷却中（剩 ${channel.cooldownRemainingSec}s）")
        }
        // 6. 缺水自锁
        if (snapshot.waterLowLatched) {
            reasons.add("缺水保护已自锁")
        }
        // 7. 低电自锁
        if (snapshot.batLowLatched) {
            reasons.add("低电保护已自锁")
        }
        // 8. 持久停机锁（兼容设备端或旧固件本地锁）
        if (snapshot.systemHold || localSystemHold) {
            reasons.add("持久停机锁已开启")
        }
        // 9. 数据非 FRESH
        if (freshness != Freshness.FRESH) {
            reasons.add("数据非实时（${freshness.label}）")
        }
        // 10. 存在在途或未确认的命令（严禁叠加盲发 start）
        val hasBlockingCmd = recentCommands.any {
            it.deviceId == snapshot.deviceId &&
                (it.status == CmdStatus.IN_FLIGHT || it.status == CmdStatus.UNCONFIRMED)
        }
        if (hasBlockingCmd) {
            reasons.add("存在未确认/在途命令")
        }

        return StartGuardResult(allowed = reasons.isEmpty(), reasons = reasons)
    }

    /**
     * 仅计算整轮通电与总耗时（秒），绝不输出虚构毫升数 (mL)。
     * 默认：pulseOnSec=2.0, pulsePauseSec=5, pulseCount=3 => 通电 6.0s，间歇 10s，总约 16.0s。
     */
    fun computeCycleSummary(
        pulseOnSec: Double,
        pulsePauseSec: Int,
        pulseCount: Int
    ): CycleSummary {
        val safeCount = pulseCount.coerceIn(1, 20)
        val safeOn = (round(pulseOnSec.coerceIn(0.5, 30.0) * 10.0) / 10.0)
        val safePause = pulsePauseSec.coerceIn(1, 60)
        val totalOn = round(safeOn * safeCount * 10.0) / 10.0
        val totalPause = if (safeCount > 1) (safeCount - 1) * safePause else 0
        val totalDuration = round((totalOn + totalPause) * 10.0) / 10.0
        return CycleSummary(
            totalOnSec = totalOn,
            totalPauseSec = totalPause,
            totalDurationSec = totalDuration,
            pulseCount = safeCount
        )
    }

    /**
     * 计算深睡在线窗口剩余比例（0f..1f），供窄倒计时进度条使用。
     */
    fun computeOnlineWindowProgress(remainSec: Int, onlineWindowMin: Int): Float {
        val totalSec = onlineWindowMin.coerceIn(1, 30) * 60f
        return (remainSec.toFloat() / totalSec).coerceIn(0f, 1f)
    }

    /**
     * 基于最后一次状态快照时刻，计算当前 1s ticker 平滑递减后的通道阶段剩余毫秒数。
     */
    fun computeTickAdjustedRemainingMs(
        baseRemainingMs: Long,
        lastSuccessEpochMs: Long,
        nowEpochMs: Long
    ): Long {
        if (baseRemainingMs <= 0L) return 0L
        if (lastSuccessEpochMs <= 0L) return baseRemainingMs
        val elapsed = max(0L, nowEpochMs - lastSuccessEpochMs)
        return max(0L, baseRemainingMs - elapsed)
    }

    /**
     * 基于最后一次状态快照时刻，计算当前 1s ticker 平滑递减后的冷却剩余秒数。
     */
    fun computeTickAdjustedCooldownSec(
        baseCooldownSec: Int,
        lastSuccessEpochMs: Long,
        nowEpochMs: Long
    ): Int {
        if (baseCooldownSec <= 0) return 0
        if (lastSuccessEpochMs <= 0L) return baseCooldownSec
        val elapsedSec = max(0L, (nowEpochMs - lastSuccessEpochMs) / 1000L)
        return max(0L, baseCooldownSec.toLong() - elapsedSec).toInt()
    }

    /**
     * 判定上线同步完成后是否应自动触发微信汇总推送。
     */
    fun shouldAutoPushSync(
        enabled: Boolean,
        wxProvider: Int,
        wxHasToken: Boolean,
        hasNewEvents: Boolean,
        lastPushEpochMs: Long,
        nowEpochMs: Long,
        minIntervalMs: Long = 30 * 60_000L
    ): Boolean {
        if (!enabled) return false
        if (wxProvider == 0 || !wxHasToken) return false
        if (hasNewEvents) return true
        return lastPushEpochMs <= 0L || (nowEpochMs - lastPushEpochMs) >= minIntervalMs
    }

    /**
     * 脱敏函数：保证审计记录、日志和导出 CSV 绝不包含任何 Token/密码/密钥。
     */
    fun redactSensitive(input: String): String {
        return input
            .replace(
                Regex("""(?i)(wxToken|apiToken|X-Api-Token|STA_PASS|AP_PASS|SendKey|pushid|readkey|password|pass|token)\s*[:=]\s*[^\s&,"']+"""),
                "$1=***"
            )
    }

    /**
     * 安全格式化秒数
     */
    fun formatDurationSec(sec: Double): String {
        val rounded = round(sec * 10.0) / 10.0
        return if (rounded % 1.0 == 0.0) "${rounded.toInt()}s" else String.format("%.1fs", rounded)
    }

    fun formatCountdown(sec: Int): String {
        val s = max(0, sec)
        val m = s / 60
        val r = s % 60
        return if (m > 0) String.format("%02d:%02d", m, r) else "${r}s"
    }

    /**
     * 判断通道状态标签（严格基于 state，pausing 即使 pumping=true 仍显示「间歇中」）
     */
    fun channelStateLabel(channel: ChannelSnapshot): String = channel.state.label

    /**
     * 判断是否“实际正在出水”（仅 state == PUMPING，不含 PAUSING）
     */
    fun isActuallyDischarging(channel: ChannelSnapshot): Boolean = channel.state.wireValue == "pumping"

    /**
     * 保护状态显示文本：未启用时明确显示灰态「保护未启用」，绝不误导为“正常”。
     */
    fun waterGuardBadgeText(snapshot: DeviceSnapshot): String = when {
        !snapshot.waterGuardEnabled -> "保护未启用"
        snapshot.waterLowLatched -> "缺水已自锁"
        !snapshot.waterIsWet -> "检测到缺水"
        else -> "有水 · 保护正常"
    }

    fun batGuardBadgeText(snapshot: DeviceSnapshot): String = when {
        !snapshot.batGuardEnabled -> "保护未启用"
        snapshot.batLowLatched -> "低电已自锁"
        snapshot.batVolt < snapshot.batLowVolt -> "电压偏低"
        else -> "保护正常"
    }
}
