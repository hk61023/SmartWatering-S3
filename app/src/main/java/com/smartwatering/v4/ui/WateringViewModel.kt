package com.smartwatering.v4.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartwatering.v4.data.AppDatabase
import com.smartwatering.v4.data.DeviceClient
import com.smartwatering.v4.data.LanDiscoveryScanner
import com.smartwatering.v4.domain.SafetyRules
import com.smartwatering.v4.model.AcceptanceScenario
import com.smartwatering.v4.model.AutoSyncState
import com.smartwatering.v4.model.ChannelSnapshot
import com.smartwatering.v4.model.CmdStatus
import com.smartwatering.v4.model.CommandAudit
import com.smartwatering.v4.model.ConnectionMode
import com.smartwatering.v4.model.DeviceProfile
import com.smartwatering.v4.model.DeviceSnapshot
import com.smartwatering.v4.model.DiscoveredDevice
import com.smartwatering.v4.model.Freshness
import com.smartwatering.v4.model.OnlineCountdownAnchor
import com.smartwatering.v4.model.StartGuardResult
import com.smartwatering.v4.model.TelemetrySample
import com.smartwatering.v4.model.UiMode
import com.smartwatering.v4.model.V4HardwareSpec
import com.smartwatering.v4.model.WateringEvent
import com.smartwatering.v4.model.WifiScanNetwork
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.sin

data class MainUiState(
    val uiMode: UiMode = UiMode.SIMPLE,
    val devices: List<DeviceProfile> = emptyList(),
    val activeDevice: DeviceProfile? = null,
    val snapshot: DeviceSnapshot? = null,
    val freshness: Freshness = Freshness.OFFLINE,
    val onlineRemainDisplaySec: Int = 0,
    val localSystemHoldFallback: Boolean = false,
    val isRefreshing: Boolean = false,
    val lastError: String? = null,
    val sandboxOfflineSimulated: Boolean = false,
    val activeScenario: AcceptanceScenario = AcceptanceScenario.SINGLE_FIRST_INSTALL,
    val scenarioHint: String = "",
    val recentCommands: List<CommandAudit> = emptyList(),
    val events: List<WateringEvent> = emptyList(),
    val historyChannelFilter: Int = 1, // 1..3 湿度, 0 电池电压
    val historyHoursFilter: Int = 6,
    val historySamples: List<TelemetrySample> = emptyList(),
    val batterySamples: List<TelemetrySample> = emptyList(),
    val editingChannelId: Int? = null,
    val isChannelDirty: Boolean = false,
    val autoPushOnSync: Boolean = true,
    val autoSyncState: AutoSyncState = AutoSyncState(),
    val onlineAutoExtendedBannerUntilMs: Long = 0L,
    val tickerNowMs: Long = System.currentTimeMillis(),
    val isDiscoveringLan: Boolean = false,
    val discoveryProgress: Pair<Int, Int> = 0 to 0,
    val discoveredDevices: List<DiscoveredDevice> = emptyList(),
    val manualProbeResult: DiscoveredDevice? = null,
    val manualProbeError: String? = null,
    val isProbingManualIp: Boolean = false,
    val apStatusReady: Boolean = false,
    val apDeviceInfo: DiscoveredDevice? = null,
    val apScannedNetworks: List<WifiScanNetwork> = emptyList(),
    val apWifiScanNotSupported: Boolean = false,
    val isApWorking: Boolean = false,
    val apStatusMessage: String? = null
)

class WateringViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase(application)
    private val client = DeviceClient()
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        MainUiState(
            uiMode = loadSavedUiMode(),
            autoPushOnSync = loadAutoPushOnSync()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toast = _toast.asSharedFlow()

    // 仅内存持有 API Token，避免明文落盘到 SQLite
    private val sessionApiTokens = mutableMapOf<String, String>()
    private var onlineAnchor: OnlineCountdownAnchor? = null
    private var pollingJob: Job? = null
    private var tickerJob: Job? = null
    private var discoveryJob: Job? = null
    private var lastSampleSavedMs: Long = 0L
    private var lastSilentExtendMs: Long = 0L
    private var isSyncRunning: Boolean = false

    init {
        bootstrapDevices()
        startTickerLoop()
        startPollingLoop()
    }

    private fun loadSavedUiMode(): UiMode {
        val raw = prefs.getString(KEY_UI_MODE, UiMode.SIMPLE.name)
        return runCatching { UiMode.valueOf(raw ?: UiMode.SIMPLE.name) }.getOrDefault(UiMode.SIMPLE)
    }

    private fun loadAutoPushOnSync(): Boolean = prefs.getBoolean(KEY_AUTO_PUSH_ON_SYNC, true)

    fun setAutoPushOnSync(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_PUSH_ON_SYNC, enabled).apply()
        _uiState.update { it.copy(autoPushOnSync = enabled) }
        _toast.tryEmit(if (enabled) "已开启连上自动推送同步汇总" else "已关闭自动推送（仍会自动同步记录到 App）")
    }

    fun setUiMode(mode: UiMode) {
        prefs.edit().putString(KEY_UI_MODE, mode.name).apply()
        _uiState.update { it.copy(uiMode = mode) }
    }

    private fun bootstrapDevices() {
        var list = db.listDevices()
        val currentActive = list.firstOrNull { it.isActive } ?: list.firstOrNull()
        val onlySandboxLeft = list.size == 1 &&
            currentActive?.mode == ConnectionMode.SANDBOX &&
            currentActive.deviceId == client.sandbox.deviceId

        if (list.isEmpty() || onlySandboxLeft) {
            if (onlySandboxLeft && currentActive != null) {
                db.deleteDevice(currentActive.deviceId)
            }
            val realDefault = DeviceProfile(
                deviceId = DEFAULT_DEVICE_ID,
                name = DEFAULT_DEVICE_NAME,
                mode = ConnectionMode.DIRECT_LAN,
                lanBaseUrl = DEFAULT_LAN_URL,
                backendBaseUrl = DEFAULT_BACKEND_URL,
                hwVersion = V4HardwareSpec.HW_VERSION,
                fwVersion = DEFAULT_FW_VERSION,
                isActive = true,
                pollIntervalSec = 3
            )
            db.upsertDevice(realDefault)
            db.ensureDefaultChannelMeta(realDefault.deviceId)
            list = db.listDevices()
        }
        val active = list.firstOrNull { it.isActive } ?: list.first()
        db.ensureDefaultChannelMeta(active.deviceId)
        _uiState.update {
            it.copy(
                devices = list,
                activeDevice = attachSessionToken(active),
                activeScenario = client.sandbox.getActiveScenario(),
                scenarioHint = client.sandbox.getScenarioHint(),
                sandboxOfflineSimulated = client.sandbox.isOfflineSimulated(),
                recentCommands = db.listRecentCommands(active.deviceId, 50),
                events = db.queryEvents(active.deviceId, null, 0L)
            )
        }
        refreshHistoryData()
        viewModelScope.launch { refreshOnce(syncEvents = true) }
    }

    companion object {
        private const val PREFS_NAME = "waters3_prefs"
        private const val KEY_UI_MODE = "ui_mode"
        private const val KEY_AUTO_PUSH_ON_SYNC = "auto_push_on_sync"
        private const val KEY_TELEMETRY_CURSOR_PREFIX = "telemetry_cursor_"
        private const val KEY_LAST_PUSHED_EVENT_PREFIX = "last_pushed_event_"
        private const val KEY_LAST_PUSH_MS_PREFIX = "last_push_ms_"
        private const val AP_DEFAULT_URL = "http://192.168.4.1"
        const val DEFAULT_DEVICE_ID = "WS3-84C7BB525E04"
        const val DEFAULT_DEVICE_NAME = "我的智能浇花器"
        const val DEFAULT_LAN_URL = "http://192.168.31.188"
        const val DEFAULT_BACKEND_URL = "http://192.168.31.100:8090"
        const val DEFAULT_FW_VERSION = "V2.4"
    }

    private fun attachSessionToken(profile: DeviceProfile): DeviceProfile =
        profile.copy(apiToken = sessionApiTokens[profile.deviceId].orEmpty())

    private fun seedSandboxHistoryIfEmpty(deviceId: String) {
        val existing = db.queryTelemetry(deviceId, 1, 0L, 5)
        if (existing.isNotEmpty()) return
        val now = System.currentTimeMillis()
        val samples = mutableListOf<TelemetrySample>()
        // 生成最近 6 小时每 10 分钟一个点（含一段模拟离线留白）
        for (i in 36 downTo 0) {
            val ts = now - i * 10 * 60_000L
            val isGap = i in 14..17 // 模拟休眠/离线断点留白
            val ch1 = if (isGap) null else (32 + (sin(i * 0.45) * 9).toInt() + if (i < 10) 10 else 0).coerceIn(10, 88)
            val bat = if (isGap) null else (4.05 - (36 - i) * 0.003).coerceIn(3.1, 4.2)
            samples.add(
                TelemetrySample(
                    deviceId = deviceId,
                    channelId = 1,
                    epochMs = ts,
                    raw = if (ch1 != null) 3000 - ch1 * 17 else 0,
                    moisturePct = ch1,
                    batVolt = null,
                    isOnline = !isGap
                )
            )
            samples.add(
                TelemetrySample(
                    deviceId = deviceId,
                    channelId = 0,
                    epochMs = ts,
                    raw = 0,
                    moisturePct = null,
                    batVolt = bat,
                    isOnline = !isGap
                )
            )
        }
        db.insertTelemetrySamples(samples)
    }

    // ---------------- 定时轮询与 1s 单调倒计时 ----------------

    private fun startTickerLoop() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val now = System.currentTimeMillis()
                _uiState.update { state ->
                    val snap = state.snapshot
                    val remSec = SafetyRules.computeOnlineRemainSec(onlineAnchor, now)
                    val fresh = if (snap == null) {
                        Freshness.OFFLINE
                    } else {
                        SafetyRules.computeFreshness(
                            lastSuccessEpochMs = snap.lastSuccessEpochMs,
                            nowEpochMs = now,
                            deepSleepEnabled = snap.deepSleepEnabled,
                            sleepIntervalMin = snap.sleepIntervalMin,
                            lastOnlineRemainSec = remSec
                        )
                    }
                    state.copy(
                        freshness = fresh,
                        onlineRemainDisplaySec = remSec,
                        tickerNowMs = now
                    )
                }
            }
        }
    }

    private fun startPollingLoop() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (isActive) {
                val intervalSec = (_uiState.value.activeDevice?.pollIntervalSec ?: 3).coerceIn(2, 60)
                delay(intervalSec * 1000L)
                refreshOnce(syncEvents = false)
            }
        }
    }

    fun manualRefresh() {
        notifyUserOperation(deviceAlreadyTouched = false)
        viewModelScope.launch {
            refreshOnce(syncEvents = true)
            _toast.tryEmit("已刷新状态并检查未同步记录")
        }
    }

    fun manualSyncAndCheckPush() {
        notifyUserOperation(deviceAlreadyTouched = false)
        viewModelScope.launch {
            refreshOnce(syncEvents = true, forceSyncCheck = true)
        }
    }

    /**
     * 用户主动操作时自动续期深睡在线窗口（严禁在周期轮询中调用）。
     * - deviceAlreadyTouched = true：已通过写接口/业务请求触碰 ESP32，本地立即重置单调锚点；
     * - deviceAlreadyTouched = false：交互触发但未发写请求，节流 15s 静默调用 extend_online。
     */
    fun notifyUserOperation(deviceAlreadyTouched: Boolean) {
        val st = _uiState.value
        val snap = st.snapshot ?: return
        val profile = st.activeDevice ?: return
        if (!snap.deepSleepEnabled || st.freshness != Freshness.FRESH) return
        val now = System.currentTimeMillis()
        val fullRemain = snap.onlineWindowMin.coerceIn(1, 30) * 60
        if (deviceAlreadyTouched) {
            onlineAnchor = SafetyRules.updateOnlineAnchor(
                previous = onlineAnchor,
                snapshot = snap.copy(onlineRemainSec = fullRemain),
                nowWallMs = now,
                forceReset = true
            )
            _uiState.update {
                it.copy(
                    onlineRemainDisplaySec = fullRemain,
                    onlineAutoExtendedBannerUntilMs = now + 3000L
                )
            }
            return
        }
        if (now - lastSilentExtendMs < 15_000L) return
        lastSilentExtendMs = now
        viewModelScope.launch {
            val res = client.extendOnline(profile)
            if (res.ok) {
                val t = System.currentTimeMillis()
                onlineAnchor = SafetyRules.updateOnlineAnchor(
                    previous = onlineAnchor,
                    snapshot = snap.copy(onlineRemainSec = fullRemain),
                    nowWallMs = t,
                    forceReset = true
                )
                _uiState.update {
                    it.copy(
                        onlineRemainDisplaySec = fullRemain,
                        onlineAutoExtendedBannerUntilMs = t + 3000L
                    )
                }
            }
        }
    }

    private suspend fun refreshOnce(syncEvents: Boolean, forceSyncCheck: Boolean = false) {
        val profile = _uiState.value.activeDevice ?: return
        val wasFresh = _uiState.value.freshness == Freshness.FRESH
        _uiState.update { it.copy(isRefreshing = true) }

        val res = client.fetchStatus(profile)
        val now = System.currentTimeMillis()

        if (res.ok && res.data != null) {
            val rawSnap = res.data
            // 合并本地 channels_meta（customName 与 installed 严格与设备 enabled/autoMode 分离）
            val meta = db.getChannelsMeta(profile.deviceId)
            val mergedChannels = rawSnap.channels
                .sortedBy { it.id }
                .map { ch ->
                    val localMeta = meta[ch.id]
                    val mergedInstalled = if (profile.mode == ConnectionMode.SANDBOX) ch.installed else (localMeta?.second ?: (ch.id == 1))
                    val mergedName = if (profile.mode == ConnectionMode.SANDBOX) ch.customName else (localMeta?.first ?: ch.customName)
                    ch.copy(installed = mergedInstalled, customName = mergedName)
                }
            val mergedSnap = rawSnap.copy(
                deviceId = profile.deviceId,
                lastSuccessEpochMs = now,
                channels = mergedChannels
            )

            // 仅在重启/显著增大/手动续期时更新锚点；普通轮询绝不重置倒计时
            onlineAnchor = SafetyRules.updateOnlineAnchor(onlineAnchor, mergedSnap, now, forceReset = false)
            val remSec = SafetyRules.computeOnlineRemainSec(onlineAnchor, now)
            val fresh = SafetyRules.computeFreshness(now, now, mergedSnap.deepSleepEnabled, mergedSnap.sleepIntervalMin, remSec)

            // 更新设备表版本信息
            db.updateDeviceVersionsAndSeen(profile.deviceId, mergedSnap.hwVersion, mergedSnap.fwVersion, now)

            val justConnected = !wasFresh
            // 上线首帧立即保存一次快照，否则按 15s 节流
            if (justConnected || now - lastSampleSavedMs >= 15_000L) {
                saveTelemetrySnapshot(mergedSnap, now, isOnline = true)
                lastSampleSavedMs = now
            }

            _uiState.update { state ->
                state.copy(
                    snapshot = mergedSnap,
                    freshness = fresh,
                    onlineRemainDisplaySec = remSec,
                    tickerNowMs = now,
                    isRefreshing = false,
                    lastError = null,
                    sandboxOfflineSimulated = client.sandbox.isOfflineSimulated(),
                    devices = db.listDevices(),
                    recentCommands = db.listRecentCommands(profile.deviceId, 50)
                )
            }

            // 刚连上设备、手动触发、或检测到新事件时执行自动同步与未推送检查
            val maxLocalEv = db.getMaxEventId(profile.deviceId)
            if (justConnected || forceSyncCheck || syncEvents || (mergedSnap.supportsEventsApi && mergedSnap.latestEventId > maxLocalEv)) {
                performAutoSync(profile, mergedSnap, now, triggeredByConnect = justConnected || forceSyncCheck)
            }
        } else {
            // 离线时严禁把最后已知 state 改写为 idle！
            val prevSnap = res.data ?: _uiState.value.snapshot
            val remSec = SafetyRules.computeOnlineRemainSec(onlineAnchor, now)
            val fresh = if (prevSnap != null) {
                SafetyRules.computeFreshness(
                    lastSuccessEpochMs = prevSnap.lastSuccessEpochMs,
                    nowEpochMs = now,
                    deepSleepEnabled = prevSnap.deepSleepEnabled,
                    sleepIntervalMin = prevSnap.sleepIntervalMin,
                    lastOnlineRemainSec = remSec
                )
            } else Freshness.OFFLINE

            _uiState.update { state ->
                state.copy(
                    snapshot = prevSnap,
                    freshness = fresh,
                    onlineRemainDisplaySec = remSec,
                    isRefreshing = false,
                    lastError = res.message,
                    sandboxOfflineSimulated = client.sandbox.isOfflineSimulated()
                )
            }
        }
    }

    private fun saveTelemetrySnapshot(snap: DeviceSnapshot, nowMs: Long, isOnline: Boolean) {
        val batch = mutableListOf<TelemetrySample>()
        for (ch in snap.channels) {
            batch.add(
                TelemetrySample(
                    deviceId = snap.deviceId,
                    channelId = ch.id,
                    epochMs = nowMs,
                    raw = ch.raw,
                    moisturePct = if (isOnline) ch.moisturePct else null,
                    batVolt = null,
                    isOnline = isOnline
                )
            )
        }
        batch.add(
            TelemetrySample(
                deviceId = snap.deviceId,
                channelId = 0,
                epochMs = nowMs,
                raw = 0,
                moisturePct = null,
                batVolt = if (isOnline) snap.batVolt else null,
                isOnline = isOnline
            )
        )
        db.insertTelemetrySamples(batch)
        refreshHistoryData()
    }

    private suspend fun performAutoSync(
        profile: DeviceProfile,
        snap: DeviceSnapshot,
        nowMs: Long,
        triggeredByConnect: Boolean
    ) {
        if (isSyncRunning) return
        isSyncRunning = true
        _uiState.update { it.copy(autoSyncState = it.autoSyncState.copy(isSyncing = true)) }
        try {
            val maxLocalEv = db.getMaxEventId(profile.deviceId)
            var syncedEvents = 0
            if (snap.supportsEventsApi) {
                val evRes = client.fetchEvents(profile, maxLocalEv)
                if (evRes.ok && evRes.data != null) {
                    syncedEvents = db.insertEventsIdempotent(evRes.data)
                    val allEvents = db.queryEvents(profile.deviceId, null, 0L)
                    _uiState.update { it.copy(events = allEvents) }
                } else if (evRes.notSupported) {
                    _uiState.update { st ->
                        st.copy(snapshot = st.snapshot?.copy(supportsEventsApi = false))
                    }
                }
            }

            var syncedTelemetry = 0
            if (snap.supportsTelemetryApi && profile.mode == ConnectionMode.DIRECT_LAN) {
                val cursorKey = "$KEY_TELEMETRY_CURSOR_PREFIX${profile.deviceId}"
                val lastCursor = prefs.getLong(cursorKey, 0L)
                val telRes = client.fetchTelemetry(profile, lastCursor)
                if (telRes.ok && telRes.data != null) {
                    val (latestId, samples) = telRes.data
                    if (samples.isNotEmpty()) {
                        db.insertTelemetrySamples(samples)
                        syncedTelemetry = samples.size
                        refreshHistoryData()
                    }
                    if (latestId > lastCursor) {
                        prefs.edit().putLong(cursorKey, latestId).apply()
                    }
                } else if (telRes.notSupported) {
                    _uiState.update { st ->
                        st.copy(snapshot = st.snapshot?.copy(supportsTelemetryApi = false))
                    }
                }
            }

            // 检查未推送记录并按策略自动推送同步汇总
            val lastPushedKey = "$KEY_LAST_PUSHED_EVENT_PREFIX${profile.deviceId}"
            val lastPushMsKey = "$KEY_LAST_PUSH_MS_PREFIX${profile.deviceId}"
            val lastPushedEventId = prefs.getLong(lastPushedKey, 0L)
            var lastPushMs = prefs.getLong(lastPushMsKey, 0L)
            val unpushedEvents = db.queryEvents(profile.deviceId, null, 0L)
                .filter { it.eventId > lastPushedEventId }
            val hasNewUnpushed = unpushedEvents.isNotEmpty()
            var pushNote = ""

            val shouldPush = SafetyRules.shouldAutoPushSync(
                enabled = _uiState.value.autoPushOnSync,
                wxProvider = snap.wxProvider,
                wxHasToken = snap.wxHasToken,
                hasNewEvents = hasNewUnpushed,
                lastPushEpochMs = lastPushMs,
                nowEpochMs = nowMs
            )

            if (shouldPush && (triggeredByConnect || hasNewUnpushed)) {
                val totalOnSec = unpushedEvents.sumOf { it.actualOnMs } / 1000.0
                val installedChs = snap.channels.filter { it.installed }.sortedBy { it.id }
                val title = if (hasNewUnpushed) {
                    "浇花同步汇总：新增 ${unpushedEvents.size} 条浇水记录"
                } else {
                    "浇花同步监测报告"
                }
                val content = buildString {
                    if (hasNewUnpushed) {
                        append("未推送浇水记录：${unpushedEvents.size} 条，累计通电 ${SafetyRules.formatDurationSec(totalOnSec)}\n")
                    } else {
                        append("设备已上线同步，当前无新增浇水记录\n")
                    }
                    installedChs.forEach { ch ->
                        append("${ch.customName}: ${ch.moisturePct}%\n")
                    }
                    append("电池电压: ${String.format("%.2f", snap.batVolt)}V (${snap.batPct}%)")
                }
                val pushRes = client.pushSyncSummary(
                    profile = profile,
                    title = title,
                    content = content,
                    eventIds = unpushedEvents.map { it.eventId }
                )
                if (pushRes.ok) {
                    val newMaxEv = unpushedEvents.maxOfOrNull { it.eventId } ?: lastPushedEventId
                    lastPushMs = nowMs
                    prefs.edit()
                        .putLong(lastPushedKey, maxOf(lastPushedEventId, newMaxEv))
                        .putLong(lastPushMsKey, nowMs)
                        .apply()
                    pushNote = "已自动推送同步汇总"
                } else if (pushRes.notSupported) {
                    pushNote = "已同步至 App（固件暂未支持自动推送汇总）"
                } else {
                    pushNote = pushRes.message
                }
            }

            val summary = buildString {
                val parts = mutableListOf<String>()
                if (syncedEvents > 0) parts.add("新记录 $syncedEvents 条")
                if (syncedTelemetry > 0) parts.add("监测点 $syncedTelemetry 条")
                if (parts.isEmpty()) parts.add("记录已是最新")
                append(parts.joinToString(" · "))
                if (pushNote.isNotEmpty()) append(" · $pushNote")
            }

            _uiState.update {
                it.copy(
                    autoSyncState = AutoSyncState(
                        isSyncing = false,
                        lastSyncEpochMs = nowMs,
                        lastSyncedEvents = syncedEvents,
                        lastSyncedTelemetry = syncedTelemetry,
                        lastPushEpochMs = lastPushMs,
                        lastSummary = summary
                    )
                )
            }
            if (triggeredByConnect || syncedEvents > 0 || syncedTelemetry > 0) {
                _toast.tryEmit("自动同步：$summary")
            }
        } finally {
            isSyncRunning = false
            _uiState.update { it.copy(autoSyncState = it.autoSyncState.copy(isSyncing = false)) }
        }
    }

    // ---------------- 安全判定辅助 ----------------

    fun evaluateCanStart(channel: ChannelSnapshot): StartGuardResult {
        val st = _uiState.value
        return SafetyRules.canStartChannel(
            snapshot = st.snapshot,
            channel = channel,
            freshness = st.freshness,
            recentCommands = st.recentCommands,
            localSystemHold = st.localSystemHoldFallback
        )
    }

    // ---------------- 水泵启停、急停与持久停机锁 ----------------

    fun startChannel(channelId: Int) {
        val profile = _uiState.value.activeDevice ?: return
        val snap = _uiState.value.snapshot
        val ch = snap?.channels?.firstOrNull { it.id == channelId }
        val cmdId = "cmd-${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val now = System.currentTimeMillis()

        // 离线点击 start：立即记 CANCELLED_OFFLINE，严禁入队补发！
        if (_uiState.value.freshness != Freshness.FRESH) {
            val audit = CommandAudit(
                commandId = cmdId,
                deviceId = profile.deviceId,
                channelId = channelId,
                action = "start",
                status = CmdStatus.CANCELLED_OFFLINE,
                httpCode = null,
                summary = "设备非实时在线（${_uiState.value.freshness.label}），启泵已取消且绝不入队补发",
                createdEpochMs = now,
                updatedEpochMs = now,
                ttlSec = 30
            )
            db.upsertCommandAudit(audit)
            _uiState.update { it.copy(recentCommands = db.listRecentCommands(profile.deviceId, 50)) }
            _toast.tryEmit("设备离线，启泵已取消（不补发）")
            return
        }

        val guard = evaluateCanStart(ch ?: return)
        if (!guard.allowed) {
            _toast.tryEmit("已阻断：${guard.primaryReason}")
            return
        }

        viewModelScope.launch {
            val inFlight = CommandAudit(
                commandId = cmdId,
                deviceId = profile.deviceId,
                channelId = channelId,
                action = "start",
                status = CmdStatus.IN_FLIGHT,
                httpCode = null,
                summary = "请求启动 CH$channelId",
                createdEpochMs = now,
                updatedEpochMs = now,
                ttlSec = 30
            )
            db.upsertCommandAudit(inFlight)
            _uiState.update { it.copy(recentCommands = db.listRecentCommands(profile.deviceId, 50)) }

            val res = client.controlPump(profile, channelId, "start", cmdId, ttlSec = 30)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            val finishMs = System.currentTimeMillis()
            val finalStatus = when {
                res.timedOut -> CmdStatus.UNCONFIRMED
                res.deduplicated -> CmdStatus.DEDUPLICATED
                res.ok -> CmdStatus.ACKED
                res.message.contains("过期") -> CmdStatus.EXPIRED
                else -> CmdStatus.REJECTED
            }
            val chName = ch.customName.ifBlank { ChannelSnapshot.defaultName(channelId) }
            val finalSummary = when {
                res.timedOut -> "请求超时转 UNCONFIRMED，已自动触发状态复核（严禁重发 start）"
                res.deduplicated -> "重复启动指令已忽略（未重复浇水）"
                res.ok -> "已启动「$chName」间歇浇水"
                else -> res.message
            }
            db.upsertCommandAudit(
                inFlight.copy(
                    status = finalStatus,
                    httpCode = res.httpCode,
                    summary = finalSummary,
                    updatedEpochMs = finishMs
                )
            )
            _uiState.update { it.copy(recentCommands = db.listRecentCommands(profile.deviceId, 50)) }
            _toast.tryEmit(finalSummary)
            // 超时或成功后都先查 /api/status 复核，绝不盲重试 start
            refreshOnce(syncEvents = true)
        }
    }

    /** stop 绕过在途锁，始终可用 */
    fun stopChannel(channelId: Int) {
        val profile = _uiState.value.activeDevice ?: return
        val ch = _uiState.value.snapshot?.channels?.firstOrNull { it.id == channelId }
        val chName = ch?.customName?.ifBlank { ChannelSnapshot.defaultName(channelId) }
            ?: ChannelSnapshot.defaultName(channelId)
        val wasBusy = ch?.isBusy == true
        val cmdId = "stop-${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            val res = client.controlPump(profile, channelId, "stop", cmdId, ttlSec = 15)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            val displayMsg = when {
                res.timedOut -> "停止指令超时，请刷新确认「$chName」状态"
                res.ok && wasBusy -> "已停止「$chName」浇水"
                res.ok -> "「$chName」当前处于待机，已发送停泵确认"
                else -> res.message
            }
            db.upsertCommandAudit(
                CommandAudit(
                    commandId = cmdId,
                    deviceId = profile.deviceId,
                    channelId = channelId,
                    action = "stop",
                    status = if (res.timedOut) CmdStatus.UNCONFIRMED else if (res.ok) CmdStatus.ACKED else CmdStatus.REJECTED,
                    httpCode = res.httpCode,
                    summary = displayMsg,
                    createdEpochMs = now,
                    updatedEpochMs = System.currentTimeMillis(),
                    ttlSec = 15
                )
            )
            _uiState.update { it.copy(recentCommands = db.listRecentCommands(profile.deviceId, 50)) }
            _toast.tryEmit(displayMsg)
            refreshOnce(syncEvents = true)
        }
    }

    /** stop_all 始终可用 */
    fun stopAll() {
        val profile = _uiState.value.activeDevice ?: return
        val cmdId = "halt-${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            val res = client.stopAll(profile)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            db.upsertCommandAudit(
                CommandAudit(
                    commandId = cmdId,
                    deviceId = profile.deviceId,
                    channelId = 0,
                    action = "stop_all",
                    status = if (res.timedOut) CmdStatus.UNCONFIRMED else if (res.ok) CmdStatus.ACKED else CmdStatus.REJECTED,
                    httpCode = res.httpCode,
                    summary = res.message,
                    createdEpochMs = now,
                    updatedEpochMs = System.currentTimeMillis()
                )
            )
            _uiState.update { it.copy(recentCommands = db.listRecentCommands(profile.deviceId, 50)) }
            _toast.tryEmit(res.message)
            refreshOnce(syncEvents = true)
        }
    }

    /** 持久停机锁（旧固件 404 时优雅降级为本地锁并强提示） */
    fun toggleSystemHold(enable: Boolean) {
        val profile = _uiState.value.activeDevice ?: return
        val cmdId = "hold-${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            val res = client.setSystemHold(profile, enable)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            if (res.notSupported) {
                _uiState.update { it.copy(localSystemHoldFallback = enable) }
            } else if (res.ok) {
                _uiState.update { it.copy(localSystemHoldFallback = false) }
            }
            db.upsertCommandAudit(
                CommandAudit(
                    commandId = cmdId,
                    deviceId = profile.deviceId,
                    channelId = 0,
                    action = if (enable) "system_hold_on" else "system_hold_off",
                    status = if (res.ok || res.notSupported) CmdStatus.ACKED else if (res.timedOut) CmdStatus.UNCONFIRMED else CmdStatus.REJECTED,
                    httpCode = res.httpCode,
                    summary = res.message,
                    createdEpochMs = now,
                    updatedEpochMs = System.currentTimeMillis()
                )
            )
            _uiState.update { it.copy(recentCommands = db.listRecentCommands(profile.deviceId, 50)) }
            _toast.tryEmit(res.message)
            refreshOnce(syncEvents = false)
        }
    }

    /** 对 UNCONFIRMED 命令执行状态复核（仅 GET /api/status，绝不重发 start） */
    fun verifyUnconfirmedCommand(cmd: CommandAudit) {
        val profile = _uiState.value.activeDevice ?: return
        viewModelScope.launch {
            val res = client.fetchStatus(profile)
            if (res.ok && res.data != null) {
                val snap = res.data
                val chBusy = cmd.channelId in 1..3 && snap.channels.any { it.id == cmd.channelId && it.isBusy }
                val note = if (cmd.action == "start") {
                    if (chBusy) "状态复核：CH${cmd.channelId} 当前正在运行/间歇（已生效）"
                    else "状态复核：CH${cmd.channelId} 当前待机（未运行或已结束）"
                } else {
                    "状态复核：activePump=${snap.activePump}"
                }
                db.upsertCommandAudit(
                    cmd.copy(
                        status = CmdStatus.ACKED,
                        summary = "${cmd.summary} | $note",
                        updatedEpochMs = System.currentTimeMillis()
                    )
                )
                _toast.tryEmit(note)
                refreshOnce(syncEvents = true)
            } else {
                _toast.tryEmit("复核失败：设备仍不可达，保持未确认")
            }
        }
    }

    // ---------------- 通道配置 Sheet & 校准 ----------------

    fun openChannelSheet(channelId: Int) {
        notifyUserOperation(deviceAlreadyTouched = false)
        _uiState.update { it.copy(editingChannelId = channelId, isChannelDirty = false) }
    }

    fun closeChannelSheet() {
        _uiState.update { it.copy(editingChannelId = null, isChannelDirty = false) }
    }

    fun markChannelDirty(dirty: Boolean) {
        _uiState.update { it.copy(isChannelDirty = dirty) }
    }

    fun saveChannelConfig(
        channelId: Int,
        customName: String,
        installed: Boolean,
        enabled: Boolean,
        autoMode: Boolean,
        thresholdPct: Int,
        pulseOnSec: Double,
        pulsePauseSec: Int,
        pulseCount: Int,
        cooldownSec: Int
    ) {
        val profile = _uiState.value.activeDevice ?: return
        val effectiveEnabled = if (!installed) false else enabled
        val effectiveAuto = if (!effectiveEnabled) false else autoMode
        viewModelScope.launch {
            // 先写本地元信息（installed & customName 归本地/后台管理，不依赖固件）
            db.upsertChannelMeta(profile.deviceId, channelId, customName.ifBlank { ChannelSnapshot.defaultName(channelId) }, installed)
            val res = client.updateChannel(
                profile = profile,
                channelId = channelId,
                customName = customName.ifBlank { ChannelSnapshot.defaultName(channelId) },
                installed = installed,
                enabled = effectiveEnabled,
                autoMode = effectiveAuto,
                thresholdPct = thresholdPct,
                pulseOnSec = pulseOnSec,
                pulsePauseSec = pulsePauseSec,
                pulseCount = pulseCount,
                cooldownSec = cooldownSec
            )
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            _toast.tryEmit(res.message)
            _uiState.update { it.copy(isChannelDirty = false) }
            refreshOnce(syncEvents = false)
        }
    }

    /**
     * 简单模式一键开关自动浇水：
     * - 打开自动：联动设置 installed=true, enabled=true, autoMode=true
     * - 关闭自动：仅关闭 autoMode，保留 enabled 与 installed
     */
    fun toggleSimpleAutoMode(channelId: Int, wantAuto: Boolean) {
        val profile = _uiState.value.activeDevice ?: return
        val ch = _uiState.value.snapshot?.channels?.firstOrNull { it.id == channelId } ?: return
        if (_uiState.value.freshness != Freshness.FRESH) {
            _toast.tryEmit("当前未连接设备，暂时无法切换自动浇水")
            return
        }
        val targetInstalled = if (wantAuto) true else ch.installed
        val targetEnabled = if (wantAuto) true else ch.enabled
        val targetAuto = wantAuto
        viewModelScope.launch {
            db.upsertChannelMeta(
                profile.deviceId,
                channelId,
                ch.customName.ifBlank { ChannelSnapshot.defaultName(channelId) },
                targetInstalled
            )
            val res = client.updateChannel(
                profile = profile,
                channelId = channelId,
                customName = ch.customName.ifBlank { ChannelSnapshot.defaultName(channelId) },
                installed = targetInstalled,
                enabled = targetEnabled,
                autoMode = targetAuto,
                thresholdPct = ch.thresholdPct,
                pulseOnSec = ch.pulseOnSec,
                pulsePauseSec = ch.pulsePauseSec,
                pulseCount = ch.pulseCount,
                cooldownSec = ch.cooldownSec
            )
            if (res.ok) {
                notifyUserOperation(deviceAlreadyTouched = true)
                _toast.tryEmit(if (wantAuto) "已开启 ${ch.customName} 自动浇水" else "已关闭 ${ch.customName} 自动浇水")
            } else {
                _toast.tryEmit(res.message)
            }
            refreshOnce(syncEvents = false)
        }
    }

    /**
     * 简单模式「+ 添加扩展花盆」或移除扩展路：仅标记本地 installed，并提示用户确认接线。
     */
    fun setChannelInstalled(channelId: Int, installed: Boolean) {
        val profile = _uiState.value.activeDevice ?: return
        val ch = _uiState.value.snapshot?.channels?.firstOrNull { it.id == channelId }
        val name = ch?.customName?.ifBlank { ChannelSnapshot.defaultName(channelId) }
            ?: ChannelSnapshot.defaultName(channelId)
        db.upsertChannelMeta(profile.deviceId, channelId, name, installed)
        // 同步更新当前内存快照以便即时显示/折叠卡片
        _uiState.update { st ->
            val snap = st.snapshot ?: return@update st
            val updated = snap.channels.map {
                if (it.id == channelId) it.copy(installed = installed) else it
            }
            st.copy(snapshot = snap.copy(channels = updated))
        }
        _toast.tryEmit(
            if (installed) "已添加第 $channelId 路花盆，请确认已接好对应探头与水泵后点开设置启用"
            else "已隐藏第 $channelId 路扩展花盆"
        )
        viewModelScope.launch { refreshOnce(syncEvents = false) }
    }

    /**
     * 简单模式快速保存连接地址并测试连接（固定使用局域网直连模式）。
     */
    fun saveSimpleConnection(name: String, lanUrl: String) {
        val current = _uiState.value.activeDevice ?: return
        val updated = current.copy(
            name = name.trim().ifBlank { DEFAULT_DEVICE_NAME },
            mode = ConnectionMode.DIRECT_LAN,
            lanBaseUrl = lanUrl.trim().ifBlank { DEFAULT_LAN_URL }
        )
        db.upsertDevice(updated)
        onlineAnchor = null
        _uiState.update {
            it.copy(
                activeDevice = attachSessionToken(updated),
                devices = db.listDevices(),
                lastError = null
            )
        }
        viewModelScope.launch {
            refreshOnce(syncEvents = true)
            if (_uiState.value.freshness == Freshness.FRESH) {
                _toast.tryEmit("连接成功，已保存「${updated.name}」")
            } else {
                _toast.tryEmit("已保存地址，但暂未连上设备，请检查 Wi-Fi 或地址")
            }
        }
    }

    fun calibrateChannel(channelId: Int, type: String) {
        val profile = _uiState.value.activeDevice ?: return
        viewModelScope.launch {
            val res = client.calibrateChannel(profile, channelId, type)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            _toast.tryEmit(res.message)
            refreshOnce(syncEvents = false)
        }
    }

    // ---------------- 系统 / 电源 / 续期 / 休眠 / 灯效 / 微信 ----------------

    fun saveSystemSettings(
        pumpActiveLow: Boolean,
        waterGuardEnabled: Boolean,
        waterWetHigh: Boolean,
        batGuardEnabled: Boolean,
        batLowVolt: Double,
        batCalFactor: Double
    ) {
        val profile = _uiState.value.activeDevice ?: return
        viewModelScope.launch {
            val res = client.updateSystem(profile, pumpActiveLow, waterGuardEnabled, waterWetHigh, batGuardEnabled, batLowVolt, batCalFactor)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            _toast.tryEmit(res.message)
            refreshOnce(syncEvents = false)
        }
    }

    fun savePowerSettings(deepSleepEnabled: Boolean, sleepIntervalMin: Int, onlineWindowMin: Int) {
        val profile = _uiState.value.activeDevice ?: return
        viewModelScope.launch {
            val res = client.updatePower(profile, deepSleepEnabled, sleepIntervalMin, onlineWindowMin)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            _toast.tryEmit(res.message)
            // 主动改深睡参数时允许刷新一次锚点
            refreshOnce(syncEvents = false)
            _uiState.value.snapshot?.let { snap ->
                onlineAnchor = SafetyRules.updateOnlineAnchor(onlineAnchor, snap, System.currentTimeMillis(), forceReset = true)
            }
        }
    }

    fun extendOnlineWindow() {
        val profile = _uiState.value.activeDevice ?: return
        viewModelScope.launch {
            val res = client.extendOnline(profile)
            _toast.tryEmit(res.message)
            if (res.ok) {
                val statusRes = client.fetchStatus(profile)
                if (statusRes.ok && statusRes.data != null) {
                    val now = System.currentTimeMillis()
                    onlineAnchor = SafetyRules.updateOnlineAnchor(onlineAnchor, statusRes.data, now, forceReset = true)
                    _uiState.update {
                        it.copy(
                            snapshot = statusRes.data.copy(lastSuccessEpochMs = now),
                            onlineRemainDisplaySec = SafetyRules.computeOnlineRemainSec(onlineAnchor, now),
                            freshness = Freshness.FRESH
                        )
                    }
                }
            }
        }
    }

    fun sleepNow() {
        val profile = _uiState.value.activeDevice ?: return
        viewModelScope.launch {
            val res = client.sleepNow(profile)
            _toast.tryEmit(res.message)
            refreshOnce(syncEvents = false)
        }
    }

    fun saveLedSettings(enabled: Boolean, brightness: Int, statusColor: String, waterColor: String, waterSpeed: Int) {
        val profile = _uiState.value.activeDevice ?: return
        viewModelScope.launch {
            val res = client.updateLed(profile, enabled, brightness, statusColor, waterColor, waterSpeed)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            _toast.tryEmit(res.message)
            refreshOnce(syncEvents = false)
        }
    }

    fun saveWechatSettings(provider: Int, tokenInput: String) {
        val profile = _uiState.value.activeDevice ?: return
        viewModelScope.launch {
            val res = client.updateWechat(profile, provider, tokenInput)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            _toast.tryEmit(res.message)
            refreshOnce(syncEvents = false)
        }
    }

    fun testWechat() {
        val profile = _uiState.value.activeDevice ?: return
        viewModelScope.launch {
            val res = client.testWechat(profile)
            if (res.ok) notifyUserOperation(deviceAlreadyTouched = true)
            _toast.tryEmit(res.message)
        }
    }

    fun updatePollInterval(pollSec: Int) {
        val active = _uiState.value.activeDevice ?: return
        val updated = active.copy(pollIntervalSec = pollSec.coerceIn(2, 60))
        db.upsertDevice(updated)
        _uiState.update {
            it.copy(
                activeDevice = attachSessionToken(updated),
                devices = db.listDevices()
            )
        }
        startPollingLoop()
        _toast.tryEmit("轮询间隔已设为 ${updated.pollIntervalSec}s")
    }

    // ---------------- 历史筛选 ----------------

    fun setHistoryFilter(channelId: Int, hours: Int) {
        _uiState.update { it.copy(historyChannelFilter = channelId, historyHoursFilter = hours) }
        refreshHistoryData()
    }

    private fun refreshHistoryData() {
        val st = _uiState.value
        val devId = st.activeDevice?.deviceId ?: return
        val since = System.currentTimeMillis() - st.historyHoursFilter * 3600_000L
        val chSamples = if (st.historyChannelFilter in 1..3) {
            db.queryTelemetry(devId, st.historyChannelFilter, since, 360)
        } else emptyList()
        val batSamples = db.queryTelemetry(devId, 0, since, 360)
        val evFilter = if (st.historyChannelFilter in 1..3) st.historyChannelFilter else null
        val events = db.queryEvents(devId, evFilter, since)
        _uiState.update {
            it.copy(
                historySamples = chSamples,
                batterySamples = batSamples,
                events = events
            )
        }
    }

    // ---------------- 沙盒演练场景 ----------------

    fun applyScenario(scenario: AcceptanceScenario) {
        val active = _uiState.value.activeDevice ?: return
        if (active.mode != ConnectionMode.SANDBOX) {
            switchConnectionMode(ConnectionMode.SANDBOX)
        }
        val msg = client.sandbox.applyScenario(scenario)
        onlineAnchor = null
        _uiState.update {
            it.copy(
                activeScenario = scenario,
                scenarioHint = msg,
                sandboxOfflineSimulated = client.sandbox.isOfflineSimulated(),
                localSystemHoldFallback = false
            )
        }
        _toast.tryEmit(msg)
        viewModelScope.launch { refreshOnce(syncEvents = true) }
    }

    fun toggleSandboxOffline(offline: Boolean) {
        client.sandbox.setOfflineSimulated(offline)
        _uiState.update { it.copy(sandboxOfflineSimulated = offline) }
        if (offline) {
            _toast.tryEmit("沙盒已断开模拟网络（最后已知状态保持不变）")
        } else {
            _toast.tryEmit("沙盒已恢复模拟网络，正在补传离线事件…")
            viewModelScope.launch { refreshOnce(syncEvents = true) }
        }
    }

    fun simulateSandboxWaterRecover() {
        client.sandbox.simulateRecoverWater()
        _toast.tryEmit("已模拟有水持续 2s，缺水自锁解除")
        viewModelScope.launch { refreshOnce(syncEvents = false) }
    }

    fun simulateSandboxBatteryRecover() {
        client.sandbox.simulateRecoverBattery()
        _toast.tryEmit("已模拟电池恢复至 4.02V，低电自锁解除")
        viewModelScope.launch { refreshOnce(syncEvents = false) }
    }

    // ---------------- 多设备 CRUD 与连接模式切换 ----------------

    fun switchConnectionMode(newMode: ConnectionMode, lanUrl: String? = null, backendUrl: String? = null, token: String? = null) {
        val current = _uiState.value.activeDevice ?: return
        if (token != null) {
            sessionApiTokens[current.deviceId] = token.trim()
        }
        val updated = current.copy(
            mode = newMode,
            lanBaseUrl = lanUrl?.trim()?.ifBlank { current.lanBaseUrl } ?: current.lanBaseUrl,
            backendBaseUrl = backendUrl?.trim()?.ifBlank { current.backendBaseUrl } ?: current.backendBaseUrl
        )
        db.upsertDevice(updated)
        onlineAnchor = null
        _uiState.update {
            it.copy(
                activeDevice = attachSessionToken(updated),
                devices = db.listDevices(),
                lastError = null
            )
        }
        _toast.tryEmit("已切换至：${newMode.label}")
        viewModelScope.launch { refreshOnce(syncEvents = true) }
    }

    fun addOrUpdateDevice(
        deviceId: String,
        name: String,
        mode: ConnectionMode,
        lanUrl: String,
        backendUrl: String,
        token: String,
        activate: Boolean = true
    ) {
        val cleanId = deviceId.trim().ifBlank { "WS3-DEVICE-${UUID.randomUUID().toString().take(6).uppercase()}" }
        if (token.isNotBlank()) {
            sessionApiTokens[cleanId] = token.trim()
        }
        val profile = DeviceProfile(
            deviceId = cleanId,
            name = name.trim().ifBlank { cleanId },
            mode = mode,
            lanBaseUrl = lanUrl.trim().ifBlank { "http://192.168.31.188" },
            backendBaseUrl = backendUrl.trim().ifBlank { "http://192.168.31.100:8090" },
            isActive = activate
        )
        db.upsertDevice(profile)
        db.ensureDefaultChannelMeta(cleanId)
        if (activate) {
            db.setActiveDevice(cleanId)
            onlineAnchor = null
        }
        val list = db.listDevices()
        val active = list.firstOrNull { it.isActive } ?: profile
        _uiState.update {
            it.copy(
                devices = list,
                activeDevice = attachSessionToken(active),
                recentCommands = db.listRecentCommands(active.deviceId, 50),
                events = db.queryEvents(active.deviceId, null, 0L),
                lastError = null
            )
        }
        refreshHistoryData()
        _toast.tryEmit("已保存设备 $cleanId")
        viewModelScope.launch {
            if (mode == ConnectionMode.BACKEND_V4) {
                client.registerBackendDevice(attachSessionToken(profile))
            }
            refreshOnce(syncEvents = true)
        }
    }

    fun selectDevice(deviceId: String) {
        db.setActiveDevice(deviceId)
        val list = db.listDevices()
        val active = list.firstOrNull { it.deviceId == deviceId } ?: return
        onlineAnchor = null
        _uiState.update {
            it.copy(
                devices = list,
                activeDevice = attachSessionToken(active),
                snapshot = null,
                freshness = Freshness.OFFLINE,
                recentCommands = db.listRecentCommands(deviceId, 50),
                events = db.queryEvents(deviceId, null, 0L),
                lastError = null
            )
        }
        refreshHistoryData()
        viewModelScope.launch { refreshOnce(syncEvents = true) }
    }

    fun deleteDevice(deviceId: String) {
        val list = db.listDevices()
        if (list.size <= 1) {
            _toast.tryEmit("至少保留一台设备")
            return
        }
        sessionApiTokens.remove(deviceId)
        db.deleteDevice(deviceId)
        val after = db.listDevices()
        val nextActive = after.firstOrNull { it.isActive } ?: after.first()
        db.setActiveDevice(nextActive.deviceId)
        _uiState.update {
            it.copy(
                devices = db.listDevices(),
                activeDevice = attachSessionToken(nextActive),
                snapshot = null
            )
        }
        _toast.tryEmit("已删除设备 $deviceId")
        viewModelScope.launch { refreshOnce(syncEvents = true) }
    }

    /** 导出脱敏 CSV（绝对不含 Token / 密钥） */
    fun buildRedactedCsvExport(): String {
        val st = _uiState.value
        val devId = st.activeDevice?.deviceId ?: "unknown"
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
        val sb = StringBuilder()
        sb.appendLine("# WaterS3 V4 脱敏导出报表 (不含任何 Wi-Fi 密码或 Token；仅秒数无 mL)")
        sb.appendLine("# deviceId=$devId hwVersion=${st.snapshot?.hwVersion ?: "V4"} fwVersion=${st.snapshot?.fwVersion ?: "-"}")
        sb.appendLine("type,eventOrCmdId,channelId,time,sourceOrAction,durationMsOrStatus,detail")
        for (ev in st.events) {
            sb.appendLine(
                "EVENT,${ev.eventId},${ev.channelId},${fmt.format(Date(ev.epochMs))},${ev.source},${ev.actualOnMs}ms,${SafetyRules.redactSensitive(ev.endReason)}"
            )
        }
        for (cmd in st.recentCommands) {
            sb.appendLine(
                "CMD,${cmd.commandId},${cmd.channelId},${fmt.format(Date(cmd.updatedEpochMs))},${cmd.action},${cmd.status.name},\"${SafetyRules.redactSensitive(cmd.summary).replace("\"", "'")}\""
            )
        }
        return sb.toString()
    }

    // ---------------- AP 热点配网 & 局域网自动发现绑定 ----------------

    fun resetProvisioningMessages() {
        _uiState.update {
            it.copy(
                apStatusMessage = null,
                manualProbeError = null,
                manualProbeResult = null
            )
        }
    }

    fun checkApHotspotConnection() {
        viewModelScope.launch {
            _uiState.update { it.copy(isApWorking = true, apStatusMessage = "正在检测设备热点 192.168.4.1…") }
            val probe = client.probeDevice(AP_DEFAULT_URL, discoveredBy = "设备热点")
            if (probe.ok && probe.data != null) {
                _uiState.update {
                    it.copy(
                        apStatusReady = true,
                        apDeviceInfo = probe.data,
                        apStatusMessage = "已连接设备热点：${probe.data.deviceId}"
                    )
                }
                scanApWifiNetworksInternal()
            } else {
                _uiState.update {
                    it.copy(
                        isApWorking = false,
                        apStatusReady = false,
                        apDeviceInfo = null,
                        apStatusMessage = "未检测到设备热点，请先将手机连接到 SmartWatering-S3"
                    )
                }
            }
        }
    }

    fun scanApWifiNetworks() {
        viewModelScope.launch {
            _uiState.update { it.copy(isApWorking = true, apStatusMessage = "正在扫描附近 Wi-Fi…") }
            scanApWifiNetworksInternal()
        }
    }

    private suspend fun scanApWifiNetworksInternal() {
        val scan = client.scanApWifi(AP_DEFAULT_URL)
        if (scan.ok && scan.data != null) {
            _uiState.update {
                it.copy(
                    isApWorking = false,
                    apScannedNetworks = scan.data,
                    apWifiScanNotSupported = false,
                    apStatusMessage = if (scan.data.isEmpty()) "未扫描到周围 Wi-Fi，可手动输入名称" else "已扫描到 ${scan.data.size} 个 Wi-Fi"
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isApWorking = false,
                    apWifiScanNotSupported = scan.notSupported,
                    apStatusMessage = scan.message
                )
            }
        }
    }

    fun submitApWifiConfig(ssid: String, password: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isApWorking = true, apStatusMessage = "正在发送 Wi-Fi 配置…") }
            val res = client.configureApWifi(AP_DEFAULT_URL, ssid, password)
            _uiState.update {
                it.copy(
                    isApWorking = false,
                    apStatusMessage = res.message
                )
            }
            _toast.tryEmit(res.message)
        }
    }

    fun startLanDiscovery() {
        discoveryJob?.cancel()
        _uiState.update {
            it.copy(
                isDiscoveringLan = true,
                discoveryProgress = 0 to 1,
                discoveredDevices = emptyList()
            )
        }
        val priorityUrls = buildList {
            _uiState.value.activeDevice?.lanBaseUrl?.let { add(it) }
            add("http://watering.local")
            add(DEFAULT_LAN_URL)
        }.distinct()

        discoveryJob = viewModelScope.launch {
            try {
                LanDiscoveryScanner.discoverDevices(
                    context = getApplication(),
                    client = client,
                    priorityUrls = priorityUrls,
                    onFound = { dev ->
                        _uiState.update { st ->
                            if (st.discoveredDevices.any { it.deviceId == dev.deviceId }) st
                            else st.copy(discoveredDevices = st.discoveredDevices + dev)
                        }
                    },
                    onProgress = { done, total ->
                        _uiState.update { st -> st.copy(discoveryProgress = done to total) }
                    }
                )
            } finally {
                _uiState.update { it.copy(isDiscoveringLan = false) }
            }
        }
    }

    fun stopLanDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
        _uiState.update { it.copy(isDiscoveringLan = false) }
    }

    fun probeManualIp(ipOrUrl: String) {
        val trimmed = ipOrUrl.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(manualProbeError = "请输入设备 IP 或域名", manualProbeResult = null) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isProbingManualIp = true, manualProbeError = null, manualProbeResult = null) }
            val res = client.probeDevice(trimmed, discoveredBy = "IP 手动查找")
            if (res.ok && res.data != null) {
                _uiState.update {
                    it.copy(
                        isProbingManualIp = false,
                        manualProbeResult = res.data,
                        manualProbeError = null
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isProbingManualIp = false,
                        manualProbeResult = null,
                        manualProbeError = res.message
                    )
                }
            }
        }
    }

    fun bindConfirmedDevice(device: DiscoveredDevice, customName: String) {
        stopLanDiscovery()
        val displayName = customName.trim().ifBlank { DEFAULT_DEVICE_NAME }
        addOrUpdateDevice(
            deviceId = device.deviceId,
            name = displayName,
            mode = ConnectionMode.DIRECT_LAN,
            lanUrl = device.baseUrl,
            backendUrl = _uiState.value.activeDevice?.backendBaseUrl ?: DEFAULT_BACKEND_URL,
            token = sessionApiTokens[device.deviceId].orEmpty(),
            activate = true
        )
        _toast.tryEmit("已绑定并连接「$displayName」")
    }

    override fun onCleared() {
        pollingJob?.cancel()
        tickerJob?.cancel()
        discoveryJob?.cancel()
        super.onCleared()
    }
}
