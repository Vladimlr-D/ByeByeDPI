package io.github.romanvht.byedpi.ui

import kotlin.math.pow
import kotlin.math.roundToInt

/** Pure color calculations, shared by preview and actual surfaces. All resulting
 * colors are opaque, including simulated panel translucency over the window. */
internal object AppearanceColors {
    private val light = mapOf("blue" to 0xFF174DAB.toInt(), "violet" to 0xFF6542A7.toInt(),
        "amber" to 0xFF805100.toInt(), "rose" to 0xFFA32753.toInt(), "green" to 0xFF24682E.toInt())
    private val dark = mapOf("blue" to 0xFF9AC0FF.toInt(), "violet" to 0xFFC9ADFF.toInt(),
        "amber" to 0xFFFFCF80.toInt(), "rose" to 0xFFFFA9C3.toInt(), "green" to 0xFF99E5A0.toInt())

    fun blend(foreground: Int, background: Int, percent: Int): Int {
        val weight = percent.coerceIn(0, 100) / 100.0
        fun channel(shift: Int): Int = (((foreground ushr shift) and 255) * weight +
            ((background ushr shift) and 255) * (1 - weight)).roundToInt()
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val x = ((color ushr shift) and 255) / 255.0
            return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
        }
        return channel(16) * 0.2126 + channel(8) * 0.7152 + channel(0) * 0.0722
    }

    fun contrast(first: Int, second: Int): Double {
        val a = luminance(first)
        val b = luminance(second)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    fun accent(name: String, isDark: Boolean, fallback: Int, surfaces: List<Int>): Int {
        val requested = (if (isDark) dark else light)[name] ?: return fallback
        if (surfaces.all { contrast(requested, it) >= 4.5 }) return requested
        val neutral = if (isDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        return (10..100 step 10).map { blend(neutral, requested, it) }
            .firstOrNull { candidate -> surfaces.all { contrast(candidate, it) >= 4.5 } }
            ?: fallback
    }
}
