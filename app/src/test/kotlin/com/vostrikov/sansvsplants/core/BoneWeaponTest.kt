package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.atan2

/**
 * The bone: it leaves the hand, hits on the way out, and comes back like a hammer.
 * In the blue form it turns colour and gains the anti-idle punish.
 */
class BoneWeaponTest {

    private val straightUp = (-PI / 2.0).toFloat()

    /** Sans at (180, 400) with a motionless plant 100 units above him. */
    private class Setup(val sim: BattleSim, val target: Enemy, val rec: Recorder)

    private fun arenaWithTarget(blue: Boolean): Setup {
        val sim = testSim()
        sim.makePlayerUntouchable()
        val target = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sim.freeze(target, x = 180f, y = 300f, hp = 1000f)
        sim.player.x = 180f
        sim.player.y = 400f
        sim.player.facing = 1f
        sim.input.aimOverride = straightUp
        if (blue) sim.giveBlueMode()
        return Setup(sim, target, Recorder(sim))
    }

    @Test
    @DisplayName("the bone comes back to the hand and hits on both passes")
    fun hammerReturn() {
        val s = arenaWithTarget(blue = false)
        val cfg = s.sim.cfg

        s.sim.input.wantThrow = true
        s.rec.step(1)

        assertTrue(s.rec.happened(SimEvent.BONE_THROWN))
        assertEquals(1, s.sim.bones().size)
        val bone = s.sim.bones().first()
        assertFalse(bone.blue, "the first form throws plain white bones")
        // The cooldown is written after the frame's own decrement, so a fresh throw
        // still holds its full length.
        assertEquals(cfg.boneThrowCooldown, s.sim.player.throwCooldown, 0.001f)

        s.rec.step(150)

        assertEquals(2, s.rec.occurrences(SimEvent.ENEMY_HIT), "once leaving, once coming back")
        s.rec.amounts(SimEvent.ENEMY_HIT).forEach {
            assertEquals(cfg.boneDamageWhite, it, 0.01f)
        }
        assertTrue(s.rec.happened(SimEvent.BONE_CAUGHT))
        assertTrue(s.sim.bones().isEmpty(), "a caught bone leaves the field")
    }

    @Test
    @DisplayName("the throw is rate limited")
    fun throwCooldown() {
        val s = arenaWithTarget(blue = false)

        s.sim.input.wantThrow = true
        s.rec.step(1)
        s.sim.input.wantThrow = true
        s.rec.step(1)
        assertEquals(1, s.sim.bones().size, "no second bone while the cooldown runs")

        // The intent is consumed even when it cannot be executed: it must not be
        // buffered into a free extra throw.
        assertFalse(s.sim.input.wantThrow)

        s.rec.step(30)
        s.sim.input.wantThrow = true
        s.rec.step(1)
        assertEquals(2, s.sim.bones().size)
    }

    @Test
    @DisplayName("a blue bone punishes a plant that holds still")
    fun blueBonePunishesIdle() {
        val s = arenaWithTarget(blue = true)
        val cfg = s.sim.cfg

        s.sim.input.wantThrow = true
        s.rec.step(1)
        assertTrue(s.sim.bones().first().blue)
        assertEquals(1, s.rec.occurrences(SimEvent.BONE_THROWN))

        s.rec.step(30)

        val hits = s.rec.amounts(SimEvent.ENEMY_HIT)
        assertTrue(hits.isNotEmpty())
        assertEquals(
            cfg.boneDamageBlue * cfg.boneBlueStationaryMultiplier,
            hits.first(),
            0.01f,
            "a stationary plant takes the full blue bonus",
        )
        assertTrue(s.rec.happened(SimEvent.ENEMY_STUNNED))
        assertEquals(BoneState.RETURNING, s.sim.bones().first().state, "the bone stops dead in the target")
    }

    @Test
    @DisplayName("the blue bonus needs a truly motionless target")
    fun blueBoneAgainstATargetThatIsBusy() {
        val s = arenaWithTarget(blue = true)
        val cfg = s.sim.cfg
        // An enemy that is mid-attack is not "holding still", even if it stands still.
        s.target.telegraph = 5f
        assertFalse(s.target.isStationary())

        s.sim.input.wantThrow = true
        s.rec.step(30)

        val hits = s.rec.amounts(SimEvent.ENEMY_HIT)
        assertTrue(hits.isNotEmpty())
        assertEquals(cfg.boneDamageBlue, hits.first(), 0.01f)
        assertFalse(s.rec.happened(SimEvent.ENEMY_STUNNED))
    }

    @Test
    @DisplayName("damage is paid back in attention")
    fun hitsRefillAttention() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        val target = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sim.freeze(target, x = 180f, y = 300f, hp = 1000f)
        sim.player.x = 180f
        sim.player.y = 400f
        sim.input.aimOverride = straightUp
        sim.player.attention = 0f
        val rec = Recorder(sim)

        sim.input.wantThrow = true
        rec.step(150)

        val dealt = rec.amounts(SimEvent.ENEMY_HIT).sum()
        assertEquals(sim.cfg.attentionPerWhiteDamage * dealt, sim.player.attention, 0.01f)
        assertTrue(sim.player.attention > 0f)
    }

    @Test
    @DisplayName("auto-aim picks the closest plant")
    fun autoAimWithoutOverride() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.player.x = 180f
        sim.player.y = 400f
        val near = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sim.freeze(near, x = 180f, y = 360f, hp = 1000f)
        val far = sim.spawnOne(EnemyKind.THISTER, hp = 1000f)
        sim.freeze(far, x = 300f, y = 120f, hp = 1000f)
        sim.input.aimOverride = null

        val rec = Recorder(sim)
        rec.step(1)

        val expected = atan2(near.y - sim.player.y, near.x - sim.player.x)
        assertEquals(expected, sim.player.aimAngle, 0.05f)
    }
}
