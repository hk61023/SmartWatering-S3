package com.smartwatering.v4.data

import com.smartwatering.v4.domain.SafetyRules
import com.smartwatering.v4.model.ChannelSnapshot
import com.smartwatering.v4.model.ChannelState
import com.smartwatering.v4.model.ConnectionMode
import com.smartwatering.v4.model.DeviceProfile
import com.smartwatering.v4.model.DeviceSnapshot
import com.smartwatering.v4.model.EventSourceTag
import com.smartwatering.v4.model.V4HardwareSpec
import com.smartwatering.v4.model.WateringEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

data class ClientResult<T>(
    val ok: Boolean,
    val data: T? = null,
    val httpCode: Int? = null,
    val timedOut: Boolean = false,
    val notSupported: Boolean = false,
    val deduplicated: Boolean = false,
    val message: String = ""
)

/**
 * WaterS3 V4 统一网络客户端：
 * - 强制 retryOnConnectionFailure(false)，杜绝 POST /api/pump 自动重试导致重复浇水。
 * - 支持 DIRECT_LAN / BACKEND_V4 / SANDBOX 三种数据源无缝切换。
 * - 解析全部使用 opt* 方法，100% 向后兼容旧 V2 固件。
 */
class DeviceClient(
    val sandbox: VirtualV4DeviceEngine = VirtualV4DeviceEngine()
) {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false) // 关键红线：禁止 OkHttp 自动重试 POST
        .build()

    // ESP32-S3 80MHz 发起外部 HTTPS（如微信推送）耗时较长，单独放宽读超时且仍禁自动重试
    private val longTimeoutClient: OkHttpClient = httpClient.newBuilder()
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun normalizeUrl(raw: String): String =
        raw.trim().trimEnd('/').let {
            if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it"
        }

    private fun Request.Builder.attachOptionalToken(token: String): Request.Builder {
        if (token.isNotBlank()) {
            header("X-Api-Token", token.trim())
        }
        return this
    }

    private fun executeRequest(
        request: Request,
        client: OkHttpClient = httpClient
    ): Triple<Boolean, Int?, Pair<String, Boolean>> {
        return try {
            client.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                Triple(resp.isSuccessful, resp.code, bodyStr to false)
            }
        } catch (e: SocketTimeoutException) {
            Triple(false, null, "请求超时：${e.message ?: "timeout"}" to true)
        } catch (e: IOException) {
            Triple(false, null, "网络错误：${e.message ?: "IO"}" to false)
        }
    }

    // ---------------- GET 状态 ----------------

    suspend fun fetchStatus(profile: DeviceProfile): ClientResult<DeviceSnapshot> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val snap = sandbox.getStatus()
                if (snap != null) {
                    ClientResult(ok = true, data = snap, httpCode = 200, message = "沙盒在线")
                } else {
                    ClientResult(ok = false, httpCode = 503, message = "沙盒模拟离线")
                }
            }

            ConnectionMode.DIRECT_LAN -> {
                val url = "${normalizeUrl(profile.lanBaseUrl)}/api/status"
                val req = Request.Builder().url(url).get().attachOptionalToken(profile.apiToken).build()
                val (success, code, pair) = executeRequest(req)
                val (body, timedOut) = pair
                if (!success || body.isBlank()) {
                    return@withContext ClientResult(
                        ok = false,
                        httpCode = code,
                        timedOut = timedOut,
                        message = if (code == 401) "鉴权失败 (X-Api-Token)" else extractHumanMessage(body, false, code, "直连在线", "获取设备状态失败")
                    )
                }
                runCatching {
                    val json = JSONObject(body)
                    parseDeviceStatusJson(json, fallbackDeviceId = profile.deviceId, nowEpochMs = System.currentTimeMillis())
                }.fold(
                    onSuccess = { ClientResult(ok = true, data = it, httpCode = code, message = "直连在线") },
                    onFailure = { ClientResult(ok = false, httpCode = code, message = "状态 JSON 解析失败：${it.message}") }
                )
            }

            ConnectionMode.BACKEND_V4 -> {
                val base = normalizeUrl(profile.backendBaseUrl)
                val url = "$base/api/v1/devices/${profile.deviceId}/status"
                val req = Request.Builder().url(url).get().attachOptionalToken(profile.apiToken).build()
                val (success, code, pair) = executeRequest(req)
                val (body, timedOut) = pair
                if (!success || body.isBlank()) {
                    return@withContext ClientResult(
                        ok = false,
                        httpCode = code,
                        timedOut = timedOut,
                        message = extractHumanMessage(body, false, code, "后台在线", "后台获取状态失败")
                    )
                }
                runCatching {
                    val root = JSONObject(body)
                    val online = root.optBoolean("online", true)
                    val statusObj = root.optJSONObject("status") ?: root
                    val snap = parseDeviceStatusJson(
                        statusObj,
                        fallbackDeviceId = profile.deviceId,
                        nowEpochMs = if (online) System.currentTimeMillis() else statusObj.optLong("lastSeenEpochMs", 0L)
                    )
                    online to snap
                }.fold(
                    onSuccess = { (online, snap) ->
                        if (online) ClientResult(ok = true, data = snap, httpCode = code, message = "后台在线")
                        else ClientResult(ok = false, data = snap, httpCode = code, message = "后台报告设备离线（显示最后已知快照）")
                    },
                    onFailure = { ClientResult(ok = false, httpCode = code, message = "后台状态解析失败：${it.message}") }
                )
            }
        }
    }

    // ---------------- GET 增量事件 ----------------

    suspend fun fetchEvents(profile: DeviceProfile, afterId: Long): ClientResult<List<WateringEvent>> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val list = sandbox.getEvents(afterId)
                if (list != null) ClientResult(ok = true, data = list, httpCode = 200)
                else ClientResult(ok = false, httpCode = 503, message = "沙盒离线，暂无法同步事件")
            }

            ConnectionMode.DIRECT_LAN -> {
                val url = "${normalizeUrl(profile.lanBaseUrl)}/api/events?afterId=$afterId"
                val req = Request.Builder().url(url).get().attachOptionalToken(profile.apiToken).build()
                val (success, code, pair) = executeRequest(req)
                val (body, timedOut) = pair
                if (code == 404) {
                    return@withContext ClientResult(
                        ok = false,
                        httpCode = 404,
                        notSupported = true,
                        message = "旧 V2 固件不支持 /api/events（已降级）"
                    )
                }
                if (!success) {
                    return@withContext ClientResult(ok = false, httpCode = code, timedOut = timedOut, message = extractHumanMessage(body, false, code, "同步事件成功", "同步事件失败"))
                }
                runCatching {
                    val root = JSONObject(body)
                    val devId = root.optString("deviceId", profile.deviceId).ifBlank { profile.deviceId }
                    parseEventsArray(root.optJSONArray("events"), devId)
                }.fold(
                    onSuccess = { ClientResult(ok = true, data = it, httpCode = code) },
                    onFailure = { ClientResult(ok = false, httpCode = code, message = "事件解析失败：${it.message}") }
                )
            }

            ConnectionMode.BACKEND_V4 -> {
                val url = "${normalizeUrl(profile.backendBaseUrl)}/api/v1/devices/${profile.deviceId}/events?sync=1"
                val req = Request.Builder().url(url).get().attachOptionalToken(profile.apiToken).build()
                val (success, code, pair) = executeRequest(req)
                val (body, timedOut) = pair
                if (!success) {
                    return@withContext ClientResult(ok = false, httpCode = code, timedOut = timedOut, message = extractHumanMessage(body, false, code, "同步后台事件成功", "同步后台事件失败"))
                }
                runCatching {
                    val root = JSONObject(body)
                    parseEventsArray(root.optJSONArray("events"), profile.deviceId)
                }.fold(
                    onSuccess = { ClientResult(ok = true, data = it, httpCode = code) },
                    onFailure = { ClientResult(ok = false, httpCode = code, message = "后台事件解析失败：${it.message}") }
                )
            }
        }
    }

    // ---------------- POST 水泵启停 ----------------

    suspend fun controlPump(
        profile: DeviceProfile,
        channelId: Int,
        action: String,
        commandId: String,
        ttlSec: Int = 30
    ): ClientResult<String> = withContext(Dispatchers.IO) {
        val expiresAtEpoch = (System.currentTimeMillis() / 1000L) + ttlSec
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postPump(channelId, action, commandId, ttlSec, expiresAtEpoch)
                ClientResult(
                    ok = r.ok,
                    data = r.message,
                    httpCode = r.httpCode,
                    deduplicated = r.deduplicated,
                    message = r.message
                )
            }

            ConnectionMode.DIRECT_LAN -> {
                val form = FormBody.Builder()
                    .add("id", channelId.toString())
                    .add("action", action)
                    .add("commandId", commandId)
                    .add("ttlSec", ttlSec.toString())
                    .add("expiresAtEpoch", expiresAtEpoch.toString())
                    .build()
                val url = "${normalizeUrl(profile.lanBaseUrl)}/api/pump"
                val req = Request.Builder().url(url).post(form).attachOptionalToken(profile.apiToken).build()
                val (success, code, pair) = executeRequest(req)
                val (body, timedOut) = pair
                val json = runCatching { JSONObject(body) }.getOrNull()
                val dedup = json?.optBoolean("deduplicated", false) ?: false
                val okFallback = when {
                    dedup -> "重复指令已忽略"
                    action == "start" -> "已启动 CH$channelId 浇水"
                    else -> "已发送 CH$channelId 停止指令"
                }
                val errFallback = if (action == "start") "启动 CH$channelId 被拒绝" else "停止 CH$channelId 失败"
                val msg = extractHumanMessage(body, success, code, okFallback, errFallback)
                ClientResult(ok = success, data = msg, httpCode = code, timedOut = timedOut, deduplicated = dedup, message = msg)
            }

            ConnectionMode.BACKEND_V4 -> {
                val payload = JSONObject()
                    .put("action", action)
                    .put("commandId", commandId)
                    .put("ttlSec", ttlSec)
                    .put("expiresAtEpoch", expiresAtEpoch)
                    .toString()
                    .toRequestBody(jsonMedia)
                val url = "${normalizeUrl(profile.backendBaseUrl)}/api/v1/devices/${profile.deviceId}/channels/$channelId/control"
                val req = Request.Builder().url(url).post(payload).attachOptionalToken(profile.apiToken).build()
                val (success, code, pair) = executeRequest(req)
                val (body, timedOut) = pair
                val json = runCatching { JSONObject(body) }.getOrNull()
                val dedup = json?.optBoolean("deduplicated", false) ?: false
                val okFallback = when {
                    dedup -> "重复指令已忽略"
                    action == "start" -> "已启动 CH$channelId 浇水"
                    else -> "已发送 CH$channelId 停止指令"
                }
                val errFallback = if (action == "start") "启动 CH$channelId 被拒绝" else "停止 CH$channelId 失败"
                val msg = extractHumanMessage(body, success, code, okFallback, errFallback)
                ClientResult(ok = success, data = msg, httpCode = code, timedOut = timedOut, deduplicated = dedup, message = msg)
            }
        }
    }

    // ---------------- POST 急停 & 持久停机锁 ----------------

    suspend fun stopAll(profile: DeviceProfile): ClientResult<String> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postStopAll()
                ClientResult(ok = r.ok, data = r.message, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val url = "${normalizeUrl(profile.lanBaseUrl)}/api/stop_all"
                val req = Request.Builder().url(url).post(FormBody.Builder().build()).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "已发送全局急停")
            }

            ConnectionMode.BACKEND_V4 -> {
                val url = "${normalizeUrl(profile.backendBaseUrl)}/api/v1/devices/${profile.deviceId}/stop_all"
                val req = Request.Builder().url(url).post("{}".toRequestBody(jsonMedia)).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "已发送全局急停")
            }
        }
    }

    suspend fun setSystemHold(profile: DeviceProfile, enabled: Boolean): ClientResult<Boolean> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postSystemHold(enabled)
                ClientResult(ok = r.ok, data = r.systemHold ?: enabled, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val form = FormBody.Builder().add("enabled", if (enabled) "1" else "0").build()
                val url = "${normalizeUrl(profile.lanBaseUrl)}/api/system_hold"
                val req = Request.Builder().url(url).post(form).attachOptionalToken(profile.apiToken).build()
                val (success, code, pair) = executeRequest(req)
                val (body, timedOut) = pair
                if (code == 404) {
                    return@withContext ClientResult(
                        ok = false,
                        data = enabled,
                        httpCode = 404,
                        notSupported = true,
                        message = "旧固件不支持 /api/system_hold，已降级为 App 本地持久停机锁（设备端仍需升级至 V2.4）"
                    )
                }
                val msg = extractHumanMessage(
                    body,
                    success,
                    code,
                    if (enabled) "已开启持久停机锁" else "已解除持久停机锁",
                    "更新持久停机锁失败"
                )
                ClientResult(
                    ok = success,
                    data = enabled,
                    httpCode = code,
                    timedOut = timedOut,
                    message = msg
                )
            }

            ConnectionMode.BACKEND_V4 -> {
                val payload = JSONObject().put("enabled", enabled).toString().toRequestBody(jsonMedia)
                val url = "${normalizeUrl(profile.backendBaseUrl)}/api/v1/devices/${profile.deviceId}/system_hold"
                val req = Request.Builder().url(url).post(payload).attachOptionalToken(profile.apiToken).build()
                val (success, code, pair) = executeRequest(req)
                val (body, timedOut) = pair
                val msg = extractHumanMessage(
                    body,
                    success,
                    code,
                    if (enabled) "已开启持久停机锁" else "已解除持久停机锁",
                    "更新持久停机锁失败"
                )
                ClientResult(
                    ok = success,
                    data = enabled,
                    httpCode = code,
                    timedOut = timedOut,
                    message = msg
                )
            }
        }
    }

    // ---------------- POST 通道配置 & 干湿校准 ----------------

    suspend fun updateChannel(
        profile: DeviceProfile,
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
    ): ClientResult<String> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postChannelConfig(
                    channelId, installed, enabled, autoMode,
                    thresholdPct, pulseOnSec, pulsePauseSec, pulseCount, cooldownSec, customName
                )
                ClientResult(ok = r.ok, data = r.message, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val form = FormBody.Builder()
                    .add("id", channelId.toString())
                    .add("enabled", if (enabled) "1" else "0")
                    .add("autoMode", if (autoMode) "1" else "0")
                    .add("thresholdPct", thresholdPct.coerceIn(5, 90).toString())
                    .add("pulseOnSec", String.format("%.1f", pulseOnSec.coerceIn(0.5, 30.0)))
                    .add("pulsePauseSec", pulsePauseSec.coerceIn(1, 60).toString())
                    .add("pulseCount", pulseCount.coerceIn(1, 20).toString())
                    .add("cooldownSec", cooldownSec.coerceIn(10, 3600).toString())
                    .build()
                val url = "${normalizeUrl(profile.lanBaseUrl)}/api/channel"
                val req = Request.Builder().url(url).post(form).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "CH$channelId 参数已下发")
            }

            ConnectionMode.BACKEND_V4 -> {
                val payload = JSONObject()
                    .put("customName", customName)
                    .put("installed", installed)
                    .put("enabled", enabled)
                    .put("autoMode", autoMode)
                    .put("thresholdPct", thresholdPct.coerceIn(5, 90))
                    .put("pulseOnSec", pulseOnSec.coerceIn(0.5, 30.0))
                    .put("pulsePauseSec", pulsePauseSec.coerceIn(1, 60))
                    .put("pulseCount", pulseCount.coerceIn(1, 20))
                    .put("cooldownSec", cooldownSec.coerceIn(10, 3600))
                    .toString()
                    .toRequestBody(jsonMedia)
                val url = "${normalizeUrl(profile.backendBaseUrl)}/api/v1/devices/${profile.deviceId}/channels/$channelId/meta"
                val req = Request.Builder().url(url).put(payload).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "CH$channelId 配置已同步到后台")
            }
        }
    }

    suspend fun calibrateChannel(profile: DeviceProfile, channelId: Int, type: String): ClientResult<Int> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postCalibrate(channelId, type)
                ClientResult(ok = r.ok, data = r.rawSampled, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val form = FormBody.Builder()
                    .add("id", channelId.toString())
                    .add("type", type)
                    .build()
                val url = "${normalizeUrl(profile.lanBaseUrl)}/api/calibrate"
                val req = Request.Builder().url(url).post(form).attachOptionalToken(profile.apiToken).build()
                val (success, code, pair) = executeRequest(req)
                val (body, timedOut) = pair
                val raw = runCatching { JSONObject(body).optInt("raw", -1) }.getOrDefault(-1).takeIf { it >= 0 }
                val msg = if (success) "校准成功 raw=${raw ?: "-"}" else extractHumanMessage(body, false, code, "校准成功", "校准失败")
                ClientResult(ok = success, data = raw, httpCode = code, timedOut = timedOut, message = msg)
            }

            ConnectionMode.BACKEND_V4 -> {
                ClientResult(ok = false, httpCode = 501, message = "后台网关暂未转发校准，请切换至「局域网直连」执行现场干湿校准")
            }
        }
    }

    // ---------------- 系统 / 电源 / 续期 / 休眠 / 灯效 / 微信 ----------------

    suspend fun updateSystem(
        profile: DeviceProfile,
        pumpActiveLow: Boolean,
        waterGuardEnabled: Boolean,
        waterWetHigh: Boolean,
        batGuardEnabled: Boolean,
        batLowVolt: Double,
        batCalFactor: Double
    ): ClientResult<String> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postSystemSettings(
                    pumpActiveLow, waterGuardEnabled, waterWetHigh, batGuardEnabled, batLowVolt, batCalFactor
                )
                ClientResult(ok = r.ok, data = r.message, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val form = FormBody.Builder()
                    .add("pumpActiveLow", if (pumpActiveLow) "1" else "0")
                    .add("waterGuardEnabled", if (waterGuardEnabled) "1" else "0")
                    .add("waterWetHigh", if (waterWetHigh) "1" else "0")
                    .add("batGuardEnabled", if (batGuardEnabled) "1" else "0")
                    .add("batLowVolt", String.format("%.2f", batLowVolt.coerceIn(2.8, 4.0)))
                    .add("batCalFactor", String.format("%.2f", batCalFactor.coerceIn(1.0, 5.0)))
                    .build()
                val req = Request.Builder().url("${normalizeUrl(profile.lanBaseUrl)}/api/system").post(form).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "系统保护与极性参数已保存")
            }

            ConnectionMode.BACKEND_V4 -> ClientResult(ok = false, message = "系统保护参数请切换「局域网直连」写入设备")
        }
    }

    suspend fun updatePower(
        profile: DeviceProfile,
        deepSleepEnabled: Boolean,
        sleepIntervalMin: Int,
        onlineWindowMin: Int
    ): ClientResult<String> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postPowerSettings(deepSleepEnabled, sleepIntervalMin, onlineWindowMin)
                ClientResult(ok = r.ok, data = r.message, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val form = FormBody.Builder()
                    .add("deepSleepEnabled", if (deepSleepEnabled) "1" else "0")
                    .add("sleepIntervalMin", sleepIntervalMin.coerceIn(5, 120).toString())
                    .add("onlineWindowMin", onlineWindowMin.coerceIn(1, 30).toString())
                    .build()
                val req = Request.Builder().url("${normalizeUrl(profile.lanBaseUrl)}/api/power").post(form).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "Deep Sleep 参数已保存")
            }

            ConnectionMode.BACKEND_V4 -> ClientResult(ok = false, message = "深睡参数请切换「局域网直连」写入设备")
        }
    }

    suspend fun extendOnline(profile: DeviceProfile): ClientResult<String> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postExtendOnline()
                ClientResult(ok = r.ok, data = r.message, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val req = Request.Builder().url("${normalizeUrl(profile.lanBaseUrl)}/api/extend_online").post(FormBody.Builder().build()).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "在线窗口已续期")
            }

            ConnectionMode.BACKEND_V4 -> ClientResult(ok = false, message = "续期请在「局域网直连」下操作")
        }
    }

    suspend fun sleepNow(profile: DeviceProfile): ClientResult<String> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postSleepNow()
                ClientResult(ok = r.ok, data = r.message, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val req = Request.Builder().url("${normalizeUrl(profile.lanBaseUrl)}/api/sleep_now").post(FormBody.Builder().build()).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "已请求立即休眠")
            }

            ConnectionMode.BACKEND_V4 -> ClientResult(ok = false, message = "立即休眠请在「局域网直连」下操作")
        }
    }

    suspend fun updateLed(
        profile: DeviceProfile,
        enabled: Boolean,
        brightness: Int,
        statusColor: String,
        waterColor: String,
        waterSpeed: Int
    ): ClientResult<String> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postLedSettings(enabled, brightness, statusColor, waterColor, waterSpeed)
                ClientResult(ok = r.ok, data = r.message, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val form = FormBody.Builder()
                    .add("ledEnabled", if (enabled) "1" else "0")
                    .add("ledBrightness", brightness.coerceIn(5, 100).toString())
                    .add("ledStatusColor", statusColor)
                    .add("ledWaterColor", waterColor)
                    .add("ledWaterSpeed", waterSpeed.coerceIn(1, 3).toString())
                    .build()
                val req = Request.Builder().url("${normalizeUrl(profile.lanBaseUrl)}/api/led").post(form).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "WS2812 灯效已保存")
            }

            ConnectionMode.BACKEND_V4 -> ClientResult(ok = false, message = "灯效设置请在「局域网直连」下操作")
        }
    }

    suspend fun updateWechat(
        profile: DeviceProfile,
        provider: Int,
        newTokenOnlyIfChanged: String
    ): ClientResult<String> = withContext(Dispatchers.IO) {
        // 严禁把 newTokenOnlyIfChanged 写入日志或数据库；留空则不传该字段（留空不改）
        when (profile.mode) {
            ConnectionMode.SANDBOX -> {
                val r = sandbox.postWechatSettings(provider, newTokenOnlyIfChanged.isNotBlank())
                ClientResult(ok = r.ok, data = r.message, httpCode = r.httpCode, message = r.message)
            }

            ConnectionMode.DIRECT_LAN -> {
                val fb = FormBody.Builder().add("wxProvider", provider.coerceIn(0, 2).toString())
                if (newTokenOnlyIfChanged.isNotBlank()) {
                    fb.add("wxToken", newTokenOnlyIfChanged.trim())
                }
                val req = Request.Builder().url("${normalizeUrl(profile.lanBaseUrl)}/api/wechat").post(fb.build()).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "微信提醒已保存（Token 不回显不落盘）")
            }

            ConnectionMode.BACKEND_V4 -> ClientResult(ok = false, message = "微信提醒配置请在「局域网直连」下操作")
        }
    }

    suspend fun testWechat(profile: DeviceProfile): ClientResult<String> = withContext(Dispatchers.IO) {
        when (profile.mode) {
            ConnectionMode.SANDBOX -> ClientResult(ok = true, data = "沙盒模拟发送测试提醒成功（未实际推送）", httpCode = 200, message = "沙盒模拟发送测试提醒成功（未实际推送）")
            ConnectionMode.DIRECT_LAN -> {
                val req = Request.Builder().url("${normalizeUrl(profile.lanBaseUrl)}/api/test_wechat").post(FormBody.Builder().build()).attachOptionalToken(profile.apiToken).build()
                postSimple(req, "测试通知已触发", longTimeoutClient)
            }
            ConnectionMode.BACKEND_V4 -> ClientResult(ok = false, message = "测试通知请在「局域网直连」下操作")
        }
    }

    suspend fun registerBackendDevice(profile: DeviceProfile): ClientResult<String> = withContext(Dispatchers.IO) {
        val url = "${normalizeUrl(profile.backendBaseUrl)}/api/v1/devices"
        val bodyJson = JSONObject()
            .put("deviceId", profile.deviceId)
            .put("name", profile.name)
            .put("baseUrl", profile.lanBaseUrl)
            .apply {
                if (profile.apiToken.isNotBlank()) put("apiToken", profile.apiToken)
            }
            .toString()
            .toRequestBody(jsonMedia)
        val req = Request.Builder().url(url).post(bodyJson).attachOptionalToken(profile.apiToken).build()
        postSimple(req, "已向 V4 后台注册设备")
    }

    private fun postSimple(
        request: Request,
        okMsg: String,
        client: OkHttpClient = httpClient
    ): ClientResult<String> {
        val (success, code, pair) = executeRequest(request, client)
        val (body, timedOut) = pair
        val msg = extractHumanMessage(body, success, code, okMsg, "操作失败")
        return ClientResult(
            ok = success,
            data = if (success) msg else null,
            httpCode = code,
            timedOut = timedOut,
            message = msg
        )
    }

    companion object {
        /**
         * 将设备/后台 HTTP 响应体转换为清晰可读的中文提示，绝不向用户直接透出原始 JSON 字符串。
         */
        fun extractHumanMessage(
            body: String,
            success: Boolean,
            httpCode: Int?,
            okFallback: String,
            errFallback: String = "操作失败"
        ): String {
            val trimmed = body.trim()
            val json = if (trimmed.startsWith("{")) {
                runCatching { JSONObject(trimmed) }.getOrNull()
            } else null

            if (json != null) {
                val explicitMsg = listOf("msg", "message", "error")
                    .asSequence()
                    .map { json.optString(it, "").trim() }
                    .firstOrNull { it.isNotEmpty() && !it.startsWith("{") }
                if (explicitMsg != null) {
                    return SafetyRules.redactSensitive(explicitMsg)
                }
                if (success) {
                    return if (json.optBoolean("deduplicated", false)) {
                        "重复指令已忽略"
                    } else {
                        okFallback
                    }
                }
                return if (httpCode != null) "$errFallback (HTTP $httpCode)" else errFallback
            }

            if (success) {
                return okFallback
            }
            if (trimmed.isBlank()) {
                return if (httpCode != null) "$errFallback (HTTP $httpCode)" else errFallback
            }
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                return if (httpCode != null) "$errFallback (HTTP $httpCode)" else errFallback
            }
            return SafetyRules.redactSensitive(trimmed)
        }
        /**
         * 解析 /api/status 或后台 status JSON（全部使用 opt* 保持兼容旧 V2 固件）。
         * 注意：batVolt / batPct 直接使用固件返回值，绝不二次乘 batCalFactor。
         */
        fun parseDeviceStatusJson(json: JSONObject, fallbackDeviceId: String, nowEpochMs: Long): DeviceSnapshot {
            val chArr = json.optJSONArray("channels") ?: JSONArray()
            val channels = mutableListOf<ChannelSnapshot>()
            for (i in 0 until chArr.length()) {
                val c = chArr.optJSONObject(i) ?: continue
                val id = c.optInt("id", c.optInt("channelId", i + 1)).coerceIn(1, 3)
                channels.add(
                    ChannelSnapshot(
                        id = id,
                        customName = c.optString("customName", ChannelSnapshot.defaultName(id)).ifBlank { ChannelSnapshot.defaultName(id) },
                        installed = c.optBoolean("installed", id == 1),
                        enabled = c.optBoolean("enabled", id == 1),
                        autoMode = c.optBoolean("autoMode", false),
                        raw = c.optInt("raw", 0),
                        moisturePct = c.optInt("moisturePct", 0),
                        thresholdPct = c.optInt("thresholdPct", 35),
                        pulseOnSec = c.optDouble("pulseOnSec", 2.0),
                        pulsePauseSec = c.optInt("pulsePauseSec", 5),
                        pulseCount = c.optInt("pulseCount", 3),
                        cooldownSec = c.optInt("cooldownSec", 60),
                        dryRaw = c.optInt("dryRaw", 3000),
                        wetRaw = c.optInt("wetRaw", 1300),
                        state = ChannelState.fromWire(c.optString("state", "idle")),
                        pumping = c.optBoolean("pumping", false),
                        currentPulse = c.optInt("currentPulse", 0),
                        totalPulses = c.optInt("totalPulses", 0),
                        remainingMs = c.optLong("remainingMs", 0L),
                        cooldownRemainingSec = c.optInt("cooldownRemainingSec", 0)
                    )
                )
            }
            channels.sortBy { it.id }

            val hw = json.optString("hwVersion", V4HardwareSpec.HW_VERSION).ifBlank { V4HardwareSpec.HW_VERSION }
            val fw = json.optString("fwVersion", V4HardwareSpec.DEFAULT_FW_FALLBACK).ifBlank { V4HardwareSpec.DEFAULT_FW_FALLBACK }
            val devId = json.optString("deviceId", fallbackDeviceId).ifBlank { fallbackDeviceId }

            return DeviceSnapshot(
                deviceId = devId,
                hwVersion = hw,
                fwVersion = fw,
                systemHold = json.optBoolean("systemHold", false),
                apiAuthEnabled = json.optBoolean("apiAuthEnabled", false),
                rtcClockSec = json.optLong("rtcClockSec", 0L),
                latestEventId = json.optLong("latestEventId", 0L),
                uptimeSec = json.optLong("uptimeSec", 0L),
                cpuMhz = json.optInt("cpuMhz", 240),
                ip = json.optString("ip", ""),
                wifiMode = json.optString("wifiMode", "STA"),
                ssid = json.optString("ssid", ""),
                pumpActiveLow = json.optBoolean("pumpActiveLow", false),
                waterGuardEnabled = json.optBoolean("waterGuardEnabled", false),
                waterWetHigh = json.optBoolean("waterWetHigh", true),
                waterPinHigh = json.optBoolean("waterPinHigh", true),
                waterIsWet = json.optBoolean("waterIsWet", true),
                waterLowLatched = json.optBoolean("waterLowLatched", false),
                batGuardEnabled = json.optBoolean("batGuardEnabled", false),
                batLowLatched = json.optBoolean("batLowLatched", false),
                batVolt = json.optDouble("batVolt", 0.0),
                batPct = json.optInt("batPct", 0),
                batLowVolt = json.optDouble("batLowVolt", 3.30),
                batCalFactor = json.optDouble("batCalFactor", 2.00),
                wxProvider = json.optInt("wxProvider", 0),
                wxHasToken = json.optBoolean("wxHasToken", false),
                ledEnabled = json.optBoolean("ledEnabled", true),
                ledBrightness = json.optInt("ledBrightness", 35),
                ledStatusColor = json.optString("ledStatusColor", "#0F766E"),
                ledWaterColor = json.optString("ledWaterColor", "#38BDF8"),
                ledWaterSpeed = json.optInt("ledWaterSpeed", 2),
                deepSleepEnabled = json.optBoolean("deepSleepEnabled", false),
                sleepIntervalMin = json.optInt("sleepIntervalMin", 30),
                onlineWindowMin = json.optInt("onlineWindowMin", 5),
                onlineRemainSec = json.optInt("onlineRemainSec", 0),
                activePump = json.optInt("activePump", 0),
                supportsEventsApi = json.has("latestEventId") || json.has("fwVersion"),
                supportsSystemHoldApi = json.has("systemHold"),
                lastSuccessEpochMs = nowEpochMs,
                channels = channels
            )
        }

        fun parseEventsArray(arr: JSONArray?, deviceId: String): List<WateringEvent> {
            if (arr == null) return emptyList()
            val out = mutableListOf<WateringEvent>()
            val nowMs = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val evId = o.optLong("eventId", 0L)
                if (evId <= 0L) continue
                val rtcSec = o.optLong("rtcSec", nowMs / 1000L)
                val tagRaw = o.optString("sourceTag", "")
                val tag = if (tagRaw.equals("SNAPSHOT_INFERRED", ignoreCase = true)) {
                    EventSourceTag.SNAPSHOT_INFERRED
                } else {
                    EventSourceTag.DEVICE_EVENT
                }
                val chId = o.optInt("id", o.optInt("channelId", 1)).coerceIn(1, 3)
                out.add(
                    WateringEvent(
                        eventId = evId,
                        deviceId = deviceId,
                        channelId = chId,
                        source = o.optString("source", "manual"),
                        tag = tag,
                        rtcSec = rtcSec,
                        epochMs = if (rtcSec > 1_600_000_000L) rtcSec * 1000L else nowMs,
                        actualOnMs = o.optLong("actualOnMs", 0L),
                        endReason = o.optString("endReason", "completed"),
                        faultFlags = o.optInt("faultFlags", 0)
                    )
                )
            }
            return out
        }
    }
}
