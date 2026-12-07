package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.utils.Disposable
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Names of every baked sprite; string constants avoid typos at call sites. */
object Art {
    /** 1x1 white pixel: every flat rectangle (board, bars, flashes) uses it. */
    const val PIXEL = "pixel"
    const val SANS_IDLE = "sans_idle"

    /** Second half of the idle breathing pair. */
    const val SANS_IDLE_2 = "sans_idle_2"

    /** Four baked frames of the walk cycle, played in order. */
    const val SANS_WALK_0 = "sans_walk_0"
    const val SANS_WALK_1 = "sans_walk_1"
    const val SANS_WALK_2 = "sans_walk_2"
    const val SANS_WALK_3 = "sans_walk_3"

    /** The swing pose: weapon arm out, weight on the front foot. */
    const val SANS_SLASH = "sans_slash"
    const val SANS_THROW = "sans_throw"
    const val SANS_HURT = "sans_hurt"

    /** Grounded poses: tucked legs on the way up, dangling on the way down, flat on a dodge. */
    const val SANS_JUMP = "sans_jump"
    const val SANS_FALL = "sans_fall"
    const val SANS_DASH = "sans_dash"
    const val EYE_FLAME = "eye_flame"
    const val FLOWER = "flower"
    const val FLOWER_ANGRY = "flower_angry"

    /** The second king: a crown of snap-trap heads. */
    const val MAW = "maw_king"
    const val MAW_ANGRY = "maw_king_angry"

    /** The crown head's upper lobe, baked apart from the body so the king can chew. */
    const val MAW_JAW = "maw_king_jaw"
    const val MAW_JAW_ANGRY = "maw_king_jaw_angry"

    /** The third king: a thorn ball in a split stone pot. */
    const val THORN = "thorn_king"
    const val THORN_ANGRY = "thorn_king_angry"
    const val SPROUT = "sprout"
    const val SNAPPER = "snapper"

    /** The trap's upper lobe, with the eyes on it: the half that comes up when the plant bites. */
    const val SNAPPER_JAW = "snapper_jaw"
    const val THISTER = "thister"
    const val BUD = "bud"

    /** The same mine one breath before it bursts: petals thrown back, seeds showing. */
    const val BUD_PRIMED = "bud_primed"
    const val BONE = "bone"
    const val BONE_SHORT = "bone_short"
    const val SKULL = "skull"
    const val SKULL_FIRE = "skull_fire"
    const val SEED = "seed"
    const val PETAL = "petal"
    const val SPIKE = "spike"
    const val VINE = "vine"
    const val HEART = "heart"
    const val HEART_EMPTY = "heart_empty"
    const val SOUL = "soul"
    const val GLOW_WHITE = "glow_white"
    const val GLOW_BLUE = "glow_blue"
    const val SHADOW = "shadow"
    const val DUST = "dust"
    const val SPARK = "spark"
    const val RING = "ring"
    const val PUFF = "puff"

    // --- the open-air world -------------------------------------------------
    /** Sun disc with its bloom and an irregular burst of rays; the corona is a separate additive pass. */
    const val SUN = "sun"
    const val CLOUD = "cloud"

    /** Two tree depths: the far row is softer and bluer, the near row has a trunk. */
    const val TREE_NEAR = "tree_near"
    const val TREE_FAR = "tree_far"
    const val BUSH = "bush"
    const val GRASS = "grass"
    const val FLOWER_SMALL = "flower_small"
    const val ROCK = "rock"

    /** One-column vertical blends, stretched over the sky and the soil bands. */
    const val SKY = "sky"
    const val SOIL = "soil"

    /**
     * The part that turns over a plant's mouth, or null for a sprite that is one piece. Body and
     * part are baked on the same canvas, which is what lets [PlantRig.draw] lay one over the other
     * and turn the upper lobe about its knuckle.
     */
    fun jawOf(body: String): String? = when (body) {
        SNAPPER -> SNAPPER_JAW
        MAW -> MAW_JAW
        MAW_ANGRY -> MAW_JAW_ANGRY
        else -> null
    }
}

/**
 * Bakes the complete art set into a single texture (one bind, one batch) during game
 * startup.
 *
 * Every [SpriteBrush] is rasterised at four texels per design unit with anti-aliased
 * edges, so the sheet is a few times the size of the old pixel-art one and is sampled with
 * linear filtering: the art stops being a grid of visible blocks. The regions hand out
 * their *design* size rather than their texel size (see [SmoothRegion]), which is what
 * keeps every "sprite size = region size x scale" line in the renderers untouched.
 */
class ArtAtlas : Disposable {

    /**
     * A texture region whose reported size is in design units while it samples the
     * supersampled block it was baked into.
     *
     * The reported size has to be overridden, not assigned: `TextureRegion.setRegionWidth`
     * recomputes the texture coordinates from the size it is given, so writing the design
     * width into it would shrink the sampled block to a quarter of the sprite and every
     * region would render as a magnified fragment of itself.
     */
    private class SmoothRegion(
        texture: Texture,
        x: Int,
        y: Int,
        pixelsWide: Int,
        pixelsHigh: Int,
        private val designWidth: Int,
        private val designHeight: Int,
    ) : TextureRegion(texture, x, y, pixelsWide, pixelsHigh) {
        override fun getRegionWidth(): Int = designWidth

        override fun getRegionHeight(): Int = designHeight
    }

    private val regions = HashMap<String, TextureRegion>()
    lateinit var texture: Texture
        private set

    fun region(name: String): TextureRegion = regions.getValue(name)

    fun has(name: String): Boolean = regions.containsKey(name)

    fun build() {
        val sprites = LinkedHashMap<String, SpriteBrush>()

        sprites[Art.PIXEL] = pixel()
        sprites[Art.SANS_IDLE] = sans(pose = 0, frame = 0)
        sprites[Art.SANS_IDLE_2] = sans(pose = 0, frame = 1)
        sprites[Art.SANS_WALK_0] = sans(pose = 1, frame = 0)
        sprites[Art.SANS_WALK_1] = sans(pose = 1, frame = 1)
        sprites[Art.SANS_WALK_2] = sans(pose = 1, frame = 2)
        sprites[Art.SANS_WALK_3] = sans(pose = 1, frame = 3)
        sprites[Art.SANS_SLASH] = sans(pose = 4)
        sprites[Art.SANS_THROW] = sans(pose = 2)
        sprites[Art.SANS_HURT] = sans(pose = 3)
        sprites[Art.SANS_JUMP] = sans(pose = 5)
        sprites[Art.SANS_FALL] = sans(pose = 6)
        sprites[Art.SANS_DASH] = sans(pose = 7)
        sprites[Art.EYE_FLAME] = eyeFlame()
        sprites[Art.FLOWER] = flower(angry = false)
        sprites[Art.FLOWER_ANGRY] = flower(angry = true)
        sprites[Art.SPROUT] = sprout()
        sprites[Art.SNAPPER] = snapper()
        sprites[Art.THISTER] = thister()
        sprites[Art.BUD] = bud(primed = false)
        sprites[Art.BUD_PRIMED] = bud(primed = true)
        sprites[Art.BONE] = bone(length = 26, thickness = 6)
        sprites[Art.BONE_SHORT] = bone(length = 14, thickness = 5)
        sprites[Art.SKULL] = skull(open = false)
        sprites[Art.SKULL_FIRE] = skull(open = true)
        sprites[Art.SEED] = seed()
        sprites[Art.PETAL] = petal()
        sprites[Art.SPIKE] = spike()
        sprites[Art.VINE] = vine()
        sprites[Art.HEART] = heart(filled = true)
        sprites[Art.HEART_EMPTY] = heart(filled = false)
        sprites[Art.SOUL] = soul()
        sprites[Art.GLOW_WHITE] = glow(33, Palette.WHITE)
        sprites[Art.GLOW_BLUE] = glow(33, Palette.CYAN)
        sprites[Art.SHADOW] = shadow()
        sprites[Art.DUST] = glow(7, Palette.WHITE)
        sprites[Art.SPARK] = spark()
        sprites[Art.RING] = ringSprite()
        sprites[Art.PUFF] = puff()
        sprites[Art.SUN] = sun()
        sprites[Art.CLOUD] = cloud()
        sprites[Art.TREE_NEAR] = tree(near = true)
        sprites[Art.TREE_FAR] = tree(near = false)
        sprites[Art.BUSH] = bush()
        sprites[Art.GRASS] = grassTuft()
        sprites[Art.FLOWER_SMALL] = fieldFlower()
        sprites[Art.ROCK] = rock()
        sprites[Art.SKY] = skyBlend()
        sprites[Art.SOIL] = soilBlend()

        // The two kings that come after the flower are registered last, and not beside the first
        // one where they belong by name. The shelf packer below fills its first rows to the last
        // texel, so four regions inserted in the middle split a full row and the sheet jumps to
        // 2048 texels - twice the texture for the same picture. Appended here they take the clear
        // space under the sky column, and the atlas stays the one 1024x1024 texture it was.
        sprites[Art.MAW] = maw(angry = false)
        sprites[Art.MAW_ANGRY] = maw(angry = true)
        sprites[Art.THORN] = thorn(angry = false)
        sprites[Art.THORN_ANGRY] = thorn(angry = true)
        // The three jaws are appended for the same reason their bodies are: they take what is left
        // of the king row, they are no taller than it already is, and the sheet stays one texture.
        sprites[Art.SNAPPER_JAW] = snapperJaw()
        sprites[Art.MAW_JAW] = mawJawHead(angry = false)
        sprites[Art.MAW_JAW_ANGRY] = mawJawHead(angry = true)

        // Shelf packing: rows of blocks, trivially debuggable and good enough for the
        // whole set. Offsets and sizes are in texels, the region keeps the design size.
        val padding = 3
        val sheetWidth = 1024
        var cursorX = padding
        var cursorY = padding
        var rowHeight = 0
        val placed = HashMap<String, IntArray>()

        for ((name, brush) in sprites) {
            if (cursorX + brush.pixelWidth + padding > sheetWidth) {
                cursorX = padding
                cursorY += rowHeight + padding
                rowHeight = 0
            }
            placed[name] = intArrayOf(
                cursorX, cursorY,
                brush.pixelWidth, brush.pixelHeight,
                brush.width, brush.height,
            )
            cursorX += brush.pixelWidth + padding
            rowHeight = maxOf(rowHeight, brush.pixelHeight)
        }

        // A power-of-two sheet is the one texture size every GLES 2.0 device accepts.
        var sheetHeight = cursorY + rowHeight + padding
        var pot = 256
        while (pot < sheetHeight) pot *= 2
        sheetHeight = pot

        val sheet = Pixmap(sheetWidth, sheetHeight, Pixmap.Format.RGBA8888)
        sheet.setBlending(Pixmap.Blending.None)
        sheet.setColor(0f, 0f, 0f, 0f)
        sheet.fill()
        for ((name, brush) in sprites) {
            val box = placed.getValue(name)
            sheet.drawPixmap(brush.pixmap, box[0], box[1])
        }
        sprites.values.forEach { it.pixmap.dispose() }

        val built = Texture(sheet)
        // Linear filtering is the other half of the upgrade: the baked feather only shows
        // up when the texture is not snapped back to a nearest texel.
        built.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        // The painter writes straight (non-premultiplied) alpha, which is exactly
        // what SpriteBatch blends with by default (SRC_ALPHA / ONE_MINUS_SRC_ALPHA).
        sheet.dispose()
        texture = built

        for ((name, box) in placed) {
            val region = SmoothRegion(built, box[0], box[1], box[2], box[3], box[4], box[5])
            // The whole game renders in a y-down orthographic space (the
            // simulation uses screen coordinates), so every baked sprite is
            // flipped once here: pixmap row 0 then appears at the top.
            region.flip(false, true)
            regions[name] = region
        }
    }

    override fun dispose() {
        if (::texture.isInitialized) texture.dispose()
        regions.clear()
    }

    // ---------------------------------------------------------------------
    // Characters
    // ---------------------------------------------------------------------

    /**
     * The universal flat rectangle source; scaled by the renderer.
     *
     * Eight design units of solid colour rather than the old single texel: sampled with
     * linear filtering, a one-texel block fades into the transparent padding at its edge
     * and every UI bar would grow soft, see-through borders. A block that is uniformly
     * opaque inside keeps hard edges at any stretch while still giving the outline its
     * sub-texel softness.
     */
    private fun pixel(): SpriteBrush {
        val b = SpriteBrush(8, 8)
        b.rect(0, 0, 8, 8, Palette.WHITE)
        return b
    }

    /**
     * Sans: a short skeleton in a blue jacket. Every pose shares one body built from
     * offsets, so the silhouette never changes mid-fight. The body parts are capsules and
     * ellipses placed on float coordinates: the legs, the ribcage and the cloth come out
     * rounded instead of stepped, which is what makes the same character fit the new art.
     *
     * @param pose  0 idle, 1 walk, 2 throw, 3 hurt, 4 slash, 5 jump, 6 fall, 7 dodge
     * @param frame 0..3 through the walk cycle; for the idle pose it is the 0/1
     *              breathing pair
     */
    private fun sans(pose: Int, frame: Int = 0): SpriteBrush {
        val b = SpriteBrush(20, 26)
        val outline = Palette.OUTLINE
        val cycle = WALK_CYCLE[frame.coerceIn(0, 3)]
        val walking = pose == 1
        val slash = pose == 4
        val jumping = pose == 5
        val falling = pose == 6
        val dashing = pose == 7

        val legShiftL = when {
            walking -> cycle[0]
            slash -> -2
            dashing -> -4
            jumping -> -1
            falling -> -2
            else -> 0
        }
        val legShiftR = when {
            walking -> cycle[2]
            slash -> 2
            dashing -> -2
            jumping -> 1
            falling -> 2
            else -> 0
        }
        // How far a foot leaves the grass: tucked up on a jump, trailing on a dodge.
        val liftL = when {
            walking -> cycle[1].toFloat()
            jumping -> 5f
            falling -> 1f
            dashing -> 4f
            else -> 0f
        }
        val liftR = when {
            walking -> cycle[3].toFloat()
            jumping -> 2f
            falling -> 3f
            dashing -> 2f
            else -> 0f
        }
        val drop = when {
            walking -> cycle[4]
            slash -> 1
            dashing -> 1
            pose == 0 -> frame
            else -> 0
        }
        val arm = if (walking) cycle[5] else 0
        val lean = when (pose) {
            4 -> 1
            3 -> -1
            7 -> 2
            5 -> -1
            else -> 0
        }

        val hx = 10f + lean
        val hy = 7f + drop
        val jacketX = hx - 6f
        val jacketY = hy + 6f

        // --- skull -----------------------------------------------------------
        b.discf(hx, hy, 6.3f, outline)
        b.discf(hx, hy, 5.3f, Palette.BONE)
        // Volume: a highlight on the upper left of the cranium, a shade across the jaw.
        b.discf(hx - 1.7f, hy - 2.3f, 2.4f, Palette.WHITE, 0.5f)
        b.ellipsef(hx, hy + 3.9f, 4.4f, 1.6f, Palette.BONE_SHADE, 0.5f)

        // Eye sockets.
        b.ellipsef(hx - 3.1f, hy, 1.6f, 2.1f, outline)
        b.ellipsef(hx + 3.1f, hy, 1.6f, 2.1f, outline)
        when {
            pose == 3 -> {
                // Hurt: squeezed-shut eyes.
                b.capsule(hx - 4f, hy - 0.6f, hx - 2.2f, hy + 0.8f, 0.45f, Palette.CYAN_PALE)
                b.capsule(hx + 2.2f, hy + 0.8f, hx + 4f, hy - 0.6f, 0.45f, Palette.CYAN_PALE)
            }
            slash || dashing -> {
                // Both eyes locked on the target.
                b.discf(hx - 3.1f, hy, 0.8f, Palette.WHITE)
                b.discf(hx + 3.1f, hy, 0.8f, Palette.WHITE)
            }
            else -> {
                // Left eye keeps a small pupil, the right one is the empty socket
                // that later lights up blue.
                b.discf(hx - 3.1f, hy + 0.2f, 0.8f, Palette.WHITE)
            }
        }

        // Nose and a wide toothy grin.
        b.discf(hx, hy + 1.7f, 0.8f, outline)
        b.capsule(hx - 4.2f, hy + 3.3f, hx + 4.2f, hy + 3.3f, 0.55f, outline)
        for (tooth in -3..3 step 2) {
            b.rectf(hx + tooth - 0.4f, hy + 2.8f, 1.1f, 1.1f, Palette.BONE)
        }
        b.rectf(hx - 1.2f, hy + 2.4f, 0.9f, 0.9f, Palette.BONE_SHADE)
        b.rectf(hx + 1.4f, hy + 2.4f, 0.9f, 0.9f, Palette.BONE_SHADE)

        // --- jacket ----------------------------------------------------------
        b.roundedBox(jacketX, jacketY, 12f, 8.6f, 2.6f, outline)
        b.roundedBox(jacketX + 0.5f, jacketY + 0.5f, 11f, 7.6f, 2.2f, Palette.JACKET)
        // Cloth shading kept inside the rounded plate: a sheen along the shoulders and a
        // darker hem, which is what a flat rectangle was missing.
        b.rectf(jacketX + 1.6f, jacketY + 1f, 8.8f, 1.3f, Palette.JACKET_LIGHT, 0.55f)
        b.rectf(jacketX + 1.2f, jacketY + 6.5f, 9.6f, 1.4f, Palette.JACKET_DARK, 0.8f)
        // Open front: shirt strip and zipper line.
        b.rectf(hx - 1.1f, jacketY + 0.6f, 2.2f, 7.4f, Palette.SHIRT)
        b.rectf(hx - 0.5f, jacketY + 2.2f, 1f, 1f, Palette.JACKET_DARK)
        b.rectf(hx - 0.5f, jacketY + 4.2f, 1f, 1f, Palette.JACKET_DARK)
        // Sleeves.
        val sleeveY = jacketY + 2f
        when {
            slash -> {
                b.capsule(jacketX + 10f, sleeveY, jacketX + 15f, sleeveY - 0.6f, 1.9f, Palette.JACKET)
                b.capsule(jacketX + 1f, sleeveY, jacketX - 2.4f, sleeveY + 4.4f, 1.8f, Palette.JACKET)
                b.discf(jacketX + 15f, sleeveY - 0.6f, 1.5f, Palette.BONE)
                b.discf(jacketX - 2.4f, sleeveY + 4.4f, 1.4f, Palette.BONE)
            }
            pose == 2 -> {
                b.capsule(jacketX + 10f, sleeveY, jacketX + 14f, sleeveY - 3.4f, 1.9f, Palette.JACKET)
                b.capsule(jacketX + 1f, sleeveY, jacketX - 2.4f, sleeveY + 4.4f, 1.8f, Palette.JACKET)
                b.discf(jacketX + 14f, sleeveY - 3.4f, 1.5f, Palette.BONE)
                b.discf(jacketX - 2.4f, sleeveY + 4.4f, 1.4f, Palette.BONE)
            }
            dashing || jumping || falling -> {
                // Arms thrown back by the acceleration, or up to keep balance.
                val armBack = if (jumping || falling) -3.4f else -2.6f
                b.capsule(jacketX + 10f, sleeveY, jacketX + 13.4f, sleeveY + armBack, 1.9f, Palette.JACKET)
                b.capsule(jacketX + 1f, sleeveY, jacketX - 2.6f, sleeveY + armBack, 1.9f, Palette.JACKET)
                b.discf(jacketX + 13.4f, sleeveY + armBack, 1.5f, Palette.BONE)
                b.discf(jacketX - 2.6f, sleeveY + armBack, 1.5f, Palette.BONE)
            }
            else -> {
                b.capsule(jacketX + 10f, sleeveY, jacketX + 12f - arm, sleeveY + 4.6f, 1.9f, Palette.JACKET)
                b.capsule(jacketX + 1f, sleeveY, jacketX - 2f + arm, sleeveY + 4.6f, 1.9f, Palette.JACKET)
                b.discf(jacketX + 12f - arm, sleeveY + 4.6f, 1.5f, Palette.BONE)
                b.discf(jacketX - 2f + arm, sleeveY + 4.6f, 1.5f, Palette.BONE)
            }
        }
        // Collar.
        b.roundedBox(hx - 4.4f, jacketY - 1.4f, 8.8f, 2.4f, 1.1f, Palette.JACKET_DARK)

        // --- shorts, legs, slippers -----------------------------------------
        b.roundedBox(hx - 5f, jacketY + 7.4f, 10f, 3.2f, 1.4f, Palette.SHORTS)
        val legTop = jacketY + 9.6f
        val footL = 24.4f - liftL
        val footR = 24.4f - liftR
        val ankleL = hx - 3f + legShiftL
        val ankleR = hx + 3f + legShiftR
        b.capsule(ankleL, legTop, ankleL + legShiftL * 0.5f, footL, 1.3f, Palette.BONE)
        b.capsule(ankleR, legTop, ankleR + legShiftR * 0.5f, footR, 1.3f, Palette.BONE)
        b.ellipsef(ankleL + legShiftL * 0.5f + 0.7f, footL + 0.4f, 2.7f, 1.3f, Palette.CYAN_PALE)
        b.ellipsef(ankleR + legShiftR * 0.5f + 0.7f, footR + 0.4f, 2.7f, 1.3f, Palette.CYAN_PALE)
        b.ellipsef(ankleL + legShiftL * 0.5f + 0.7f, footL + 0.9f, 2.4f, 0.7f, Palette.BLUE_CORE, 0.5f)
        b.ellipsef(ankleR + legShiftR * 0.5f + 0.7f, footR + 0.9f, 2.4f, 0.7f, Palette.BLUE_CORE, 0.5f)
        return b
    }

    companion object {
        /**
         * The walk cycle, in play order:
         * [left leg shift, left foot lift, right leg shift, right foot lift,
         * body drop, arm counter-swing]. A wide contact pose with the body low,
         * a passing pose with one foot off the ground, its mirror, passing again.
         */
        private val WALK_CYCLE = arrayOf(
            intArrayOf(2, 0, -2, 0, 1, 0),
            intArrayOf(1, 1, -1, 0, 0, 1),
            intArrayOf(-2, 0, 2, 0, 1, 0),
            intArrayOf(-1, 0, 1, 1, 0, -1),
        )
    }

    /** Blue eye flame: drawn additively over the empty socket in mode 2. */
    private fun eyeFlame(): SpriteBrush {
        val b = SpriteBrush(13, 17)
        b.glow(6, 9, 6, Palette.BLUE_CORE)
        // Teardrop-shaped flame pointing up.
        b.tri(6, 0, 2, 9, 10, 9, Palette.CYAN)
        b.tri(6, 3, 3, 10, 9, 10, Palette.CYAN_PALE)
        b.disc(6, 11, 3, Palette.CYAN)
        b.disc(6, 11, 2, Palette.WHITE)
        b.px(6, 1, Palette.CYAN_PALE, 0.8f)
        b.px(5, 4, Palette.WHITE, 0.6f)
        return b
    }

    // ---------------------------------------------------------------------
    // Botanical primitives
    // ---------------------------------------------------------------------

    /**
     * A stem: a dark rind, a lighter core and one pale stroke laid along the sunlit side. Every
     * plant in the game is held up by these three capsules, and none of them is a rectangle.
     */
    private fun stem(
        b: SpriteBrush,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        thickness: Float,
        rind: Color = Palette.LEAF_DARK,
        core: Color = Palette.LEAF,
        lit: Color = Palette.LEAF_LIGHT,
        alpha: Float = 1f,
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = max(0.01f, hypot(dx, dy))
        // Perpendicular to the stroke, flipped so the light always sits on the left half: the sun
        // of this world stands up and to the left of every board.
        var px = -dy / len
        var py = dx / len
        if (px > 0f) {
            px = -px
            py = -py
        }
        val off = thickness * 0.34f
        b.capsule(x0, y0, x1, y1, thickness, rind, alpha)
        b.capsule(x0, y0, x1, y1, thickness * 0.68f, core, alpha)
        b.capsule(x0 + px * off, y0 + py * off, x1 + px * off, y1 + py * off, thickness * 0.2f, lit, 0.7f * alpha)
    }

    /**
     * A leaf from base to tip: a turned ellipse for the belly, a triangle for the point, a midrib
     * and two pairs of veins coming off it.
     *
     * Flat green ellipses were the biggest single reason the plants read as cut paper. A real
     * leaf tapers to a point, carries a spine down its middle, is darker along the seam it folds
     * on, and never sits exactly horizontal.
     */
    private fun leaf(
        b: SpriteBrush,
        baseX: Float,
        baseY: Float,
        tipX: Float,
        tipY: Float,
        width: Float,
        fill: Color = Palette.LEAF,
        edge: Color = Palette.LEAF_DARK,
        lit: Color = Palette.LEAF_LIGHT,
        alpha: Float = 1f,
    ) {
        val dx = tipX - baseX
        val dy = tipY - baseY
        val len = max(0.01f, hypot(dx, dy))
        val ux = dx / len
        val uy = dy / len
        val angle = atan2(dy, dx)
        val px = -uy * width * 0.5f
        val py = ux * width * 0.5f
        val bellyX = baseX + ux * len * 0.4f
        val bellyY = baseY + uy * len * 0.4f
        val belly = len * 0.44f

        b.ellipsef(bellyX, bellyY, belly + 0.32f, width * 0.5f + 0.32f, angle, edge, alpha)
        b.ellipsef(bellyX, bellyY, belly, width * 0.5f, angle, fill, alpha)

        // The point, built on the shoulders where the ellipse is widest.
        val shX = baseX + ux * len * 0.68f
        val shY = baseY + uy * len * 0.68f
        b.trif(shX + px, shY + py, shX - px, shY - py, tipX + ux * 0.45f, tipY + uy * 0.45f, edge, alpha)
        b.trif(
            shX + px * 0.62f, shY + py * 0.62f, shX - px * 0.62f, shY - py * 0.62f,
            tipX - ux * 0.2f, tipY - uy * 0.2f, fill, alpha,
        )
        // The underside is in shade along the lower seam, whichever way the leaf points.
        val down = if (uy >= 0f) 1f else -1f
        b.ellipsef(bellyX + ux * 0.2f + px * down * 0.42f, bellyY + uy * 0.2f + py * down * 0.42f,
            belly * 0.72f, width * 0.18f, angle, edge, 0.4f * alpha)

        b.capsule(baseX + ux * 0.5f, baseY + uy * 0.5f, tipX - ux * width * 0.5f, tipY - uy * width * 0.5f,
            width * 0.055f, lit, 0.8f * alpha)
        for (t in floatArrayOf(0.3f, 0.52f, 0.72f)) {
            val vx = baseX + ux * len * t
            val vy = baseY + uy * len * t
            val spread = width * (0.4f - t * 0.16f)
            b.capsule(vx, vy, vx + ux * width * 0.2f - uy * spread, vy + uy * width * 0.2f + ux * spread,
                width * 0.03f, lit, 0.4f * alpha)
            b.capsule(vx, vy, vx + ux * width * 0.2f + uy * spread, vy + uy * width * 0.2f - ux * spread,
                width * 0.03f, lit, 0.4f * alpha)
        }
    }

    /**
     * A stroke that narrows from [fromWidth] to [toWidth] - a thorn, a fang, a blade of grass, a
     * tendril.
     *
     * A capsule is as thick at one end as at the other, which is why every pointed thing in the
     * first art set was a triangle. Walking discs along the segment instead keeps the round
     * cross-section of a real outgrowth and still finishes in a point.
     */
    private fun tapered(
        b: SpriteBrush,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        fromWidth: Float,
        toWidth: Float,
        color: Color,
        alpha: Float = 1f,
    ) {
        val len = max(0.01f, hypot(x1 - x0, y1 - y0))
        val steps = max(2, (len * 3f).roundToInt())
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            b.discf(
                x0 + (x1 - x0) * t,
                y0 + (y1 - y0) * t,
                (fromWidth + (toWidth - fromWidth) * t) * 0.5f,
                color,
                alpha,
            )
        }
    }

    /**
     * One ray petal of a flower head, laid outwards from the disc: rounded where it joins the
     * crown, widest past its middle and cleft at the end, which is exactly how the florets of a
     * composite flower finish. [squash] shortens the vertical reach so a head reads as a disc
     * seen slightly from the front rather than as a wheel.
     */
    private fun petalShape(
        b: SpriteBrush,
        cx: Float,
        cy: Float,
        angle: Float,
        length: Float,
        width: Float,
        edge: Color,
        fill: Color,
        lit: Color,
        squash: Float = 1f,
    ) {
        val ux = cos(angle)
        val uy = sin(angle) * squash
        val baseX = cx + ux * length * 0.26f
        val baseY = cy + uy * length * 0.26f
        val tipX = cx + ux * length
        val tipY = cy + uy * length
        val midX = (baseX + tipX) * 0.5f
        val midY = (baseY + tipY) * 0.5f
        val turn = atan2(tipY - baseY, tipX - baseX)
        val span = max(0.01f, hypot(tipX - baseX, tipY - baseY) * 0.5f)

        b.ellipsef(midX, midY, span + 0.3f, width * 0.5f + 0.3f, turn, edge)
        b.ellipsef(midX, midY, span, width * 0.5f, turn, fill)
        // Light down the middle of the petal, and the cleft at its end.
        b.ellipsef(midX - ux * span * 0.18f, midY - uy * span * 0.18f, span * 0.6f, width * 0.24f, turn, lit, 0.45f)
        val nx = tipX + ux * 0.5f
        val ny = tipY + uy * 0.5f
        b.trif(
            nx - uy * width * 0.3f, ny + ux * width * 0.3f,
            tipX - ux * 0.5f, tipY - uy * 0.5f,
            nx + uy * width * 0.3f, ny - ux * width * 0.3f,
            edge, 0.5f,
        )
    }

    /** The flower king: a crown of ray petals around a seeded disc, on a leafy stem. */
    private fun flower(angry: Boolean): SpriteBrush {
        val b = SpriteBrush(PlantRigs.FLOWER.canvasWidth, PlantRigs.FLOWER.canvasHeight)
        val petal = if (angry) Color(0.86f, 0.24f, 0.28f, 1f) else Palette.PETAL
        val petalDark = if (angry) Color(0.46f, 0.08f, 0.14f, 1f) else Palette.PETAL_DARK
        val petalLit = if (angry) Color(1f, 0.58f, 0.5f, 1f) else Color(1f, 0.95f, 0.66f, 1f)
        val centerX = 14f
        val centerY = 11.4f

        // Stem and leaves first: everything else stands in front of them.
        stem(b, 14.4f, 29.5f, 13.6f, 18.2f, 2.05f)
        leaf(b, 14.1f, 26.6f, 5.4f, 24.2f, 4.6f)
        leaf(b, 13.9f, 23.4f, 22.6f, 21.4f, 4.2f)

        // Eleven petals turned out of the crown, alternating long and short so the rim of the
        // head is not a perfect circle - no flower ever opened like a clock.
        val count = if (angry) 12 else 11
        for (index in 0 until count) {
            val angle = index * (6.2832f / count) + 0.12f
            val long = index % 2 == 0
            petalShape(
                b, centerX, centerY,
                angle = angle,
                length = if (long) 11.5f else 10.1f,
                width = if (long) 5.4f else 4.5f,
                edge = petalDark,
                fill = petal,
                lit = petalLit,
                squash = 0.9f,
            )
        }

        // The disc of the head: a rind, a body, the underside in shade and one soft specular.
        b.discf(centerX, centerY, 6.4f, petalDark)
        b.discf(centerX, centerY, 5.9f, Color(0.97f, 0.92f, 0.76f, 1f))
        b.ellipsef(centerX, centerY + 2.0f, 5.1f, 3.2f, 0f, petalDark, 0.2f)
        b.ellipsef(centerX - 2.2f, centerY - 2.6f, 2.5f, 1.6f, -0.5f, Palette.WHITE, 0.28f)
        // The florets: a ring of small discs, each a slightly different colour. Palette.jitter is
        // deterministic, so the texture is the same on every run and on every device.
        for (index in 0 until 13) {
            val angle = index * (6.2832f / 13f) + 0.3f
            val fx = centerX + cos(angle) * 4.7f
            val fy = centerY + sin(angle) * 4.3f
            b.discf(fx, fy, 0.62f, Palette.jitter(Color(0.70f, 0.50f, 0.22f, 1f), 0.18f, index))
            b.px(fx.roundToInt(), fy.roundToInt(), Palette.WHITE, 0.25f)
        }

        // The face, on the disc and above the floret ring.
        if (angry) {
            for (offset in floatArrayOf(-2.4f, 2.4f)) {
                val ex = centerX + offset
                b.capsule(ex + offset * 0.55f, centerY - 3.3f, ex - offset * 0.2f, centerY - 1.9f, 0.55f, Palette.OUTLINE)
                b.ellipsef(ex, centerY - 0.4f, 1.5f, 1.7f, Palette.OUTLINE)
                b.discf(ex, centerY - 0.5f, 0.95f, Palette.RED)
                b.discf(ex - 0.35f, centerY - 0.9f, 0.4f, Palette.WHITE, 0.8f)
            }
            b.ellipsef(centerX, centerY + 3.0f, 3.1f, 1.5f, Palette.MOUTH)
            for (index in 0 until 4) {
                val tx = centerX - 2.3f + index * 1.55f
                b.trif(tx, centerY + 1.9f, tx + 1.0f, centerY + 1.9f, tx + 0.5f, centerY + 3.3f, Palette.TOOTH)
                b.trif(tx + 0.5f, centerY + 4.2f, tx + 1.5f, centerY + 4.2f, tx + 1.0f, centerY + 2.9f, Palette.TOOTH)
            }
        } else {
            for (offset in floatArrayOf(-2.3f, 2.3f)) {
                val ex = centerX + offset
                b.ellipsef(ex, centerY - 0.9f, 1.5f, 1.95f, Palette.OUTLINE)
                b.ellipsef(ex, centerY - 0.7f, 1.05f, 1.4f, Color(0.12f, 0.14f, 0.2f, 1f))
                b.discf(ex - 0.4f, centerY - 1.5f, 0.5f, Palette.WHITE)
            }
            b.capsule(centerX - 2.4f, centerY + 3.1f, centerX + 2.4f, centerY + 3.1f, 0.45f, Palette.MOUTH)
            b.capsule(centerX - 2.4f, centerY + 3.1f, centerX - 2.6f, centerY + 2.4f, 0.35f, Palette.MOUTH)
            b.capsule(centerX + 2.4f, centerY + 3.1f, centerX + 2.6f, centerY + 2.4f, 0.35f, Palette.MOUTH)
            for (dx in floatArrayOf(-0.9f, 0.9f)) b.px((centerX + dx).roundToInt(), (centerY + 3f).roundToInt(), Palette.TOOTH, 0.9f)
        }
        return b
    }

    /**
     * The king of maws: a stalk carrying three snap-trap heads, the middle one twice the size of
     * the others and the only one with a face. A mouth is a silhouette no petal can imitate, so the
     * second king reads as a different plant before a single shot of his is on the board. In his
     * angry half all three traps are open, the bite is longer and the crown goes red.
     *
     * The colours below belong to him alone, so they are kept here rather than in [Palette], which
     * stays the small set the whole game is drawn from.
     */
    private val mawJaw = Color(0.19f, 0.52f, 0.29f, 1f)
    private val mawJawDark = Color(0.05f, 0.24f, 0.15f, 1f)
    private val mawJawAngry = Color(0.60f, 0.16f, 0.26f, 1f)
    private val mawJawAngryDark = Color(0.28f, 0.06f, 0.12f, 1f)
    private val mawTongue = Color(0.86f, 0.34f, 0.44f, 1f)

    private fun maw(angry: Boolean): SpriteBrush {
        val rig = PlantRigs.MAW
        val b = SpriteBrush(rig.canvasWidth, rig.canvasHeight)
        val edge = if (angry) mawJawAngryDark else mawJawDark
        val stalk = if (angry) mawJawAngry else Palette.LEAF

        // The stalk and the two leaves wrapped around it, behind every head.
        b.capsule(14.2f, 29.6f, 13.5f, 17.4f, 1.9f, edge)
        b.capsule(14.2f, 29.6f, 13.5f, 17.4f, 1.1f, stalk)
        b.capsule(13.8f, 26.4f, 6.4f, 23.6f, 1.5f, edge)
        b.capsule(13.8f, 26.4f, 7.2f, 24.2f, 0.8f, stalk)
        b.capsule(14.4f, 28.2f, 21.6f, 25.8f, 1.4f, edge)
        b.capsule(14.4f, 28.2f, 20.9f, 26.4f, 0.75f, stalk)

        // The two side heads first, so the crown comes out in front of them. They are kept inside
        // the canvas with a texel to spare - a lobe clipped flat by the border is the one thing
        // that would make this sprite read as a mistake - and small enough that the head with the
        // face in it stays the dominant shape.
        mawHead(b, cx = 6.6f, cy = 9.2f, size = 0.55f, lean = -0.8f, angry = angry, faced = false)
        mawHead(b, cx = 21.4f, cy = 9.5f, size = 0.55f, lean = 0.8f, angry = angry, faced = false)
        mawHead(b, cx = 14f, cy = 11.4f, size = 1f, lean = 0f, angry = angry, faced = true, part = MawPart.BODY)
        return b
    }

    /**
     * The king's crown head with its jaw off it: the upper lobe, the teeth that hang from it, the
     * eyes and the points of the crown, all of which sit above the hinge and so have to go where
     * the lobe goes. The two side traps stay shut and stay with the body - three mouths working at
     * once would compete with the one the face is in, which is the same reason only one of them has
     * eyes.
     */
    private fun mawJawHead(angry: Boolean): SpriteBrush {
        val rig = PlantRigs.MAW
        val b = SpriteBrush(rig.canvasWidth, rig.canvasHeight)
        mawHead(b, cx = 14f, cy = 11.4f, size = 1f, lean = 0f, angry = angry, faced = true, part = MawPart.JAW)
        return b
    }

    /** Which half of a trap head a bake paints. */
    private enum class MawPart { WHOLE, BODY, JAW }

    /**
     * One trap: a dark cavity, the heavy lower lobe that carries the head, the upper lobe tipped
     * forward by [lean] so the three of them point apart, and the two rows of teeth that meet
     * across the gap.
     *
     * [faced] marks the crown head, and only it gets the eyes and the three points of a crown - a
     * plant has no head to put one on, so it sits on the jaw instead, and it is what makes this a
     * king rather than another, larger snapper.
     *
     * [part] splits the head for the crown trap alone. The cavity belongs to the body, so what
     * shows when the lobe comes up is the dark of a mouth and not the sky through a hole where a
     * head used to be.
     */
    private fun mawHead(
        b: SpriteBrush,
        cx: Float,
        cy: Float,
        size: Float,
        lean: Float,
        angry: Boolean,
        faced: Boolean,
        part: MawPart = MawPart.WHOLE,
    ) {
        val jaw = if (angry) mawJawAngry else mawJaw
        val edge = if (angry) mawJawAngryDark else mawJawDark
        val rx = 7.2f * size
        val ry = 5.4f * size
        val gape = (if (angry) 2.4f else 1.05f) * size

        val lowerY = cy + ry * 0.54f + gape * 0.72f
        val upperY = cy - ry * 0.54f - gape * 0.72f

        if (part != MawPart.JAW) {
            b.ellipsef(cx, cy, rx * 0.95f, gape + 0.55f * size, edge)

            b.ellipsef(cx, lowerY, rx, ry * 0.62f, edge)
            b.ellipsef(cx, lowerY, rx - 0.5f * size, ry * 0.5f, jaw)
            b.ellipsef(cx - rx * 0.34f, lowerY + ry * 0.16f, rx * 0.5f, ry * 0.2f, Palette.WHITE, 0.12f)
        }

        if (part != MawPart.BODY) {
            b.ellipsef(cx + lean, upperY, rx, ry * 0.58f, edge)
            b.ellipsef(cx + lean, upperY, rx - 0.5f * size, ry * 0.46f, jaw)
            b.ellipsef(cx + lean - rx * 0.3f, upperY - ry * 0.18f, rx * 0.42f, ry * 0.18f, Palette.WHITE, 0.16f)
        }

        if (!faced) {
            // A side trap is shut: a seam across the middle and two fangs hanging from the upper
            // lobe. Four rows of teeth at this size read as noise, and three open mouths would
            // compete with the one the face is in. Side heads are never baked apart.
            if (part == MawPart.JAW) return
            b.capsule(cx - rx * 0.78f, cy, cx + rx * 0.78f, cy, 0.42f * size, edge)
            for (side in 0 until 2) {
                val tx = cx + (if (side == 0) -rx * 0.44f else rx * 0.14f)
                b.trif(
                    tx, cy - gape * 0.5f, tx + 1.0f * size, cy - gape * 0.5f,
                    tx + 0.5f * size, cy + 1.3f * size, Palette.TOOTH,
                )
            }
            return
        }

        // The crown head is the open one: its teeth bite in from both lobes and cross past the
        // middle, which is the thing the player reads as danger.
        val bite = (if (angry) 2.1f else 1.4f) * size
        for (index in 0 until 4) {
            val tx = cx - rx * 0.66f + index * rx * 0.44f
            val tooth = 1.15f * size
            if (part != MawPart.BODY) {
                b.trif(tx, cy - gape * 0.8f, tx + tooth, cy - gape * 0.8f, tx + tooth * 0.5f, cy - gape * 0.8f + bite, Palette.TOOTH)
            }
            if (part != MawPart.JAW) {
                b.trif(tx, cy + gape * 0.8f, tx + tooth, cy + gape * 0.8f, tx + tooth * 0.5f, cy + gape * 0.8f - bite, Palette.TOOTH)
            }
        }
        if (angry && part != MawPart.JAW) {
            b.ellipsef(cx - rx * 0.18f, cy, rx * 0.4f, gape * 0.42f, mawTongue)
        }
        if (part == MawPart.BODY) return

        // The eyes go on the upper jaw, above the teeth: a boss is drawn barely fifty pixels tall
        // on a phone, and a face placed on the lower lobe reads as a chin with a mouth over it.
        val eyeY = upperY + ry * 0.05f
        for (offset in floatArrayOf(-rx * 0.34f, rx * 0.34f)) {
            b.discf(cx + offset, eyeY, 1.35f * size, Palette.OUTLINE)
            b.discf(cx + offset - 0.35f * size, eyeY - 0.4f * size, 0.55f * size, if (angry) Palette.RED else Palette.WHITE)
        }

        val crown = if (angry) Palette.RED else Palette.PETAL
        val crownBase = upperY - ry * 0.5f
        for (point in -1..1) {
            val px = cx + lean + point * 3.4f
            b.trif(px - 1.5f, crownBase + 1.2f, px + 1.5f, crownBase + 1.2f, px, crownBase - 2.4f, crown)
            b.trif(px - 1.5f, crownBase + 1.2f, px - 0.2f, crownBase + 1.2f, px - 1.0f, crownBase - 1.4f, edge, 0.45f)
        }
    }

    /**
     * The king of thorns: a bramble ball in a stone pot the roots have split. The other two kings
     * are round; this one is a fist of spikes, jagged on purpose, so a player who catches the board
     * for a single frame knows which of the three is standing on it. His angry half is the plant in
     * bloom - pale flowers at the tip of every other thorn, which is prettier and a good deal
     * less safe.
     */
    private val thornBody = Color(0.29f, 0.36f, 0.22f, 1f)
    private val thornBodyLit = Color(0.47f, 0.56f, 0.33f, 1f)
    private val thornEdge = Color(0.09f, 0.14f, 0.10f, 1f)
    private val thornBloom = Color(0.76f, 0.60f, 0.92f, 1f)

    private fun thorn(angry: Boolean): SpriteBrush {
        val b = SpriteBrush(PlantRigs.THORN.canvasWidth, PlantRigs.THORN.canvasHeight)
        val centerX = 14f
        val centerY = 12.4f

        // The thorns grow out from under the ball, so only their tips show past it and none of
        // them has to be measured against the body it is supposed to come out of. The reach is
        // squashed vertically: the board is wide, and a tall silhouette would be drawn over the
        // rows of his own shot.
        val count = if (angry) 13 else 11
        for (index in 0 until count) {
            val angle = index * (6.2832f / count) + 0.24f
            val ux = cos(angle)
            val uy = sin(angle)
            val baseX = centerX + ux * 5.6f
            val baseY = centerY + uy * 5.0f
            val tipX = centerX + ux * 11.6f
            val tipY = centerY + uy * 9.8f
            val half = 1.5f
            b.trif(baseX - uy * half, baseY + ux * half, baseX + uy * half, baseY - ux * half, tipX, tipY, thornEdge)
            b.trif(
                baseX - uy * half * 0.45f, baseY + ux * half * 0.45f,
                baseX + uy * half * 0.45f, baseY - ux * half * 0.45f,
                tipX, tipY, Palette.BONE_SHADE, 0.8f,
            )
        }

        // The bramble: rim, body, a sheen pushed up-left so it is a ball and not a disc, and three
        // strokes of the weave the branches are packed in.
        b.discf(centerX, centerY, 8.2f, thornEdge)
        b.discf(centerX, centerY, 7.5f, thornBody)
        b.discf(centerX - 1.1f, centerY - 1.3f, 6.0f, thornBodyLit, 0.6f)
        b.ellipsef(centerX + 3.2f, centerY + 4.1f, 3.6f, 2.7f, thornEdge, 0.35f)
        b.capsule(centerX - 6.2f, centerY - 2.6f, centerX + 1.4f, centerY - 6.2f, 0.5f, thornEdge, 0.45f)
        b.capsule(centerX - 5.0f, centerY + 4.6f, centerX + 4.2f, centerY + 1.2f, 0.5f, thornEdge, 0.4f)
        b.capsule(centerX - 6.6f, centerY + 1.0f, centerX - 2.2f, centerY + 6.0f, 0.45f, thornEdge, 0.35f)

        // The face: two eyes under brows slanted in toward the middle and a mouth that is not
        // smiling. The flower king grins, this one does not.
        val eye = if (angry) Palette.RED else Palette.BONE
        for (offset in floatArrayOf(-3.0f, 3.0f)) {
            val ex = centerX + offset
            b.capsule(ex + offset * 0.25f, centerY - 3.7f, ex - offset * 0.55f, centerY - 2.3f, 0.62f, thornEdge)
            b.discf(ex, centerY - 0.3f, 1.7f, thornEdge)
            b.discf(ex, centerY - 0.3f, 1.05f, eye)
            b.discf(ex - 0.3f, centerY - 0.7f, 0.4f, Palette.WHITE, 0.75f)
        }
        b.rectf(centerX - 3.4f, centerY + 3.9f, 6.8f, 1.1f, thornEdge)
        b.trif(centerX - 2.3f, centerY + 3.9f, centerX - 0.9f, centerY + 3.9f, centerX - 1.6f, centerY + 2.4f, Palette.TOOTH)

        // The pot, drawn over the thorns that come down into it: a stone tub, its left half lit.
        b.trif(5.0f, 20.4f, 23.0f, 20.4f, 19.4f, 29.6f, Palette.STONE_DARK)
        b.trif(5.0f, 20.4f, 19.4f, 29.6f, 8.6f, 29.6f, Palette.STONE)
        b.rectf(3.6f, 18.8f, 20.8f, 2.5f, Palette.STONE_DARK)
        b.rectf(3.6f, 18.8f, 20.8f, 1.0f, Palette.STONE)
        b.rectf(8.4f, 28.6f, 11.2f, 1.0f, Palette.STONE_DARK)

        if (angry) {
            // The split the roots have made of it, and the bloom on every other thorn tip.
            b.capsule(11.6f, 21.4f, 13.4f, 24.6f, 0.45f, thornEdge, 0.8f)
            b.capsule(13.4f, 24.6f, 11.9f, 27.6f, 0.45f, thornEdge, 0.8f)
            for (index in 0 until count step 2) {
                val angle = index * (6.2832f / count) + 0.24f
                val tipX = centerX + cos(angle) * 11.6f
                val tipY = centerY + sin(angle) * 9.8f
                b.discf(tipX, tipY, 1.7f, thornBloom)
                b.discf(tipX, tipY, 0.8f, Palette.PETAL)
            }
        }
        return b
    }

    /**
     * The smallest plant: a seedling. A bent stem with two true leaves, a soft bulb for a head
     * sitting in two sepals, and the short shoot on top that a seedling is named for.
     *
     * It used to be a disc with two rectangles for eyes. The eyes are still there - every plant in
     * this game has a face, and it is what makes a board of them read as characters - but they are
     * almonds with a pupil and a specular now, and everything around them is a stem, a leaf or a
     * sepal instead of a block.
     */
    private fun sprout(): SpriteBrush {
        val b = SpriteBrush(PlantRigs.SPROUT.canvasWidth, PlantRigs.SPROUT.canvasHeight)

        // Stem and leaves go behind the head, so the head reads as the top of one plant and not
        // as a disc floating over a pile of parts.
        stem(b, 9.3f, 19.5f, 8.6f, 12.8f, 1.15f)
        leaf(b, 9.0f, 16.6f, 2.6f, 18.4f, 3.2f)
        leaf(b, 8.9f, 15.0f, 15.4f, 16.8f, 3.0f)

        // The bulb: a rind, a body pushed down-right so the rind stays a crescent of light
        // instead of a ring, the underside in shade and one soft specular where the sun hits.
        b.ellipsef(9f, 8.6f, 5.5f, 5.2f, Palette.LEAF_DARK)
        b.ellipsef(9f, 8.6f, 5.1f, 4.8f, Palette.LEAF_LIGHT)
        b.ellipsef(9.5f, 9.0f, 4.5f, 4.2f, Palette.LEAF)
        b.ellipsef(11.0f, 11.2f, 2.6f, 1.9f, 0f, Palette.LEAF_DARK, 0.38f)
        b.ellipsef(7.0f, 6.3f, 2.2f, 1.5f, -0.5f, Palette.WHITE, 0.16f)

        // The two sepals the bulb sits in, and the shoot above it.
        leaf(b, 9f - 1.2f, 13.2f, 9f - 4.8f, 10.8f, 2.2f)
        leaf(b, 9f + 1.2f, 13.2f, 9f + 4.8f, 10.8f, 2.2f)
        stem(b, 9.2f, 4.6f, 9.7f, 2.4f, 0.62f)
        leaf(b, 9.5f, 3.0f, 6.9f, 1.6f, 1.9f)
        leaf(b, 9.6f, 2.9f, 12.1f, 1.7f, 1.9f)

        for (side in intArrayOf(-1, 1)) {
            val ex = 9f + side * 2.3f
            b.ellipsef(ex, 8.4f, 1.45f, 1.85f, Palette.OUTLINE)
            b.ellipsef(ex, 8.6f, 1.0f, 1.35f, Color(0.10f, 0.16f, 0.12f, 1f))
            b.discf(ex - 0.4f, 8.0f, 0.48f, Palette.WHITE)
        }
        b.capsule(7.5f, 11.0f, 10.5f, 11.0f, 0.4f, Palette.OUTLINE)
        b.px(9, 11, Palette.TOOTH, 0.85f)
        return b
    }

    /**
     * The lunging plant: a Venus flytrap. Two lobes hinged at the right and open to the left, each
     * with the red inner face, a fringe of cilia along the rim that meets in the gap and three
     * trigger hairs inside.
     *
     * The trap is the silhouette, so it is built as two shapes with air between them. A disc with a
     * mouth painted across it - which is what this was - reads as a round plant that is shouting,
     * and not as something that is about to close on you.
     *
     * The lobes are baked apart, and [snapperJaw] is the one that moves: a trap that cannot shut is
     * a shape, and every second of this plant's fight is about it shutting. Zero degrees of the jaw
     * is the pose the two canvases were drawn in, so the rest state is exactly the sprite that has
     * always been on the board - and the wind-up lifts the lobe above it, the bite brings it down.
     */
    private fun snapper(): SpriteBrush {
        val rig = PlantRigs.SNAPPER
        val b = SpriteBrush(rig.canvasWidth, rig.canvasHeight)

        // The leaf it grows from, behind the head, and the lobe that carries it.
        stem(b, 18.4f, 17.6f, 16.9f, 11.8f, 1.3f)
        leaf(b, 17.6f, 15.0f, 12.6f, 17.2f, 3.2f)
        snapperLobe(b, upper = false)
        return b
    }

    /** The upper half of the trap, turned about the knuckle [PlantRigs] puts at the back of its mouth. */
    private fun snapperJaw(): SpriteBrush {
        val rig = PlantRigs.SNAPPER
        val b = SpriteBrush(rig.canvasWidth, rig.canvasHeight)
        snapperLobe(b, upper = true)

        // The eyes go on the outer face of the upper lobe, along the axis it is turned on: a trap
        // has no head to put them in, and eyes that float off the silhouette read as a mistake.
        for (index in 0 until 2) {
            val ex = 11.3f + index * 2.5f
            val ey = 3.5f - index * 0.7f
            b.ellipsef(ex, ey, 1.3f, 1.6f, Palette.OUTLINE)
            b.ellipsef(ex, ey + 0.2f, 0.88f, 1.12f, Color(0.12f, 0.18f, 0.14f, 1f))
            b.discf(ex - 0.35f, ey - 0.5f, 0.42f, Palette.WHITE)
        }
        return b
    }

    /** One lobe of the trap: the blade, its inner face, the cilia that interlock and the hairs inside. */
    private fun snapperLobe(b: SpriteBrush, upper: Boolean) {
        val inner = Color(0.74f, 0.26f, 0.32f, 1f)
        val innerLit = Color(0.90f, 0.52f, 0.54f, 1f)
        val s = if (upper) -1f else 1f
        val cy = 9.1f + s * 3.9f
        val turn = s * 0.3f
        b.ellipsef(9.8f, cy, 6.6f, 3.4f, turn, Palette.LEAF_DARK)
        b.ellipsef(9.8f, cy, 6.2f, 3.0f, turn, if (upper) Palette.LEAF else mawJaw)
        // The inner face and the wet sheen on it.
        b.ellipsef(9.2f, cy - s * 1.0f, 5.2f, 1.7f, turn, inner)
        b.ellipsef(7.4f, cy - s * 1.3f, 2.4f, 0.7f, turn, innerLit, 0.5f)
        // Cilia: the rim teeth that interlock when it shuts.
        for (index in 0 until 5) {
            val t = index / 4f
            val ax = 4.4f + t * 8.4f
            val ay = cy - s * (2.4f - t * 0.5f)
            b.trif(ax - 0.42f, ay, ax + 0.42f, ay, ax - s * 0.5f, ay - s * 2.3f, Palette.LEAF_DARK)
            b.trif(ax - 0.24f, ay - s * 0.2f, ax + 0.24f, ay - s * 0.2f, ax - s * 0.4f, ay - s * 1.9f, Palette.TOOTH, 0.72f)
        }
        for (index in 0 until 3) {
            val hx = 6.8f + index * 2.6f
            b.capsule(hx, cy - s * 0.9f, hx - 0.7f, cy - s * 2.0f, 0.16f, innerLit, 0.8f)
        }
    }

    /**
     * The armoured plant: a thistle in a terracotta pot. A globe of spiny bracts with a tuft of
     * purple filaments out of the top, two leaves on a ribbed stem, and a pot with a lit rim, an
     * inner shadow and one chip out of it - the pot used to be two triangles of one flat colour.
     */
    private fun thister(): SpriteBrush {
        val b = SpriteBrush(PlantRigs.THISTER.canvasWidth, PlantRigs.THISTER.canvasHeight)
        val filament = Color(0.66f, 0.44f, 0.80f, 1f)
        val filamentLit = Color(0.86f, 0.72f, 0.95f, 1f)
        val clay = Color(0.72f, 0.36f, 0.22f, 1f)
        val clayDark = Color(0.44f, 0.19f, 0.12f, 1f)

        // Stem and leaves, behind the head and into the pot.
        stem(b, 10.2f, 20.0f, 9.8f, 12.6f, 1.25f)
        leaf(b, 10.0f, 17.8f, 3.6f, 19.6f, 3.0f)
        leaf(b, 10.0f, 15.6f, 16.4f, 17.6f, 2.8f)

        // The bracts first, so only their tips show past the globe and none of them has to be
        // measured against the body it is supposed to grow out of.
        for (index in 0 until 9) {
            val t = index / 8f
            val bx = 5.6f + t * 8.8f
            val by = 11.6f - sin(t * 3.1416f) * 1.4f
            val tipX = bx + (bx - 10f) * 0.26f
            val tipY = by - 5.2f - sin(t * 3.1416f) * 0.8f
            b.trif(bx - 0.8f, by, bx + 0.8f, by, tipX, tipY, Palette.LEAF_DARK)
            b.trif(bx - 0.34f, by - 0.5f, bx + 0.26f, by - 0.5f, tipX, tipY + 0.8f, Palette.BONE_SHADE, 0.65f)
        }

        // The globe the bracts close over.
        b.ellipsef(10f, 9.6f, 5.1f, 4.5f, Palette.LEAF_DARK)
        b.ellipsef(10f, 9.6f, 4.7f, 4.1f, Palette.SLIME)
        b.ellipsef(10.6f, 10.4f, 3.9f, 3.1f, 0f, Palette.LEAF)
        b.ellipsef(11.8f, 11.8f, 2.2f, 1.4f, 0f, Palette.LEAF_DARK, 0.4f)
        b.ellipsef(8.0f, 7.6f, 2.0f, 1.2f, -0.4f, Palette.WHITE, 0.18f)
        // Ribs, the way a thistle head is segmented.
        for (offset in floatArrayOf(-2.4f, 0f, 2.4f)) {
            b.capsule(10f + offset * 1.15f, 5.7f, 10f + offset, 13.6f, 0.22f, Palette.LEAF_DARK, 0.35f)
        }

        // The tuft: filaments out of the crown, each a stroke with a lit bead on its end.
        for (index in 0 until 11) {
            val t = index / 10f
            val angle = -1.5708f + (t - 0.5f) * 1.7f
            val ox = 10f + cos(angle) * 1.4f
            val oy = 6.2f + sin(angle) * 0.7f
            val len = 3.0f + (1f - abs(t - 0.5f) * 2f) * 1.6f
            val tx = ox + cos(angle) * len
            val ty = oy + sin(angle) * len
            b.capsule(ox, oy, tx, ty, 0.26f, filament)
            b.discf(tx, ty, 0.4f, filamentLit)
        }
        b.glowf(10f, 3.6f, 4.0f, filament, 2f, 0.14f)

        // The pot, drawn over the bottom of the stem: a tapered tub, its left half lit, the
        // inside in shadow under the rim, one chip off the foot.
        b.trif(4.4f, 20.4f, 15.6f, 20.4f, 13.4f, 23.8f, clayDark)
        b.trif(4.4f, 20.4f, 13.4f, 23.8f, 6.6f, 23.8f, clay)
        b.rectf(3.4f, 18.8f, 13.2f, 2.1f, clayDark)
        b.rectf(3.4f, 18.8f, 13.2f, 0.9f, clay)
        b.rectf(4.2f, 19.6f, 11.6f, 0.6f, Color(0.22f, 0.11f, 0.07f, 1f), 0.5f)
        b.trif(12.4f, 21.2f, 14.2f, 20.8f, 13.6f, 22.6f, clayDark, 0.55f)
        b.line(6, 23, 8, 23, clayDark)

        // The face, on the globe.
        for (side in intArrayOf(-1, 1)) {
            val ex = 10f + side * 2.2f
            b.ellipsef(ex, 9.4f, 1.4f, 1.75f, Palette.OUTLINE)
            b.ellipsef(ex, 9.6f, 0.95f, 1.3f, Color(0.12f, 0.20f, 0.14f, 1f))
            b.discf(ex - 0.35f, 8.9f, 0.45f, Palette.WHITE)
        }
        b.capsule(8.5f, 12.1f, 11.5f, 12.1f, 0.4f, Palette.OUTLINE)
        return b
    }

    /**
     * The homing mine of the rotating waves: a flower bud that is really a bomb, and that is
     * drawn as one. Three petals close over a bulb, the calyx leaves hold it from below, and a
     * curled shoot with a bead on its end lies across the top - the fuse. [primed] is the same
     * plant one breath before it pops: the petals thrown back, the seeds it bursts into already
     * showing around a lit core, the eyes gone to slits.
     *
     * The three colours below belong to this plant alone, so they are kept here rather than in
     * [Palette], which stays the small set the whole game is drawn from.
     */
    private val budDeep = Color(0.05f, 0.26f, 0.15f, 1f)
    private val budCore = Color(1f, 0.55f, 0.2f, 1f)
    private val budSeed = Color(0.30f, 0.22f, 0.16f, 1f)

    /** The bulb: every petal, leaf and eye of the bud is measured against these. */
    private val budHeadX = 9f
    private val budHeadY = 8.5f
    private val budHeadRadiusX = 5.5f
    private val budHeadRadiusY = 6.2f

    private fun bud(primed: Boolean): SpriteBrush {
        val b = SpriteBrush(PlantRigs.BUD.canvasWidth, PlantRigs.BUD.canvasHeight)

        // The stalk, behind everything.
        b.capsule(9f, 13.6f, 8.6f, 15.6f, 1.05f, budDeep)
        b.capsule(9f, 13.6f, 8.8f, 15.3f, 0.5f, Palette.LEAF_DARK)

        // The fuse shoot: a curl off the tip of the petals with a bead at its end.
        b.capsule(9.5f, 3.3f, 11.5f, 1.7f, 0.6f, budDeep)
        b.capsule(11.5f, 1.7f, 13.1f, 2.2f, 0.45f, budDeep)
        b.capsule(9.7f, 3.2f, 11.4f, 2.0f, 0.24f, Palette.LEAF, 0.9f)
        if (primed) {
            b.discf(13.5f, 2.2f, 1.8f, budCore, 0.5f)
            b.discf(13.5f, 2.2f, 1.0f, Palette.PETAL)
            b.discf(13.2f, 1.9f, 0.5f, Palette.WHITE)
            b.capsule(14.7f, 1.1f, 15.7f, 0.7f, 0.22f, Palette.PETAL)
            b.capsule(14.9f, 3.0f, 15.9f, 3.3f, 0.22f, Palette.PETAL)
        } else {
            b.discf(13.3f, 2.2f, 1.0f, Palette.LEAF_DARK)
            b.discf(13.0f, 1.9f, 0.55f, Palette.LEAF_LIGHT)
        }

        // The bulb: a dark outline, a lit rim left where the sun comes from, the mid body
        // pushed down-right so the rim stays a crescent instead of a ring.
        val cx = budHeadX
        val cy = budHeadY
        b.ellipsef(cx, cy, budHeadRadiusX + 0.55f, budHeadRadiusY + 0.55f, budDeep)
        b.ellipsef(cx, cy, budHeadRadiusX, budHeadRadiusY, Palette.LEAF_LIGHT)
        b.ellipsef(cx + 0.4f, cy + 0.5f, budHeadRadiusX - 0.55f, budHeadRadiusY - 0.6f, Palette.LEAF)
        b.ellipsef(cx + 2.2f, cy + 3.2f, 2.9f, 2.3f, Palette.LEAF_DARK, 0.42f)
        b.ellipsef(cx - 2.3f, cy - 3.1f, 1.8f, 2.2f, Palette.WHITE, 0.14f)

        if (!primed) {
            // Two petals wrapping the bulb from the sides, then the middle one closing over
            // them - which is what makes this a bud and not another round green head.
            budSidePetal(b, -1f)
            budSidePetal(b, 1f)
            budMiddlePetal(b)
        } else {
            // Thrown open: the petals flung sideways, the core lit, five of the seeds it is
            // about to scatter already packed around it.
            budBurstPetal(b, -1f)
            budBurstPetal(b, 1f)
            b.ellipsef(cx, cy - 2.0f, 3.2f, 3.0f, budDeep)
            b.discf(cx, cy - 2.2f, 2.5f, budCore)
            b.discf(cx, cy - 2.2f, 1.55f, Palette.PETAL)
            b.discf(cx - 0.5f, cy - 2.7f, 0.8f, Palette.WHITE)
            for (index in 0 until 5) {
                val angle = index * 1.2566f + 0.5f
                val seedX = cx + cos(angle) * 2.2f
                val seedY = cy - 2.2f + sin(angle) * 2.1f
                b.discf(seedX, seedY, 0.5f, budSeed)
                b.px(seedX.roundToInt(), seedY.roundToInt(), Palette.WHITE, 0.35f)
            }
            // The light of the core spills over the petals around it.
            b.glowf(cx, cy - 2.2f, 5.6f, budCore, 2f, 0.2f)
        }

        // The calyx, drawn over the lower petals so the bud sits in it.
        budCalyxLeaf(b, -1f)
        budCalyxLeaf(b, 1f)

        // The face, high on the bulb where the petals are not.
        val eyeY = cy - 1.1f
        for (side in intArrayOf(-1, 1)) {
            val eyeX = cx + side * 2.3f
            if (primed) {
                b.capsule(eyeX - 1.5f * side, eyeY - 2.1f, eyeX + 1.5f * side, eyeY - 1.2f, 0.5f, budDeep)
                b.ellipsef(eyeX, eyeY, 1.5f, 1.6f, Palette.OUTLINE)
                b.ellipsef(eyeX, eyeY, 1.05f, 0.6f, Palette.RED)
                b.px((eyeX - side * 0.5f).roundToInt(), (eyeY - 0.4f).roundToInt(), Palette.WHITE, 0.85f)
            } else {
                b.capsule(eyeX - 1.6f * side, eyeY - 2.4f, eyeX + 1.2f * side, eyeY - 1.7f, 0.4f, budDeep)
                b.ellipsef(eyeX, eyeY, 1.45f, 1.85f, Palette.OUTLINE)
                b.discf(eyeX - 0.4f * side, eyeY - 0.6f, 0.55f, Palette.WHITE)
            }
        }
        val mouth = (cy + 2.5f).roundToInt().toFloat()
        if (primed) {
            b.ellipsef(cx, mouth, 1.6f, 1.15f, Palette.OUTLINE)
            b.px((cx - 0.8f).roundToInt(), (mouth - 0.6f).roundToInt(), Palette.TOOTH, 0.9f)
            b.px((cx + 0.7f).roundToInt(), (mouth - 0.6f).roundToInt(), Palette.TOOTH, 0.9f)
        } else {
            // One design row of a mouth with two teeth breaking it, the same grin the other
            // plants are drawn with.
            b.capsule(cx - 1.5f, mouth, cx + 1.5f, mouth, 0.45f, Palette.OUTLINE)
            b.px((cx - 0.9f).roundToInt(), mouth.roundToInt(), Palette.TOOTH, 0.9f)
            b.px((cx + 0.7f).roundToInt(), mouth.roundToInt(), Palette.TOOTH, 0.9f)
        }
        return b
    }

    /** A petal wrapping the bulb from one side: dark edge, lighter plate, shade inside it. */
    private fun budSidePetal(b: SpriteBrush, side: Float) {
        val petalX = budHeadX + side * 3.1f
        val petalY = budHeadY + 0.9f
        b.ellipsef(petalX, petalY, 2.7f, 5.0f, budDeep)
        b.ellipsef(petalX + side * 0.25f, petalY, 2.35f, 4.65f, if (side < 0f) Palette.LEAF_LIGHT else Palette.LEAF)
        b.ellipsef(petalX + side * 0.9f, petalY + 1.2f, 1.3f, 3.0f, Palette.LEAF_DARK, 0.35f)
    }

    /** The petal that closes over the two side ones, pinched to a point at the top. */
    private fun budMiddlePetal(b: SpriteBrush) {
        val petalY = budHeadY + 0.5f
        val cx = budHeadX
        b.ellipsef(cx, petalY, 3.3f, 5.5f, budDeep)
        b.ellipsef(cx, petalY, 3.0f, 5.2f, Palette.LEAF)
        b.ellipsef(cx - 0.9f, petalY - 1.2f, 1.7f, 3.2f, Palette.LEAF_LIGHT, 0.55f)
        b.ellipsef(cx + 1.4f, petalY + 2.4f, 1.4f, 2.4f, Palette.LEAF_DARK, 0.4f)
        b.trif(cx - 2.6f, budHeadY - 3.7f, cx, budHeadY - 6.5f, cx + 2.6f, budHeadY - 3.7f, Palette.LEAF_LIGHT)
        b.trif(cx - 1.9f, budHeadY - 3.9f, cx - 0.2f, budHeadY - 6.3f, cx + 0.6f, budHeadY - 3.9f, Palette.WHITE, 0.12f)
        b.capsule(cx, budHeadY - 6.3f, cx, budHeadY - 3.5f, 0.26f, budDeep, 0.5f)
    }

    /** One of the two leaves the bud sits in, its tip rising along the side of the bulb. */
    private fun budCalyxLeaf(b: SpriteBrush, side: Float) {
        val baseX = budHeadX + side * 1.5f
        val baseY = 14.6f
        val tipX = budHeadX + side * 5.1f
        val tipY = 9.0f
        b.trif(baseX, baseY, tipX, tipY, budHeadX + side * 3.3f, 14.8f, budDeep)
        b.trif(baseX - side * 0.2f, baseY - 0.6f, tipX - side * 0.6f, tipY + 1.1f, budHeadX + side * 3.0f, 14.2f, Palette.LEAF)
        b.capsule(baseX - side * 0.4f, baseY - 1.1f, tipX - side * 0.9f, tipY + 1.9f, 0.22f, Palette.LEAF_LIGHT, 0.7f)
    }

    /** A petal thrown back from the open bud: broad, pointed, lit along its inner edge. */
    private fun budBurstPetal(b: SpriteBrush, side: Float) {
        val cx = budHeadX
        val cy = budHeadY
        val tipX = cx + side * 6.6f
        val tipY = cy - 3.4f
        b.trif(cx + side * 0.6f, cy - 1.0f, tipX, tipY, cx + side * 4.2f, cy + 2.6f, budDeep)
        b.trif(cx + side * 1.0f, cy - 1.2f, tipX - side * 1.0f, tipY + 1.0f, cx + side * 3.8f, cy + 2.0f, Palette.LEAF_LIGHT)
        b.capsule(cx + side * 1.3f, cy - 0.6f, tipX - side * 1.4f, tipY + 1.4f, 0.24f, Palette.WHITE, 0.2f)
    }

    // ---------------------------------------------------------------------
    // Weapons and hazards
    // ---------------------------------------------------------------------

    /** Magic bone: shaft plus two knobs on each end. Tinted at draw time. */
    private fun bone(length: Int, thickness: Int): SpriteBrush {
        val b = SpriteBrush(length, thickness + 4)
        val centerY = (thickness + 4) / 2
        val radius = thickness / 2
        b.rect(radius + 1, centerY - radius + 1, length - (radius + 1) * 2, thickness - 1, Palette.BONE)
        for (endX in intArrayOf(radius + 1, length - radius - 2)) {
            b.disc(endX, centerY - radius + 1, radius, Palette.BONE)
            b.disc(endX, centerY + radius - 1, radius, Palette.BONE)
        }
        // Outline + shading to make it read against a dark background.
        // Shading along the shaft so the bone is not a flat slab.
        b.rect(2, centerY - 1, length - 4, 1, Palette.BONE_SHADE)
        b.line(3, centerY + radius - 1, length - 4, centerY + radius - 1, Palette.BONE_SHADE)
        return b
    }

    /** Gaster blaster: a floating bone skull; [open] fires the beam. */
    private fun skull(open: Boolean): SpriteBrush {
        val b = SpriteBrush(24, 22)
        // Cranium.
        b.outlinedDisc(11, 9, 8, Palette.BONE, Palette.OUTLINE)
        b.rect(3, 8, 17, 6, Palette.BONE)
        b.line(3, 14, 19, 14, Palette.OUTLINE)
        // Eye sockets: glowing cyan when firing.
        val socket = if (open) Palette.CYAN else Palette.OUTLINE
        b.rect(6, 7, 4, 4, socket)
        b.rect(13, 7, 4, 4, socket)
        if (open) {
            b.px(7, 8, Palette.WHITE)
            b.px(14, 8, Palette.WHITE)
        }
        // Nose notch.
        b.tri(10, 12, 12, 12, 11, 14, Palette.OUTLINE)
        // Teeth row.
        b.rect(5, 14, 14, 3, Palette.BONE)
        for (x in 6..18 step 2) b.line(x, 14, x, 16, Palette.BONE_SHADE)
        b.line(5, 17, 18, 17, Palette.OUTLINE)
        if (open) {
            // Lower jaw dropped, mouth cavity dark.
            b.rect(6, 17, 12, 3, Palette.OUTLINE)
            b.rect(7, 18, 10, 2, Color(0.05f, 0.25f, 0.45f, 1f))
            b.rect(6, 20, 12, 1, Palette.BONE)
            for (x in 8..16 step 2) b.px(x, 18, Palette.BONE)
        }
        // Side fins for a mechanical look.
        b.rect(1, 9, 2, 3, Palette.BONE_SHADE)
        b.rect(20, 9, 3, 3, Palette.BONE_SHADE)
        return b
    }

    /**
     * A seed: flattened on the side it grew against its neighbours, dark where the coat folds
     * under, with the pale scar of the hilum at one end. The round brown disc it replaced was the
     * single most artificial shape on the board, because it is the one shot the player sees most.
     */
    private fun seed(): SpriteBrush {
        val b = SpriteBrush(8, 8)
        val coat = Color(0.42f, 0.30f, 0.20f, 1f)
        val coatDark = Color(0.19f, 0.13f, 0.09f, 1f)
        val coatLit = Color(0.68f, 0.53f, 0.36f, 1f)
        b.ellipsef(4f, 4f, 3.2f, 2.75f, -0.45f, coatDark)
        b.ellipsef(4.1f, 3.9f, 2.8f, 2.35f, -0.45f, coat)
        // The belly, turned away from the light, and the ridge the two halves of the coat meet on.
        b.ellipsef(4.6f, 5.0f, 2.3f, 1.25f, -0.45f, coatDark, 0.45f)
        b.capsule(2.6f, 5.2f, 5.6f, 2.6f, 0.22f, coatDark, 0.5f)
        b.ellipsef(3.1f, 2.9f, 1.15f, 0.6f, -0.45f, Palette.WHITE, 0.26f)
        b.discf(5.7f, 5.5f, 0.45f, coatLit, 0.9f)
        return b
    }

    /** A loose ray petal - the same shape as the crown of the king, thrown. */
    private fun petal(): SpriteBrush {
        val b = SpriteBrush(12, 8)
        petalShape(
            b = b,
            cx = 1.4f, cy = 4f, angle = 0f,
            length = 9.5f, width = 6.7f,
            edge = Palette.PETAL_DARK,
            fill = Palette.PETAL,
            lit = Color(1f, 0.95f, 0.66f, 1f),
            squash = 0.96f,
        )
        // The nail it broke off at, still pale.
        b.ellipsef(2.5f, 4f, 1.1f, 2.0f, 0f, Color(0.96f, 0.9f, 0.72f, 1f), 0.5f)
        return b
    }

    /** A thorn: hardened stem tissue, leaning, with the two barbs that hold on to what passes. */
    private fun spike(): SpriteBrush {
        val b = SpriteBrush(10, 16)
        val wood = Color(0.36f, 0.26f, 0.15f, 1f)
        val woodDark = Color(0.15f, 0.10f, 0.07f, 1f)
        val woodLit = Color(0.66f, 0.52f, 0.32f, 1f)
        // The swelling at the base, where a thorn is not a separate object but the stem itself
        // pushed out, goes on first so the blade stands in front of it.
        b.ellipsef(5.2f, 14.7f, 3.2f, 1.7f, 0f, woodDark)
        b.ellipsef(5.2f, 14.5f, 2.6f, 1.25f, 0f, wood)
        b.ellipsef(4.4f, 14.2f, 1.2f, 0.5f, -0.2f, woodLit, 0.4f)
        tapered(b, 5.2f, 15.2f, 4.1f, 1.1f, 4.0f, 0.05f, woodDark)
        tapered(b, 5.2f, 15.0f, 4.2f, 1.6f, 3.0f, 0.05f, wood)
        // One lit seam and one shaded seam: the blade is a cone, not a flat splinter.
        tapered(b, 4.6f, 14.4f, 3.9f, 3.2f, 0.85f, 0.05f, woodLit, 0.55f)
        tapered(b, 5.9f, 14.0f, 4.7f, 4.0f, 0.8f, 0.05f, woodDark, 0.5f)
        for ((x0, y0, x1, y1) in listOf(
            Barb(3.6f, 9.8f, 1.1f, 7.4f), Barb(6.6f, 6.7f, 8.9f, 4.5f),
        )) {
            tapered(b, x0, y0, x1, y1, 1.6f, 0.05f, woodDark)
            tapered(b, x0, y0 - 0.1f, x1, y1 + 0.1f, 1.0f, 0.05f, wood)
        }
        return b
    }

    /** One segment of a bramble sweep: a stalk that wanders as it climbs, hooked on both sides. */
    private fun vine(): SpriteBrush {
        val b = SpriteBrush(14, 22)
        val rind = Color(0.06f, 0.27f, 0.16f, 1f)
        val stalk = Color(0.17f, 0.48f, 0.25f, 1f)
        val lit = Color(0.55f, 0.85f, 0.44f, 1f)
        val nodes = 7
        val xs = FloatArray(nodes)
        val ys = FloatArray(nodes)
        for (i in 0 until nodes) {
            val t = i / (nodes - 1f)
            xs[i] = 7f + sin(t * 7.4f) * 2.4f
            ys[i] = 21.4f - t * 20.6f
        }
        for (i in 0 until nodes - 1) {
            tapered(b, xs[i], ys[i], xs[i + 1], ys[i + 1], 3.1f, 2.5f, rind)
            tapered(b, xs[i], ys[i], xs[i + 1], ys[i + 1], 2.2f, 1.7f, stalk)
            tapered(b, xs[i] - 0.55f, ys[i], xs[i + 1] - 0.55f, ys[i + 1], 0.55f, 0.45f, lit, 0.5f)
        }
        // A hook on one side at every node, a leaf on the other: the two together are what make a
        // bramble a bramble rather than a green column.
        for (i in 1 until nodes - 1) {
            val side = if (i % 2 == 0) -1f else 1f
            tapered(b, xs[i] + side * 0.9f, ys[i], xs[i] + side * 3.0f, ys[i] - 2.0f, 1.4f, 0.05f, rind)
            tapered(b, xs[i] + side * 0.9f, ys[i] - 0.1f, xs[i] + side * 2.7f, ys[i] - 1.9f, 0.85f, 0.05f, stalk)
            if (i % 2 == 0) {
                leaf(b, xs[i] - side * 1.0f, ys[i], xs[i] - side * 4.4f, ys[i] - 1.6f, 2.5f, fill = stalk, edge = rind, lit = lit)
            }
        }
        // The torn end at the top, pale where the stalk was snapped.
        b.discf(xs[nodes - 1], ys[nodes - 1], 0.85f, lit, 0.85f)
        return b
    }

    /** One barb of a thorn, as start and end point, so the pair below reads as data. */
    private data class Barb(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    private fun heart(filled: Boolean): SpriteBrush {
        val b = SpriteBrush(11, 10)
        val color = if (filled) Palette.RED else Color(0.35f, 0.10f, 0.14f, 1f)
        b.disc(3, 3, 3, color)
        b.disc(8, 3, 3, color)
        b.tri(0, 4, 11, 4, 5, 10, color)
        b.rect(1, 3, 9, 3, color)
        if (filled) {
            b.px(3, 2, Palette.WHITE, 0.75f)
            b.px(2, 3, Palette.WHITE, 0.45f)
        }
        return b
    }

    /** The player's soul, drawn in the arena when the run ends. */
    private fun soul(): SpriteBrush {
        val b = SpriteBrush(13, 16)
        b.glow(6, 9, 6, Palette.BLUE_CORE)
        b.tri(6, 0, 2, 9, 10, 9, Palette.CYAN)
        b.disc(6, 10, 4, Palette.CYAN)
        b.disc(6, 10, 2, Palette.WHITE)
        return b
    }

    private fun glow(size: Int, color: Color): SpriteBrush {
        val b = SpriteBrush(size, size)
        b.glow(size / 2, size / 2, size / 2, color)
        return b
    }

    private fun shadow(): SpriteBrush {
        val b = SpriteBrush(22, 8)
        for (row in 0 until 8) {
            val normalized = (row - 4).toFloat() / 4f
            val half = (10 * kotlin.math.sqrt((1f - normalized * normalized).coerceAtLeast(0f))).toInt()
            for (column in 11 - half..11 + half) {
                b.px(column, row, Palette.BLACK, 0.35f)
            }
        }
        return b
    }

    private fun spark(): SpriteBrush {
        val b = SpriteBrush(9, 9)
        b.line(4, 0, 4, 8, Palette.WHITE)
        b.line(0, 4, 8, 4, Palette.WHITE)
        b.line(2, 2, 6, 6, Palette.CYAN_PALE)
        b.line(6, 2, 2, 6, Palette.CYAN_PALE)
        b.disc(4, 4, 1, Palette.WHITE)
        return b
    }

    private fun ringSprite(): SpriteBrush {
        val b = SpriteBrush(18, 18)
        b.ring(9, 9, 8, Palette.WHITE)
        b.ring(9, 9, 7, Palette.WHITE)
        return b
    }

    private fun puff(): SpriteBrush {
        val b = SpriteBrush(16, 16)
        b.disc(6, 8, 4, Palette.BONE_SHADE)
        b.disc(11, 7, 3, Palette.BONE_SHADE)
        b.disc(9, 11, 3, Palette.BONE_SHADE)
        b.glow(8, 8, 7, Palette.BONE_SHADE)
        return b
    }

    // ---------------------------------------------------------------------
    // The open-air world
    //
    // None of this is animated in a shader: the background is a handful of sprites placed
    // along parallax lines, plus two vertical blends stretched over the empty space. Baked
    // once at four texels per unit, they are cheap to draw and never show a grid.
    // ---------------------------------------------------------------------

    /**
     * One spike of the sun's burst: a wedge of light that leaves the disc wide, narrows towards
     * its tip and dies out before reaching it.
     *
     * A ray is not a stick. The first version of this sprite used capsules - as thick at both
     * ends, finished with a round cap, which is a drawn line rather than something the eye sees
     * looking into a light. So both the width and the alpha are walked down the segment here, and
     * in opposite directions: the width only ever loses part of itself, because a ray that comes
     * to a point is still a needle, while the alpha does the whole fading - it grows in over the
     * first third of the ray, which roots the spike inside the disc instead of hanging it a hair
     * off the rim, and then falls off cubically, so the outer half of a long spike is only a hint.
     */
    private fun sunRay(
        b: SpriteBrush,
        cx: Float,
        cy: Float,
        angle: Float,
        inner: Float,
        outer: Float,
        width: Float,
        color: Color,
        alpha: Float,
    ) {
        val ux = cos(angle)
        val uy = sin(angle)
        val len = outer - inner
        val steps = max(6, (len * 6f).roundToInt())
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val reach = inner + len * t
            val w = width * (1f - 0.7f * t)
            val grow = if (t < 0.3f) t / 0.3f else 1f
            val rest = 1f - t
            b.discf(
                cx + ux * reach, cy + uy * reach, max(0.14f, w * 0.5f), color,
                alpha * grow * rest * rest * (0.45f + 0.55f * rest),
            )
        }
    }

    /**
     * Deterministic 0..1 noise for the burst - the same formula [Palette.jitter] is built on, so
     * the rays come out uneven without a random call that would bake a different sun on every
     * launch.
     */
    private fun sunNoise(seed: Int): Float {
        val wave = sin(seed * 12.9898f) * 43758.5453f
        return wave - floor(wave)
    }

    /**
     * The sun: a hot core, a bloom and sixteen irregular spikes.
     *
     * The sprite itself is painted with plain alpha; the additive part is the corona the
     * renderers burn over it, and it is what makes the burst read as light rather than as a
     * yellow shape pasted onto the sky.
     */
    private fun sun(): SpriteBrush {
        val b = SpriteBrush(44, 44)
        val c = 22f

        // Bloom first, under everything: the sky around a real sun is brightest a whole disc away
        // from it, and without this the spikes would start out of nothing.
        b.glowf(c, c, 21f, Palette.SUN_GLOW, power = 3f, alpha = 0.24f)

        b.glowf(c, c, 15f, Palette.SUN_GLOW, power = 2f, alpha = 0.9f)
        b.discf(c, c, 9.6f, Palette.SUN)
        b.discf(c, c, 7.2f, Palette.SUN_CORE, 0.9f)

        // Eight main spikes and eight hairlines between them, every one of them turned, stretched
        // and dimmed by its own noise. Twelve identical sticks was a clock face; a burst is never
        // even, because the air it is seen through is not.
        //
        // They go on top of the disc and start inside it. Painted underneath, the rim of the disc
        // cut the burst off along a perfect circle and the sun came out as a coin with needles
        // stuck around it; rooted in the disc instead, the light of a ray and the light of the
        // surface are the same light and there is no edge left to see.
        for (ray in 0 until 16) {
            val main = ray % 2 == 0
            val turn = sunNoise(ray * 3 + 1)
            val reach = sunNoise(ray * 3 + 2)
            val body = sunNoise(ray * 3 + 3)
            val angle = ray * (Math.PI.toFloat() / 8f) + (turn - 0.5f) * 0.16f
            // The lengths are deliberately not close to each other. A burst seen through real air
            // has one or two long spikes and a handful of stubs, and keeping the main rays inside a
            // narrow band around the same reach was what still made this look like a drawn shape.
            val outer = if (main) 15.2f + reach * 5.6f else 11.6f + reach * 3.4f
            val width = if (main) 2.6f + body * 0.9f else 1.25f + body * 0.55f
            val alpha = if (main) 0.5f + body * 0.26f else 0.24f + reach * 0.18f
            // The scattering body of the spike, and then its core: three tenths as wide and whiter.
            // The core is what gives a ray a direction instead of leaving it a smudge on the sky.
            sunRay(b, c, c, angle, 7.6f, outer, width, Palette.SUN_GLOW, alpha)
            sunRay(b, c, c, angle, 7.6f, outer - 1.6f, width * 0.3f, Palette.SUN, alpha * 1.35f)
        }

        // The middle still has to be the brightest thing on the sprite once the burst has been
        // laid over it, or the sun reads as a ring with rays coming off it. Held well inside the
        // limb, this is also what keeps the disc from blowing out: a real sun is white at the
        // centre and warm at the edge, and a flat near-white quad is the way a coin is drawn.
        b.glowf(c, c, 7f, Palette.SUN_CORE, power = 2f, alpha = 0.45f)
        // And one soft knot high on the disc, where a lens would have thrown a reflection back.
        b.ellipsef(c - 2.8f, c - 3.2f, 2.6f, 1.8f, -0.5f, Palette.WHITE, 0.28f)
        return b
    }

    /**
     * A cumulus.
     *
     * Five discs of nearly the same size in a row is a caterpillar, not a cloud. A real cumulus
     * has two features that game art usually loses: a floor that is flat - it is the altitude at
     * which the vapour condenses, and it is the same altitude for the whole cloud - and a top
     * that boils. So the lobes are placed so that every one of them ends on the same line
     * (y = 14.5), which flattens the base without anything having to be cut, while their crowns
     * sit at four different heights.
     *
     * The shade is painted first as the whole silhouette, then the body over it, lifted by 1.1.
     * What survives of the shade is a band along the base and a crescent under each lobe, which
     * is exactly where the sun cannot reach: the underside of a cloud is in shadow, its crown is
     * in full sun, and between the two there is no flat white. That is also why the mass is
     * [Palette.CLOUD_BODY] and not [Palette.CLOUD] - the two are the same colour to within a few
     * percent, and a highlight painted white on white is a highlight nobody sees.
     */
    private fun cloud(): SpriteBrush {
        val b = SpriteBrush(48, 18)
        // cx, cy, r - every lobe bottom lands on 14.5.
        val lobes = arrayOf(
            floatArrayOf(4.5f, 12.9f, 1.6f),
            floatArrayOf(9.0f, 11.4f, 3.1f),
            floatArrayOf(15.0f, 9.6f, 4.9f),
            floatArrayOf(20.0f, 11.0f, 3.5f),
            floatArrayOf(25.5f, 8.3f, 6.2f),
            floatArrayOf(31.0f, 10.6f, 3.9f),
            floatArrayOf(36.0f, 9.8f, 4.7f),
            floatArrayOf(41.0f, 11.8f, 2.7f),
            floatArrayOf(44.5f, 13.1f, 1.4f),
        )

        // A veil half a unit wider than the mass: the edge of a cloud is not a contour line, it
        // is vapour thinning out, and without this the sprite still reads as a sticker.
        for (p in lobes) b.glowf(p[0], p[1] - 0.3f, p[2] + 1.4f, Palette.CLOUD_BODY, power = 2f, alpha = 0.3f)
        b.roundedBox(3.0f, 12.0f, 42.5f, 3.1f, 1.4f, Palette.CLOUD_BODY, 0.2f)

        for (p in lobes) b.discf(p[0], p[1], p[2], Palette.CLOUD_SHADE, 0.95f)
        b.roundedBox(3.5f, 12.6f, 41.5f, 1.9f, 0.9f, Palette.CLOUD_SHADE, 0.95f)
        for (p in lobes) b.discf(p[0], p[1] - 1.1f, p[2], Palette.CLOUD_BODY)
        b.roundedBox(3.5f, 11.5f, 41.5f, 1.9f, 0.9f, Palette.CLOUD_BODY)

        // The hollows between the lobes hold shade - that is what turns one mass into several
        // volumes - and the crowns catch the light. Both are glows, not discs: the inside of a
        // cloud has no contour anywhere, and a hard circle is the shortest way back to the
        // paper-cut look. Every one of them is kept inside the silhouette, so no shade leaks out
        // under the flat base.
        b.glowf(12.6f, 10.8f, 3.4f, Palette.CLOUD_SHADE, power = 2f, alpha = 0.4f)
        b.glowf(22.8f, 7.8f, 3.6f, Palette.CLOUD_SHADE, power = 2f, alpha = 0.34f)
        b.glowf(33.4f, 9.4f, 3.2f, Palette.CLOUD_SHADE, power = 2f, alpha = 0.38f)
        b.glowf(39.6f, 11.6f, 2.6f, Palette.CLOUD_SHADE, power = 2f, alpha = 0.32f)
        b.glowf(25.0f, 3.8f, 3.6f, Palette.WHITE, power = 2f, alpha = 0.5f)
        b.glowf(14.8f, 5.6f, 2.8f, Palette.WHITE, power = 2f, alpha = 0.42f)
        b.glowf(36.2f, 5.8f, 2.6f, Palette.WHITE, power = 2f, alpha = 0.36f)
        b.glowf(9.2f, 8.4f, 2.0f, Palette.WHITE, power = 2f, alpha = 0.3f)

        // And vapour coming off the base, so the cloud ends in a fade instead of a cut.
        b.ellipsef(24.0f, 15.2f, 9.0f, 0.8f, Palette.CLOUD_BODY, 0.18f)
        b.ellipsef(6.0f, 14.2f, 3.2f, 0.7f, Palette.CLOUD_BODY, 0.16f)
        b.ellipsef(42.5f, 14.4f, 2.8f, 0.6f, Palette.CLOUD_BODY, 0.15f)
        return b
    }

    /**
     * A tree. The near variant is drawn with a visible trunk, root flare and leaf speckle;
     * the far one is a softer mass, because at background scale detail only becomes noise.
     */
    private fun tree(near: Boolean): SpriteBrush {
        val b = if (near) SpriteBrush(40, 60) else SpriteBrush(36, 48)
        val trunkX = b.width * 0.5f
        val baseY = (b.height - 1).toFloat()
        val canopyY = if (near) 20f else 17f

        if (near) {
            b.capsule(trunkX, baseY, trunkX - 0.6f, canopyY + 10f, 3.1f, Palette.BARK_DARK)
            b.capsule(trunkX - 0.4f, baseY - 1f, trunkX - 1f, canopyY + 11f, 2.3f, Palette.BARK)
            // Root flare and two branches disappearing into the canopy.
            b.capsule(trunkX - 4.4f, baseY, trunkX - 0.8f, baseY - 4.4f, 1.4f, Palette.BARK_DARK)
            b.capsule(trunkX + 4.2f, baseY, trunkX - 0.4f, baseY - 4f, 1.3f, Palette.BARK_DARK)
            b.capsule(trunkX - 0.8f, canopyY + 16f, trunkX - 7.4f, canopyY + 11f, 1.2f, Palette.BARK)
            b.capsule(trunkX - 0.6f, canopyY + 13f, trunkX + 6.8f, canopyY + 8f, 1.2f, Palette.BARK)
        } else {
            b.capsule(trunkX, baseY, trunkX, canopyY + 12f, 2.2f, Palette.BARK_DARK)
        }

        // Canopy: six blobs, dark silhouette first, then the mid tone, then light on the
        // sun-facing (left) side, which is what turns a green lump into a lit volume.
        val blobs = if (near) {
            arrayOf(
                floatArrayOf(20f, 20f, 12.5f),
                floatArrayOf(11f, 26f, 9.5f),
                floatArrayOf(29f, 26f, 9.5f),
                floatArrayOf(20f, 31f, 10.5f),
                floatArrayOf(14f, 16f, 7.5f),
                floatArrayOf(27f, 15f, 7f),
            )
        } else {
            arrayOf(
                floatArrayOf(18f, 17f, 10.5f),
                floatArrayOf(10f, 23f, 8f),
                floatArrayOf(26f, 23f, 8f),
                floatArrayOf(18f, 28f, 9f),
            )
        }
        for (p in blobs) {
            b.discf(p[0], p[1] + 1.4f, p[2], Palette.CANOPY_DARK, 0.9f)
        }
        for (p in blobs) {
            b.discf(p[0], p[1], p[2], Palette.CANOPY)
        }
        for (p in blobs) {
            b.discf(p[0] - p[2] * 0.35f, p[1] - p[2] * 0.4f, p[2] * 0.55f, Palette.CANOPY_LIGHT, 0.75f)
        }
        if (near) {
            // Golden-angle speckle: leaf highlights scattered over the mass.
            for (i in 0 until 16) {
                val a = i * 2.399963f
                val r = 1.6f + (i % 5) * 1.9f
                val x = 20f + cos(a) * r * 1.7f
                val y = 23f + sin(a) * r
                b.discf(x, y, 1.1f, Palette.jitter(Palette.CANOPY_LIGHT, 0.12f, i), 0.55f)
            }
        }
        return b
    }

    /** A low hedge that sits on the grass line in front of the trees. */
    private fun bush(): SpriteBrush {
        val b = SpriteBrush(22, 14)
        val blobs = arrayOf(
            floatArrayOf(6f, 9f, 5f),
            floatArrayOf(12f, 7f, 6f),
            floatArrayOf(17f, 9.5f, 4.5f),
        )
        for (p in blobs) b.discf(p[0], p[1] + 1f, p[2], Palette.CANOPY_DARK, 0.85f)
        for (p in blobs) b.discf(p[0], p[1], p[2], Palette.CANOPY)
        for (p in blobs) b.discf(p[0] - 1.4f, p[1] - 1.8f, p[2] * 0.5f, Palette.CANOPY_LIGHT, 0.7f)
        b.ellipsef(11f, 13f, 9.5f, 1.4f, Palette.GRASS_DARK, 0.5f)
        return b
    }

    /** A tuft of blades: scattered along the grass edge so the ground line is not ruler-straight. */
    private fun grassTuft(): SpriteBrush {
        val b = SpriteBrush(14, 12)
        b.ellipsef(7f, 11f, 5.4f, 1.6f, Palette.GRASS_DARK, 0.7f)
        val blades = arrayOf(
            floatArrayOf(3.2f, 1f, 4.6f),
            floatArrayOf(5.4f, 0.6f, 6.4f),
            floatArrayOf(7.2f, 1.4f, 5.2f),
            floatArrayOf(9.4f, 0.8f, 6.6f),
            floatArrayOf(11.4f, 2f, 4.4f),
        )
        for ((index, p) in blades.withIndex()) {
            val baseX = p[0]
            val tipY = 11f - p[2]
            val curve = if (index % 2 == 0) -1.4f else 1.4f
            b.capsule(baseX, 11.4f, baseX + curve * 0.5f, tipY + 1.6f, 1.1f, Palette.GRASS)
            b.capsule(baseX + curve * 0.5f, tipY + 1.6f, baseX + curve, tipY, 0.55f, Palette.GRASS_LIGHT)
        }
        return b
    }

    /** A small field flower dotted through the grass. */
    private fun fieldFlower(): SpriteBrush {
        val b = SpriteBrush(10, 13)
        b.capsule(5f, 12.4f, 4.6f, 5.4f, 0.8f, Palette.GRASS_DARK)
        b.ellipsef(3.1f, 9.4f, 1.7f, 0.9f, Palette.LEAF)
        b.ellipsef(6.9f, 7.6f, 1.7f, 0.9f, Palette.LEAF)
        val petals = arrayOf(
            floatArrayOf(4.6f, 1.6f),
            floatArrayOf(7.4f, 3.2f),
            floatArrayOf(6.2f, 6.2f),
            floatArrayOf(3.0f, 6.0f),
            floatArrayOf(2.0f, 3.2f),
        )
        for (p in petals) b.discf(p[0], p[1], 1.7f, Palette.PETAL)
        b.discf(4.8f, 4.0f, 1.5f, Palette.WHITE)
        b.discf(4.8f, 4.0f, 0.7f, Palette.PETAL_DARK, 0.8f)
        return b
    }

    /** A stone half-sunk into the grass. */
    private fun rock(): SpriteBrush {
        val b = SpriteBrush(14, 10)
        b.ellipsef(7f, 7f, 6f, 3.4f, Palette.STONE_DARK)
        b.ellipsef(6.4f, 6.2f, 5f, 2.8f, Palette.STONE)
        b.ellipsef(4.8f, 5.2f, 2.4f, 1.1f, Palette.BONE_SHADE, 0.6f)
        b.ellipsef(7f, 9.2f, 6.2f, 1.2f, Palette.GRASS_DARK, 0.5f)
        return b
    }

    /**
     * The sky as a one-column blend, stretched over the whole width: three stops from a
     * deep zenith to a hazy horizon. Baked at four texels per unit, the steps are invisible.
     */
    private fun skyBlend(): SpriteBrush {
        val b = SpriteBrush(4, 128)
        b.gradient(0f, 0f, 4f, 60f, Palette.SKY_HIGH, Palette.SKY_MID)
        b.gradient(0f, 60f, 4f, 46f, Palette.SKY_MID, Palette.SKY_LOW)
        b.gradient(0f, 106f, 4f, 22f, Palette.SKY_LOW, Palette.SKY_HAZE)
        return b
    }

    /** The soil under the grass: a dark band that only ever gets stretched sideways. */
    private fun soilBlend(): SpriteBrush {
        val b = SpriteBrush(4, 24)
        b.gradient(0f, 0f, 4f, 24f, Palette.SOIL, Palette.SOIL_DARK)
        return b
    }
}
