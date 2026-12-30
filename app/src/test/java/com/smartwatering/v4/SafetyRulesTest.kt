package com.smartwatering.v4

import com.smartwatering.v4.data.DeviceClient
import com.smartwatering.v4.data.VirtualV4DeviceEngine
import com.smartwatering.v4.domain.SafetyRules
import com.smartwatering.v4.model.ChannelSnapshot
import com.smartwatering.v4.model.ChannelState
import com.smartwatering.v4.model.CmdStatus
import com.smartwatering.v4.model.CommandAudit
import com.smartwatering.v4.model.DeviceSnapshot
import com.smartwatering.v4.model.Freshness
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyRulesTest {

    private fun baseChannels(): List<ChannelSnapshot> = listOf(
        ChannelSnapshot(id = 1, installed = true, enabled = true, autoMode = false),
        ChannelSnapshot(id = 2, installed = false, enabled = false, autoMode = false),
        ChannelSnapshot(id = 3, installed = false, enabled = false, autoMode = false)
    )

    private fun baseSnapshot(channels: List<ChannelSnapshot> = baseChannels()): DeviceSnapshot =
        DeviceSnapshot(
            deviceId = "WS3-TEST-0001",
            hwVersion = "V4",
            fwVersion = "V2.4",
            waterGuardEnabled = true,
            waterIsWet = true,
            waterLowLatched = false,
            batGuardEnabled = true,
            batVolt = 3.92,
            batPct = 78,
            batLowLatched = false,
            systemHold = false,
            activePump = 0,
            lastSuccessEpochMs = 100_000L,
            channels = channels
        )

    @Test
    fun test01_firstInstallDefault_ch1Allowed_ch2And3Blocked() {
        val snap = baseSnapshot()
        val ch1 = SafetyRules.canStartChannel(snap, snap.channels[0], Freshness.FRESH)
        val ch2 = SafetyRules.canStartChannel(snap, snap.channels[1], Freshness.FRESH)
        val ch3 = SafetyRules.canStartChannel(snap, snap.channels[2], Freshness.FRESH)
        assertTrue("首装默认 CH1 应允许启动", ch1.allowed)
        assertFalse("未装 CH2 必须阻断", ch2.allowed)
        assertTrue(ch2.reasons.any { it.contains("未安装") })
        assertFalse("未装 CH3 必须阻断", ch3.allowed)
    }

    @Test
    fun test02_pausingWithPumpingTrue_busyAndBlocksOtherChannels() {
        val chs = listOf(
            ChannelSnapshot(
                id = 1, installed = true, enabled = true,
                state = ChannelState.PAUSING, pumping = true,
                currentPulse = 1, totalPulses = 3, remainingMs = 4200L
            ),
            ChannelSnapshot(id = 2, installed = true, enabled = true),
            ChannelSnapshot(id = 3, installed = true, enabled = true)
        )
        val snap = baseSnapshot(chs).copy(activePump = 1)
        assertEquals("间歇中", SafetyRules.channelStateLabel(chs[0]))
        assertFalse("pausing 期不应判定为正在出水", SafetyRules.isActuallyDischarging(chs[0]))
        assertTrue("pausing 期必须视为忙碌", chs[0].isBusy)

        val selfGuard = SafetyRules.canStartChannel(snap, chs[0], Freshness.FRESH)
        val otherGuard = SafetyRules.canStartChannel(snap, chs[1], Freshness.FRESH)
        assertFalse("pausing 期本路禁止重入", selfGuard.allowed)
        assertFalse("pausing 期必须互锁阻断 CH2", otherGuard.allowed)
        assertTrue(otherGuard.reasons.any { it.contains("互锁") })
    }

    @Test
    fun test03_allTenBlockingConditions() {
        val chOk = ChannelSnapshot(id = 1, installed = true, enabled = true)
        val snap = baseSnapshot(listOf(chOk))

        // 未启用
        assertFalse(SafetyRules.canStartChannel(snap, chOk.copy(enabled = false), Freshness.FRESH).allowed)
        // 冷却中
        assertFalse(SafetyRules.canStartChannel(snap, chOk.copy(cooldownRemainingSec = 15), Freshness.FRESH).allowed)
        // 缺水锁
        assertFalse(SafetyRules.canStartChannel(snap.copy(waterLowLatched = true), chOk, Freshness.FRESH).allowed)
        // 低电锁
        assertFalse(SafetyRules.canStartChannel(snap.copy(batLowLatched = true), chOk, Freshness.FRESH).allowed)
        // 持久停机锁（设备端 & 本地降级）
        assertFalse(SafetyRules.canStartChannel(snap.copy(systemHold = true), chOk, Freshness.FRESH).allowed)
        assertFalse(SafetyRules.canStartChannel(snap, chOk, Freshness.FRESH, localSystemHold = true).allowed)
        // 非 FRESH
        assertFalse(SafetyRules.canStartChannel(snap, chOk, Freshness.STALE).allowed)
        assertFalse(SafetyRules.canStartChannel(snap, chOk, Freshness.EXPECTED_SLEEP).allowed)
        assertFalse(SafetyRules.canStartChannel(snap, chOk, Freshness.OFFLINE).allowed)
        // 在途或 UNCONFIRMED 命令
        val unconfirmed = CommandAudit(
            commandId = "cmd-u1", deviceId = snap.deviceId, channelId = 1, action = "start",
            status = CmdStatus.UNCONFIRMED, httpCode = null, summary = "超时",
            createdEpochMs = 1L, updatedEpochMs = 2L
        )
        assertFalse(SafetyRules.canStartChannel(snap, chOk, Freshness.FRESH, listOf(unconfirmed)).allowed)
        val inFlight = unconfirmed.copy(commandId = "cmd-i1", status = CmdStatus.IN_FLIGHT)
        assertFalse(SafetyRules.canStartChannel(snap, chOk, Freshness.FRESH, listOf(inFlight)).allowed)
    }

    @Test
    fun test04_computeFreshness_fourStateBoundaries() {
        val t0 = 1_000_000L
        assertEquals(Freshness.FRESH, SafetyRules.computeFreshness(t0, t0 + 6_000L, false, 30))
        assertEquals(Freshness.STALE, SafetyRules.computeFreshness(t0, t0 + 6_001L, false, 30))
        assertEquals(Freshness.STALE, SafetyRules.computeFreshness(t0, t0 + 7_000L, false, 30))
        assertEquals(Freshness.STALE, SafetyRules.computeFreshness(t0, t0 + 20_000L, false, 30))
        assertEquals(Freshness.OFFLINE, SafetyRules.computeFreshness(t0, t0 + 20_001L, false, 30))
        // 深睡开启时，>20s 但在休眠窗口内判定为 EXPECTED_SLEEP
        assertEquals(Freshness.EXPECTED_SLEEP, SafetyRules.computeFreshness(t0, t0 + 120_000L, true, 30, 0))
        // 超过深睡窗口 + 缓冲后仍为 OFFLINE
        val wayPast = t0 + (30 * 60 + 121) * 1000L
        assertEquals(Freshness.OFFLINE, SafetyRules.computeFreshness(t0, wayPast, true, 30, 0))
        // 从未通信
        assertEquals(Freshness.OFFLINE, SafetyRules.computeFreshness(0L, t0, true, 30))
    }

    @Test
    fun test05_onlineRemainAnchor_monotonicAndResetOnlyOnExtendOrReboot() {
        val snap0 = baseSnapshot().copy(deepSleepEnabled = true, onlineRemainSec = 300, uptimeSec = 100)
        val anchor0 = SafetyRules.updateOnlineAnchor(null, snap0, nowWallMs = 1_000_000L)
        assertEquals(300, SafetyRules.computeOnlineRemainSec(anchor0, 1_000_000L))
        assertEquals(290, SafetyRules.computeOnlineRemainSec(anchor0, 1_010_000L))

        // 模拟普通轮询返回仍为 300（或略高 292）：锚点绝不被刷新，保持单调 290
        val snapPoll = snap0.copy(onlineRemainSec = 292, uptimeSec = 110)
        val anchorAfterPoll = SafetyRules.updateOnlineAnchor(anchor0, snapPoll, nowWallMs = 1_010_000L)
        assertEquals(290, SafetyRules.computeOnlineRemainSec(anchorAfterPoll, 1_010_000L))

        // 模拟 extend_online 导致显著增大 (> prev+2)
        val snapExtended = snap0.copy(onlineRemainSec = 600, uptimeSec = 115)
        val anchorExtended = SafetyRules.updateOnlineAnchor(anchorAfterPoll, snapExtended, nowWallMs = 1_015_000L)
        assertEquals(600, SafetyRules.computeOnlineRemainSec(anchorExtended, 1_015_000L))

        // 模拟重启（uptime 回退）重置锚点
        val snapReboot = snap0.copy(onlineRemainSec = 240, uptimeSec = 5)
        val anchorReboot = SafetyRules.updateOnlineAnchor(anchorExtended, snapReboot, nowWallMs = 1_020_000L)
        assertEquals(240, SafetyRules.computeOnlineRemainSec(anchorReboot, 1_020_000L))
    }

    @Test
    fun test06_computeCycleSummary_exactSecondsAndNoMl() {
        val summary = SafetyRules.computeCycleSummary(pulseOnSec = 2.0, pulsePauseSec = 5, pulseCount = 3)
        assertEquals(6.0, summary.totalOnSec, 0.001)
        assertEquals(10, summary.totalPauseSec)
        assertEquals(16.0, summary.totalDurationSec, 0.001)
        assertFalse(summary.toString().contains("mL", ignoreCase = true))
    }

    @Test
    fun test07_guardDisabledMustNotSayNormal() {
        val snap = baseSnapshot().copy(waterGuardEnabled = false, batGuardEnabled = false)
        assertEquals("保护未启用", SafetyRules.waterGuardBadgeText(snap))
        assertEquals("保护未启用", SafetyRules.batGuardBadgeText(snap))
        assertFalse(SafetyRules.waterGuardBadgeText(snap).contains("正常"))
        assertFalse(SafetyRules.batGuardBadgeText(snap).contains("正常"))
    }

    @Test
    fun test08_sandboxEngine_dedup_reentry409_expired_hold_vs_stopAll() {
        var nowMs = 1_700_000_000_000L
        val engine = VirtualV4DeviceEngine(clockMs = { nowMs })

        // 启用 CH1 自动模式，便于检验 stop_all 与 systemHold 差异
        engine.postChannelConfig(1, installed = true, enabled = true, autoMode = true)

        // 1. 首次启动
        val r1 = engine.postPump(1, "start", commandId = "cmd-abc", ttlSec = 30)
        assertEquals(200, r1.httpCode)
        assertTrue(r1.ok)
        assertFalse(r1.deduplicated)

        // 2. 相同 commandId 重复提交 -> 200 + deduplicated=true
        val rDup = engine.postPump(1, "start", commandId = "cmd-abc", ttlSec = 30)
        assertEquals(200, rDup.httpCode)
        assertTrue(rDup.deduplicated)

        // 3. 不同 commandId 同路重入 -> 409
        val rReentry = engine.postPump(1, "start", commandId = "cmd-xyz", ttlSec = 30)
        assertEquals(409, rReentry.httpCode)
        assertFalse(rReentry.ok)

        // 4. stop_all 停泵，但不改变 autoMode 或 systemHold
        val rStop = engine.postStopAll()
        assertEquals(200, rStop.httpCode)
        val afterStop = engine.getStatus()!!
        assertEquals(0, afterStop.activePump)
        assertTrue("stop_all 不应永久关闭 autoMode", afterStop.channels[0].autoMode)
        assertFalse("stop_all 不应开启 systemHold", afterStop.systemHold)

        // 5. 推进冷却时间后测试过期命令 ttlSec=0 -> 409
        nowMs += 65_000L
        val rExp = engine.postPump(1, "start", commandId = "cmd-exp", ttlSec = 0)
        assertEquals(409, rExp.httpCode)
        assertFalse(rExp.ok)

        // 6. systemHold 开启后禁止启泵，需明确解除
        engine.postSystemHold(true)
        val rHeld = engine.postPump(1, "start", commandId = "cmd-held", ttlSec = 30)
        assertEquals(409, rHeld.httpCode)
        assertTrue(rHeld.message.contains("停机锁"))
        engine.postSystemHold(false)
        val rAfterRelease = engine.postPump(1, "start", commandId = "cmd-ok-2", ttlSec = 30)
        assertEquals(200, rAfterRelease.httpCode)
    }

    @Test
    fun test09_sandboxEngine_offlineEventSyncAndIdempotency() {
        var nowMs = 1_700_000_000_000L
        val engine = VirtualV4DeviceEngine(clockMs = { nowMs })
        val baselineEvents = engine.getEvents(0L)
        assertNotNull(baselineEvents)
        val maxBefore = baselineEvents!!.maxOf { it.eventId }

        engine.setOfflineSimulated(true)
        assertNull("离线期间 getStatus 必须返回 null", engine.getStatus())
        assertEquals(503, engine.postPump(1, "start", commandId = "cmd-off", ttlSec = 30).httpCode)
        val offEv = engine.simulateOfflineAutoEvent(channelId = 1, actualOnMs = 6000L)

        // 恢复联网后拉取增量事件
        engine.setOfflineSimulated(false)
        val synced = engine.getEvents(maxBefore)
        assertNotNull(synced)
        assertEquals(1, synced!!.size)
        assertEquals(offEv.eventId, synced[0].eventId)

        // 重复用新游标拉取 -> 为空（幂等）
        val syncedAgain = engine.getEvents(offEv.eventId)
        assertTrue(syncedAgain!!.isEmpty())
    }

    @Test
    fun test10_legacyV2StatusJsonBackwardCompatible() {
        val legacyJson = JSONObject()
            .put("uptimeSec", 42)
            .put("batVolt", 3.85)
            .put("batPct", 71)
            .put("batCalFactor", 2.0)
            .put("waterGuardEnabled", false)
            .put("batGuardEnabled", false)
            .put("activePump", 0)
            .put(
                "channels",
                JSONArray().put(
                    JSONObject()
                        .put("id", 1)
                        .put("enabled", true)
                        .put("autoMode", false)
                        .put("raw", 2400)
                        .put("moisturePct", 35)
                        .put("state", "idle")
                        .put("pumping", false)
                )
            )
        val snap = DeviceClient.parseDeviceStatusJson(legacyJson, "WS3-LEGACY-01", 1000L)
        assertEquals("V4", snap.hwVersion)
        assertEquals("V2", snap.fwVersion)
        assertEquals("WS3-LEGACY-01", snap.deviceId)
        assertFalse(snap.systemHold)
        assertFalse(snap.supportsSystemHoldApi)
        assertEquals("batVolt 绝不能二次乘 batCalFactor", 3.85, snap.batVolt, 0.001)
        assertEquals(71, snap.batPct)
    }

    @Test
    fun test11_redactSensitiveStrings() {
        val raw = "POST /api/wechat wxToken=superSecret123&apiToken=abc999"
        val redacted = SafetyRules.redactSensitive(raw)
        assertFalse(redacted.contains("superSecret123"))
        assertFalse(redacted.contains("abc999"))
        assertTrue(redacted.contains("wxToken=***"))
        assertTrue(redacted.contains("apiToken=***"))
    }
}
