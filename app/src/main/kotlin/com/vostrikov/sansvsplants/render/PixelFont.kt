package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.utils.Disposable
import kotlin.math.ceil
import kotlin.math.exp

/**
 * A hand-made 5x7 font, baked smooth.
 *
 * The engine's default TrueType font blurs at the integer scales pixel art needs and
 * would have to be shipped as an asset. Instead every glyph is declared as 35 bits, so the
 * letterforms stay authored by hand and can be tinted per draw call.
 *
 * The 35 bits are only a *shape*, not a bitmap any more: each glyph is baked at
 * [SUPERSAMPLE] texels per font pixel, blurred by [SOFTNESS] and put back through a smooth
 * threshold at the 50% level (see [coverageOf]), then sampled with linear filtering - the
 * same pipeline the sprites go through in [SpriteBrush]. Corners come out round, the steps
 * of a diagonal turn into one gentle curve, and the letters keep their exact size because
 * the contour that survives is the half-covered one.
 *
 * The table covers Latin, digits, punctuation, the game symbols and the whole
 * uppercase Cyrillic alphabet: the interface is Russian and set in capitals, and
 * [glyphFor] folds lowercase onto uppercase, so one row of letters serves both.
 */
class PixelFont : Disposable {

    private val glyphs = HashMap<Char, TextureRegion>()
    private var texture: Texture? = null

    enum class Align { LEFT, CENTER, RIGHT }

    fun build() {
        val keys = GLYPHS.keys.sorted()
        val fields = keys.map { it to coverageOf(GLYPHS.getValue(it)) }

        // Shelf packing with a transparent gap around every block: linear filtering reaches
        // half a texel past the block it samples, so a neighbour's ink must never sit there.
        val padding = 2
        val sheetWidth = 1024
        var cursorX = padding
        var cursorY = padding
        var rowHeight = 0
        val placed = HashMap<Char, IntArray>(keys.size)
        for (key in keys) {
            if (cursorX + blockWidth + padding > sheetWidth) {
                cursorX = padding
                cursorY += rowHeight + padding
                rowHeight = 0
            }
            placed[key] = intArrayOf(cursorX, cursorY)
            cursorX += blockWidth + padding
            rowHeight = maxOf(rowHeight, blockHeight)
        }
        // A power-of-two sheet is the one texture size every GLES 2.0 device accepts.
        var sheetHeight = cursorY + rowHeight + padding
        var pot = 128
        while (pot < sheetHeight) pot *= 2
        sheetHeight = pot

        val pixmap = Pixmap(sheetWidth, sheetHeight, Pixmap.Format.RGBA8888)
        // The coverage is already the final alpha of the texel: nothing has to be blended.
        pixmap.setBlending(Pixmap.Blending.None)
        pixmap.setColor(0f, 0f, 0f, 0f)
        pixmap.fill()
        for ((key, field) in fields) {
            val box = placed.getValue(key)
            for (ty in 0 until blockHeight) {
                val line = ty * blockWidth
                for (tx in 0 until blockWidth) {
                    val alpha = field[line + tx]
                    if (alpha < ALPHA_CUTOFF) continue
                    // White, because every draw call tints the glyph anyway; the shape lives
                    // in the alpha channel alone.
                    pixmap.drawPixel(box[0] + tx, box[1] + ty, Color.rgba8888(1f, 1f, 1f, alpha))
                }
            }
        }

        val created = Texture(pixmap)
        // Linear filtering is the other half of the smoothing: the baked feather only shows
        // up when the texture is not snapped back to a nearest texel.
        created.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        pixmap.dispose()
        texture = created

        for (key in keys) {
            val box = placed.getValue(key)
            val region = TextureRegion(created, box[0], box[1], blockWidth, blockHeight)
            // Flipped to read upright in the game's y-down space.
            region.flip(false, true)
            glyphs[key] = region
        }
    }

    /** Width of [text] in world units, where [pixel] is the size of one font pixel. */
    fun width(text: String, pixel: Float): Float = text.length * (GLYPH_WIDTH + 1) * pixel

    fun height(pixel: Float): Float = GLYPH_HEIGHT * pixel

    /**
     * The largest pixel size up to [preferred] at which [text] still fits [maxWidth].
     * Russian words are longer than the English ones the layout was drawn for, so the
     * fixed-size slots ask the font to shrink instead of clipping the text.
     */
    fun fitPixel(text: String, maxWidth: Float, preferred: Float): Float {
        if (text.isEmpty()) return preferred
        val perChar = (GLYPH_WIDTH + 1).toFloat()
        val allowed = maxWidth / (text.length * perChar)
        return if (allowed < preferred) allowed.coerceAtLeast(0f) else preferred
    }

    /**
     * Draws [text] with its top-left corner (or top-center / top-right for the
     * other alignments) at [x], [y], in the game's y-down world units.
     */
    fun draw(
        batch: SpriteBatch,
        text: String,
        x: Float,
        y: Float,
        pixel: Float,
        color: Color,
        align: Align = Align.LEFT,
        shadow: Float = 0f,
        alpha: Float = 1f,
    ) {
        if (text.isEmpty() || glyphs.isEmpty()) return
        // Read the components before touching the batch: callers sometimes hand over
        // the SpriteBatch's own live color object (batch.color), and every batch.color
        // assignment below would rewrite it mid-draw, so a multi-line block would lose
        // 40% of its alpha on every following line and sink into the background.
        val r = color.r
        val g = color.g
        val b = color.b
        val a = color.a
        val startX = when (align) {
            Align.LEFT -> x
            Align.CENTER -> x - width(text, pixel) * 0.5f
            Align.RIGHT -> x - width(text, pixel)
        }
        if (shadow > 0f) {
            // 1px drop shadow keeps light text readable over the arena.
            drawLine(batch, text, startX + shadow, y + shadow, pixel, 0f, 0f, 0f, a * alpha * 0.6f)
        }
        drawLine(batch, text, startX, y, pixel, r, g, b, a * alpha)
    }

    private val tint = Color(1f, 1f, 1f, 1f)

    private fun drawLine(
        batch: SpriteBatch,
        text: String,
        x: Float,
        y: Float,
        pixel: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
    ) {
        // One color change per line instead of one per glyph.
        tint.set(r, g, b, a)
        batch.color = tint
        val advance = (GLYPH_WIDTH + 1) * pixel
        // The block is a font pixel of padding wider than the ink on every side, so it is
        // pushed back by exactly that much: the letters still occupy the same 5x7 box and no
        // measurement downstream had to change.
        val drawWidth = (GLYPH_WIDTH + 2 * MARGIN) * pixel
        val drawHeight = (GLYPH_HEIGHT + 2 * MARGIN) * pixel
        val left = x - MARGIN * pixel
        val top = y - MARGIN * pixel
        var cursor = left
        for (char in text) {
            val region = glyphFor(char)
            if (region != null) {
                batch.draw(region, cursor, top, drawWidth, drawHeight)
            }
            cursor += advance
        }
    }

    /** Lowercase falls back to its capital: the UI is written in capitals. */
    private fun glyphFor(char: Char): TextureRegion? =
        glyphs[char] ?: glyphs[char.uppercaseChar()]

    override fun dispose() {
        texture?.dispose()
        texture = null
        glyphs.clear()
    }

    companion object {
        const val GLYPH_WIDTH = 5
        const val GLYPH_HEIGHT = 7

        /** Texels baked per font pixel - the same density the sprites use in [SpriteBrush]. */
        private const val SUPERSAMPLE = 4

        /** Font pixels of transparent padding around the ink of one glyph. */
        private const val MARGIN = 1

        /**
         * How far the mask is blurred, in font pixels. This is the radius the corners of a
         * letter are rounded by and the distance a staircase of pixels is ironed out over.
         */
        private const val SOFTNESS = 0.22f

        /**
         * Half-width of the threshold that follows the blur, as a fraction of the coverage.
         * Small is crisp but keeps the steps; large is soft and melts the strokes. The value
         * is centred on 50%, so moving it changes the edge width without changing the size.
         */
        private const val CONTRAST = 0.16f

        /** Texels this transparent are simply left empty instead of being written. */
        private const val ALPHA_CUTOFF = 0.004f

        /** Texels of one glyph block, in the order [coverageOf] returns them. */
        internal const val blockWidth = (GLYPH_WIDTH + 2 * MARGIN) * SUPERSAMPLE
        internal const val blockHeight = (GLYPH_HEIGHT + 2 * MARGIN) * SUPERSAMPLE

        /**
         * The alpha of every texel of one glyph block, from its 35-bit mask.
         *
         * Three steps: the mask is supersampled so a stroke edge can sit between texels,
         * blurred so that corners and staircase steps become curves, and thresholded so that
         * only the blur's middle survives as the boundary. Thresholding is what keeps the
         * letter readable - blurring alone would leave every stroke fading out into the
         * background and would thin the glyph by the blur itself.
         */
        internal fun coverageOf(bits: String): FloatArray {
            require(bits.length == GLYPH_WIDTH * GLYPH_HEIGHT) {
                "a glyph must define ${GLYPH_WIDTH * GLYPH_HEIGHT} pixels, got ${bits.length}"
            }
            val width = blockWidth
            val height = blockHeight
            val mask = FloatArray(width * height)
            for (row in 0 until GLYPH_HEIGHT) {
                for (column in 0 until GLYPH_WIDTH) {
                    if (bits[row * GLYPH_WIDTH + column] != '1') continue
                    val x0 = (MARGIN + column) * SUPERSAMPLE
                    val y0 = (MARGIN + row) * SUPERSAMPLE
                    for (ty in y0 until y0 + SUPERSAMPLE) {
                        val line = ty * width
                        for (tx in x0 until x0 + SUPERSAMPLE) mask[line + tx] = 1f
                    }
                }
            }

            val sigma = SOFTNESS * SUPERSAMPLE
            val radius = ceil(sigma * 3f).toInt().coerceAtLeast(1)
            val kernel = FloatArray(radius * 2 + 1) { index ->
                val offset = (index - radius).toFloat()
                exp(-(offset * offset) / (2f * sigma * sigma))
            }
            val total = kernel.sum()
            for (index in kernel.indices) kernel[index] /= total

            // Separable, and a texel outside the block reads as empty, which is the truth:
            // no ink of this glyph ever reaches that far.
            val horizontal = FloatArray(width * height)
            for (ty in 0 until height) {
                val line = ty * width
                for (tx in 0 until width) {
                    var sum = 0f
                    for (index in kernel.indices) {
                        val sx = tx + index - radius
                        if (sx in 0 until width) sum += kernel[index] * mask[line + sx]
                    }
                    horizontal[line + tx] = sum
                }
            }
            val blurred = FloatArray(width * height)
            for (tx in 0 until width) {
                for (ty in 0 until height) {
                    var sum = 0f
                    for (index in kernel.indices) {
                        val sy = ty + index - radius
                        if (sy in 0 until height) sum += kernel[index] * horizontal[sy * width + tx]
                    }
                    // The threshold: 0.5 coverage stays 0.5, and the ramp around it is the
                    // only place where a texel is partly lit.
                    val step = ((sum - 0.5f + CONTRAST) / (2f * CONTRAST)).coerceIn(0f, 1f)
                    blurred[ty * width + tx] = step * step * (3f - 2f * step)
                }
            }
            return blurred
        }

        /**
         * Glyph table: 7 rows of 5 pixels each, written top to bottom.
         * The tail entries are game symbols (heart, star, arrow, dot, cross).
         */
        private val GLYPHS: Map<Char, String> = mapOf(
            ' ' to row(".....", ".....", ".....", ".....", ".....", ".....", "....."),
            'A' to row("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
            'B' to row("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
            'C' to row("01110", "10001", "10000", "10000", "10000", "10001", "01110"),
            'D' to row("11110", "10001", "10001", "10001", "10001", "10001", "11110"),
            'E' to row("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
            'F' to row("11111", "10000", "10000", "11110", "10000", "10000", "10000"),
            'G' to row("01110", "10001", "10000", "10111", "10001", "10001", "01111"),
            'H' to row("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
            'I' to row("11111", "00100", "00100", "00100", "00100", "00100", "11111"),
            'J' to row("00001", "00010", "00100", "00100", "00100", "10100", "01000"),
            'K' to row("10001", "10010", "10100", "11000", "10100", "10010", "10001"),
            'L' to row("10000", "10000", "10000", "10000", "10000", "10000", "11111"),
            'M' to row("10001", "11011", "10101", "10101", "10001", "10001", "10001"),
            'N' to row("10001", "11001", "10101", "10011", "10001", "10001", "10001"),
            'O' to row("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
            'P' to row("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
            'Q' to row("01110", "10001", "10001", "10001", "10101", "10010", "01101"),
            'R' to row("11110", "10001", "10001", "11110", "10100", "10010", "10001"),
            'S' to row("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
            'T' to row("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
            'U' to row("10001", "10001", "10001", "10001", "10001", "10001", "01110"),
            'V' to row("10001", "10001", "10001", "10001", "10001", "01010", "00100"),
            'W' to row("10001", "10001", "10001", "10101", "10101", "11011", "10001"),
            'X' to row("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
            'Y' to row("10001", "10001", "01010", "00100", "00100", "00100", "00100"),
            'Z' to row("11111", "00001", "00010", "00100", "01000", "10000", "11111"),
            // --- Cyrillic: uppercase only, lowercase folds onto it in glyphFor ---
            'А' to row("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
            'Б' to row("11110", "10000", "10000", "11110", "10001", "10001", "11110"),
            'В' to row("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
            'Г' to row("11111", "10000", "10000", "10000", "10000", "10000", "10000"),
            'Д' to row("00100", "01010", "01010", "01010", "01010", "11111", "10001"),
            'Е' to row("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
            'Ё' to row("01010", ".....", "11111", "10000", "11110", "10000", "11111"),
            'Ж' to row("10001", "10001", "10101", "11111", "10101", "10001", "10001"),
            'З' to row("01110", "10001", "00001", "00110", "00001", "10001", "01110"),
            'И' to row("10001", "10011", "10101", "11001", "10001", "10001", "10001"),
            'Й' to row("01010", "10001", "10011", "10101", "11001", "10001", "10001"),
            'К' to row("10001", "10010", "10100", "11000", "10100", "10010", "10001"),
            'Л' to row("00110", "01010", "01010", "10010", "10010", "10010", "10011"),
            'М' to row("10001", "11011", "10101", "10101", "10001", "10001", "10001"),
            'Н' to row("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
            'О' to row("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
            'П' to row("11111", "10001", "10001", "10001", "10001", "10001", "10001"),
            'Р' to row("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
            'С' to row("01110", "10001", "10000", "10000", "10000", "10001", "01110"),
            'Т' to row("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
            'У' to row("10001", "10001", "01010", "00100", "00100", "01000", "10000"),
            'Ф' to row("00100", "01110", "10001", "11111", "10001", "01110", "00100"),
            'Х' to row("10001", "10001", "01010", "00100", "01010", "10001", "10001"),
            'Ц' to row("10001", "10011", "10101", "11001", "10001", "11111", "00010"),
            'Ч' to row("10001", "10001", "01001", "00101", "11111", "00100", "00100"),
            'Ш' to row("10101", "10101", "10101", "10101", "10101", "10101", "11111"),
            'Щ' to row("10101", "10101", "10101", "10101", "10101", "11111", "00010"),
            'Ъ' to row("11111", "10000", "10000", "11110", "10001", "10001", "11110"),
            'Ы' to row("10000", "10000", "10000", "11111", "10001", "10001", "11111"),
            'Ь' to row("10000", "10000", "10000", "11110", "10001", "10001", "11110"),
            'Э' to row("11111", "00001", "00001", "01111", "00001", "00001", "11111"),
            'Ю' to row("10111", "10101", "10101", "11111", "10101", "10101", "10111"),
            'Я' to row("01110", "10001", "10001", "01110", "00110", "01100", "10000"),
            '0' to row("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
            '1' to row("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
            '2' to row("01110", "10001", "00001", "00110", "01000", "10001", "11111"),
            '3' to row("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
            '4' to row("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
            '5' to row("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
            '6' to row("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
            '7' to row("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
            '8' to row("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
            '9' to row("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
            '.' to row(".....", ".....", ".....", ".....", ".....", "01100", "01100"),
            ',' to row(".....", ".....", ".....", ".....", "01100", "00100", "01000"),
            '!' to row("00100", "00100", "00100", "00100", "00100", ".....", "00100"),
            '?' to row("01110", "10001", "00001", "00110", "00100", ".....", "00100"),
            ':' to row(".....", "01100", "01100", ".....", "01100", "01100", "....."),
            ';' to row(".....", "01100", "01100", ".....", "01100", "00100", "01000"),
            '-' to row(".....", ".....", ".....", "11111", ".....", ".....", "....."),
            '+' to row(".....", "00100", "00100", "11111", "00100", "00100", "....."),
            '=' to row(".....", ".....", "11111", ".....", "11111", ".....", "....."),
            '/' to row("....1", "...1.", "...1.", "..1..", ".1...", "1....", "1...."),
            '\\' to row("1....", "1....", ".1...", "..1..", "...1.", "...1.", "....1"),
            '%' to row("11001", "11010", "00100", "01011", "10011", ".....", "....."),
            '\'' to row("00100", "00100", ".....", ".....", ".....", ".....", "....."),
            '"' to row("01010", "01010", ".....", ".....", ".....", ".....", "....."),
            '(' to row("...1.", "..1..", ".1...", ".1...", ".1...", "..1..", "...1."),
            ')' to row(".1...", "..1..", "...1.", "...1.", "...1.", "..1..", ".1..."),
            '[' to row("01110", "01000", "01000", "01000", "01000", "01000", "01110"),
            ']' to row("01110", "00010", "00010", "00010", "00010", "00010", "01110"),
            '<' to row(".....", "...1.", "..1..", ".1...", "..1..", "...1.", "....."),
            '>' to row(".....", ".1...", "..1..", "...1.", "..1..", ".1...", "....."),
            '*' to row(".....", "00100", "10101", "01110", "10101", "00100", "....."),
            '#' to row("01010", "01010", "11111", "01010", "11111", "01010", "01010"),
            '@' to row("01110", "10001", "10111", "10101", "10111", "10000", "01110"),
            '&' to row("01100", "10010", "10100", "01000", "10101", "10010", "01101"),
            '$' to row("00100", "01111", "10100", "01110", "00101", "11110", "00100"),
            '_' to row(".....", ".....", ".....", ".....", ".....", ".....", "11111"),
            '|' to row("00100", "00100", "00100", "00100", "00100", "00100", "00100"),
            '^' to row("00100", "01010", "10001", ".....", ".....", ".....", "....."),
            // --- game symbols -------------------------------------------------
            '♥' to row("01010", "11111", "11111", "11111", "01110", "00100", "....."),
            '★' to row("00100", "00100", "11111", "01110", "01010", "01010", "....."),
            '▶' to row("01000", "01100", "01110", "11111", "01110", "01100", "01000"),
            '◀' to row("00010", "00110", "01110", "11111", "01110", "00110", "00010"),
            '●' to row(".....", ".....", "01110", "11111", "01110", ".....", "....."),
            '×' to row(".....", "10001", "01010", "00100", "01010", "10001", "....."),
            // The sign of the credit line. Five columns hold a ring and a letter inside it only
            // by letting the bars of that letter touch the ring, so the opening of the c is kept
            // on the right where the ring itself stays closed.
            '©' to row("01110", "10001", "10111", "10101", "10111", "10001", "01110"),
        )

        /**
         * Whether [char] can be drawn at all, exactly the way [glyphFor] resolves it.
         * Used by the localization test: a missing glyph is invisible on screen, which
         * is the worst possible bug for a player who cannot read their own language.
         */
        internal fun isSupported(char: Char): Boolean =
            GLYPHS.containsKey(char) || GLYPHS.containsKey(char.uppercaseChar())

        /** Every character the font can render, for the localization test. */
        internal val supportedChars: Set<Char> get() = GLYPHS.keys

        /**
         * The 35-bit mask of [char] exactly as the table holds it, lowercase folded onto its
         * capital. Opened for the bake tests, which have to look at the shape the painter is
         * given and not at a copy of the table they would have to keep in sync by hand.
         */
        internal fun bitsOf(char: Char): String? = GLYPHS[char] ?: GLYPHS[char.uppercaseChar()]

        /**
         * Joins seven five-character rows and accepts both '0'/'1' and '.'/'#'.
         * Using '1' keeps the digit glyphs and the letter glyphs consistent.
         */
        private fun row(vararg lines: String): String = lines.joinToString("") { line ->
            require(line.length == GLYPH_WIDTH) { "glyph row '$line' is not $GLYPH_WIDTH wide" }
            line.map { cell ->
                when (cell) {
                    '1', '#' -> "1"
                    '0', '.' -> "0"
                    else -> throw IllegalArgumentException("unexpected glyph pixel '$cell'")
                }
            }.joinToString("")
        }
    }
}
