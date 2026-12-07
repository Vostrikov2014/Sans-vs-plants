package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The core promise of the game: three hearts, every hit costs one, and the last one
 * empowers instead of killing. A heart picked up moves that line again - see
 * [HeartDropTest] for the way back.
 */
class LastBreathRuleTest {

    @Test
    @DisplayName("a hit takes one heart and cannot be fatal while another is left")
    fun firstHitLeavesSansAlive() {
        val sim = testSim()
        sim.start()
        sim.player.attention = 0f
        val rec = Recorder(sim)

        sim.forcePlayerHitForTest()
        rec.step(1)

        assertTrue(sim.player.alive, "with three hearts the first hit must not be fatal")
        assertEquals(2, sim.player.hearts)
        assertEquals(1, sim.player.hitsTaken)
        assertEquals(RunState.FIGHTING, sim.state)
        assertFalse(sim.player.lastBreath, "two hearts left is not the last breath")
        assertTrue(rec.happened(SimEvent.PLAYER_HIT))
        assertEquals(0, rec.occurrences(SimEvent.LAST_BREATH), "the boost belongs to the last heart alone")
        assertEquals(0, rec.occurrences(SimEvent.PLAYER_DIED))
    }

    @Test
    @DisplayName("the hit that leaves one heart makes Sans faster, harder and fully charged")
    fun lastHeartEmpowers() {
        val cfg = testConfig()
        val sim = testSim(cfg)
        sim.start()
        sim.player.attention = 0f
        sim.player.hearts = 2
        val speedBefore = sim.player.currentSpeed()
        val damageBefore = sim.player.damageMultiplier()
        val rec = Recorder(sim)

        sim.forcePlayerHitForTest()
        rec.step(1)

        assertEquals(1, sim.player.hearts)
        assertTrue(sim.player.lastBreath)
        assertTrue(sim.player.currentSpeed() > speedBefore, "dodging must get easier after the hit")
        assertEquals(cfg.playerSpeed * cfg.lastBreathSpeedBonus, sim.player.currentSpeed(), 0.001f)
        assertEquals(cfg.lastBreathDamageBonus, sim.player.damageMultiplier(), 0.001f)
        assertTrue(sim.player.damageMultiplier() > damageBefore)
        if (cfg.lastBreathRefillAttention) {
            assertEquals(cfg.maxAttention, sim.player.attention, 0.001f, "the blue form is paid back once")
        }
        assertEquals(cfg.hitInvulnerability, sim.player.invulnTimer, 0.001f)
        assertTrue(sim.player.isInvulnerable())
        assertTrue(rec.happened(SimEvent.LAST_BREATH), "the last-breath song is triggered by this event")
    }

    @Test
    @DisplayName("the hit that takes the last heart ends the run")
    fun lastHeartKills() {
        val sim = testSim()
        sim.start()
        sim.player.hearts = 1
        val rec = Recorder(sim)

        sim.forcePlayerHitForTest()
        rec.step(1)

        assertEquals(1, sim.player.hitsTaken)
        assertEquals(0, sim.player.hearts)
        assertFalse(sim.player.alive)
        assertFalse(sim.player.lastBreath, "the boost does not outlive the soul it belongs to")
        assertEquals(CombatMode.WHITE, sim.player.mode, "death drops the blue form")
        assertEquals(RunState.LOST, sim.state)
        assertTrue(rec.happened(SimEvent.PLAYER_DIED))
    }

    @Test
    @DisplayName("every hit opens a mercy window, not only the first one")
    fun mercyWindowFollowsEachHit() {
        val sim = testSim()
        sim.start()
        val enemy = sim.spawnOne(EnemyKind.SNAPPER, hp = 1000f, contactDamage = 1)
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        sim.freeze(enemy, sim.player.x, sim.player.y, hp = 1000f)
        val rec = Recorder(sim)

        rec.step(1)
        assertEquals(2, sim.player.hearts)
        // The window is what stops a single body check from eating all three hearts at once:
        // without it the spare hearts would be worth nothing against a plant standing on him.
        rec.step(30)
        assertEquals(2, sim.player.hearts, "half a second later the window is still open")
        assertTrue(sim.player.invulnTimer > 1f)

        sim.player.invulnTimer = 0f
        rec.step(1)
        assertEquals(1, sim.player.hearts)
        assertTrue(sim.player.invulnTimer > 1f, "and the second hit opens a window of its own")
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
    @DisplayName("a body check drains one heart at a time, three of them kill")
    fun contactDamageFollowsTheHeartRule() {
        val sim = testSim()
        sim.start()
        val enemy = sim.spawnOne(EnemyKind.SNAPPER, hp = 1000f, contactDamage = 1)
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        sim.freeze(enemy, sim.player.x, sim.player.y, hp = 1000f)
        val rec = Recorder(sim)

        rec.step(1)
        assertEquals(1, sim.player.hitsTaken)
        assertEquals(2, sim.player.hearts)
        assertTrue(sim.player.alive)
        assertEquals(0, rec.occurrences(SimEvent.LAST_BREATH))

        // The enemy stays parked on top of Sans, so the next hit lands as soon as the
        // mercy window closes; a few extra frames cover the freeze frame of the hit.
        sim.player.invulnTimer = 0f
        rec.reset()
        rec.step(20)
        assertEquals(1, sim.player.hearts, "the second contact is what brings the last breath on")
        assertTrue(sim.player.lastBreath)
        assertTrue(rec.happened(SimEvent.LAST_BREATH))

        sim.player.invulnTimer = 0f
        rec.reset()
        rec.step(20)
        assertEquals(0, sim.player.hearts)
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
        sim.player.hearts = 1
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
        // Everything the bank holds goes out: how many hearts that is depends on the run, not
        // on a ceiling the rule had to be written around.
        repeat(sim.player.hearts) { sim.forcePlayerHitForTest() }
        val rec = Recorder(sim)
        // The fatal hits themselves are already queued; only what happens after
        // the death matters here.
        rec.reset()

        rec.step(120)

        assertFalse(sim.player.alive)
        assertEquals(RunState.LOST, sim.state)
        assertEquals(0, rec.occurrences(SimEvent.PLAYER_HIT), "a dead Sans cannot be hit again")
        assertTrue(sim.bullets().isEmpty(), "the shot is cleared on death")
    }
}
