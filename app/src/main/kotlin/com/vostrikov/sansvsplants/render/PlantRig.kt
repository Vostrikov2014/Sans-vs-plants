package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.math.MathUtils
import com.vostrikov.sansvsplants.core.EnemyKind

/**
 * How far a jaw may swing on either side of the pose it was baked in, in degrees.
 *
 * Both limits come out of the art rather than out of taste: the snapper's lobes are drawn with
 * their cilia already interlocking, so a couple of degrees past [shut] is a lobe pushed through
 * the one below it, and [open] is the point where the hinge stops looking like a knuckle and
 * starts looking like a detached lid.
 */
class PlantJaw(
    val x: Float,
    val y: Float,
    val open: Float,
    val shut: Float,
)

/**
 * The one place that knows how a plant sprite is put together: the canvas it is baked on, the
 * point it grows out of, and - for the plants that carry a mouth - the knuckle that mouth turns on.
 *
 * These are the coordinates [ArtFactory] paints in: design units, y-down, row zero at the top of
 * the sprite. They are published instead of measured off the art at each call site because a jaw
 * placed a unit off its hinge is a jaw that visibly leaves the head as soon as the plant leans,
 * and because the sprite builders take their canvas size from here - body and part are one and the
 * same rectangle, which is the only reason the two can be laid over each other at all.
 */
class PlantRig(
    /** The canvas [ArtFactory] bakes both this plant's parts on, in design units. */
    val canvasWidth: Int,
    val canvasHeight: Int,
    /** Where the plant is rooted: the point a lean turns about. */
    val rootX: Float,
    val rootY: Float,
    val jaw: PlantJaw? = null,
) {

    private val rootFX: Float get() = rootX / canvasWidth
    private val rootFY: Float get() = rootY / canvasHeight

    /**
     * Draws the plant in its parts at the pose [pose].
     *
     * [left] and [top] are where the whole sprite stands and [width] / [height] are its drawn size,
     * both already including whatever supersampling the caller is working in - the same numbers a
     * plain `SpriteBatch.draw` would have been given. A sprite with no jaw is the single quad it
     * always was.
     *
     * [pose] offsets shift the whole plant, so they are folded into the placement before anything
     * else: the root the lean turns about and the knuckle the jaw hangs from move with it.
     *
     * The turn is taken about the root, so a leaning plant keeps its feet in the grass instead of
     * pivoting in mid-air, and the squash is taken about the same point, so a plant that is
     * compressed against the ground stays standing on it. The tint is left exactly as the caller
     * set it: both parts of one plant have to go pale together when it is hit.
     */
    fun draw(
        batch: SpriteBatch,
        body: TextureRegion,
        jawRegion: TextureRegion?,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        pose: PlantPose,
    ) {
        val placedLeft = left + pose.offsetX * width
        val placedTop = top + pose.offsetY * height
        val rootX = rootFX * width
        val rootY = rootFY * height
        val rootLeft = placedLeft + rootX
        val rootTop = placedTop + rootY
        batch.draw(
            body,
            rootLeft - rootX * pose.squashX, rootTop - rootY * pose.squashY,
            rootX, rootY,
            width, height,
            pose.squashX, pose.squashY, pose.degrees,
        )
        val limits = jaw ?: return
        val dx = (limits.x / canvasWidth - rootFX) * width * pose.squashX
        val dy = (limits.y / canvasHeight - rootFY) * height * pose.squashY
        val cos = MathUtils.cosDeg(pose.degrees)
        val sin = MathUtils.sinDeg(pose.degrees)
        val hingeLeft = rootLeft + dx * cos - dy * sin
        val hingeTop = rootTop + dx * sin + dy * cos
        // The knuckle belongs to the body, so it rides the body's turn and squash: the hinge is
        // taken from the root in the sprite's own space, scaled, rotated, and only then placed in
        // the world. Doing it the other way round leaves the jaw behind the head it grew from.
        val hingeX = limits.x / canvasWidth * width
        val hingeY = limits.y / canvasHeight * height
        batch.draw(
            jawRegion,
            hingeLeft - hingeX * pose.squashX, hingeTop - hingeY * pose.squashY,
            hingeX, hingeY,
            width, height,
            pose.squashX, pose.squashY, pose.degrees + pose.jawDegrees,
        )
    }
}

/**
 * The rigs of the plants that fight. Only the ones drawn on the board are here; the meadow props
 * are single quads and are turned by [BattleRenderer] itself.
 *
 * Every root is the point the sprite's own stem or pot rests on, and every jaw is the back corner
 * of the mouth the art opens to the left - which is the direction the plant lunges, so the trap
 * faces what it is coming for.
 */
object PlantRigs {

    val SPROUT = PlantRig(18, 20, rootX = 9.3f, rootY = 19.5f)

    /** The flytrap: hinged at the back of its two lobes, where they meet. The baked pose has the
     * cilia already interlocking, so a few degrees past zero is a bite, not a mouth hanging open. */
    val SNAPPER = PlantRig(
        20, 18,
        rootX = 18.4f, rootY = 17.6f,
        jaw = PlantJaw(x = 16.3f, y = 9.1f, open = 19f, shut = -5f),
    )

    val THISTER = PlantRig(20, 24, rootX = 10.0f, rootY = 23.8f)

    /** A mine that drifts and tumbles, so it turns about its bulb and not about a root it lacks. */
    val BUD = PlantRig(17, 17, rootX = 9.0f, rootY = 8.5f)

    val FLOWER = PlantRig(28, 30, rootX = 14.4f, rootY = 29.5f)

    /** The king of maws: the crown head is the one with a face, so it is the one with a jaw. */
    val MAW = PlantRig(
        28, 30,
        rootX = 14.2f, rootY = 29.6f,
        jaw = PlantJaw(x = 20.6f, y = 11.4f, open = 14f, shut = -6f),
    )

    val THORN = PlantRig(28, 30, rootX = 14.0f, rootY = 29.6f)

    /** Which rig a baked sprite belongs to; null for everything that is not a fighting plant. */
    fun forRegion(name: String): PlantRig? = when (name) {
        Art.SPROUT -> SPROUT
        Art.SNAPPER -> SNAPPER
        Art.THISTER -> THISTER
        Art.BUD, Art.BUD_PRIMED -> BUD
        Art.FLOWER, Art.FLOWER_ANGRY -> FLOWER
        Art.MAW, Art.MAW_ANGRY -> MAW
        Art.THORN, Art.THORN_ANGRY -> THORN
        else -> null
    }

    /** Every plant on the board has one, which is why this one does not answer null. */
    fun forKind(kind: EnemyKind): PlantRig = when (kind) {
        EnemyKind.SPROUT -> SPROUT
        EnemyKind.SNAPPER -> SNAPPER
        EnemyKind.THISTER -> THISTER
        EnemyKind.BUD -> BUD
        EnemyKind.FLOWER_KING -> FLOWER
        EnemyKind.MAW_KING -> MAW
        EnemyKind.THORN_KING -> THORN
    }
}
