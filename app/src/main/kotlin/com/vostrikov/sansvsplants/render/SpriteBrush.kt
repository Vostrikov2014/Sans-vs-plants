package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A shape painter used to bake every sprite at startup.
 *
 * The game ships no image files: all art is drawn here from primitive shapes (discs,
 * boxes, capsules, triangles, gradients), which keeps the style perfectly consistent and
 * makes the characters easy to retune. All artwork is original.
 *
 * Shapes are authored in **design units** - the same 20x26 grid Sans was always drawn on,
 * so nothing downstream had to be re-measured - but they are rasterised at [SCALE] texels
 * per unit with analytic coverage anti-aliasing: an edge fades across one texel instead of
 * stepping one whole unit. Baked that way and sampled with linear filtering, the sprites
 * read as smooth art at any screen density instead of as enlarged pixel blocks, while every
 * call site still sizes a sprite by its design dimensions (see [ArtAtlas.SmoothRegion]).
 */
class SpriteBrush(val width: Int, val height: Int) {

    /** Texels of the baked pixmap per design unit. */
    val pixelWidth = width * SCALE
    val pixelHeight = height * SCALE

    val pixmap = Pixmap(pixelWidth, pixelHeight, Pixmap.Format.RGBA8888)
    private val buffer: ByteBuffer = pixmap.pixels

    /** Half a texel in design units: the reach of the anti-aliasing feather. */
    private val half = 0.5f / SCALE

    init {
        // Compositing is done by hand below, so the painter must not blend twice.
        pixmap.setBlending(Pixmap.Blending.None)
        pixmap.setColor(0f, 0f, 0f, 0f)
        pixmap.fill()
    }

    // ---------------------------------------------------------------------
    // The rasteriser: one anti-aliased source-over plot per output texel
    // ---------------------------------------------------------------------

    /**
     * Plots a single texel with [coverage] of [color] over whatever is already there.
     *
     * The sheet stores straight (non-premultiplied) alpha, which is exactly what
     * SpriteBatch blends with by default (SRC_ALPHA / ONE_MINUS_SRC_ALPHA).
     */
    private fun blend(tx: Int, ty: Int, r: Float, g: Float, b: Float, coverage: Float) {
        if (tx < 0 || ty < 0 || tx >= pixelWidth || ty >= pixelHeight) return
        val srcA = if (coverage > 1f) 1f else coverage
        if (srcA <= ALPHA_CUTOFF) return
        val index = (ty * pixelWidth + tx) * 4
        val backA = (buffer.get(index + 3).toInt() and 0xFF) * INV255
        val outA = srcA + backA * (1f - srcA)
        val keep = (1f - srcA) * backA

        fun channel(src: Float, dst: Int): Byte {
            val value = (src * srcA + dst * INV255 * keep) / outA
            return ((if (value < 0f) 0f else value) * 255f).roundToInt().coerceIn(0, 255).toByte()
        }

        buffer.put(index, channel(r, buffer.get(index).toInt() and 0xFF))
        buffer.put(index + 1, channel(g, buffer.get(index + 1).toInt() and 0xFF))
        buffer.put(index + 2, channel(b, buffer.get(index + 2).toInt() and 0xFF))
        buffer.put(index + 3, (outA * 255f).roundToInt().coerceIn(0, 255).toByte())
    }

    /**
     * The workhorse: an axis-aligned box in design units, with the coverage of every texel
     * computed as the exact overlap fraction of its own area. Integer boxes therefore come
     * out hard-edged and fractional ones soft, which is what makes hand-placed details and
     * smooth shapes live together.
     */
    fun rectf(x: Float, y: Float, w: Float, h: Float, color: Color, alpha: Float = 1f) {
        if (w <= 0f || h <= 0f) return
        val a = color.a * alpha
        if (a <= ALPHA_CUTOFF) return
        val tx0 = floor((x - half) * SCALE).toInt()
        val tx1 = ceil((x + w + half) * SCALE).toInt() - 1
        val ty0 = floor((y - half) * SCALE).toInt()
        val ty1 = ceil((y + h + half) * SCALE).toInt() - 1
        for (ty in ty0..ty1) {
            val centreY = (ty + 0.5f) * UNIT
            val coverY = (min(y + h, centreY + half) - max(y, centreY - half)) * SCALE
            if (coverY <= 0f) continue
            for (tx in tx0..tx1) {
                val centreX = (tx + 0.5f) * UNIT
                val coverX = (min(x + w, centreX + half) - max(x, centreX - half)) * SCALE
                blend(tx, ty, color.r, color.g, color.b, a * coverX * coverY)
            }
        }
    }

    /**
     * Ellipse (and therefore disc) with a one-texel feather along the real curve: the
     * distance of a texel centre to the boundary is taken as (1 - q) / |grad q| of the
     * implicit function, which is exact for a circle and sub-texel accurate for any
     * eccentricity used in this art set.
     */
    fun ellipsef(cx: Float, cy: Float, radiusX: Float, radiusY: Float, color: Color, alpha: Float = 1f) =
        ellipsef(cx, cy, radiusX, radiusY, 0f, color, alpha)

    /**
     * Ellipse whose major axis is turned by [angle] radians, in the same y-down space the
     * shapes are authored in.
     *
     * Leaves, petals and blades of grass are all this one shape. Without the turn every organic
     * form had to stand upright or lie flat, and a lean had to be faked out of stacked triangles,
     * which is the shortest route back to the paper-cut look this art set is trying to leave
     * behind. The signed distance is measured in the frame of the ellipse, so the feather stays
     * exactly one texel at any angle.
     */
    fun ellipsef(
        cx: Float,
        cy: Float,
        radiusX: Float,
        radiusY: Float,
        angle: Float,
        color: Color,
        alpha: Float = 1f,
    ) {
        if (radiusX <= 0f || radiusY <= 0f) return
        val a = color.a * alpha
        if (a <= ALPHA_CUTOFF) return
        val feather = 1.5f * UNIT
        // The widest the turned ellipse can reach is its larger semi-axis, whichever way it points.
        val reach = max(radiusX, radiusY) + half + feather
        val tx0 = floor((cx - reach) * SCALE).toInt()
        val tx1 = ceil((cx + reach) * SCALE).toInt() - 1
        val ty0 = floor((cy - reach) * SCALE).toInt()
        val ty1 = ceil((cy + reach) * SCALE).toInt() - 1
        val cosA = cos(angle)
        val sinA = sin(angle)
        val limit = feather / min(radiusX, radiusY)
        for (ty in ty0..ty1) {
            val dy = (ty + 0.5f) * UNIT - cy
            for (tx in tx0..tx1) {
                val dx = (tx + 0.5f) * UNIT - cx
                // Into the frame of the ellipse, out of it again for the gradient.
                val lx = dx * cosA + dy * sinA
                val ly = -dx * sinA + dy * cosA
                val nx = lx / radiusX
                val ny = ly / radiusY
                val q = sqrt(nx * nx + ny * ny)
                if (q > 1f + limit) continue
                val gx = lx / (radiusX * radiusX)
                val gy = ly / (radiusY * radiusY)
                val wx = gx * cosA - gy * sinA
                val wy = gx * sinA + gy * cosA
                val gradient = sqrt(wx * wx + wy * wy)
                val distance = if (gradient > 1e-5f) (1f - q) / gradient else (1f - q) * min(radiusX, radiusY)
                blend(tx, ty, color.r, color.g, color.b, a * (distance * SCALE + 0.5f).coerceIn(0f, 1f))
            }
        }
    }

    fun discf(cx: Float, cy: Float, radius: Float, color: Color, alpha: Float = 1f) =
        ellipsef(cx, cy, radius, radius, color, alpha)

    /**
     * A round-capped stroke from one point to another: arms, legs, stems, branches and
     * grass blades are all this one shape, which is what lets the world art stay smooth.
     */
    fun capsule(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, color: Color, alpha: Float = 1f) {
        if (radius <= 0f) return
        val a = color.a * alpha
        if (a <= ALPHA_CUTOFF) return
        val dx = x1 - x0
        val dy = y1 - y0
        val lengthSquared = dx * dx + dy * dy
        val lo = radius + half
        val tx0 = floor((min(x0, x1) - lo) * SCALE).toInt()
        val tx1 = ceil((max(x0, x1) + lo) * SCALE).toInt() - 1
        val ty0 = floor((min(y0, y1) - lo) * SCALE).toInt()
        val ty1 = ceil((max(y0, y1) + lo) * SCALE).toInt() - 1
        for (ty in ty0..ty1) {
            val py = (ty + 0.5f) * UNIT
            for (tx in tx0..tx1) {
                val px = (tx + 0.5f) * UNIT
                var t = if (lengthSquared > 1e-6f) ((px - x0) * dx + (py - y0) * dy) / lengthSquared else 0f
                t = t.coerceIn(0f, 1f)
                val nearX = x0 + dx * t
                val nearY = y0 + dy * t
                val ox = px - nearX
                val oy = py - nearY
                val distance = radius - sqrt(ox * ox + oy * oy)
                blend(tx, ty, color.r, color.g, color.b, a * (distance * SCALE + 0.5f).coerceIn(0f, 1f))
            }
        }
    }

    /** Filled triangle with feathered edges; spikes, fangs, flames and brows. */
    fun trif(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, color: Color, alpha: Float = 1f) {
        val a = color.a * alpha
        if (a <= ALPHA_CUTOFF) return
        val edge = edgeFunctions(x0, y0, x1, y1, x2, y2) ?: return
        val tx0 = floor((minOf(x0, x1, x2) - 1f) * SCALE).toInt()
        val tx1 = ceil((maxOf(x0, x1, x2) + 1f) * SCALE).toInt() - 1
        val ty0 = floor((minOf(y0, y1, y2) - 1f) * SCALE).toInt()
        val ty1 = ceil((maxOf(y0, y1, y2) + 1f) * SCALE).toInt() - 1
        for (ty in ty0..ty1) {
            val py = (ty + 0.5f) * UNIT
            for (tx in tx0..tx1) {
                val px = (tx + 0.5f) * UNIT
                var inside = true
                var distance = Float.MAX_VALUE
                for (e in 0 until 3) {
                    val lineX = edge[e * 3]
                    val lineY = edge[e * 3 + 1]
                    val side = lineX * px + lineY * py + edge[e * 3 + 2]
                    if (side < 0f) inside = false
                    // Signed distance to the edge line, positive on the inside: the nearest
                    // of the three is the boundary distance anywhere but at a corner, where
                    // the tip simply comes out a hair rounder.
                    val normalise = sqrt(lineX * lineX + lineY * lineY)
                    val d = side / normalise
                    if (d < distance) distance = d
                    if (!inside && distance < -1.5f * UNIT) break
                }
                val coverage = if (inside) 1f else (0.5f + distance * SCALE).coerceIn(0f, 1f)
                if (coverage > 0f) blend(tx, ty, color.r, color.g, color.b, a * coverage)
            }
        }
    }

    /**
     * Three half-planes whose intersection is the triangle, each stored as an (a, b, c)
     * line equation flipped so that the opposite vertex sits on the positive side.
     */
    private fun edgeFunctions(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float): FloatArray? {
        val area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
        if (abs(area) < 1e-4f) return null
        val out = FloatArray(9)
        val xs = floatArrayOf(x0, x1, x2)
        val ys = floatArrayOf(y0, y1, y2)
        for (e in 0 until 3) {
            val from = e
            val to = (e + 1) % 3
            val other = (e + 2) % 3
            var lineX = ys[to] - ys[from]
            var lineY = -(xs[to] - xs[from])
            var lineC = -(lineX * xs[from] + lineY * ys[from])
            if (lineX * xs[other] + lineY * ys[other] + lineC < 0f) {
                lineX = -lineX
                lineY = -lineY
                lineC = -lineC
            }
            out[e * 3] = lineX
            out[e * 3 + 1] = lineY
            out[e * 3 + 2] = lineC
        }
        return out
    }

    /** Rounded box: the plate under every button, panel and pot. */
    fun roundedBox(x: Float, y: Float, w: Float, h: Float, corner: Float, color: Color, alpha: Float = 1f) {
        if (w <= 0f || h <= 0f) return
        val radius = min(min(w, h) * 0.5f, corner)
        val a = color.a * alpha
        if (a <= ALPHA_CUTOFF) return
        val tx0 = floor((x - half) * SCALE).toInt()
        val tx1 = ceil((x + w + half) * SCALE).toInt() - 1
        val ty0 = floor((y - half) * SCALE).toInt()
        val ty1 = ceil((y + h + half) * SCALE).toInt() - 1
        val centreX = x + w * 0.5f
        val centreY = y + h * 0.5f
        val innerX = w * 0.5f - radius
        val innerY = h * 0.5f - radius
        for (ty in ty0..ty1) {
            val py = (ty + 0.5f) * UNIT
            for (tx in tx0..tx1) {
                val px = (tx + 0.5f) * UNIT
                val qx = abs(px - centreX) - innerX
                val qy = abs(py - centreY) - innerY
                val ox = max(qx, 0f)
                val oy = max(qy, 0f)
                // The standard rounded-box signed distance: positive outside the shape.
                val edgeDistance = sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0f) - radius
                blend(tx, ty, color.r, color.g, color.b, a * (0.5f - edgeDistance * SCALE).coerceIn(0f, 1f))
            }
        }
    }

    /** Ring of given thickness around a point: outlines, halos, shockwaves. */
    fun ringf(cx: Float, cy: Float, radius: Float, thickness: Float, color: Color, alpha: Float = 1f) {
        val a = color.a * alpha
        if (a <= ALPHA_CUTOFF || radius <= 0f) return
        val outer = radius + thickness * 0.5f + half
        val tx0 = floor((cx - outer) * SCALE).toInt()
        val tx1 = ceil((cx + outer) * SCALE).toInt() - 1
        val ty0 = floor((cy - outer) * SCALE).toInt()
        val ty1 = ceil((cy + outer) * SCALE).toInt() - 1
        for (ty in ty0..ty1) {
            val dy = (ty + 0.5f) * UNIT - cy
            if (abs(dy) > outer) continue
            for (tx in tx0..tx1) {
                val dx = (tx + 0.5f) * UNIT - cx
                val distance = sqrt(dx * dx + dy * dy)
                val coverage = (thickness * 0.5f - abs(distance - radius)) * SCALE + 0.5f
                blend(tx, ty, color.r, color.g, color.b, a * coverage.coerceIn(0f, 1f))
            }
        }
    }

    /**
     * Vertical blend between two colours over a box. Used for sky, soil and the soft
     * shading inside bodies: a gradient baked at [SCALE] texels per unit is invisible as
     * steps and reads as one continuous surface.
     */
    fun gradient(x: Float, y: Float, w: Float, h: Float, top: Color, bottom: Color, alpha: Float = 1f) {
        if (w <= 0f || h <= 0f) return
        val tx0 = floor((x - half) * SCALE).toInt()
        val tx1 = ceil((x + w + half) * SCALE).toInt() - 1
        val ty0 = floor((y - half) * SCALE).toInt()
        val ty1 = ceil((y + h + half) * SCALE).toInt() - 1
        for (ty in ty0..ty1) {
            val centreY = (ty + 0.5f) * UNIT
            val coverY = (min(y + h, centreY + half) - max(y, centreY - half)) * SCALE
            if (coverY <= 0f) continue
            val t = ((centreY - y) / h).coerceIn(0f, 1f)
            val r = top.r + (bottom.r - top.r) * t
            val g = top.g + (bottom.g - top.g) * t
            val b = top.b + (bottom.b - top.b) * t
            val a = (top.a + (bottom.a - top.a) * t) * alpha
            for (tx in tx0..tx1) {
                val centreX = (tx + 0.5f) * UNIT
                val coverX = (min(x + w, centreX + half) - max(x, centreX - half)) * SCALE
                blend(tx, ty, r, g, b, a * coverX * coverY)
            }
        }
    }

    /** Radial glow: strongest in the middle, fading to transparent. */
    fun glowf(cx: Float, cy: Float, radius: Float, color: Color, power: Float = 2f, alpha: Float = 1f) {
        val a = color.a * alpha
        if (a <= ALPHA_CUTOFF || radius <= 0f) return
        val tx0 = floor((cx - radius - half) * SCALE).toInt()
        val tx1 = ceil((cx + radius + half) * SCALE).toInt() - 1
        val ty0 = floor((cy - radius - half) * SCALE).toInt()
        val ty1 = ceil((cy + radius + half) * SCALE).toInt() - 1
        for (ty in ty0..ty1) {
            val dy = (ty + 0.5f) * UNIT - cy
            if (dy > radius || dy < -radius) continue
            for (tx in tx0..tx1) {
                val dx = (tx + 0.5f) * UNIT - cx
                val distance = sqrt(dx * dx + dy * dy)
                if (distance > radius) continue
                val t = 1f - distance / radius
                // [power] shapes the falloff: 2 is the soft light used for glows, 1 a flat
                // dome, anything else a slower core.
                val falloff = when (power) {
                    1f -> t
                    2f -> t * t
                    3f -> t * t * t
                    else -> sqrt(t)
                }
                blend(tx, ty, color.r, color.g, color.b, a * falloff)
            }
        }
    }

    // ---------------------------------------------------------------------
    // Design-unit integer API: what the sprite authors in ArtFactory call
    // ---------------------------------------------------------------------

    /** One design pixel. */
    fun px(x: Int, y: Int, color: Color) = rectf(x.toFloat(), y.toFloat(), 1f, 1f, color, 1f)

    /** Design pixel with reduced opacity, for soft glows and shading. */
    fun px(x: Int, y: Int, color: Color, alpha: Float) = rectf(x.toFloat(), y.toFloat(), 1f, 1f, color, alpha)

    fun rect(x: Int, y: Int, w: Int, h: Int, color: Color) = rectf(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), color, 1f)

    fun rect(x: Int, y: Int, w: Int, h: Int, color: Color, alpha: Float) =
        rectf(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), color, alpha)

    fun rectBorder(x: Int, y: Int, w: Int, h: Int, color: Color) {
        rectf(x.toFloat(), y.toFloat(), w.toFloat(), 1f, color, 1f)
        rectf(x.toFloat(), (y + h - 1).toFloat(), w.toFloat(), 1f, color, 1f)
        rectf(x.toFloat(), y.toFloat(), 1f, h.toFloat(), color, 1f)
        rectf((x + w - 1).toFloat(), y.toFloat(), 1f, h.toFloat(), color, 1f)
    }

    fun roundedRect(x: Int, y: Int, w: Int, h: Int, corner: Int, color: Color) =
        roundedBox(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), corner.toFloat(), color, 1f)

    fun disc(centerX: Int, centerY: Int, radius: Int, color: Color) =
        discf(centerX.toFloat(), centerY.toFloat(), radius + 0.5f, color, 1f)

    /** Filled disc with an outline; the standard sprite building block. */
    fun outlinedDisc(centerX: Int, centerY: Int, radius: Int, fill: Color, outline: Color) {
        discf(centerX.toFloat(), centerY.toFloat(), radius + 1.5f, outline, 1f)
        discf(centerX.toFloat(), centerY.toFloat(), radius + 0.5f, fill, 1f)
    }

    fun ring(centerX: Int, centerY: Int, radius: Int, color: Color) {
        if (radius <= 0) {
            px(centerX, centerY, color)
            return
        }
        ringf(centerX.toFloat(), centerY.toFloat(), radius.toFloat(), 1f, color, 1f)
    }

    fun ellipse(centerX: Int, centerY: Int, radiusX: Int, radiusY: Int, color: Color) =
        ellipsef(centerX.toFloat(), centerY.toFloat(), radiusX + 0.5f, radiusY + 0.5f, color, 1f)

    fun line(x0: Int, y0: Int, x1: Int, y1: Int, color: Color) =
        capsule(x0 + 0.5f, y0 + 0.5f, x1 + 0.5f, y1 + 0.5f, 0.5f, color, 1f)

    fun tri(x0: Int, y0: Int, x1: Int, y1: Int, x2: Int, y2: Int, color: Color) =
        trif(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), color, 1f)

    /** Radial glow in design pixels, as used by every soft light source in the game. */
    fun glow(centerX: Int, centerY: Int, radius: Int, color: Color) =
        glowf(centerX.toFloat(), centerY.toFloat(), radius.toFloat(), color, 2f, 1f)

    /** Horizontal shading band, used to give flat bodies some volume. */
    fun shadeBottom(x: Int, y: Int, w: Int, h: Int, color: Color, rows: Int) {
        for (row in y + h - rows until y + h) {
            rectf(x.toFloat(), row.toFloat(), w.toFloat(), 1f, color, 0.4f)
        }
    }

    companion object {
        /** Texels baked per design unit. */
        const val SCALE = 4
        private const val UNIT = 1f / SCALE
        private const val INV255 = 1f / 255f
        private const val ALPHA_CUTOFF = 0.001f
    }
}

/** Shared palette. Kept small so the whole game looks like one hand. */
object Palette {
    val OUTLINE = Color(0.06f, 0.07f, 0.11f, 1f)
    val BONE = Color(0.95f, 0.96f, 0.98f, 1f)
    val BONE_SHADE = Color(0.74f, 0.79f, 0.86f, 1f)
    val JACKET = Color(0.19f, 0.49f, 0.92f, 1f)
    val JACKET_LIGHT = Color(0.38f, 0.66f, 0.98f, 1f)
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

    // --- the open-air world -------------------------------------------------
    /** Sky, from the far edge of the horizon up to the top of the frame. */
    val SKY_LOW = Color(0.62f, 0.83f, 0.96f, 1f)
    val SKY_MID = Color(0.44f, 0.68f, 0.92f, 1f)
    val SKY_HIGH = Color(0.20f, 0.44f, 0.82f, 1f)
    val SKY_HAZE = Color(0.86f, 0.95f, 1f, 1f)
    val SUN = Color(1f, 0.95f, 0.72f, 1f)
    val SUN_CORE = Color(1f, 1f, 0.94f, 1f)
    val SUN_GLOW = Color(1f, 0.86f, 0.52f, 1f)
    val CLOUD = Color(1f, 1f, 1f, 1f)
    /** The mass of a cumulus, a hair cooler than its sunlit crest: white on white shows nothing. */
    val CLOUD_BODY = Color(0.94f, 0.97f, 1f, 1f)
    val CLOUD_SHADE = Color(0.78f, 0.86f, 0.96f, 1f)
    val HILL = Color(0.36f, 0.62f, 0.44f, 1f)
    val HILL_FAR = Color(0.55f, 0.74f, 0.80f, 1f)
    val BARK = Color(0.45f, 0.31f, 0.20f, 1f)
    val BARK_DARK = Color(0.26f, 0.18f, 0.12f, 1f)
    val CANOPY = Color(0.22f, 0.56f, 0.30f, 1f)
    val CANOPY_LIGHT = Color(0.42f, 0.74f, 0.38f, 1f)
    val CANOPY_DARK = Color(0.12f, 0.36f, 0.21f, 1f)
    val GRASS = Color(0.31f, 0.68f, 0.30f, 1f)
    val GRASS_LIGHT = Color(0.55f, 0.84f, 0.40f, 1f)
    val GRASS_DARK = Color(0.16f, 0.44f, 0.22f, 1f)
    val SOIL = Color(0.42f, 0.30f, 0.19f, 1f)
    val SOIL_DARK = Color(0.24f, 0.17f, 0.11f, 1f)
    val STONE = Color(0.58f, 0.62f, 0.68f, 1f)
    val STONE_DARK = Color(0.38f, 0.42f, 0.49f, 1f)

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
