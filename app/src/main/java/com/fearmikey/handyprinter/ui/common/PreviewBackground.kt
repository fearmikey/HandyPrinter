package com.fearmikey.handyprinter.ui.common

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.scale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Background behind a plate preview, chosen from the rendered model's own color so dark
 * filament isn't lost on a dark surface (and white filament on a light one).
 *
 * The plate PNGs have a transparent background; the average of their opaque pixels is the
 * filament color as rendered (shading included, several filaments blended). The background is
 * a light or dark neutral, lightly tinted with that hue, whichever contrasts more.
 * Pure ARGB math, no Android color APIs, so it's unit-testable on the JVM.
 */
object PreviewBackground {
    private const val SAMPLE_PX = 48
    private const val OPAQUE_ALPHA = 200
    private const val LIGHT_L = 0.90f
    private const val DARK_L = 0.16f

    /** Average color of the opaque pixels, or null when (almost) nothing is opaque. */
    fun averageOpaque(pixels: IntArray): Int? {
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        for (p in pixels) {
            if ((p ushr 24) < OPAQUE_ALPHA) continue
            r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF; n++
        }
        if (n < 8) return null
        return argb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }

    /** ARGB background for a subject of color [subject]. */
    fun backgroundFor(subject: Int): Int {
        val (h, s, _) = hsl(subject)
        // A hint of the filament's hue, never saturated enough to compete with the model.
        val tint = min(s * 0.35f, 0.22f)
        val light = fromHsl(h, tint, LIGHT_L)
        val dark = fromHsl(h, tint, DARK_L)
        return if (contrast(subject, light) >= contrast(subject, dark)) light else dark
    }

    /** Samples a small copy of [bitmap]; null if it has no opaque content (e.g. a blank render). */
    fun subjectColor(bitmap: Bitmap): Int? {
        val w = SAMPLE_PX
        val h = max(1, SAMPLE_PX * bitmap.height / max(1, bitmap.width))
        val small = bitmap.scale(w, h)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()
        return averageOpaque(px)
    }

    internal fun luminance(c: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }

    /** WCAG contrast ratio, 1..21. */
    internal fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun hsl(c: Int): Triple<Float, Float, Float> {
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        val d = mx - mn
        if (d == 0f) return Triple(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (mx) {
            r -> ((g - b) / d).mod(6f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        return Triple(h, s, l)
    }

    private fun fromHsl(h: Float, s: Float, l: Float): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f).mod(2f) - 1f))
        val m = l - c / 2f
        val (r, g, b) = when ((h / 60f).toInt().coerceIn(0, 5)) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun to8(v: Float) = ((v + m) * 255f).toInt().coerceIn(0, 255)
        return argb(to8(r), to8(g), to8(b))
    }
}

/**
 * Background for [bitmap]'s plate preview, animated when the plate changes; [fallback] when the
 * image has no opaque content.
 */
@Composable
fun rememberPreviewBackground(bitmap: Bitmap, fallback: Color): Color {
    val target = remember(bitmap, fallback) {
        PreviewBackground.subjectColor(bitmap)?.let { Color(PreviewBackground.backgroundFor(it)) } ?: fallback
    }
    val animated by animateColorAsState(target, label = "previewBackground")
    return animated
}
