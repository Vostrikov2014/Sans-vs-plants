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

    /**
     * Walks a run to the end of wave one, so a test starts inside the break and can look at
     * what the countdown does to Sans.
     */
    private fun BattleSim.walkIntoTheBreak() {
        makePlayerUntouchable()
        start()
        var guard = 0
        while (state == RunState.FIGHTING && guard < 600) {
            enemies().forEach { it.takeDamage(1_000_000f) }
            update(1f / 60f)
            guard++
        }
    }

    @Test
    @DisplayName("the shot of a wave goes with the wave")
    fun waveEndWipesTheirShot() {
        val sim = testSim(GameConfig(hitStopDuration = 0f, enemySpawnGrace = 0f, waveBreakDuration = 6f))
        sim.makePlayerUntouchable()
        sim.start()
        // A seed in the air and a spike still telegraphed under his feet: both belong to a
        // fight that is about to be won, and both would keep threatening him for nothing.
        sim.spawnBullet(
            kind = BulletKind.SEED, x = 220f, y = 150f, vx = -90f, vy = 0f,
            radius = 4f, telegraph = 0f, maxLife = 30f,
        )
        sim.spawnBullet(
            kind = BulletKind.SPIKE, x = 180f, y = 200f, vx = 0f, vy = 0f,
            radius = 5f, telegraph = 0.6f, maxLife = 20f, stationary = true,
        )
        assertEquals(2, sim.bullets().size)
        val rec = Recorder(sim)

        var guard = 0
        while (sim.state == RunState.FIGHTING && guard < 600) {
            sim.wipeOut()
            rec.step(1)
            guard++
        }

        assertEquals(RunState.BREAK, sim.state)
        assertTrue(sim.bullets().isEmpty(), "an empty board must not be a lethal board")
        assertEquals(2, rec.occurrences(SimEvent.BULLET_VANISHED))
        // Every one is reported where it hung, so the presentation can pop it there, and it
        // carries its kind as an ordinal so the puff can match the shot.
        assertEquals(
            listOf(BulletKind.SEED.ordinal.toFloat(), BulletKind.SPIKE.ordinal.toFloat()),
            rec.amounts(SimEvent.BULLET_VANISHED),
        )
        assertTrue(rec.happened(SimEvent.WAVE_CLEARED))
    }

    @Test
    @DisplayName("the fall of the king takes its garden with it")
    fun winWipesTheirShot() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        val boss = sim.spawnOne(EnemyKind.FLOWER_KING, hp = 260f, radius = 21f)
        sim.freeze(boss, x = RIG_TARGET_X, y = RIG_TARGET_Y, hp = 260f)
        sim.spawnBullet(
            kind = BulletKind.PETAL, x = 200f, y = 170f, vx = -40f, vy = 20f,
            radius = 5f, telegraph = 0f, maxLife = 40f,
        )
        val rec = Recorder(sim)

        boss.takeDamage(1_000_000f)
        // Past the death animation, so the board is empty and the run is over.
        rec.step(40)

        assertTrue(rec.happened(SimEvent.RUN_WON))
        assertTrue(sim.bullets().isEmpty(), "the victory overlay must not be dodging a petal")
        assertTrue(rec.happened(SimEvent.BULLET_VANISHED))
    }

    @Test
    @DisplayName("Sans keeps his feet through the break")
    fun sansWalksDuringTheBreak() {
        val sim = testSim(GameConfig(hitStopDuration = 0f, enemySpawnGrace = 0f, waveBreakDuration = 6f))
        sim.walkIntoTheBreak()
        assertEquals(RunState.BREAK, sim.state)
        val rec = Recorder(sim)

        val from = sim.player.x
        sim.input.moveX = 1f
        rec.step(20)

        assertEquals(RunState.BREAK, sim.state, "the countdown is still running")
        // 132 u/s for a third of a second, minus nothing: the walk is the normal one.
        assertTrue(sim.player.x > from + 30f, "he slid ${(sim.player.x - from)} units in 20 frames")
        assertTrue(sim.player.moving)

        // The jump works too, and so does the landing report.
        rec.reset()
        sim.input.wantJump = true
        rec.step(2)
        assertFalse(sim.player.grounded, "the break is not a floor of ice")
        rec.step(40)
        assertTrue(sim.player.grounded)
        assertTrue(rec.happened(SimEvent.PLAYER_LANDED))
    }

    @Test
    @DisplayName("cooldowns run down while the next wave is planned")
    fun cooldownsTickDuringTheBreak() {
        val sim = testSim(GameConfig(hitStopDuration = 0f, enemySpawnGrace = 0f, waveBreakDuration = 6f))
        sim.walkIntoTheBreak()
        val cfg = sim.cfg
        sim.player.throwCooldown = 1f
        sim.player.swingCooldown = 1f
        sim.player.dashCooldown = 1f
        sim.player.blasterCooldown = 1f
        val rec = Recorder(sim)

        // A second of the break plus a frame: the decrement is 1/60 in binary floating point, so
        // exactly sixty of them can leave a hair of cooldown above zero.
        rec.step(61)

        assertEquals(RunState.BREAK, sim.state)
        assertEquals(0f, sim.player.throwCooldown, 0.001f)
        assertEquals(0f, sim.player.swingCooldown, 0.001f)
        assertEquals(0f, sim.player.dashCooldown, 0.001f)
        assertEquals(0f, sim.player.blasterCooldown, 0.001f)
        assertTrue(sim.player.canSwing() && sim.player.canThrow() && sim.player.canDodge())
        // The white form refills its gauge here as well, exactly as it does in a fight.
        assertTrue(sim.player.attention > cfg.modeEnterCost || sim.player.mode == CombatMode.BLUE)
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
