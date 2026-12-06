package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.atan2

/**
 * The throw: the ability of the first (white) form. The bone leaves the hand, hits on
 * the way out, comes back like a hammer, and disarms the melee for its whole round trip.
 *
 * The geometry is the landscape rig: Sans at (175, 190), a motionless plant 80 units
 * straight above him, the aim locked on that line.
 */
class BoneWeaponTest {

    private val straightUp = (-PI / 2.0).toFloat()

    /** Sans and one parked plant, plus the event log of the test. */
    private class Setup(val sim: BattleSim, val target: Enemy, val rec: Recorder)

    private fun arenaWithTarget(blue: Boolean): Setup {
        val sim = testSim()
        sim.makePlayerUntouchable()
        val target = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sim.freeze(target, x = RIG_TARGET_X, y = RIG_TARGET_Y, hp = 1000f)
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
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
        // The cooldown is written after the frame's own decrement, so a fresh throw
        // still holds its full length.
        assertEquals(cfg.boneThrowCooldown, s.sim.player.throwCooldown, 0.001f)
        assertFalse(s.sim.player.boneInHand, "the hand is empty while the bone is away")

        s.rec.step(150)

        assertEquals(2, s.rec.occurrences(SimEvent.ENEMY_HIT), "once leaving, once coming back")
        s.rec.amounts(SimEvent.ENEMY_HIT).forEach {
            assertEquals(cfg.boneDamageWhite, it, 0.01f)
        }
        assertTrue(s.rec.happened(SimEvent.BONE_CAUGHT))
        assertTrue(s.sim.bones().isEmpty(), "a caught bone leaves the field")
        assertTrue(s.sim.player.boneInHand, "and the hand is armed again")
        assertTrue(s.rec.happened(SimEvent.BONE_BACK_IN_HAND))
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

        // The round trip takes about a second, the gauge a little longer: wait the
        // cooldown out and throw again once both are ready.
        s.rec.step(120)
        assertTrue(s.sim.bones().isEmpty(), "the first bone is home again")
        assertTrue(s.sim.player.boneInHand)
        s.sim.input.wantThrow = true
        s.rec.step(1)
        assertEquals(1, s.sim.bones().size, "the gauge refilled, so the ability is back")
    }

    @Test
    @DisplayName("the melee is locked out until the bone is back in hand")
    fun throwDisarmsTheMelee() {
        val s = arenaWithTarget(blue = false)

        s.sim.input.wantThrow = true
        s.rec.step(1)
        assertFalse(s.sim.player.canSwing(), "no swing with an empty hand")

        // Hold the swing intent through the whole flight: not one swing may start.
        s.sim.input.wantSwing = true
        s.rec.step(20)
        assertFalse(s.rec.happened(SimEvent.BONE_SWUNG))
        assertEquals(SwingPhase.NONE, s.sim.player.swingPhase)

        s.sim.input.wantSwing = false
        s.rec.step(150)
        assertTrue(s.sim.player.boneInHand)
        assertTrue(s.sim.player.canSwing())

        s.sim.input.wantSwing = true
        s.rec.step(1)
        assertTrue(s.rec.happened(SimEvent.BONE_SWUNG), "caught, and swinging again on the next frame")
    }

    @Test
    @DisplayName("a swing is a commitment: it cannot be cancelled into a throw")
    fun swingCannotBeCancelled() {
        val s = arenaWithTarget(blue = false)

        s.sim.input.wantSwing = true
        s.rec.step(1)
        assertTrue(s.rec.happened(SimEvent.BONE_SWUNG))
        assertEquals(SwingPhase.WINDUP, s.sim.player.swingPhase)

        s.sim.input.wantThrow = true
        s.rec.step(1)
        assertFalse(s.rec.happened(SimEvent.BONE_THROWN), "the hand is busy through the arc")
        assertTrue(s.sim.bones().isEmpty())

        // Once the swing is over the ability is available again.
        s.sim.input.wantSwing = false
        s.rec.step(40)
        assertEquals(SwingPhase.NONE, s.sim.player.swingPhase)
        s.sim.input.wantThrow = true
        s.rec.step(1)
        assertTrue(s.rec.happened(SimEvent.BONE_THROWN))
    }

    @Test
    @DisplayName("the white form is the only one that throws")
    fun throwIsAWhiteModeAbility() {
        val s = arenaWithTarget(blue = true)

        assertFalse(s.sim.player.canThrow(), "the blue form has no bone throw")

        s.sim.input.wantThrow = true
        s.rec.step(2)
        assertFalse(s.rec.happened(SimEvent.BONE_THROWN))
        assertTrue(s.sim.bones().isEmpty())
        assertTrue(s.sim.player.boneInHand, "and its melee is never disarmed")
    }

    @Test
    @DisplayName("a thrown bone deals plain damage, even on a motionless plant")
    fun throwIsNotTheBluePunish() {
        // The punish belongs to the swing: the ability is deliberately the plainest
        // number in the game, so holding a plant still buys nothing on a throw.
        val s = arenaWithTarget(blue = false)
        val cfg = s.sim.cfg
        assertTrue(s.target.isStationary())

        s.sim.input.wantThrow = true
        s.rec.step(30)

        val hits = s.rec.amounts(SimEvent.ENEMY_HIT)
        assertTrue(hits.isNotEmpty())
        assertEquals(cfg.boneDamageWhite, hits.first(), 0.01f, "a thrown bone has no punish")
        assertFalse(s.rec.happened(SimEvent.ENEMY_STUNNED))
    }

    @Test
    @DisplayName("a thrown bone cannot turn around on a busy target")
    fun throwKeepsFlyingThroughATargetThatIsBusy() {
        val s = arenaWithTarget(blue = false)
        val cfg = s.sim.cfg
        // An enemy that is mid-attack is not "holding still", and it is hit the same.
        s.target.telegraph = 5f
        assertFalse(s.target.isStationary())

        s.sim.input.wantThrow = true
        s.rec.step(30)

        val hits = s.rec.amounts(SimEvent.ENEMY_HIT)
        assertTrue(hits.isNotEmpty())
        assertEquals(cfg.boneDamageWhite, hits.first(), 0.01f)
        assertFalse(s.rec.happened(SimEvent.ENEMY_STUNNED))
    }

    @Test
    @DisplayName("damage is paid back in attention")
    fun hitsRefillAttention() {
        // The gauge also refills on its own since the blue form stopped being a reward
        // for being hit; the regeneration is switched off here so that what is measured
        // is exactly and only the payout for damage dealt.
        val sim = testSim(testConfig().copy(attentionRegenPerSecond = 0f))
        sim.makePlayerUntouchable()
        val target = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sim.freeze(target, x = RIG_TARGET_X, y = RIG_TARGET_Y, hp = 1000f)
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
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
    @DisplayName("auto-aim prefers a plant in front of Sans")
    fun autoAimWithoutOverride() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        // Both plants are equally close; the one inside the band, that is the one the
        // fight is about, wins.
        val behind = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sim.freeze(behind, x = RIG_PLAYER_X - 45f, y = RIG_PLAYER_Y, hp = 1000f)
        val ahead = sim.spawnOne(EnemyKind.THISTER, hp = 1000f)
        sim.freeze(ahead, x = RIG_PLAYER_X + 45f, y = RIG_PLAYER_Y + 4f, hp = 1000f)
        sim.input.aimOverride = null

        val rec = Recorder(sim)
        rec.step(1)

        val expected = atan2(ahead.y - sim.player.y, ahead.x - sim.player.x)
        assertEquals(expected, sim.player.aimAngle, 0.05f)
    }
}
