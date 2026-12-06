package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The core promise of the game: one soul, the first hit empowers instead of
 * killing, the second one ends the run.
 */
class LastBreathRuleTest {

    @Test
    @DisplayName("the first hit never kills")
    fun firstHitLeavesSansAlive() {
        val sim = testSim()
        sim.start()
        sim.player.attention = 0f
        val rec = Recorder(sim)

        sim.forcePlayerHitForTest()
        rec.step(1)

        assertTrue(sim.player.alive, "the first hit must not be fatal")
        assertTrue(sim.player.lastBreath)
        assertEquals(1, sim.player.hitsTaken)
        assertEquals(RunState.FIGHTING, sim.state)
        assertTrue(rec.happened(SimEvent.PLAYER_HIT))
        assertTrue(rec.happened(SimEvent.LAST_BREATH), "the last-breath song is triggered by this event")
        assertEquals(0, rec.occurrences(SimEvent.PLAYER_DIED))
    }

    @Test
    @DisplayName("the first hit makes Sans faster, harder and fully charged")
    fun firstHitEmpowers() {
        val cfg = testConfig()
        val sim = testSim(cfg)
        sim.start()
        sim.player.attention = 0f
        val speedBefore = sim.player.currentSpeed()
        val damageBefore = sim.player.damageMultiplier()

        sim.forcePlayerHitForTest()

        assertTrue(sim.player.currentSpeed() > speedBefore, "dodging must get easier after the hit")
        assertEquals(cfg.playerSpeed * cfg.firstHitSpeedBonus, sim.player.currentSpeed(), 0.001f)
        assertEquals(cfg.firstHitDamageBonus, sim.player.damageMultiplier(), 0.001f)
        assertTrue(sim.player.damageMultiplier() > damageBefore)
        if (cfg.firstHitRefillAttention) {
            assertEquals(cfg.maxAttention, sim.player.attention, 0.001f, "the blue form is paid back once")
        }
        assertEquals(cfg.firstHitInvulnerability, sim.player.invulnTimer, 0.001f)
        assertTrue(sim.player.isInvulnerable())
    }

    @Test
    @DisplayName("the second hit ends the run")
    fun secondHitKills() {
        val sim = testSim()
        sim.start()
        val rec = Recorder(sim)

        sim.forcePlayerHitForTest()
        rec.step(1)
        rec.reset()

        // The mercy window is what protects Sans; once it is gone he is fragile again.
        sim.player.invulnTimer = 0f
        sim.forcePlayerHitForTest()
        rec.step(1)

        assertEquals(2, sim.player.hitsTaken)
        assertFalse(sim.player.alive)
        assertEquals(CombatMode.WHITE, sim.player.mode, "death drops the blue form")
        assertEquals(RunState.LOST, sim.state)
        assertTrue(rec.happened(SimEvent.PLAYER_DIED))
    }

    @Test
    @DisplayName("hits inside the mercy window are not counted")
    fun mercyInvulnerabilityBlocksHits() {
        val sim = testSim()
        sim.start()
        val enemy = sim.spawnOne(EnemyKind.SNAPPER, hp = 1000f, contactDamage = 1)

        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        sim.makePlayerUntouchable()
        sim.freeze(enemy, sim.player.x, sim.player.y)
        val rec = Recorder(sim)

        // Still invulnerable: touching a lunging plant must not consume the window.
        rec.step(6)
        assertEquals(0, sim.player.hitsTaken)

        sim.player.invulnTimer = 0f
        rec.reset()
        rec.step(2)
        assertEquals(1, sim.player.hitsTaken, "the same contact must hurt as soon as the window closes")
    }

    @Test
    @DisplayName("a body check triggers the last breath, a second one kills")
    fun contactDamageFollowsTheTwoHitRule() {
        val sim = testSim()
        sim.start()
        val enemy = sim.spawnOne(EnemyKind.SNAPPER, hp = 1000f, contactDamage = 1)
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        sim.freeze(enemy, sim.player.x, sim.player.y, hp = 1000f)
        val rec = Recorder(sim)

        rec.step(1)
        assertEquals(1, sim.player.hitsTaken)
        assertTrue(rec.happened(SimEvent.LAST_BREATH))
        assertTrue(sim.player.alive)

        // The enemy stays parked on top of Sans, so the next hit lands as soon as the
        // mercy window closes; a few extra frames cover the freeze frame of the first hit.
        sim.player.invulnTimer = 0f
        rec.reset()
        rec.step(20)
        assertEquals(2, sim.player.hitsTaken)
        assertFalse(sim.player.alive)
        assertEquals(RunState.LOST, sim.state)
        assertTrue(rec.happened(SimEvent.PLAYER_DIED))
    }

    @Test
    @DisplayName("a fatal seed does not corrupt the bullet loop that is reading it")
    fun fatalBulletHitEndsTheFrameCleanly() {
        val sim = testSim()
        sim.start()
        sim.makePlayerUntouchable()
        // Two seeds sit on top of Sans: the first one is fatal, and death empties the
        // very list the loop is walking. Before the guard this threw
        // ConcurrentModificationException out of the render thread.
        sim.spawnBullet(BulletKind.SEED, sim.player.x, sim.player.y, 0f, 0f, 6f, 0f, 5f)
        sim.spawnBullet(BulletKind.SEED, sim.player.x, sim.player.y, 0f, 0f, 6f, 0f, 5f)
        sim.player.hitsTaken = 1
        sim.player.lastBreath = true
        sim.player.invulnTimer = 0f

        sim.update(1f / 60f)

        assertFalse(sim.player.alive)
        assertEquals(RunState.LOST, sim.state)
        assertTrue(sim.bullets().isEmpty(), "the shot is cleared by the fatal hit")
    }

    @Test
    @DisplayName("nothing can be damaged after death")
    fun deathStopsTheFight() {
        val sim = testSim()
        sim.start()
        sim.player.invulnTimer = 0f
        sim.forcePlayerHitForTest()
        sim.forcePlayerHitForTest()
        val rec = Recorder(sim)
        // The two fatal hits themselves are already queued; only what happens after
        // the death matters here.
        rec.reset()

        rec.step(120)

        assertFalse(sim.player.alive)
        assertEquals(RunState.LOST, sim.state)
        assertEquals(0, rec.occurrences(SimEvent.PLAYER_HIT), "a dead Sans cannot be hit again")
        assertTrue(sim.bullets().isEmpty(), "the shot is cleared on death")
    }
}
