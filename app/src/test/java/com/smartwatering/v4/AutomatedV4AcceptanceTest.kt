package com.smartwatering.v4

import com.smartwatering.v4.data.DeviceClient
import com.smartwatering.v4.data.VirtualV4DeviceEngine
import com.smartwatering.v4.domain.ColorUtils
import com.smartwatering.v4.domain.SafetyRules
import com.smartwatering.v4.model.AcceptanceScenario
import com.smartwatering.v4.model.ChannelState
import com.smartwatering.v4.model.Freshness
import com.smartwatering.v4.model.WATER_PRESETS
import com.smartwatering.v4.model.WX_PROVIDER_OPTIONS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * AI 全自动 V4 验收测试套件（替代用户手动沙盒内测）。
 * 覆盖：
 * 1. 全部 8 大 V4 交接验收场景（基于 VirtualV4DeviceEngine）
 * 2. WS2812 调色盘 HSV ↔ HEX 往返精度、8 预设色往返与非法 HEX 容错
 * 3. 简单模式 WATER_PRESETS 参数范围与零 mL 红线
 */
class AutomatedV4AcceptanceTest {

    // ---------------- 1. 全部 8 大 V4 交接验收场景 ----------------

    @Test
    fun scenario01_singleFirstInstallDefault() {
        val engine = VirtualV4DeviceEngine()
        engine.applyScenario(AcceptanceScenario.SINGLE_FIRST_INSTALL)
        val snap = engine.getStatus()!!
        val ch1 = snap.channels.first { it.id == 1 }
        val ch2 = snap.channels.first { it.id == 2 }
        val ch3 = snap.channels.first { it.id == 3 }

        assertTrue(ch1.installed)
        assertTrue(ch1.enabled)
        assertFalse(ch1.autoMode)
        assertFalse(ch2.installed)
        assertFalse(ch2.enabled)
        assertFalse(ch3.installed)
        assertFalse(ch3.enabled)

        assertTrue(SafetyRules.canStartChannel(snap, ch1, Freshness.FRESH).allowed)
        assertFalse(SafetyRules.canStartChannel(snap, ch2, Freshness.FRESH).allowed)
        assertFalse(SafetyRules.canStartChannel(snap, ch3, Freshness.FRESH).allowed)
    }

    @Test
    fun scenario02_threeChannelReadyAndDeepSleepCountdown() {
        var nowMs = 1_700_000_000_000L
        val engine = VirtualV4DeviceEngine(clockMs = { nowMs })
        engine.applyScenario(AcceptanceScenario.THREE_CHANNEL_READY)
        val snap0 = engine.getStatus()!!
        assertTrue(snap0.channels.all { it.installed && it.enabled })
        assertTrue(snap0.deepSleepEnabled)

        val anchor = SafetyRules.updateOnlineAnchor(null, snap0, nowMs)
        val rem0 = SafetyRules.computeOnlineRemainSec(anchor, nowMs)
        assertTrue("在线窗口应大于 0", rem0 > 0)

        nowMs += 30_000L
        val snap1 = engine.getStatus()!!
        val anchor1 = SafetyRules.updateOnlineAnchor(anchor, snap1, nowMs)
        val rem1 = SafetyRules.computeOnlineRemainSec(anchor1, nowMs)
        assertEquals("倒计时应单调递减 30s", rem0 - 30, rem1)
    }

    @Test
    fun scenario03_pausingInterlockBlocksOtherChannels() {
        val engine = VirtualV4DeviceEngine()
        engine.applyScenario(AcceptanceScenario.PAUSE_INTERLOCK)
        val snap = engine.getStatus()!!
        val ch1 = snap.channels.first { it.id == 1 }
        val ch2 = snap.channels.first { it.id == 2 }
        val ch3 = snap.channels.first { it.id == 3 }

        assertEquals(ChannelState.PAUSING, ch1.state)
        assertTrue("V4 间歇期 pumping 仍为 true", ch1.pumping)
        assertFalse("间歇期不是正在出水", SafetyRules.isActuallyDischarging(ch1))
        assertEquals("间歇中", SafetyRules.channelStateLabel(ch1))

        assertFalse(SafetyRules.canStartChannel(snap, ch1, Freshness.FRESH).allowed)
        assertFalse(SafetyRules.canStartChannel(snap, ch2, Freshness.FRESH).allowed)
        assertFalse(SafetyRules.canStartChannel(snap, ch3, Freshness.FRESH).allowed)
        assertEquals(409, engine.postPump(2, "start", "cmd-s3-ch2", ttlSec = 30).httpCode)
    }

    @Test
    fun scenario04_duplicateCommandDedupAndSameChannelReentry409() {
        val engine = VirtualV4DeviceEngine()
        engine.applyScenario(AcceptanceScenario.SINGLE_FIRST_INSTALL)
        val first = engine.postPump(1, "start", commandId = "cmd-accept-dup", ttlSec = 30)
        assertEquals(200, first.httpCode)
        assertFalse(first.deduplicated)

        val dup = engine.postPump(1, "start", commandId = "cmd-accept-dup", ttlSec = 30)
        assertEquals(200, dup.httpCode)
        assertTrue(dup.deduplicated)

        val reentry = engine.postPump(1, "start", commandId = "cmd-accept-reentry", ttlSec = 30)
        assertEquals(409, reentry.httpCode)
        assertFalse(reentry.ok)

        // applyScenario(DUPLICATE_CMD_409) 也应自洽执行成功并返回说明
        val msg = engine.applyScenario(AcceptanceScenario.DUPLICATE_CMD_409)
        assertTrue(msg.contains("dedup=true"))
        assertTrue(msg.contains("409"))
    }

    @Test
    fun scenario05_waterLowLatchProtectionAndDisabledGuardNotNormal() {
        val engine = VirtualV4DeviceEngine()
        engine.applyScenario(AcceptanceScenario.WATER_LOW_LATCH)
        val latched = engine.getStatus()!!
        assertTrue(latched.waterLowLatched)
        assertFalse(SafetyRules.canStartChannel(latched, latched.channels[0], Freshness.FRESH).allowed)
        assertEquals(409, engine.postPump(1, "start", "cmd-s5-blocked").httpCode)

        // 保护未启用时绝不能显“正常”
        engine.postSystemSettings(waterGuardEnabled = false)
        val guardOff = engine.getStatus()!!
        assertEquals("保护未启用", SafetyRules.waterGuardBadgeText(guardOff))
        assertFalse(SafetyRules.waterGuardBadgeText(guardOff).contains("正常"))

        // 重新启用并恢复有水
        engine.postSystemSettings(waterGuardEnabled = true)
        engine.applyScenario(AcceptanceScenario.WATER_LOW_LATCH)
        engine.simulateRecoverWater()
        val recovered = engine.getStatus()!!
        assertFalse(recovered.waterLowLatched)
        assertTrue(SafetyRules.canStartChannel(recovered, recovered.channels[0], Freshness.FRESH).allowed)
    }

    @Test
    fun scenario06_batteryLowLatchProtectionAndRecovery() {
        val engine = VirtualV4DeviceEngine()
        engine.applyScenario(AcceptanceScenario.BATTERY_LOW_LATCH)
        val latched = engine.getStatus()!!
        assertTrue(latched.batLowLatched)
        assertFalse(SafetyRules.canStartChannel(latched, latched.channels[0], Freshness.FRESH).allowed)
        assertEquals(409, engine.postPump(1, "start", "cmd-s6-blocked").httpCode)

        // 未启用低电保护时不显“正常”
        val guardOff = latched.copy(batGuardEnabled = false)
        assertEquals("保护未启用", SafetyRules.batGuardBadgeText(guardOff))
        assertFalse(SafetyRules.batGuardBadgeText(guardOff).contains("正常"))

        engine.simulateRecoverBattery()
        val recovered = engine.getStatus()!!
        assertFalse(recovered.batLowLatched)
        assertTrue(recovered.batVolt > recovered.batLowVolt)
        assertTrue(SafetyRules.canStartChannel(recovered, recovered.channels[0], Freshness.FRESH).allowed)
    }

    @Test
    fun scenario07_offlineRejectAndReconnectIdempotentEventSync() {
        val engine = VirtualV4DeviceEngine()
        val beforeEvents = engine.getEvents(0L)!!
        val beforeMaxId = beforeEvents.maxOf { it.eventId }

        engine.applyScenario(AcceptanceScenario.OFFLINE_SYNC_EVENTS)
        assertNull("离线时 getStatus 应返回 null", engine.getStatus())
        assertEquals(503, engine.postPump(1, "start", "cmd-s7-off").httpCode)

        // 模拟重连
        engine.setOfflineSimulated(false)
        val synced = engine.getEvents(beforeMaxId)
        assertNotNull(synced)
        assertTrue("重连后应补传离线事件", synced!!.isNotEmpty())
        val newestId = synced.maxOf { it.eventId }

        // 用最新游标重复拉取应为空（幂等）
        val secondSync = engine.getEvents(newestId)
        assertNotNull(secondSync)
        assertTrue(secondSync!!.isEmpty())
    }

    @Test
    fun scenario08_expiredCommandAndStopAllVsSystemHold() {
        var nowMs = 1_700_000_000_000L
        val engine = VirtualV4DeviceEngine(clockMs = { nowMs })
        engine.applyScenario(AcceptanceScenario.EXPIRED_CMD_AND_HOLD)
        val heldSnap = engine.getStatus()!!
        assertTrue("场景 8 应开启 systemHold", heldSnap.systemHold)
        assertTrue("autoMode 不应被 systemHold 覆盖为 false", heldSnap.channels[0].autoMode)
        assertEquals(409, engine.postPump(1, "start", "cmd-s8-hold").httpCode)

        // 解除 systemHold 后测试过期命令与 stop_all
        engine.postSystemHold(false)
        assertEquals(409, engine.postPump(1, "start", "cmd-s8-expired", ttlSec = 0).httpCode)
        assertEquals(200, engine.postPump(1, "start", "cmd-s8-ok", ttlSec = 30).httpCode)
        assertEquals(200, engine.postStopAll().httpCode)

        val afterStopAll = engine.getStatus()!!
        assertEquals(0, afterStopAll.activePump)
        assertFalse("stop_all 不应开启 systemHold", afterStopAll.systemHold)
        assertTrue("stop_all 不应关闭 autoMode", afterStopAll.channels[0].autoMode)
    }

    // ---------------- 2. 调色盘颜色工具测试 ----------------

    @Test
    fun colorUtils_allEightPresetsRoundTripExact() {
        assertEquals(8, ColorUtils.LED_PRESETS.size)
        for (preset in ColorUtils.LED_PRESETS) {
            val hsv = ColorUtils.hexToHsv(preset.hex)
            val back = ColorUtils.hsvToHex(hsv[0], hsv[1], hsv[2])
            assertEquals("预设色 ${preset.name} (${preset.hex}) 往返必须一致", preset.hex.uppercase(), back)
        }
    }

    @Test
    fun colorUtils_hsvHexBidirectionalPrecision() {
        val samples = listOf(
            Triple(0f, 1f, 1f) to "#FF0000",
            Triple(120f, 1f, 1f) to "#00FF00",
            Triple(240f, 1f, 1f) to "#0000FF",
            Triple(180f, 1f, 0.5f) to "#008080",
            Triple(0f, 0f, 1f) to "#FFFFFF",
            Triple(0f, 0f, 0f) to "#000000"
        )
        for ((hsv, expectedHex) in samples) {
            val hex = ColorUtils.hsvToHex(hsv.first, hsv.second, hsv.third)
            assertEquals(expectedHex, hex)
            val decoded = ColorUtils.hexToHsv(hex)
            assertEquals("饱和度精度", hsv.second, decoded[1], 0.02f)
            assertEquals("明度精度", hsv.third, decoded[2], 0.02f)
            if (hsv.second > 0.01f) {
                val hueDiff = abs(hsv.first - decoded[0]).let { if (it > 180f) 360f - it else it }
                assertTrue("色相误差过大: $hueDiff", hueDiff <= 1.5f)
            }
        }
    }

    @Test
    fun colorUtils_invalidHexSafeFallback() {
        val invalidInputs = listOf("", "not-a-color", "#12", "#GGGGGG", "1234567")
        val expectedFallback = ColorUtils.hexToHsv("#0F766E")
        for (bad in invalidInputs) {
            assertNull(ColorUtils.parseHexToRgb(bad))
            assertNull(ColorUtils.normalizeHex(bad))
            val hsv = ColorUtils.hexToHsv(bad)
            assertEquals(expectedFallback[0], hsv[0], 0.01f)
            assertEquals(expectedFallback[1], hsv[1], 0.01f)
            assertEquals(expectedFallback[2], hsv[2], 0.01f)
        }
        // 支持无 # 前缀与小写归一化
        assertEquals("#00FF40", ColorUtils.normalizeHex("00ff40"))
    }

    // ---------------- 3. 简单模式 WATER_PRESETS 合法性测试 ----------------

    @Test
    fun simpleWaterPresets_withinV4LimitsAndNoMl() {
        assertEquals(3, WATER_PRESETS.size)
        for (preset in WATER_PRESETS) {
            assertTrue("${preset.id} pulseOnSec 必须在 0.5..30", preset.pulseOnSec in 0.5..30.0)
            assertTrue("${preset.id} pulsePauseSec 必须在 1..60", preset.pulsePauseSec in 1..60)
            assertTrue("${preset.id} pulseCount 必须在 1..20", preset.pulseCount in 1..20)
            assertTrue("${preset.id} cooldownSec 必须在 10..3600", preset.cooldownSec in 10..3600)
            assertFalse("${preset.title} 严禁包含 mL", preset.title.contains("mL", ignoreCase = true))
            assertFalse("${preset.subtitle} 严禁包含 mL", preset.subtitle.contains("mL", ignoreCase = true))

            val summary = SafetyRules.computeCycleSummary(
                preset.pulseOnSec,
                preset.pulsePauseSec,
                preset.pulseCount
            )
            assertTrue(summary.totalOnSec > 0.0)
            assertTrue(summary.totalDurationSec >= summary.totalOnSec)
        }
    }

    // ---------------- 4. 响应文案格式化（严禁透出原始 JSON） ----------------

    @Test
    fun extractHumanMessage_neverLeaksRawJson() {
        val rawStopOk = """{"ok":true,"deduplicated":false,"commandId":"stop-bbd6d92bb775"}"""
        val msgOk = DeviceClient.extractHumanMessage(
            body = rawStopOk,
            success = true,
            httpCode = 200,
            okFallback = "已发送停止指令",
            errFallback = "停止失败"
        )
        assertEquals("已发送停止指令", msgOk)
        assertFalse(msgOk.contains("{"))
        assertFalse(msgOk.contains("commandId"))

        val rawDedup = """{"ok":true,"deduplicated":true,"commandId":"cmd-abc123"}"""
        val msgDedup = DeviceClient.extractHumanMessage(
            body = rawDedup,
            success = true,
            httpCode = 200,
            okFallback = "已启动浇水",
            errFallback = "启动失败"
        )
        assertEquals("重复指令已忽略", msgDedup)
        assertFalse(msgDedup.contains("{"))

        val rawErrWithMsg = """{"ok":false,"msg":"通道未启用，禁止启动水泵"}"""
        assertEquals(
            "通道未启用，禁止启动水泵",
            DeviceClient.extractHumanMessage(rawErrWithMsg, false, 409, "成功", "失败")
        )

        val rawErrNoMsg = """{"ok":false,"code":409}"""
        val msgErr = DeviceClient.extractHumanMessage(rawErrNoMsg, false, 409, "成功", "启动被拒绝")
        assertEquals("启动被拒绝 (HTTP 409)", msgErr)
        assertFalse(msgErr.contains("{"))
    }

    // ---------------- 5. 微信平台 ID 映射契约测试 ----------------

    @Test
    fun wxProviderMappingMatchesFirmwareContract() {
        val map = WX_PROVIDER_OPTIONS.toMap()
        assertEquals(3, map.size)
        assertEquals("关闭", map[0])
        assertEquals("PushPlus", map[1])
        assertEquals("Server酱", map[2])
    }
}
