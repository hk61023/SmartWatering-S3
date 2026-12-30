package com.smartwatering.v4.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * WS2812 预设精选色块
 */
data class LedColorPreset(
    val name: String,
    val hex: String
)

/**
 * 纯 Kotlin HSV/RGB/HEX 颜色工具（无 Android Color 依赖，便于 JVM 单元测试直接验证）。
 */
object ColorUtils {

    val LED_PRESETS: List<LedColorPreset> = listOf(
        LedColorPreset("翠绿", "#00FF40"),
        LedColorPreset("松石绿", "#0F766E"),
        LedColorPreset("天空蓝", "#0066FF"),
        LedColorPreset("冰青", "#06B6D4"),
        LedColorPreset("暖琥珀", "#F59E0B"),
        LedColorPreset("珊瑚橙", "#F97316"),
        LedColorPreset("柔紫", "#A855F7"),
        LedColorPreset("纯白", "#FFFFFF")
    )

    /**
     * HSV -> `#RRGGBB` 大写字符串
     * @param h 色相 0..360（自动归一化取模）
     * @param s 饱和度 0..1
     * @param v 明度 0..1
     */
    fun hsvToHex(h: Float, s: Float, v: Float): String {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val valC = v.coerceIn(0f, 1f)

        val c = valC * sat
        val x = c * (1f - abs((hue / 60f) % 2f - 1f))
        val m = valC - c

        val (r1, g1, b1) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return String.format("#%02X%02X%02X", r, g, b)
    }

    /**
     * `#RRGGBB` -> `[h(0..360), s(0..1), v(0..1)]`
     * 非法输入安全回退至松石绿 `#0F766E` 对应 HSV。
     */
    fun hexToHsv(hex: String): FloatArray {
        val rgb = parseHexToRgb(hex) ?: Triple(0x0F, 0x76, 0x6E)
        val r = rgb.first / 255f
        val g = rgb.second / 255f
        val b = rgb.third / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val h = when {
            delta <= 1e-6f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val s = if (maxC <= 1e-6f) 0f else delta / maxC
        val v = maxC
        return floatArrayOf(h, s, v)
    }

    /**
     * 解析 `#RRGGBB` 或 `RRGGBB`（大小写不敏感）为 RGB 0..255，非法返回 null。
     */
    fun parseHexToRgb(hex: String): Triple<Int, Int, Int>? {
        val cleaned = hex.trim().removePrefix("#")
        if (cleaned.length != 6) return null
        if (!cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return runCatching {
            val r = cleaned.substring(0, 2).toInt(16)
            val g = cleaned.substring(2, 4).toInt(16)
            val b = cleaned.substring(4, 6).toInt(16)
            Triple(r, g, b)
        }.getOrNull()
    }

    /**
     * 规范化 HEX 字符串为 `#RRGGBB` 大写，非法返回 null。
     */
    fun normalizeHex(hex: String): String? {
        val rgb = parseHexToRgb(hex) ?: return null
        return String.format("#%02X%02X%02X", rgb.first, rgb.second, rgb.third)
    }
}
