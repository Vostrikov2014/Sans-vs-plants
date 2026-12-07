package com.vostrikov.sansvsplants.render

import com.vostrikov.sansvsplants.core.Enemy
import com.vostrikov.sansvsplants.core.EnemyKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * The plants' own motion.
 *
 * What is under test here is the shape of the movement, not the picture: that a trap that is
 * standing still still works its jaw, that a wind-up opens it and a bite slams it, that a plant
 * which has just fired takes the kick and settles back, and that a corpse stops moving. None of it
 * can be read off a single screenshot, and all of it is plain arithmetic over an [Enemy], so it is
 * tested the way the simulation is - in fixed frames, against numbers.
 */
class PlantMotionTest {

    private val dt = 1f / 60f

    /**
     * Runs a plant forward [frames] frames and answers the pose it ends in. [each] lets a test
     * change the plant between frames the way the AI would - a telegraph that counts down, a timer
     * that is reset by a shot.
     */
    private fun run(
        motion: PlantMotion,
        e: Enemy,
        frames: Int,
        towardPlayerX: Float = 1f,
        primed: Boolean = false,
        each: (Int) -> Unit = {},
    ): PlantPose {
        repeat(frames) { index ->
            each(index)
            clock += dt
            motion.update(e, clock, towardPlayerX, primed)
        }
        return motion.pose
    }

    /** A clock shared by the frames of one test; the motions are built fresh every time. */
    private var clock = 0f

    private fun plant(kind: EnemyKind, prime: (Enemy.() -> Unit) = {}): Enemy =
        Enemy(1, kind).apply {
            x = 200f
            y = 150f
            radius = 12.5f
            attackTimer = 2f
            prime()
        }

    private fun motion(kind: EnemyKind) = PlantMotion(kind, PlantRigs.forKind(kind))

    /** The widest and narrowest jaw angle a run passes through. */
    private fun sweep(motion: PlantMotion, e: Enemy, frames: Int, primed: Boolean = false): Pair<Float, Float> {
        var low = Float.MAX_VALUE
        var high = -Float.MAX_VALUE
        repeat(frames) {
            clock += dt
            motion.update(e, clock, 1f, primed)
            low = minOf(low, motion.pose.jawDegrees)
            high = maxOf(high, motion.pose.jawDegrees)
        }
        return low to high
    }

    @Test
    @DisplayName("A plant standing and waiting is never perfectly still")
    fun idlePlantsAreAlive() {
        val snapper = motion(EnemyKind.SNAPPER)
        val e = plant(EnemyKind.SNAPPER)
        var lean = 0f
        var breath = 0f
        var jaw = 0f
        repeat(240) {
            clock += dt
            snapper.update(e, clock, 1f)
            val p = snapper.pose
            lean = maxOf(lean, abs(p.degrees))
            breath = maxOf(breath, abs(p.squashY - 1f))
            jaw = maxOf(jaw, abs(p.jawDegrees))
        }
        assertNotEquals(0f, lean, "a plant that leans by nothing at all is a static sprite")
        assertNotEquals(0f, breath, "a plant that never changes shape is not breathing")
        assertTrue(jaw > 2f, "the trap is supposed to work its jaw while it waits, got $jaw degrees")
    }

    @Test
    @DisplayName("Every idle jaw angle stays inside the limits the art was baked for")
    fun jawRespectsItsHinge() {
        for (kind in EnemyKind.entries) {
            val rig = PlantRigs.forKind(kind)
            val limits = rig.jaw ?: continue
            val lowHigh = sweep(motion(kind), plant(kind), 600)
            assertTrue(
                lowHigh.first >= limits.shut - 0.01f && lowHigh.second <= limits.open + 0.01f,
                "${kind.name} drove its jaw to ${lowHigh.first}..${lowHigh.second}, " +
                    "outside ${limits.shut}..${limits.open}",
            )
        }
    }

    @Test
    @DisplayName("Winding up a lunge opens the trap, and it opens as far as its hinge allows")
    fun telegraphOpensTheMouth() {
        val snapper = motion(EnemyKind.SNAPPER)
        val e = plant(EnemyKind.SNAPPER)
        val open = PlantRigs.SNAPPER.jaw!!.open
        val pose = run(snapper, e, 30, each = { e.telegraph = 0.4f })
        assertTrue(
            abs(pose.jawDegrees - open) < 1.5f,
            "after half a second of wind-up the jaw is at ${pose.jawDegrees}, not open at $open",
        )
        // The charge also cocks the plant back away from what it is about to bite.
        assertTrue(pose.offsetX < -0.01f, "the trap leans ${pose.offsetX} instead of drawing back")
    }

    @Test
    @DisplayName("The bite slams shut faster than the wind-up creaks open")
    fun chompIsQuick() {
        val rig = PlantRigs.SNAPPER
        val limits = rig.jaw!!
        val snapper = motion(EnemyKind.SNAPPER)
        val e = plant(EnemyKind.SNAPPER)
        // Hold it open the way a wind-up does.
        repeat(30) {
            e.telegraph = 0.4f
            clock += dt
            snapper.update(e, clock, 1f)
        }
        assertTrue(snapper.pose.jawDegrees > limits.open - 2f, "the wind-up never opened the trap")

        // The dash begins: the telegraph is paid for and lungeTimer jumps up from nothing.
        e.telegraph = 0f
        e.lungeTimer = 0.62f
        var shutOn = -1
        repeat(24) { index ->
            clock += dt
            snapper.update(e, clock, 1f)
            if (shutOn < 0 && snapper.pose.jawDegrees <= limits.shut + 1f) shutOn = index
        }
        assertTrue(shutOn in 0..7, "the jaw took $shutOn frames to reach the bottom of its hinge")

        // It is held there for as long as the plant is still coming at him, and only let go once
        // the dash is over - which is the difference between a hinge and a mouth.
        e.lungeTimer = 0.22f
        clock += dt
        snapper.update(e, clock, 1f)
        assertTrue(
            snapper.pose.jawDegrees < limits.shut + 3f,
            "the mouth let go mid-bite, at ${snapper.pose.jawDegrees}",
        )
        val released = run(snapper, e, 90, each = { e.lungeTimer = 0f })
        assertTrue(
            released.jawDegrees > limits.shut + 3f,
            "the trap is still biting a second after the dash: ${released.jawDegrees}",
        )
    }

    @Test
    @DisplayName("A plant that has just acted kicks itself and settles back")
    fun attackReactionSettles() {
        val sprout = motion(EnemyKind.SPROUT)
        val e = plant(EnemyKind.SPROUT)
        run(sprout, e, 60)
        assertEquals(0f, sprout.pose.offsetX, 0.002f, "a seedling that did nothing should not be jabbing")

        // The AI resets the attack timer after a shot: the counter jumping up is the firing.
        e.attackTimer = 2.9f
        val fired = run(sprout, e, 4)
        assertTrue(fired.offsetX > 0.01f, "the shot did not throw the body that fired it: ${fired.offsetX}")

        val settled = run(sprout, e, 90)
        assertEquals(0f, settled.offsetX, 0.003f, "the reaction never ran out")
        assertEquals(1f, settled.squashX, 0.03f, "the body is still deformed a second after the shot")
    }

    @Test
    @DisplayName("Only a plant that is going somewhere bounces")
    fun hopFollowsSpeed() {
        val drifting = motion(EnemyKind.SPROUT)
        val still = plant(EnemyKind.SPROUT)
        var stillLift = 0f
        repeat(120) {
            clock += dt
            drifting.update(still, clock, 1f)
            stillLift = maxOf(stillLift, abs(drifting.pose.offsetY))
        }
        assertEquals(0f, stillLift, 0.0001f, "a plant standing still must stay on the grass")

        val walking = motion(EnemyKind.SPROUT)
        val moving = plant(EnemyKind.SPROUT).apply { vx = -120f }
        var movingLift = 0f
        var squash = 0f
        repeat(120) {
            clock += dt
            walking.update(moving, clock, 1f)
            movingLift = maxOf(movingLift, abs(walking.pose.offsetY))
            squash = maxOf(squash, 1f - walking.pose.squashY)
        }
        assertTrue(movingLift > 0.02f, "a charging seedling never leaves the ground, lift $movingLift")
        assertTrue(squash > 0f, "the touchdown is what sells a hop, and there is none")
    }

    @Test
    @DisplayName("A primed mine swells and shivers, a quiet one does not")
    fun budSwellIsThePrimedState() {
        val quiet = motion(EnemyKind.BUD)
        val quietPeak = maxSquash(quiet, plant(EnemyKind.BUD), 240, primed = false)

        val hot = motion(EnemyKind.BUD)
        val mine = plant(EnemyKind.BUD)
        var swelling = 0f
        var shiver = 0f
        repeat(240) {
            clock += dt
            hot.update(mine, clock, 1f, primed = true)
            swelling = maxOf(swelling, hot.pose.squashX)
            shiver = maxOf(shiver, abs(hot.pose.offsetX))
        }
        assertTrue(swelling > 1.02f, "the primed bulb does not grow, peak $swelling")
        assertTrue(shiver > 0.01f, "the primed bulb does not shiver, peak $shiver")
        assertTrue(quietPeak < 1.02f, "an unprimed bud swells on its own, peak $quietPeak")
    }

    private fun maxSquash(motion: PlantMotion, e: Enemy, frames: Int, primed: Boolean): Float {
        var peak = 0f
        repeat(frames) {
            clock += dt
            motion.update(e, clock, 1f, primed)
            peak = maxOf(peak, motion.pose.squashX)
        }
        return peak
    }

    @Test
    @DisplayName("An enraged king moves faster and further than a rested one")
    fun phaseTwoShowsOnTheBody() {
        val rested = peakLean(EnemyKind.FLOWER_KING, phase = 0)
        val enraged = peakLean(EnemyKind.FLOWER_KING, phase = 1)
        assertTrue(
            enraged > rested * 1.1f,
            "the second phase of the fight is invisible on the plant: $rested against $enraged",
        )
    }

    private fun peakLean(kind: EnemyKind, phase: Int): Float {
        val king = motion(kind)
        val e = plant(kind).apply { this.phase = phase }
        var peak = 0f
        // The kings sway slowly, so a short sample would miss the top of the arc entirely.
        repeat(900) {
            clock += dt
            king.update(e, clock, 1f)
            peak = maxOf(peak, abs(king.pose.degrees))
        }
        return peak
    }

    @Test
    @DisplayName("A corpse stops breathing, leaning and chewing - it only spins")
    fun dyingIsJustASpin() {
        val snapper = motion(EnemyKind.SNAPPER)
        val e = plant(EnemyKind.SNAPPER)
        run(snapper, e, 30)
        e.dying = true
        e.spin = 0.5f
        val pose = run(snapper, e, 1)
        assertEquals(0.5f * 57.29578f, pose.degrees, 0.01f, "a corpse does not spin the way it was told to")
        assertEquals(1f, pose.squashX, 0.0001f)
        assertEquals(1f, pose.squashY, 0.0001f)
        assertEquals(0f, pose.jawDegrees, 0.0001f, "the dead do not keep chewing")
    }

    @Test
    @DisplayName("The motion is presentation: it never touches the plant it is drawn from")
    fun simulationIsUntouched() {
        val e = plant(EnemyKind.SNAPPER).apply {
            vx = -40f
            vy = 6f
            hp = 77f
            telegraph = 0.3f
            castStep = 2
        }
        val before = listOf(e.x, e.y, e.vx, e.vy, e.hp, e.telegraph, e.attackTimer, e.castStep, e.spin, e.phase)
        val snapper = motion(EnemyKind.SNAPPER)
        run(snapper, e, 300, each = { if (it == 100) e.attackTimer = 3f })
        val after = listOf(e.x, e.y, e.vx, e.vy, e.hp, e.telegraph, e.attackTimer, e.castStep, e.spin, e.phase)
        // Only the timer the test itself moved may differ.
        for (index in after.indices) {
            if (index == 6) continue
            assertEquals(before[index], after[index], "field $index of the plant was changed by its own animation")
        }
    }

    @Test
    @DisplayName("A plant with a jaw has a jaw sprite, and vice versa")
    fun rigsAndArtAgree() {
        for (kind in EnemyKind.entries) {
            val rig = PlantRigs.forKind(kind)
            val body = when (kind) {
                EnemyKind.SPROUT -> Art.SPROUT
                EnemyKind.SNAPPER -> Art.SNAPPER
                EnemyKind.THISTER -> Art.THISTER
                EnemyKind.BUD -> Art.BUD
                EnemyKind.FLOWER_KING -> Art.FLOWER
                EnemyKind.MAW_KING -> Art.MAW
                EnemyKind.THORN_KING -> Art.THORN
            }
            assertTrue(rig === PlantRigs.forRegion(body), "$body is on the board but not on the rig table")
            val jawExists = Art.jawOf(body) != null
            assertEquals(rig.jaw != null, jawExists, "${kind.name}: rig jaw ${rig.jaw != null}, art jaw $jawExists")
        }
    }

    @Test
    @DisplayName("The parts of one plant are baked on one and the same canvas")
    fun partAndBodyShareTheirCanvas() {
        val snapper = PlantRigs.SNAPPER
        assertTrue(snapper.canvasWidth == 20 && snapper.canvasHeight == 18, "the snapper rig moved off its canvas")
        val maw = PlantRigs.MAW
        assertTrue(maw.canvasWidth == 28 && maw.canvasHeight == 30, "the maw rig moved off its canvas")
        // The knuckle has to be inside the rectangle both parts are drawn on, or the jaw turns
        // about a point that is not on the plant at all.
        for (kind in EnemyKind.entries) {
            val rig = PlantRigs.forKind(kind)
            val limits = rig.jaw ?: continue
            assertTrue(
                limits.x > 0f && limits.x < rig.canvasWidth && limits.y > 0f && limits.y < rig.canvasHeight,
                "${kind.name} hinges its jaw at ${limits.x},${limits.y}, outside its canvas",
            )
            assertTrue(limits.shut < 0f && limits.open > 0f, "${kind.name} has no room to bite")
        }
    }
}
