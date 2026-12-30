package com.smartwatering.v4.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.smartwatering.v4.domain.SafetyRules
import com.smartwatering.v4.model.ChannelSnapshot
import com.smartwatering.v4.model.CmdStatus
import com.smartwatering.v4.model.CommandAudit
import com.smartwatering.v4.model.ConnectionMode
import com.smartwatering.v4.model.DeviceProfile
import com.smartwatering.v4.model.EventSourceTag
import com.smartwatering.v4.model.TelemetrySample
import com.smartwatering.v4.model.V4HardwareSpec
import com.smartwatering.v4.model.WateringEvent

/**
 * 本地持久化 SQLiteOpenHelper（WAL + foreign_keys=ON）
 * 5 张表：
 * 1. devices          — 以 device_id 为主键，绝不用 IP 当永久标识
 * 2. channels_meta    — 本地通道自定义名称与硬件安装状态（installed 独立于 enabled/autoMode）
 * 3. telemetry_samples — 历史湿度与电池电压采样
 * 4. watering_events  — (device_id, event_id) 主键 INSERT OR IGNORE 幂等补传
 * 5. command_audit    — command_id 主键，脱敏摘要绝不落盘 wxToken / apiToken
 */
class AppDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS devices (
                device_id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                mode TEXT NOT NULL,
                lan_base_url TEXT NOT NULL,
                backend_base_url TEXT NOT NULL,
                hw_version TEXT NOT NULL,
                fw_version TEXT NOT NULL,
                is_active INTEGER NOT NULL DEFAULT 0,
                last_seen_epoch_ms INTEGER NOT NULL DEFAULT 0,
                poll_interval_sec INTEGER NOT NULL DEFAULT 3
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS channels_meta (
                device_id TEXT NOT NULL,
                channel_id INTEGER NOT NULL,
                custom_name TEXT NOT NULL,
                installed INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (device_id, channel_id),
                FOREIGN KEY (device_id) REFERENCES devices(device_id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS telemetry_samples (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                device_id TEXT NOT NULL,
                channel_id INTEGER NOT NULL,
                epoch_ms INTEGER NOT NULL,
                raw INTEGER NOT NULL DEFAULT 0,
                moisture_pct INTEGER,
                bat_volt REAL,
                is_online INTEGER NOT NULL DEFAULT 1,
                FOREIGN KEY (device_id) REFERENCES devices(device_id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS idx_telemetry_lookup
            ON telemetry_samples(device_id, channel_id, epoch_ms DESC)
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS watering_events (
                device_id TEXT NOT NULL,
                event_id INTEGER NOT NULL,
                channel_id INTEGER NOT NULL,
                source TEXT NOT NULL,
                source_tag TEXT NOT NULL,
                rtc_sec INTEGER NOT NULL,
                epoch_ms INTEGER NOT NULL,
                actual_on_ms INTEGER NOT NULL,
                end_reason TEXT NOT NULL,
                fault_flags INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (device_id, event_id),
                FOREIGN KEY (device_id) REFERENCES devices(device_id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS command_audit (
                command_id TEXT PRIMARY KEY,
                device_id TEXT NOT NULL,
                channel_id INTEGER NOT NULL,
                action TEXT NOT NULL,
                status TEXT NOT NULL,
                http_code INTEGER,
                summary TEXT NOT NULL,
                created_epoch_ms INTEGER NOT NULL,
                updated_epoch_ms INTEGER NOT NULL,
                ttl_sec INTEGER,
                FOREIGN KEY (device_id) REFERENCES devices(device_id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 首次版本暂无需迁移；保留扩展位
    }

    // ---------- devices CRUD ----------

    fun upsertDevice(profile: DeviceProfile) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("device_id", profile.deviceId)
            put("name", profile.name)
            put("mode", profile.mode.name)
            put("lan_base_url", profile.lanBaseUrl)
            put("backend_base_url", profile.backendBaseUrl)
            // 注意：绝不把 apiToken 落盘到明文 SQLite（仅内存会话持有或由用户填写）
            put("hw_version", profile.hwVersion)
            put("fw_version", profile.fwVersion)
            put("is_active", if (profile.isActive) 1 else 0)
            put("last_seen_epoch_ms", profile.lastSeenEpochMs)
            put("poll_interval_sec", profile.pollIntervalSec.coerceIn(2, 60))
        }
        db.insertWithOnConflict("devices", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun setActiveDevice(deviceId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE devices SET is_active = 0")
            val cv = ContentValues().apply { put("is_active", 1) }
            db.update("devices", cv, "device_id = ?", arrayOf(deviceId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteDevice(deviceId: String) {
        writableDatabase.delete("devices", "device_id = ?", arrayOf(deviceId))
    }

    fun listDevices(): List<DeviceProfile> {
        val out = mutableListOf<DeviceProfile>()
        readableDatabase.rawQuery(
            "SELECT device_id, name, mode, lan_base_url, backend_base_url, hw_version, fw_version, is_active, last_seen_epoch_ms, poll_interval_sec FROM devices ORDER BY is_active DESC, device_id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val modeStr = c.getString(2)
                val mode = runCatching { ConnectionMode.valueOf(modeStr) }.getOrDefault(ConnectionMode.SANDBOX)
                out.add(
                    DeviceProfile(
                        deviceId = c.getString(0),
                        name = c.getString(1),
                        mode = mode,
                        lanBaseUrl = c.getString(3),
                        backendBaseUrl = c.getString(4),
                        apiToken = "",
                        hwVersion = c.getString(5),
                        fwVersion = c.getString(6),
                        isActive = c.getInt(7) != 0,
                        lastSeenEpochMs = c.getLong(8),
                        pollIntervalSec = c.getInt(9)
                    )
                )
            }
        }
        return out
    }

    fun updateDeviceVersionsAndSeen(deviceId: String, hwVersion: String, fwVersion: String, seenEpochMs: Long) {
        val cv = ContentValues().apply {
            put("hw_version", hwVersion)
            put("fw_version", fwVersion)
            put("last_seen_epoch_ms", seenEpochMs)
        }
        writableDatabase.update("devices", cv, "device_id = ?", arrayOf(deviceId))
    }

    // ---------- channels_meta ----------

    fun upsertChannelMeta(deviceId: String, channelId: Int, customName: String, installed: Boolean) {
        val cv = ContentValues().apply {
            put("device_id", deviceId)
            put("channel_id", channelId)
            put("custom_name", customName)
            put("installed", if (installed) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("channels_meta", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getChannelsMeta(deviceId: String): Map<Int, Pair<String, Boolean>> {
        val map = mutableMapOf<Int, Pair<String, Boolean>>()
        readableDatabase.rawQuery(
            "SELECT channel_id, custom_name, installed FROM channels_meta WHERE device_id = ?",
            arrayOf(deviceId)
        ).use { c ->
            while (c.moveToNext()) {
                map[c.getInt(0)] = c.getString(1) to (c.getInt(2) != 0)
            }
        }
        return map
    }

    fun ensureDefaultChannelMeta(deviceId: String) {
        val existing = getChannelsMeta(deviceId)
        for (chId in 1..3) {
            if (!existing.containsKey(chId)) {
                val spec = V4HardwareSpec.pinInfoOf(chId)
                upsertChannelMeta(
                    deviceId = deviceId,
                    channelId = chId,
                    customName = ChannelSnapshot.defaultName(chId),
                    installed = spec.defaultInstalled
                )
            }
        }
    }

    // ---------- telemetry_samples ----------

    fun insertTelemetrySamples(samples: List<TelemetrySample>) {
        if (samples.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (s in samples) {
                val cv = ContentValues().apply {
                    put("device_id", s.deviceId)
                    put("channel_id", s.channelId)
                    put("epoch_ms", s.epochMs)
                    put("raw", s.raw)
                    if (s.moisturePct != null) put("moisture_pct", s.moisturePct) else putNull("moisture_pct")
                    if (s.batVolt != null) put("bat_volt", s.batVolt) else putNull("bat_volt")
                    put("is_online", if (s.isOnline) 1 else 0)
                }
                db.insert("telemetry_samples", null, cv)
            }
            // 控制单设备历史体积（保留最近 2400 条采样）
            val deviceId = samples.first().deviceId
            db.execSQL(
                """
                DELETE FROM telemetry_samples
                WHERE device_id = ? AND id NOT IN (
                    SELECT id FROM telemetry_samples WHERE device_id = ? ORDER BY epoch_ms DESC LIMIT 2400
                )
                """.trimIndent(),
                arrayOf(deviceId, deviceId)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun queryTelemetry(deviceId: String, channelId: Int, sinceEpochMs: Long, limit: Int = 360): List<TelemetrySample> {
        val out = mutableListOf<TelemetrySample>()
        readableDatabase.rawQuery(
            """
            SELECT id, device_id, channel_id, epoch_ms, raw, moisture_pct, bat_volt, is_online
            FROM telemetry_samples
            WHERE device_id = ? AND channel_id = ? AND epoch_ms >= ?
            ORDER BY epoch_ms ASC
            LIMIT ?
            """.trimIndent(),
            arrayOf(deviceId, channelId.toString(), sinceEpochMs.toString(), limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    TelemetrySample(
                        id = c.getLong(0),
                        deviceId = c.getString(1),
                        channelId = c.getInt(2),
                        epochMs = c.getLong(3),
                        raw = c.getInt(4),
                        moisturePct = if (c.isNull(5)) null else c.getInt(5),
                        batVolt = if (c.isNull(6)) null else c.getDouble(6),
                        isOnline = c.getInt(7) != 0
                    )
                )
            }
        }
        return out
    }

    // ---------- watering_events (INSERT OR IGNORE 幂等) ----------

    fun insertEventsIdempotent(events: List<WateringEvent>): Int {
        if (events.isEmpty()) return 0
        var inserted = 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (e in events) {
                val cv = ContentValues().apply {
                    put("device_id", e.deviceId)
                    put("event_id", e.eventId)
                    put("channel_id", e.channelId)
                    put("source", e.source)
                    put("source_tag", e.tag.name)
                    put("rtc_sec", e.rtcSec)
                    put("epoch_ms", e.epochMs)
                    put("actual_on_ms", e.actualOnMs)
                    put("end_reason", SafetyRules.redactSensitive(e.endReason))
                    put("fault_flags", e.faultFlags)
                }
                val rowId = db.insertWithOnConflict("watering_events", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                if (rowId != -1L) inserted++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return inserted
    }

    fun getMaxEventId(deviceId: String): Long {
        readableDatabase.rawQuery(
            "SELECT MAX(event_id) FROM watering_events WHERE device_id = ?",
            arrayOf(deviceId)
        ).use { c ->
            return if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
        }
    }

    fun queryEvents(deviceId: String, channelFilter: Int?, sinceEpochMs: Long): List<WateringEvent> {
        val out = mutableListOf<WateringEvent>()
        val args = if (channelFilter != null && channelFilter in 1..3) {
            arrayOf(deviceId, channelFilter.toString(), sinceEpochMs.toString())
        } else {
            arrayOf(deviceId, sinceEpochMs.toString())
        }
        val sql = if (channelFilter != null && channelFilter in 1..3) {
            """
            SELECT event_id, device_id, channel_id, source, source_tag, rtc_sec, epoch_ms, actual_on_ms, end_reason, fault_flags
            FROM watering_events
            WHERE device_id = ? AND channel_id = ? AND epoch_ms >= ?
            ORDER BY epoch_ms DESC, event_id DESC
            LIMIT 200
            """.trimIndent()
        } else {
            """
            SELECT event_id, device_id, channel_id, source, source_tag, rtc_sec, epoch_ms, actual_on_ms, end_reason, fault_flags
            FROM watering_events
            WHERE device_id = ? AND epoch_ms >= ?
            ORDER BY epoch_ms DESC, event_id DESC
            LIMIT 200
            """.trimIndent()
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val tag = runCatching { EventSourceTag.valueOf(c.getString(4)) }.getOrDefault(EventSourceTag.DEVICE_EVENT)
                out.add(
                    WateringEvent(
                        eventId = c.getLong(0),
                        deviceId = c.getString(1),
                        channelId = c.getInt(2),
                        source = c.getString(3),
                        tag = tag,
                        rtcSec = c.getLong(5),
                        epochMs = c.getLong(6),
                        actualOnMs = c.getLong(7),
                        endReason = c.getString(8),
                        faultFlags = c.getInt(9)
                    )
                )
            }
        }
        return out
    }

    // ---------- command_audit (脱敏摘要) ----------

    fun upsertCommandAudit(audit: CommandAudit) {
        val cv = ContentValues().apply {
            put("command_id", audit.commandId)
            put("device_id", audit.deviceId)
            put("channel_id", audit.channelId)
            put("action", audit.action)
            put("status", audit.status.name)
            if (audit.httpCode != null) put("http_code", audit.httpCode) else putNull("http_code")
            put("summary", SafetyRules.redactSensitive(audit.summary))
            put("created_epoch_ms", audit.createdEpochMs)
            put("updated_epoch_ms", audit.updatedEpochMs)
            if (audit.ttlSec != null) put("ttl_sec", audit.ttlSec) else putNull("ttl_sec")
        }
        writableDatabase.insertWithOnConflict("command_audit", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listRecentCommands(deviceId: String, limit: Int = 50): List<CommandAudit> {
        val out = mutableListOf<CommandAudit>()
        readableDatabase.rawQuery(
            """
            SELECT command_id, device_id, channel_id, action, status, http_code, summary, created_epoch_ms, updated_epoch_ms, ttl_sec
            FROM command_audit
            WHERE device_id = ?
            ORDER BY updated_epoch_ms DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(deviceId, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val st = runCatching { CmdStatus.valueOf(c.getString(4)) }.getOrDefault(CmdStatus.UNCONFIRMED)
                out.add(
                    CommandAudit(
                        commandId = c.getString(0),
                        deviceId = c.getString(1),
                        channelId = c.getInt(2),
                        action = c.getString(3),
                        status = st,
                        httpCode = if (c.isNull(5)) null else c.getInt(5),
                        summary = c.getString(6),
                        createdEpochMs = c.getLong(7),
                        updatedEpochMs = c.getLong(8),
                        ttlSec = if (c.isNull(9)) null else c.getInt(9)
                    )
                )
            }
        }
        return out
    }

    companion object {
        const val DB_NAME = "waters3_v4_manager.db"
        const val DB_VERSION = 1
    }
}
