package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
/**
 * A pixel painter used to bake every sprite at startup.
 *
 * The game ships no image files: all art is drawn here with primitive pixel
 * shapes (discs, rects, ellipses, lines), which keeps the style perfectly
 * consistent, guarantees integer-pixel edges and makes the characters easy to
 * retune. All artwork is original.
 */
class SpriteBrush(val width: Int, val height: Int) {

    val pixmap = Pixmap(width, height, Pixmap.Format.RGBA8888)

    init {
        // Compositing is done by hand below, so the painter must not blend twice.
        pixmap.setBlending(Pixmap.Blending.None)
        pixmap.setColor(0f, 0f, 0f, 0f)
        pixmap.fill()
    }

    fun px(x: Int, y: Int, color: Color) {
        if (x < 0 || y < 0 || x >= width || y >= height) return
        pixmap.setColor(color)
        pixmap.drawPixel(x, y)
    }

    /** Pixel with reduced opacity, for soft glows and shadows. */
    fun px(x: Int, y: Int, color: Color, alpha: Float) {
        if (alpha >= 0.999f) {
            px(x, y, color)
            return
        }
        if (alpha <= 0.001f) return
        val existing = pixmap.getPixel(x, y)
        // Pixmap.getPixel returns RGBA packed as (r<<24)|(g<<16)|(b<<8)|a.
        val sourceAlpha = (color.a * alpha).coerceIn(0f, 1f)
        if (existing == 0) {
            pixmap.setColor(Color(color.r, color.g, color.b, sourceAlpha))
            pixmap.drawPixel(x, y)
            return
        }
        val backR = ((existing shr 24) and 0xFF) / 255f
        val backG = ((existing shr 16) and 0xFF) / 255f
        val backB = ((existing shr 8) and 0xFF) / 255f
        val backA = (existing and 0xFF) / 255f
        // Source-over compositing, done explicitly for predictable results.
        val outAlpha = sourceAlpha + backA * (1f - sourceAlpha)
        fun mix(front: Float, back: Float) =
            if (outAlpha <= 0f) 0f else (front * sourceAlpha + back * backA * (1f - sourceAlpha)) / outAlpha
        pixmap.setColor(
            Color(
                mix(color.r, backR).coerceIn(0f, 1f),
                mix(color.g, backG).coerceIn(0f, 1f),
                mix(color.b, backB).coerceIn(0f, 1f),
                outAlpha.coerceIn(0f, 1f),
            )
        )
        pixmap.drawPixel(x, y)
    }

    fun rect(x: Int, y: Int, w: Int, h: Int, color: Color) {
        for (row in y until y + h) for (column in x until x + w) px(column, row, color)
    }

    fun rectBorder(x: Int, y: Int, w: Int, h: Int, color: Color) {
        for (column in x until x + w) {
            px(column, y, color)
            px(column, y + h - 1, color)
        }
        for (row in y until y + h) {
            px(x, row, color)
            px(x + w - 1, row, color)
        }
    }

    fun roundedRect(x: Int, y: Int, w: Int, h: Int, corner: Int, color: Color) {
        rect(x + corner, y, w - corner * 2, h, color)
        rect(x, y + corner, w, h - corner * 2, color)
        // Corner quadrants: shave the exact corner pixels away.
        for (step in 0 until corner) {
            rect(x + step, y + corner - step - 1, w - 2 * step, 1, color)
            rect(x + step, y + h - corner + step, w - 2 * step, 1, color)
        }
    }

    fun disc(centerX: Int, centerY: Int, radius: Int, color: Color) {
        for (row in centerY - radius..centerY + radius) {
            val dy = row - centerY
            val span = kotlin.math.sqrt((radius * radius - dy * dy).coerceAtLeast(0).toFloat())
            val half = span.roundToInt()
            for (column in centerX - half..centerX + half) px(column, row, color)
        }
    }

    /** Filled disc with a one-pixel outline; the standard sprite building block. */
    fun outlinedDisc(centerX: Int, centerY: Int, radius: Int, fill: Color, outline: Color) {
        ring(centerX, centerY, radius + 1, outline)
        disc(centerX, centerY, radius, fill)
    }

    fun ring(centerX: Int, centerY: Int, radius: Int, color: Color) {
        if (radius <= 0) {
            px(centerX, centerY, color)
            return
        }
        var x = radius
        var y = 0
        var decision = 1 - radius
        while (x >= y) {
            plotOctagon(centerX, centerY, x, y, color)
            y++
            decision = if (decision < 0) decision + 2 * y + 1 else {
                x--
                decision + 2 * (y - x) + 1
            }
        }
    }

    private fun plotOctagon(cx: Int, cy: Int, x: Int, y: Int, color: Color) {
        px(cx + x, cy + y, color); px(cx - x, cy + y, color)
        px(cx + x, cy - y, color); px(cx - x, cy - y, color)
        px(cx + y, cy + x, color); px(cx - y, cy + x, color)
        px(cx + y, cy - x, color); px(cx - y, cy - x, color)
    }

    fun ellipse(centerX: Int, centerY: Int, radiusX: Int, radiusY: Int, color: Color) {
        for (row in centerY - radiusY..centerY + radiusY) {
            val normalized = (row - centerY).toFloat() / radiusY
            val half = (radiusX * kotlin.math.sqrt((1f - normalized * normalized).coerceAtLeast(0f))).roundToInt()
            for (column in centerX - half..centerX + half) px(column, row, color)
        }
    }

    fun line(x0: Int, y0: Int, x1: Int, y1: Int, color: Color) {
        var dx = abs(x1 - x0)
        var dy = -abs(y1 - y0)
        var sx = if (x0 < x1) 1 else -1
        var sy = if (y0 < y1) 1 else -1
        var error = dx + dy
        var x = x0
        var y = y0
        while (true) {
            px(x, y, color)
            if (x == x1 && y == y1) return
            val doubled = 2 * error
            if (doubled >= dy) {
                error += dy
                x += sx
            }
            if (doubled <= dx) {
                error += dx
                y += sy
            }
        }
    }

    /** Filled triangle, used for spikes, fangs and flame tips. */
    fun tri(x0: Int, y0: Int, x1: Int, y1: Int, x2: Int, y2: Int, color: Color) {
        val minX = minOf(x0, x1, x2)
        val maxX = maxOf(x0, x1, x2)
        val minY = minOf(y0, y1, y2)
        val maxY = maxOf(y0, y1, y2)
        val doubleArea = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
        if (doubleArea == 0) return
        for (row in minY..maxY) {
            for (column in minX..maxX) {
                val sample = column + 0.5f
                val rowSample = row + 0.5f
                val w0 = ((x1 - x0) * (rowSample - y0) - (y1 - y0) * (sample - x0)).toFloat() / doubleArea
                val w1 = ((x2 - x1) * (rowSample - y1) - (y2 - y1) * (sample - x1)).toFloat() / doubleArea
                if (w0 >= 0f && w1 >= 0f && (1f - w0 - w1) >= 0f ||
                    w0 <= 0f && w1 <= 0f && (1f - w0 - w1) <= 0f
                ) {
                    px(column, row, color)
                }
            }
        }
    }

    /** Radial glow: strongest in the middle, fading to transparent. */
    fun glow(centerX: Int, centerY: Int, radius: Int, color: Color) {
        for (row in centerY - radius..centerY + radius) {
            for (column in centerX - radius..centerX + radius) {
                val distance = kotlin.math.hypot((column - centerX).toDouble(), (row - centerY).toDouble()).toFloat()
                if (distance > radius) continue
                val falloff = (1f - distance / radius).let { it * it }
                px(column, row, color, falloff)
            }
        }
    }

    /** Horizontal shading band, used to give flat bodies some volume. */
    fun shadeBottom(x: Int, y: Int, w: Int, h: Int, color: Color, rows: Int) {
        for (row in y + h - rows until y + h) for (column in x until x + w) px(column, row, color, 0.4f)
    }
}

/** Shared palette. Kept small so the whole game looks like one hand. */
object Palette {
    val OUTLINE = Color(0.06f, 0.07f, 0.11f, 1f)
    val BONE = Color(0.95f, 0.96f, 0.98f, 1f)
    val BONE_SHADE = Color(0.74f, 0.79f, 0.86f, 1f)
    val JACKET = Color(0.19f, 0.49f, 0.92f, 1f)
    val JACKET_DARK = Color(0.10f, 0.31f, 0.65f, 1f)
    val SHIRT = Color(0.93f, 0.95f, 0.99f, 1f)
    val SHORTS = Color(0.24f, 0.28f, 0.38f, 1f)
    val CYAN = Color(0.47f, 0.90f, 1f, 1f)
    val CYAN_PALE = Color(0.78f, 0.96f, 1f, 1f)
    val BLUE_CORE = Color(0.25f, 0.55f, 1f, 1f)
    val PETAL = Color(1f, 0.83f, 0.31f, 1f)
    val PETAL_DARK = Color(0.80f, 0.56f, 0.10f, 1f)
    val LEAF = Color(0.27f, 0.72f, 0.36f, 1f)
    val LEAF_DARK = Color(0.12f, 0.44f, 0.23f, 1f)
    val LEAF_LIGHT = Color(0.56f, 0.87f, 0.48f, 1f)
    val MOUTH = Color(0.55f, 0.13f, 0.20f, 1f)
    val TOOTH = Color(0.98f, 0.97f, 0.92f, 1f)
    val RED = Color(1f, 0.30f, 0.36f, 1f)
    val POT = Color(0.72f, 0.33f, 0.22f, 1f)
    val POT_DARK = Color(0.48f, 0.20f, 0.14f, 1f)
    val SLIME = Color(0.60f, 0.86f, 0.36f, 1f)
    val WHITE = Color(1f, 1f, 1f, 1f)
    val BLACK = Color(0f, 0f, 0f, 1f)

    /** Deterministic speckle so baked textures never change between runs. */
    fun jitter(base: Color, amount: Float, seed: Int): Color {
        val wave = sin(seed * 12.9898f) * 43758.5453f
        val noise = (wave - kotlin.math.floor(wave)) * 2f - 1f
        return Color(
            (base.r + noise * amount).coerceIn(0f, 1f),
            (base.g + noise * amount * 0.8f).coerceIn(0f, 1f),
            (base.b - noise * amount * 0.6f).coerceIn(0f, 1f),
            base.a,
        )
    }
}
