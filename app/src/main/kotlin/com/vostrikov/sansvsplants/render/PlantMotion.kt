package com.vostrikov.sansvsplants.render

import com.vostrikov.sansvsplants.core.Enemy
import com.vostrikov.sansvsplants.core.EnemyKind
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * What a plant is doing this frame, in its own terms: where it has moved to, how far it is leaning,
 * how hard it is compressed, and how open its mouth is.
 *
 * The offsets are fractions of the sprite's own width and height rather than board units, so a
 * king and a seedling both swing by a distance that suits them, and the numbers below can be read
 * as "the head comes back an eighth of the plant" instead of of "2.4 units on a screen of unknown
 * size". [PlantRig.draw] turns them into quads.
 */
class PlantPose {
    /** A shift of the whole sprite, as a fraction of its own size. */
    var offsetX = 0f
    var offsetY = 0f

    /** The turn about the rig's root, degrees, positive the way [com.badlogic.gdx.graphics.g2d.SpriteBatch] turns. */
    var degrees = 0f

    /** Compression about the same root. 1 is neither squashed nor stretched. */
    var squashX = 1f
    var squashY = 1f

    /** The jaw's own turn on top of the body's, degrees. 0 is the pose the sprite was baked in. */
    var jawDegrees = 0f

    fun reset() {
        offsetX = 0f
        offsetY = 0f
        degrees = 0f
        squashX = 1f
        squashY = 1f
        jawDegrees = 0f
    }
}

/**
 * How a plant carries itself: the swing it leans on, the breath of its body, and the bounce of its
 * step. Every one of them is small on purpose - these are the movements that say a thing is alive,
 * and they stop saying that the moment they are big enough to be read as an animation.
 */
private class Carry(
    val swayDegrees: Float,
    val swayHz: Float,
    val breath: Float,
    val breathHz: Float,
    val hop: Float,
    val hopHz: Float,
)

/**
 * One plant's own motion clock.
 *
 * A plant used to be a single sprite stamped at whatever position the simulation had it at, so the
 * only thing alive on the board was Sans: the trap that charges him never shut its mouth, the king
 * of maws never chewed, and the whole cast stayed as still as the meadow behind it, which is not
 * even moving on its own. Everything here is presentation - the simulation is never told what the
 * plant looks like it is doing - and it is deliberately kept out of the renderer so that the shape
 * of the motion (a jaw that closes faster than it opens, a lean that runs off a spring) can be
 * tested against a plain [Enemy] instead of only seen in a screenshot.
 */
class PlantMotion(private val kind: EnemyKind, private val rig: PlantRig) {

    val pose = PlantPose()

    private var lastTime = -1f

    /** The reaction to the last thing the plant did: a spring, kicked and settling back. */
    private var spring = 0f
    private var springVelocity = 0f

    /** How far the jaw is off its baked pose, smoothed, degrees. */
    private var jaw = 0f

    /** > 0 while a chomp is running: the jaw is on its way shut and holds there a moment. */
    private var chomp = 0f

    private var lastAttackTimer = -1f
    private var lastLungeTimer = 0f
    private var lastCastStep = -1

    /**
     * Advances the pose.
     *
     * @param towardPlayer unit-ish vector from the plant to Sans, x positive to the right: the
     *        plant turns and leans along it, so a shot fired out of the sprite reads as the body
     *        that threw it.
     * @param primed the bud's own tell, computed by the renderer from how close the pop is.
     */
    fun update(e: Enemy, time: Float, towardPlayerX: Float, primed: Boolean = false) {
        val dt = if (lastTime < 0f) FRAME else (time - lastTime).coerceIn(0f, MAX_STEP)
        lastTime = time
        val p = pose
        p.reset()

        val kick = watch(e)
        springVelocity += kick * KICK_SPEED
        val pull = -(spring * STIFFNESS + springVelocity * DAMPING)
        springVelocity += pull * dt
        spring += springVelocity * dt
        if (dt > 0f && abs(spring) < 0.001f && abs(springVelocity) < 0.02f) {
            spring = 0f
            springVelocity = 0f
        }

        if (e.dying) {
            // A corpse does not breathe, lean or chew: it only spins off the board the way it used
            // to, and everything else the plant was doing stops with it.
            p.degrees = e.spin * DEGREES
            return
        }

        val carry = carry(e, primed)
        val beat = time + e.bobPhase
        p.degrees = sin(beat * carry.swayHz) * carry.swayDegrees
        val breath = sin(beat * carry.breathHz) * carry.breath
        p.squashY = 1f - breath
        p.squashX = 1f + breath * BREATH_SPREAD

        // A plant that is somewhere on purpose bounces on its way there. The hop is measured
        // against the speed, so a seedling drifting home barely leaves the grass and one charging
        // the board works its whole body.
        val speed = hypot(e.vx, e.vy)
        val stride = (speed / TROT_SPEED).coerceIn(0f, 1f)
        val step = abs(sin(beat * carry.hopHz))
        p.offsetY = -carry.hop * step * stride
        // The touchdown is what sells the hop: the plant is compressed on its way in, not in the air.
        val landing = (1f - step / TOUCHDOWN).coerceAtLeast(0f)
        p.squashY -= landing * stride * LAND_SQUASH
        p.squashX += landing * stride * LAND_SQUASH * BREATH_SPREAD

        if (e.stunTimer > 0f) {
            // The dizzy ring above it already says it has been hit; the wobble says it can no longer
            // stand, which is the part that makes the opening in its attack worth taking.
            p.degrees += sin(time * 13f + e.bobPhase) * 2.6f
        }

        applyReaction(e, p, towardPlayerX, time, primed)
        updateJaw(e, dt, beat)
    }

    /**
     * The one visible reaction every plant has to its own attack, weighted per kind: a seedling
     * jabs, a thistle bristles, a king nods.
     */
    private fun applyReaction(e: Enemy, p: PlantPose, towardPlayerX: Float, time: Float, primed: Boolean) {
        val heavy = if (e.isBoss) 1.6f else 1f
        when (kind) {
            EnemyKind.SPROUT -> {
                p.offsetX += towardPlayerX * 0.07f * spring
                p.squashY -= 0.05f * spring
                p.squashX += 0.035f * spring
            }
            EnemyKind.SNAPPER -> {
                // The charge: it cocks back away from what it is about to bite, and shivers while
                // it holds itself there. A slower shiver reads as dropped frames, not as a plant
                // that cannot keep still.
                if (e.telegraph > 0f) {
                    p.offsetX -= towardPlayerX * 0.13f
                    p.offsetX += sin(time * 22f) * 0.045f
                }
                p.offsetX += towardPlayerX * 0.06f * spring
                p.degrees += 6f * spring
            }
            EnemyKind.THISTER -> {
                // Its bracts go up as the row of spikes comes out of the ground beside Sans.
                p.squashY += 0.05f * spring
                p.squashX += 0.035f * spring
                p.degrees += 3f * spring
            }
            EnemyKind.BUD -> {
                if (!primed) return
                // The mine swells. A bulb that quietly grows is easier to read as "about to go" than
                // any outline drawn around it, and it costs nothing to interpret.
                val swell = 1f + sin(time * 9f + e.bobPhase) * 0.05f
                p.squashX *= swell
                p.squashY *= swell
                p.offsetX += sin(time * 31f + e.bobPhase) * 0.04f
            }
            EnemyKind.FLOWER_KING -> {
                p.degrees += 5f * spring * heavy
                p.squashY -= 0.035f * spring * heavy
                p.offsetY += 0.04f * abs(spring)
            }
            EnemyKind.MAW_KING, EnemyKind.THORN_KING -> {
                p.degrees += 3.5f * spring * heavy
                p.squashX += 0.035f * spring * heavy
                p.squashY += 0.03f * spring * heavy
            }
        }
    }

    /** How open the jaw is, and how fast it gets there. */
    private fun updateJaw(e: Enemy, dt: Float, beat: Float) {
        val limits = rig.jaw ?: return
        if (chomp > 0f) chomp = (chomp - dt).coerceAtLeast(0f)
        val target = when {
            // The dash is the bite: the mouth stays shut for as long as the plant is throwing
            // itself forward, which is the whole length of the clap instead of a slice of it.
            e.lungeTimer > 0f -> limits.shut
            chomp > 0f -> limits.shut
            e.telegraph > 0f -> limits.open
            e.castStep > 0 -> limits.open * 0.75f
            // Idle, the trap still breathes: it parts a little and closes again, never quite still.
            // The bias is positive because zero is the pose the lobes were baked shut in.
            else -> sin(beat * CHEW_HZ) * CHEW_SWING + CHEW_BIAS
        }
        // Shutting is the attack, opening is only the preparation: a jaw that returns as fast as it
        // falls reads as a hinge, and one that snaps shut and crawls back reads as a mouth.
        val rate = if (target < jaw) CLOSE_RATE else OPEN_RATE
        jaw += (target - jaw) * min(1f, rate * dt)
        pose.jawDegrees = jaw.coerceIn(limits.shut, limits.open)
    }

    /**
     * Notices what the plant has just done. The simulation keeps no record of attacks, and none is
     * needed: an attack counter only ever goes one way, so a counter that jumped up between two
     * frames is the moment something was fired, lunged or cast.
     *
     * @return how hard to kick the reaction spring.
     */
    private fun watch(e: Enemy): Float {
        var kick = 0f
        if (lastAttackTimer >= 0f && e.attackTimer > lastAttackTimer + 0.0005f) kick = 1f
        lastAttackTimer = e.attackTimer

        if (lastLungeTimer <= 0f && e.lungeTimer > 0f) {
            // The dash begins the instant the wind-up is paid for; the jaw follows it down on its
            // own, so all the event has to do here is throw the body into the lunge.
            kick = 1.5f
        }
        lastLungeTimer = e.lungeTimer

        if (lastCastStep > 0 && e.castStep != lastCastStep) {
            chomp = CHOMP_HOLD
            kick = 1f
        }
        lastCastStep = e.castStep
        return kick
    }

    /**
     * The swing, breath and step of each plant. The kings are slow and wide because nothing of
     * their size could move quickly and still look like weight; the seedling is quick and small
     * because it is mostly stem.
     */
    private fun carry(e: Enemy, primed: Boolean): Carry = when (kind) {
        EnemyKind.SPROUT -> Carry(3.2f, 1.35f, 0.022f, 1.15f, 0.055f, 5.2f)
        EnemyKind.SNAPPER -> Carry(2.4f, 1.15f, 0.018f, 0.9f, 0.045f, 4.6f)
        EnemyKind.THISTER -> Carry(1.8f, 0.85f, 0.014f, 0.62f, 0.02f, 3.4f)
        EnemyKind.BUD -> Carry(
            if (primed) 3.4f else 7f,
            if (primed) 15f else 4.5f,
            0.02f,
            if (primed) 9f else 2.4f,
            // A mine has no feet, so its "step" is the way it wallows coming at you.
            0.07f,
            if (primed) 5.5f else 2.3f,
        )
        EnemyKind.FLOWER_KING -> Carry(4.2f, 0.8f, 0.022f, 0.5f, 0.03f, 2.2f)
        EnemyKind.MAW_KING -> Carry(2.8f, 0.72f, 0.026f, 0.46f, 0.04f, 2.0f)
        EnemyKind.THORN_KING -> Carry(5f, 0.62f, 0.018f, 0.55f, 0.025f, 1.9f)
    }.let { base ->
        // Enraged, every plant moves faster and further: the tint and the bar say the boss is
        // angry, and the body has to say it too or the second half of the fight is only numbers.
        if (e.phase < 1) base else Carry(
            base.swayDegrees * 1.25f, base.swayHz * 1.6f,
            base.breath * 1.4f, base.breathHz * 1.5f,
            base.hop * 1.3f, base.hopHz * 1.4f,
        )
    }

    companion object {
        private const val FRAME = 1f / 60f

        /** A frame longer than this is a hitch, not a step: the clocks are not run forward by it. */
        private const val MAX_STEP = 0.05f

        /** The speed at which a plant is counted as walking somewhere. */
        private const val TROT_SPEED = 70f

        /** How much of a hop is spent on the ground, compressing. */
        private const val TOUCHDOWN = 0.35f
        private const val LAND_SQUASH = 0.05f

        /** A body breathes wider than it is compressed: it does not shrink, it settles. */
        private const val BREATH_SPREAD = 0.6f

        private const val STIFFNESS = 220f
        private const val DAMPING = 14f

        /**
         * How fast the reaction spring is thrown by a kick of one. Tuned so that a kick of one
         * peaks at about one: the numbers in [applyReaction] are then the real height of the
         * movement, in fractions of the plant, instead of a scale nobody can read.
         */
        private const val KICK_SPEED = 24f

        private const val CHOMP_HOLD = 0.2f
        private const val CLOSE_RATE = 42f
        private const val OPEN_RATE = 8f

        /** The idle flap of a trap that is not attacking: it is never quite still. */
        private const val CHEW_HZ = 1.7f
        private const val CHEW_SWING = 5f
        private const val CHEW_BIAS = 4f

        private const val DEGREES = 57.29578f
    }
}
