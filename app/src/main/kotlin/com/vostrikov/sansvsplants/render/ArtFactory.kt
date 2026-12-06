package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.utils.Disposable
import kotlin.math.cos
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
    const val SPROUT = "sprout"
    const val SNAPPER = "snapper"
    const val THISTER = "thister"
    const val BUD = "bud"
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
    /** Sun disc with its corona and slow rays; drawn additively over the sky. */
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
        sprites[Art.BUD] = bud()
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

    /** The flower boss: yellow petals, a cream face, a green stem. */
    private fun flower(angry: Boolean): SpriteBrush {
        val b = SpriteBrush(28, 30)
        val petal = if (angry) Palette.RED else Palette.PETAL
        val petalDark = if (angry) Color(0.55f, 0.10f, 0.16f, 1f) else Palette.PETAL_DARK

        // Stem and leaves behind the head.
        b.rect(13, 18, 3, 12, Palette.LEAF_DARK)
        b.rect(13, 18, 2, 12, Palette.LEAF)
        b.ellipse(8, 23, 4, 2, Palette.LEAF)
        b.ellipse(20, 25, 4, 2, Palette.LEAF)
        b.line(5, 23, 11, 23, Palette.LEAF_DARK)
        b.line(17, 25, 23, 25, Palette.LEAF_DARK)

        // Eight petals around the centre.
        val centerX = 14
        val centerY = 11
        for (index in 0 until 8) {
            val angle = index * (6.2832f / 8f)
            val px = centerX + (cos(angle) * 7f).toInt()
            val py = centerY + (sin(angle) * 6f).toInt()
            b.outlinedDisc(px, py, 4, petal, petalDark)
        }

        // Face plate.
        b.outlinedDisc(centerX, centerY, 6, Palette.SHIRT, Palette.OUTLINE)
        if (angry) {
            // Slanted brows and a jagged grin.
            b.line(10, 8, 12, 10, Palette.OUTLINE)
            b.line(18, 8, 16, 10, Palette.OUTLINE)
            b.rect(11, 9, 2, 2, Palette.RED)
            b.rect(15, 9, 2, 2, Palette.RED)
            b.line(10, 14, 18, 14, Palette.MOUTH)
            for (x in 11..17 step 2) b.px(x, 13, Palette.TOOTH)
            for (x in 12..16 step 2) b.px(x, 15, Palette.TOOTH)
        } else {
            b.rect(11, 9, 2, 3, Palette.OUTLINE)
            b.rect(15, 9, 2, 3, Palette.OUTLINE)
            b.px(11, 9, Palette.WHITE)
            b.px(15, 9, Palette.WHITE)
            b.line(10, 13, 18, 13, Palette.MOUTH)
            b.line(10, 13, 10, 14, Palette.MOUTH)
            b.line(18, 13, 18, 14, Palette.MOUTH)
            for (x in 12..16 step 2) b.px(x, 13, Palette.TOOTH)
        }
        return b
    }

    /** Basic plant: a small bulb with leaves and two dots for eyes. */
    private fun sprout(): SpriteBrush {
        val b = SpriteBrush(18, 20)
        b.rect(8, 14, 2, 5, Palette.LEAF_DARK)
        b.ellipse(5, 16, 3, 2, Palette.LEAF)
        b.ellipse(13, 16, 3, 2, Palette.LEAF)
        b.outlinedDisc(9, 9, 6, Palette.LEAF_LIGHT, Palette.LEAF_DARK)
        b.disc(7, 7, 2, Palette.WHITE)
        b.px(6, 6, Palette.WHITE)
        b.tri(9, 1, 7, 5, 11, 5, Palette.LEAF)
        b.rect(6, 9, 2, 2, Palette.OUTLINE)
        b.rect(11, 9, 2, 2, Palette.OUTLINE)
        b.line(7, 12, 11, 12, Palette.OUTLINE)
        return b
    }

    /** Lunging plant: an open maw with fangs. */
    private fun snapper(): SpriteBrush {
        val b = SpriteBrush(20, 18)
        b.outlinedDisc(10, 9, 7, Palette.LEAF, Palette.LEAF_DARK)
        // Mouth cavity.
        b.ellipse(10, 9, 5, 3, Palette.MOUTH)
        b.line(5, 9, 15, 9, Palette.OUTLINE)
        // Fangs top and bottom.
        b.tri(7, 6, 9, 6, 8, 9, Palette.TOOTH)
        b.tri(11, 6, 13, 6, 12, 9, Palette.TOOTH)
        b.tri(8, 12, 10, 12, 9, 9, Palette.TOOTH)
        b.tri(12, 12, 14, 12, 13, 9, Palette.TOOTH)
        b.rect(3, 3, 2, 2, Palette.LEAF_LIGHT)
        b.rect(15, 3, 2, 2, Palette.LEAF_LIGHT)
        b.px(6, 4, Palette.RED)
        b.px(13, 4, Palette.RED)
        return b
    }

    /** Armoured plant in a pot, drops board hazards. */
    private fun thister(): SpriteBrush {
        val b = SpriteBrush(20, 24)
        // Spiky ball.
        for (index in 0 until 10) {
            val angle = index * (6.2832f / 10f)
            val outerX = 10 + (cos(angle) * 8f).toInt()
            val outerY = 9 + (sin(angle) * 8f).toInt()
            b.tri(10, 9, outerX, outerY, 10 + (cos(angle + 0.3f) * 5f).toInt(), 9 + (sin(angle + 0.3f) * 5f).toInt(), Palette.LEAF_DARK)
        }
        b.outlinedDisc(10, 9, 5, Palette.SLIME, Palette.LEAF_DARK)
        b.rect(8, 8, 2, 2, Palette.OUTLINE)
        b.rect(11, 8, 2, 2, Palette.OUTLINE)
        // Pot.
        b.tri(4, 15, 16, 15, 14, 23, Palette.POT)
        b.tri(16, 15, 4, 15, 6, 23, Palette.POT)
        b.rect(3, 14, 14, 2, Palette.POT_DARK)
        b.line(5, 23, 15, 23, Palette.POT_DARK)
        return b
    }

    /** Boss-summoned homing mine. */
    private fun bud(): SpriteBrush {
        val b = SpriteBrush(14, 14)
        b.outlinedDisc(7, 8, 5, Palette.SLIME, Palette.LEAF_DARK)
        for (index in 0 until 5) {
            val angle = Math.PI / 5 * index - 1.2
            val px = 7 + (cos(angle) * 5f).toInt()
            val py = 5 + (sin(angle) * 3f).toInt()
            b.disc(px, py, 2, Palette.PETAL)
        }
        b.rect(5, 8, 2, 2, Palette.OUTLINE)
        b.rect(9, 8, 2, 2, Palette.OUTLINE)
        b.px(4, 6, Palette.WHITE, 0.7f)
        return b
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

    private fun seed(): SpriteBrush {
        val b = SpriteBrush(8, 8)
        b.outlinedDisc(4, 4, 3, Color(0.42f, 0.34f, 0.26f, 1f), Palette.OUTLINE)
        b.px(3, 2, Palette.WHITE, 0.55f)
        b.px(5, 5, Palette.BLACK, 0.4f)
        return b
    }

    private fun petal(): SpriteBrush {
        val b = SpriteBrush(12, 8)
        b.ellipse(6, 4, 5, 3, Palette.PETAL)
        b.ellipse(5, 3, 3, 2, Palette.WHITE)
        b.px(2, 4, Palette.PETAL_DARK)
        b.px(10, 4, Palette.PETAL_DARK)
        b.line(1, 5, 11, 5, Palette.PETAL_DARK)
        return b
    }

    private fun spike(): SpriteBrush {
        val b = SpriteBrush(10, 16)
        b.tri(5, 0, 1, 14, 9, 14, Palette.BONE)
        b.tri(5, 3, 3, 14, 7, 14, Palette.BONE_SHADE)
        b.rect(2, 13, 6, 3, Palette.BONE_SHADE)
        b.line(5, 0, 5, 12, Palette.WHITE)
        return b
    }

    private fun vine(): SpriteBrush {
        val b = SpriteBrush(14, 22)
        for (row in 0 until 22) {
            val wobble = (sin(row * 0.55f) * 2f).toInt()
            b.rect(6 + wobble, row, 3, 1, Palette.LEAF)
            if (row % 5 == 0) {
                b.px(4 + wobble, row, Palette.LEAF_DARK)
                b.px(10 + wobble, row, Palette.LEAF_DARK)
            }
        }
        b.rect(5, 0, 5, 2, Palette.LEAF_LIGHT)
        return b
    }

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
     * The sun: a hot core, a soft corona and twelve rays of alternating length. Drawn
     * additively, so the rays over the sky read as light rather than as yellow sticks.
     */
    private fun sun(): SpriteBrush {
        val b = SpriteBrush(44, 44)
        val c = 22f
        for (ray in 0 until 12) {
            val angle = ray * (Math.PI.toFloat() / 6f)
            val long = ray % 2 == 0
            val inner = 12f
            val outer = if (long) 21f else 17f
            b.capsule(
                c + cos(angle) * inner, c + sin(angle) * inner,
                c + cos(angle) * outer, c + sin(angle) * outer,
                if (long) 1.5f else 1.1f, Palette.SUN_GLOW, 0.55f,
            )
        }
        b.glowf(c, c, 15f, Palette.SUN_GLOW, power = 2f, alpha = 0.9f)
        b.discf(c, c, 10.2f, Palette.SUN)
        b.discf(c, c, 8.4f, Palette.SUN_CORE)
        // A small specular knot, upper left, so the disc is not a flat coin.
        b.discf(c - 3f, c - 3.4f, 2.6f, Palette.WHITE, 0.55f)
        return b
    }

    /** A cumulus: five puffs, each drawn twice - shade first, then the lit cap above it. */
    private fun cloud(): SpriteBrush {
        val b = SpriteBrush(48, 18)
        val puffs = arrayOf(
            floatArrayOf(12f, 12f, 7f),
            floatArrayOf(20f, 9f, 8.5f),
            floatArrayOf(29f, 11f, 6.5f),
            floatArrayOf(36f, 13f, 5f),
            floatArrayOf(25f, 13f, 7f),
        )
        for (p in puffs) {
            b.discf(p[0], p[1] + 1.2f, p[2], Palette.CLOUD_SHADE, 0.85f)
        }
        for (p in puffs) {
            b.discf(p[0], p[1], p[2], Palette.CLOUD)
        }
        // Sunlit rim along the top of the main mass.
        b.ellipsef(22f, 6.4f, 9.5f, 1.4f, Palette.WHITE, 0.7f)
        b.ellipsef(12f, 9.4f, 4.6f, 1.1f, Palette.WHITE, 0.5f)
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
