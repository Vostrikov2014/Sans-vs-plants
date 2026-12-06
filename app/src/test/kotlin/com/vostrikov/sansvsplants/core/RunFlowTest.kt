package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The shape of a run: waves, the break between them, kill bookkeeping and the end
 * of the campaign.
 */
class RunFlowTest {

    /** Wipes every plant that is currently on the board. */
    private fun BattleSim.wipeOut() {
        enemies().forEach { it.takeDamage(1_000_000f) }
    }

    @Test
    @DisplayName("clearing a wave awards the bonus and starts a break")
    fun waveClearAwardsBonus() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.start()
        val rec = Recorder(sim)

        var guard = 0
        while (sim.state == RunState.FIGHTING && guard < 600) {
            sim.wipeOut()
            rec.step(1)
            guard++
        }

        assertEquals(RunState.BREAK, sim.state, "the last wave of the campaign would have ended it instead")
        assertEquals(1, sim.wave)
        assertTrue(sim.kills >= 3, "all three sprouts of wave one must be credited, got ${sim.kills}")
        assertEquals(sim.kills, rec.occurrences(SimEvent.ENEMY_KILLED), "one event per kill")
        assertTrue(rec.happened(SimEvent.WAVE_CLEARED))
        assertTrue(rec.happened(SimEvent.WAVE_STARTED))
        assertTrue(sim.score >= 370L, "kill score plus the clear bonus, got ${sim.score}")
    }

    @Test
    @DisplayName("the break is followed by the next wave")
    fun nextWaveStartsAfterBreak() {
        val sim = testSim(GameConfig(hitStopDuration = 0f, enemySpawnGrace = 0f, waveBreakDuration = 0.1f))
        sim.makePlayerUntouchable()
        sim.start()
        val rec = Recorder(sim)

        var guard = 0
        while (sim.state == RunState.FIGHTING && guard < 600) {
            sim.wipeOut()
            rec.step(1)
            guard++
        }
        rec.reset()

        rec.step(30)

        assertEquals(2, sim.wave)
        assertEquals(RunState.FIGHTING, sim.state)
        assertTrue(rec.happened(SimEvent.WAVE_STARTED))
        assertTrue(sim.enemies().isNotEmpty(), "wave two brings plants")
        // Wave two is the lunge-and-armour wave: the snapper opens it.
        assertTrue(sim.enemies().any { it.kind == EnemyKind.SNAPPER })
    }

    @Test
    @DisplayName("a kill is credited exactly once, not during the death animation")
    fun killCreditedOnce() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        val enemy = sim.spawnOne(EnemyKind.SPROUT, hp = 18f)
        sim.freeze(enemy, x = 100f, y = 120f, hp = 18f)

        enemy.takeDamage(1_000_000f)
        val rec = Recorder(sim)
        // Long enough for the 0.42 s death animation, short enough to stay inside the
        // break that follows, so no new plant can appear.
        rec.step(60)

        assertEquals(1, sim.kills)
        assertEquals(1, rec.occurrences(SimEvent.ENEMY_KILLED))
        assertEquals(1, sim.combo)
        assertTrue(sim.enemies().isEmpty(), "the corpse leaves the board after its animation")
        assertTrue(sim.score > 0L)
    }

    @Test
    @DisplayName("consecutive kills build the combo and the score")
    fun comboGrowsWithKills() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.start()
        val rec = Recorder(sim)

        var previousScore = sim.score
        var guard = 0
        var seen = 0
        while (seen < 2 && guard < 300) {
            sim.enemies().firstOrNull { it.alive && !it.dying }?.let {
                it.takeDamage(1_000_000f)
                seen++
            }
            rec.step(2)
            guard++
            if (sim.score > previousScore) previousScore = sim.score
        }

        assertEquals(2, sim.kills)
        assertEquals(2, sim.combo, "kills inside the combo window chain")
        assertTrue(sim.comboTimer > 0f)
        assertTrue(sim.score > 0L)
    }

    @Test
    @DisplayName("killing the boss reports the victory")
    fun bossDeathWinsTheRun() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        val boss = sim.spawnOne(EnemyKind.FLOWER_KING, hp = 260f, radius = 21f)
        sim.freeze(boss, x = RIG_TARGET_X, y = RIG_TARGET_Y, hp = 260f)
        assertTrue(sim.enemies().first().isBoss)

        boss.takeDamage(1_000_000f)
        val rec = Recorder(sim)
        rec.step(2)

        assertEquals(1, sim.kills)
        assertTrue(rec.happened(SimEvent.RUN_WON), "the fall of the flower king ends the campaign")
    }

    @Test
    @DisplayName("the last wave of the script is the boss")
    fun finalWaveIsTheBoss() {
        val plan = WaveDirector.planFor(WaveDirector.FINAL_WAVE)
        assertEquals(1, plan.count { it.kind == EnemyKind.FLOWER_KING })
        assertFalse(plan.any { it.kind == EnemyKind.THISTER })
    }

    @Test
    @DisplayName("endless mode keeps the run going after the win")
    fun continueEndless() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.start()
        val rec = Recorder(sim)

        assertFalse(sim.endless)
        sim.continueEndless()
        assertEquals(RunState.BREAK, sim.state)

        rec.step(140)
        assertTrue(sim.endless)
        assertEquals(RunState.FIGHTING, sim.state)
        assertTrue(sim.wave >= 2)
    }

    @Test
    @DisplayName("a frozen frame does not eat the events of the previous frame")
    fun hitStopKeepsEvents() {
        val sim = testSim(GameConfig(hitStopDuration = 0.2f, enemySpawnGrace = 0f))
        sim.makePlayerUntouchable()
        val enemy = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sim.freeze(enemy, x = RIG_TARGET_X, y = RIG_TARGET_Y, hp = 1000f)
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        sim.input.aimOverride = (-Math.PI / 2.0).toFloat()
        val rec = Recorder(sim)

        sim.input.wantThrow = true
        rec.step(1)
        assertTrue(rec.happened(SimEvent.BONE_THROWN))
        rec.step(40)
        // The hit sets the freeze timer; the hit event itself must still be readable.
        assertTrue(rec.happened(SimEvent.ENEMY_HIT))
    }
}
