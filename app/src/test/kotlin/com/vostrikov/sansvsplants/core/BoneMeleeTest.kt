package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * The melee: Sans actually swings the bone instead of only throwing it. Three hits in
 * a row, the last one a finisher, one cut per plant per swing, feet rooted while the arc
 * runs, and a plant shoved away by the hit.
 *
 * Rig: Sans on the grass at (175, 200) aiming straight up, one immortal plant 40 units
 * above him, which is inside the arc on its own. A chain test re-pins the board between
 * swings because it is about the state machine and not about the knockback; the
 * knockback has its own test.
 */
class BoneMeleeTest {

    private val straightUp = (-PI / 2.0).toFloat()
    private val frame = 1f / 60f

    private class Rig(
        val sim: BattleSim,
        val target: Enemy,
        val rec: Recorder,
        private val targetY: Float,
    ) {
        /** Puts both fighters back in place, with a full-health plant. */
        fun pin() {
            sim.player.x = RIG_PLAYER_X
            sim.player.y = RIG_PLAYER_Y
            sim.player.swingCooldown = 0f
            sim.freeze(target, x = RIG_TARGET_X, y = targetY, hp = 1000f)
        }

        /**
         * One press of STRIKE, then the whole arc played out. Returns the index of this
         * swing inside the chain, which is what the sim reports on a [SimEvent.BONE_SWUNG].
         */
        fun swingOnce(): Int {
            sim.input.wantSwing = true
            val before = rec.events.size
            rec.step(1)
            sim.input.wantSwing = false
            val opened = rec.events.drop(before).firstOrNull { it.type == SimEvent.BONE_SWUNG }
                ?: error("STRIKE did not open a swing")
            rec.step(25)
            return opened.amount.toInt()
        }

        /** Re-pins the board and swings: the building block of the chain tests. */
        fun swing(): Int {
            pin()
            return swingOnce()
        }

        /** Re-pins, swings, and stops on the frame the hit is booked. */
        fun swingToImpact(): BattleEvent {
            pin()
            repeat(40) {
                sim.input.wantSwing = true
                val before = rec.events.size
                rec.step(1)
                sim.input.wantSwing = false
                val hit = rec.events.drop(before).firstOrNull { it.type == SimEvent.ENEMY_HIT }
                if (hit != null) return hit
            }
            return error("the swing never landed")
        }
    }

    private fun rig(blue: Boolean = false, targetY: Float = RIG_MELEE_Y): Rig {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        sim.player.facing = 1f
        sim.input.aimOverride = straightUp
        val target = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sim.freeze(target, x = RIG_TARGET_X, y = targetY, hp = 1000f)
        if (blue) sim.giveBlueMode()
        return Rig(sim, target, Recorder(sim), targetY)
    }

    @Test
    @DisplayName("the chain runs jab, jab, finisher and then starts over")
    fun chainRunsThreeDeep() {
        val r = rig()

        val indexes = listOf(r.swing(), r.swing(), r.swing(), r.swing())

        assertEquals(listOf(0, 1, 2, 0), indexes, "the fourth hit is a fresh jab")
    }

    @Test
    @DisplayName("the finisher is the heaviest hit of the chain")
    fun finisherHitsHarder() {
        val r = rig()
        val cfg = r.sim.cfg

        r.swing()
        r.swing()
        r.swing()

        val hits = r.rec.amounts(SimEvent.ENEMY_HIT)
        assertEquals(3, hits.size, "one cut per swing")
        assertEquals(cfg.swingDamageWhite, hits[0], 0.01f)
        assertEquals(cfg.swingDamageWhite, hits[1], 0.01f)
        assertEquals(cfg.swingDamageWhite * cfg.swingFinisherMultiplier, hits[2], 0.01f)
    }

    @Test
    @DisplayName("a plant is cut once per swing, not once per frame of the arc")
    fun oneHitPerSwing() {
        val r = rig()

        r.pin()
        r.swingOnce()

        assertEquals(1, r.rec.occurrences(SimEvent.ENEMY_HIT))
        assertEquals(1, r.rec.occurrences(SimEvent.BONE_SWUNG))
    }

    @Test
    @DisplayName("a swing that lands nothing does not build a chain")
    fun missedSwingKeepsTheChainAtZero() {
        // Out of reach: swingRange 46 plus the plant radius, and the lunge only closes
        // distance along the grass, which is across this aim rather than along it.
        val r = rig(targetY = RIG_TARGET_Y)
        val gap = r.sim.player.y - RIG_TARGET_Y
        assertTrue(gap > r.sim.cfg.swingRange + r.target.radius, "the rig must be a real miss")

        val first = r.swing()
        val second = r.swing()

        assertEquals(0, first)
        assertEquals(0, second, "no hit, so no chain to advance")
        assertFalse(r.rec.happened(SimEvent.ENEMY_HIT))
        // Both swings were really performed, the reach is what failed.
        assertEquals(2, r.rec.occurrences(SimEvent.BONE_SWUNG))
    }

    @Test
    @DisplayName("the chain expires a beat after the last hit")
    fun chainExpiresOnItsOwn() {
        val r = rig()
        val cfg = r.sim.cfg

        assertEquals(0, r.swing())
        assertEquals(1, r.swing())

        // Doing nothing for longer than the window: the combo falls apart by itself.
        r.rec.step((cfg.swingChainWindow * 60).toInt() + 10)

        assertTrue(r.rec.happened(SimEvent.SWING_CHAIN_BROKEN))
        assertEquals(0, r.sim.player.swingIndex)
        assertEquals(0, r.swing(), "and the next swing is a jab again")
    }

    @Test
    @DisplayName("a swing roots Sans: attacking costs footwork")
    fun swingSlowsTheFeet() {
        val r = rig()
        val sim = r.sim
        val cfg = sim.cfg
        sim.input.moveX = 1f

        // The frame that opens the swing is still a normal one: the phase flips after
        // the movement of that frame has been worked out.
        sim.input.wantSwing = true
        val before = r.rec.events.size
        r.rec.step(1)
        assertTrue(r.rec.events.drop(before).any { it.type == SimEvent.BONE_SWUNG })
        assertEquals(cfg.playerSpeed, abs(sim.player.vx), 0.01f)

        r.rec.step(1)
        assertEquals(SwingPhase.WINDUP, sim.player.swingPhase)
        assertEquals(cfg.playerSpeed * cfg.swingMoveWindup, abs(sim.player.vx), 0.01f)
    }

    @Test
    @DisplayName("the walk cycle is driven by the distance actually covered")
    fun walkCycleRunsAtRealSpeed() {
        val r = rig()
        val sim = r.sim
        val cfg = sim.cfg
        sim.input.moveX = 1f

        r.rec.step(10)

        val cycles = 10f * frame * sim.player.currentSpeed() / cfg.walkStrideLength
        assertEquals(cycles % 1f, sim.player.walkPhase, 1e-4f)
        assertEquals(1f, sim.player.stride, 0.001f, "the thumb is pushed all the way over")
    }

    @Test
    @DisplayName("the walk cycle slows down with the swing, not apart from it")
    fun walkCycleSlowsDuringASwing() {
        val r = rig()
        val sim = r.sim
        val cfg = sim.cfg
        sim.input.moveX = 1f
        sim.input.wantSwing = true
        r.rec.step(1)
        val before = sim.player.walkPhase

        r.rec.step(1)

        val expected = frame * cfg.playerSpeed * cfg.swingMoveWindup / cfg.walkStrideLength
        assertEquals(expected, sim.player.walkPhase - before, 1e-4f)
    }

    @Test
    @DisplayName("standing still stops the legs")
    fun walkCycleRests() {
        val r = rig()

        r.rec.step(30)

        assertEquals(0f, r.sim.player.walkPhase, 1e-6f)
        assertEquals(0f, r.sim.player.stride, 1e-6f)
        assertFalse(r.sim.player.moving)
    }

    @Test
    @DisplayName("the blue form punishes a plant that holds still")
    fun blueSwingPunishesAStillPlant() {
        val r = rig(blue = true)
        val cfg = r.sim.cfg
        assertTrue(r.target.isStationary())

        val hit = r.swingToImpact()

        assertEquals(cfg.swingDamageBlue * cfg.blueStationaryMultiplier, hit.amount, 0.01f)
        assertTrue(r.rec.happened(SimEvent.ENEMY_STUNNED))
    }

    @Test
    @DisplayName("a plant that is busy attacking is not punished")
    fun blueSwingAgainstABusyPlant() {
        val r = rig(blue = true)
        val cfg = r.sim.cfg
        r.target.telegraph = 5f
        assertFalse(r.target.isStationary(), "mid-attack is busy even when it stands still")

        val index = r.swingOnce()
        val hits = r.rec.amounts(SimEvent.ENEMY_HIT)

        assertEquals(0, index)
        assertEquals(1, hits.size)
        assertEquals(cfg.swingDamageBlue, hits.first(), 0.01f)
        assertFalse(r.rec.happened(SimEvent.ENEMY_STUNNED))
    }

    @Test
    @DisplayName("a hit shoves the plant away, anchor included")
    fun swingShovesThePlantOutOfTheBand() {
        val r = rig()
        val cfg = r.sim.cfg
        r.pin()
        val anchorYBefore = r.target.anchorY

        r.swingToImpact()

        assertTrue(r.target.y < RIG_MELEE_Y - cfg.swingKnockback * 0.5f, "pushed up and away")
        assertTrue(
            r.target.anchorY < anchorYBefore - cfg.swingKnockback * 0.5f,
            "the anchor moves too, or the next frame would drag the plant back",
        )
    }

    @Test
    @DisplayName("the melee does not wait for the throw to recharge")
    fun swingIsIndependentOfTheAbility() {
        val r = rig()
        r.pin()
        r.sim.player.throwCooldown = 5f

        assertFalse(r.sim.player.canThrow(), "the ability is still recharging")
        assertTrue(r.sim.player.canSwing(), "the swing is the primary attack")

        assertEquals(0, r.swingOnce())

        assertTrue(r.rec.happened(SimEvent.BONE_SWUNG))
        assertFalse(r.rec.happened(SimEvent.BONE_THROWN), "and no bone left the hand")
    }
}
