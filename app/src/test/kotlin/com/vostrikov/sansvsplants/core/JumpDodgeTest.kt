package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * Feet on the grass: Sans jumps instead of hovering, and the dodge is a flat burst with a
 * few untouchable frames in it.
 *
 * Rig: [BattleSim.withStableBoard] keeps one motionless plant on the field so the wave
 * director never interrupts a test, and Sans stands where the viewport puts him, exactly on
 * the grass line.
 */
class JumpDodgeTest {

    private val frame = 1f / 60f

    private class Rig(val sim: BattleSim, val rec: Recorder) {
        val cfg = sim.cfg

        /** y of the body centre with the feet on the grass. */
        val floor = sim.arena.standY(sim.cfg.playerStandHeight)

        init {
            sim.withStableBoard()
            sim.player.y = floor
            sim.player.grounded = true
            sim.player.vy = 0f
        }

        /**
         * Holds JUMP down for [frames] frames. A thumb that stays on the plate asks for the
         * jump on every one of them, which is what keeps the rise uncut: [GameConfig.jumpMinHold]
         * is the point after which letting go turns the same press into a hop.
         */
        fun holdJump(frames: Int) {
            repeat(frames) {
                sim.input.wantJump = true
                sim.input.jumpHeld = true
                rec.step(1)
            }
            sim.input.wantJump = false
            sim.input.jumpHeld = false
        }

        /**
         * Flies until the feet are back on the grass and returns the highest point the body
         * centre reached. Only valid while already airborne.
         */
        fun flyUntilLanded(): Float {
            var top = sim.player.y
            repeat(150) {
                rec.step(1)
                top = minOf(top, sim.player.y)
                if (sim.player.grounded) return top
            }
            return error("the jump never came back down")
        }

        /** One frame of DODGE in whatever direction the stick is holding. */
        fun dodge() {
            sim.input.wantDodge = true
            rec.step(1)
            sim.input.wantDodge = false
        }
    }

    private fun rig(): Rig {
        val sim = testSim()
        return Rig(sim, Recorder(sim))
    }

    // --- jump ---------------------------------------------------------------

    @Test
    @DisplayName("a jump leaves the grass and gravity hands him back")
    fun jumpIsABallisticArc() {
        val r = rig()
        val cfg = r.sim.cfg

        r.holdJump(1)
        assertFalse(r.sim.player.grounded, "the frame of the press is already off the grass")
        r.holdJump(23)
        val top = r.flyUntilLanded()

        // The apex of a ballistic rise is v^2 / 2g; stepping it at 60 Hz loses about half a
        // frame of the climb to the quantisation, which is the only slack here.
        val rise = r.floor - top
        assertEquals(cfg.jumpSpeed * cfg.jumpSpeed / (2f * cfg.gravity), rise, 6f)
        assertTrue(r.rec.happened(SimEvent.PLAYER_JUMPED))
        assertTrue(r.rec.happened(SimEvent.PLAYER_LANDED))
        assertEquals(r.floor, r.sim.player.y, 1e-3f, "he lands on the grass, not above it")
        assertEquals(1, r.rec.occurrences(SimEvent.PLAYER_JUMPED), "one press, one jump")
    }

    @Test
    @DisplayName("letting go early turns the jump into a hop")
    fun releasingCutsTheRise() {
        val r = rig()
        r.holdJump(24)
        val heldRise = r.floor - r.flyUntilLanded()

        val short = rig()
        // The thumb is off the plate before the climb is a tenth of a second old.
        short.holdJump(1)
        val tappedRise = short.floor - short.flyUntilLanded()

        assertTrue(tappedRise < heldRise * 0.75f, "a hop reached $tappedRise against a jump of $heldRise")
        assertTrue(tappedRise > 10f, "and it is still a hop, not a stutter")
    }

    @Test
    @DisplayName("there is no double jump")
    fun cannotJumpTwiceInTheAir() {
        val r = rig()

        r.holdJump(1)
        r.sim.input.wantJump = true
        r.rec.step(1)
        r.sim.input.wantJump = false
        r.rec.step(20)

        assertFalse(r.sim.player.canJump(), "no coyote grace left, feet in the air")
        assertEquals(1, r.rec.occurrences(SimEvent.PLAYER_JUMPED))
    }

    @Test
    @DisplayName("a press right after stepping off the grass still jumps")
    fun coyoteGraceAllowsALateJump() {
        val r = rig()
        // The situation the grace exists for: already off the ground, but only just.
        r.sim.player.grounded = false
        r.sim.player.y = r.floor - 4f
        r.sim.player.coyote = r.cfg.coyoteTime

        r.sim.input.wantJump = true
        r.sim.input.jumpHeld = true
        r.rec.step(1)

        assertTrue(r.rec.happened(SimEvent.PLAYER_JUMPED))
        assertFalse(r.sim.player.grounded)
    }

    @Test
    @DisplayName("a press a moment before the landing is kept and paid out on touch-down")
    fun jumpPressIsBufferedAcrossTheLanding() {
        val r = rig()
        r.holdJump(1)

        var pressed = false
        repeat(150) {
            val want = !pressed && !r.sim.player.grounded && r.sim.player.vy > 0f && r.sim.player.y > r.floor - 10f
            if (want) pressed = true
            r.sim.input.wantJump = want
            r.rec.step(1)
            r.sim.input.wantJump = false
        }

        assertTrue(pressed, "the rig really did press close to the grass")
        assertEquals(2, r.rec.occurrences(SimEvent.PLAYER_JUMPED), "the buffered press became a jump on the landing")
    }

    @Test
    @DisplayName("the stick still steers him while he is in the air")
    fun jumpingDoesNotTakeAwayTheFootwork() {
        val r = rig()
        val cfg = r.sim.cfg
        r.sim.input.moveX = 1f

        r.holdJump(1)
        r.rec.step(5)

        assertFalse(r.sim.player.grounded)
        assertEquals(cfg.playerSpeed, r.sim.player.vx, 0.01f)
        assertTrue(r.sim.player.moving, "and the legs know he is travelling")
    }

    @Test
    @DisplayName("the landing reports how hard he came down")
    fun landingCarriesTheImpactSpeed() {
        val r = rig()
        val cfg = r.sim.cfg

        r.holdJump(1)
        r.flyUntilLanded()

        val landing = r.rec.events.last { it.type == SimEvent.PLAYER_LANDED }
        assertEquals(r.floor, landing.y, 1e-3f, "the dust belongs on the grass")
        assertTrue(landing.amount > cfg.gravity * 0.25f, "impact reported as ${landing.amount}")
        assertTrue(
            r.rec.events.filter { it.type == SimEvent.PLAYER_LANDED }.all { it.amount > 0f },
            "standing frames are not landings",
        )
    }

    // --- dodge --------------------------------------------------------------

    @Test
    @DisplayName("the dodge is a flat burst that ignores gravity")
    fun dashGlidesAlongTheGrass() {
        val r = rig()
        val cfg = r.sim.cfg
        r.sim.input.moveX = 1f
        val x0 = r.sim.player.x
        val y0 = r.sim.player.y

        r.dodge()
        assertEquals(0f, r.sim.player.vy, 1e-4f, "no lift, no drop")

        r.rec.step(8)

        assertEquals(cfg.dashSpeed * cfg.dashDuration, r.sim.player.x - x0, cfg.dashSpeed * frame)
        assertEquals(y0, r.sim.player.y, 1e-3f, "the whole burst stays level")
        assertTrue(r.rec.happened(SimEvent.PLAYER_DODGED))
        r.rec.step(30)
        assertTrue(r.sim.player.grounded, "and it does not leave him floating")
    }

    @Test
    @DisplayName("the dodge direction is the stick, or the way he looks")
    fun dashFollowsTheStick() {
        val left = rig()
        left.sim.input.moveX = -1f
        left.dodge()
        assertEquals(-1f, left.sim.player.dashDir)
        assertEquals(-1f, left.rec.events.last { it.type == SimEvent.PLAYER_DODGED }.amount)

        val backwards = rig()
        // Nothing held: the burst goes the way he is already facing.
        backwards.sim.input.aimOverride = PI.toFloat()
        backwards.rec.step(2)
        assertEquals(-1f, backwards.sim.player.facing, "the aim turns him around first")
        val x0 = backwards.sim.player.x
        backwards.dodge()
        backwards.rec.step(8)
        assertTrue(backwards.sim.player.x < x0, "so the dodge goes left")
    }

    @Test
    @DisplayName("the burst is untouchable, and the price is the cooldown after it")
    fun dashIsInvulnerableOnce() {
        val r = rig()
        r.dodge()
        r.rec.step(2)

        assertTrue(r.sim.player.isInvulnerable())
        r.sim.forcePlayerHitForTest()
        assertEquals(0, r.sim.player.hitsTaken, "a seed that arrives mid-dodge does nothing")

        r.rec.step(25)
        assertFalse(r.sim.player.isInvulnerable(), "the grace is brief")
        r.sim.forcePlayerHitForTest()
        assertEquals(1, r.sim.player.hitsTaken)
    }

    @Test
    @DisplayName("the dodge cannot be spammed")
    fun dashIsOnACooldown() {
        val r = rig()
        val cfg = r.sim.cfg
        r.dodge()
        r.rec.step(10)

        assertFalse(r.sim.player.canDodge(), "the burst is over but the recharge is not")
        r.dodge()
        assertEquals(1, r.rec.occurrences(SimEvent.PLAYER_DODGED), "so the second press is ignored")

        r.rec.step((cfg.dashCooldown * 60).toInt() + 5)
        assertTrue(r.sim.player.canDodge())
        r.dodge()
        assertEquals(2, r.rec.occurrences(SimEvent.PLAYER_DODGED))
    }

    @Test
    @DisplayName("a dodge works in the air, a jump does not interrupt a dodge")
    fun dashAndJumpDoNotOverlap() {
        val r = rig()
        r.holdJump(1)
        val vyBefore = r.sim.player.vy
        assertTrue(r.sim.player.canDodge(), "the dodge is only gated by its own cooldown")

        r.dodge()

        assertEquals(0f, r.sim.player.vy, 1e-4f, "the burst flattens the climb instead of adding to it")
        assertTrue(abs(vyBefore) > 1f, "there was a climb to flatten")
        assertFalse(r.sim.player.canJump(), "and no jump may steal the burst")

        r.sim.input.wantJump = true
        r.rec.step(20)
        assertEquals(1, r.rec.occurrences(SimEvent.PLAYER_JUMPED))
    }
}
