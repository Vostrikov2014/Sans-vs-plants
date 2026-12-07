package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The king is a duel. He used to call two buds onto the board every few seconds, and that was
 * both the shape of a fight the player had to read twice - his own shot already crosses the
 * whole board - and the way the third wave killed the game: the summons came from inside the
 * walk over the plant list, and adding to a list under a live iterator throws
 * ConcurrentModificationException out of [BattleSim.update], which takes the render thread
 * down with it.
 *
 * [BattleSim.deferredEnemies] still guards that path, but nothing may need it any more, so what
 * is pinned here is the board itself: one plant, and what he shoots. The three kings share that
 * board rule, so the file also checks that each of them brings his own shot and his own rage, and
 * not a re-skin of the flower king's - and that the flower king, who used to raise thorns and
 * sweep brambles like the other two, now throws only what a flower has.
 */
class BossDuelTest {

    /** The campaign walked to the king, with the first two waves cut down on the spot. */
    private fun kingFight(): BattleSim {
        val sim = testSim(
            GameConfig(
                hitStopDuration = 0f,
                enemySpawnGrace = 0f,
                waveBreakDuration = 0.1f,
            )
        )
        sim.makePlayerUntouchable()
        sim.start()
        var guard = 0
        while (sim.wave < WaveDirector.FINAL_WAVE && guard < 900) {
            sim.enemies().forEach { it.takeDamage(1_000_000f) }
            sim.update(1f / 60f)
            sim.drainEvents()
            guard++
        }
        assertEquals(WaveDirector.FINAL_WAVE, sim.wave, "the campaign never reached its king")
        return sim
    }

    /** Steps the fight, returning how many plants shared the board with the king and how many were buds. */
    private fun walkBoard(sim: BattleSim, frames: Int): Pair<Int, Int> {
        var widest = 0
        var buds = 0
        repeat(frames) {
            sim.update(1f / 60f)
            sim.drainEvents()
            widest = maxOf(widest, sim.enemies().count { it.alive })
            buds += sim.enemies().count { it.kind == EnemyKind.BUD }
        }
        return widest to buds
    }

    @Test
    @DisplayName("the final wave is the king alone")
    fun finalWaveIsADuel() {
        val plan = WaveDirector.planFor(WaveDirector.FINAL_WAVE)
        assertEquals(1, plan.size, "the king shares his wave with ${plan.map { it.kind }}")
        assertEquals(EnemyKind.FLOWER_KING, plan.single().kind)
    }

    @Test
    @DisplayName("no bud ever joins the board while the king lives")
    fun kingFightsAlone() {
        val sim = kingFight()
        assertTrue(sim.enemies().single().isBoss, "the wave opens with the king and nothing else")

        val (widest, buds) = walkBoard(sim, frames = 2400)

        assertEquals(RunState.FIGHTING, sim.state, "a forty second duel with an untouchable Sans is not over")
        assertEquals(0, buds, "the king still puts buds on the board")
        assertEquals(1, widest, "at some point ${widest} plants stood on the board with him")
    }

    @Test
    @DisplayName("the angry king fights alone too, and still runs every pattern")
    fun enragedKingFightsAlone() {
        val sim = kingFight()
        val king = sim.enemies().single()
        // Past the phase boundary, so the enraged pool - the third wave row and the faster rain -
        // is walked as well, without the board filling up with reinforcements.
        king.takeDamage(king.maxHp * 0.6f)
        sim.update(1f / 60f)
        sim.drainEvents()

        val (widest, buds) = walkBoard(sim, frames = 2400)

        assertTrue(king.phase >= 1, "the king did not cross into his second phase")
        assertEquals(0, buds)
        assertEquals(1, widest)
    }

    /**
     * The bullets of one attack, counted per cast: the shot is windowed between the telegraphs of
     * the king, so a lingering column from the previous cast cannot be counted twice and the number
     * read here is what one attack puts on the board.
     */
    private fun biggestCast(sim: BattleSim, frames: Int, isShot: (Bullet) -> Boolean): Int {
        val counted = HashSet<Int>()
        var largest = 0
        repeat(frames) {
            sim.update(1f / 60f)
            if (sim.drainEvents().any { it.type == SimEvent.ATTACK_TELEGRAPH }) {
                largest = maxOf(largest, counted.size)
                counted.clear()
            }
            sim.bullets().forEach { if (isShot(it)) counted.add(it.id) }
        }
        return maxOf(largest, counted.size)
    }

    @Test
    @DisplayName("the flower king throws nothing sharp")
    fun flowerKingHasNoThorns() {
        val (sim, _) = kingOnly(EnemyKind.FLOWER_KING)
        val kinds = HashSet<BulletKind>()

        watch(sim, frames = 2400) { sim.bullets().forEach { kinds.add(it.kind) } }

        assertTrue(BulletKind.PETAL in kinds, "the king of flowers has no petals, got $kinds")
        assertTrue(BulletKind.SEED in kinds, "his seed volley is missing, got $kinds")
        assertTrue(BulletKind.SPIKE !in kinds, "the flower king still drives thorns up, got $kinds")
        assertTrue(BulletKind.VINE !in kinds, "the flower king still sweeps brambles, got $kinds")
    }

    @Test
    @DisplayName("an angry flower king throws nothing sharp either")
    fun enragedFlowerKingHasNoThorns() {
        val (sim, king) = kingOnly(EnemyKind.FLOWER_KING)
        king.takeDamage(king.maxHp * 0.6f)
        sim.update(1f / 60f)
        sim.drainEvents()
        val kinds = HashSet<BulletKind>()

        watch(sim, frames = 2400) { sim.bullets().forEach { kinds.add(it.kind) } }

        assertTrue(king.phase >= 1, "the king did not cross into his second phase")
        assertTrue(BulletKind.SPIKE !in kinds, "the angry garden is back, got $kinds")
        assertTrue(BulletKind.VINE !in kinds, "the angry sweep is back, got $kinds")
    }

    @Test
    @DisplayName("the flower king answers with a row of petals and with rain")
    fun flowerKingRunsHisOwnShots() {
        val (sim, king) = kingOnly(EnemyKind.FLOWER_KING)
        val patterns = HashSet<Int>()
        var swept = false
        var rained = false

        watch(sim, frames = 2400) {
            patterns.add(king.castPattern)
            // Only the wave crosses the board this fast: the ring curves out at 58 and the rain
            // falls with no horizontal speed at all.
            if (sim.bullets().count { it.kind == BulletKind.PETAL && it.vx <= -140f } >= 4) swept = true
            if (sim.bullets().any { it.kind == BulletKind.PETAL && it.vy >= 80f }) rained = true
        }

        assertTrue(swept, "no row of four petals ever swept in from the right")
        assertTrue(rained, "the petal rain never came down")
        assertEquals(4, patterns.size, "the king lost one of his four patterns: $patterns")
        assertEquals(
            8,
            biggestCast(sim, frames = 1800) { it.kind == BulletKind.PETAL && it.vx <= -140f },
            "a wave is two rows of four petals",
        )
    }

    @Test
    @DisplayName("the escort of a returning king carries no buds either")
    fun endlessBossWavesHoldNoBuds() {
        val kingWaves = (WaveDirector.FINAL_WAVE + 1..WaveDirector.FINAL_WAVE + 16)
            .filter { wave -> WaveDirector.planFor(wave).any { it.kind.isBoss } }
        assertTrue(kingWaves.isNotEmpty(), "no king ever comes back in endless mode")
        for (wave in kingWaves) {
            val plan = WaveDirector.planFor(wave)
            assertTrue(
                plan.none { it.kind == EnemyKind.BUD },
                "wave $wave brings the king in with buds, and a boss fight is a boss fight",
            )
        }
    }

    // --- the other two kings ------------------------------------------------

    /**
     * A king alone on a board: not the wave script, but the plant with the statistics the director
     * gives him, so his own shot can be watched without waiting for wave seven and without an
     * escort crossing the frame.
     */
    private fun kingOnly(kind: EnemyKind): Pair<BattleSim, Enemy> {
        val sim = testSim()
        sim.start()
        sim.makePlayerUntouchable()
        // The plants of the first wave are parked rather than removed: removing them would let the
        // director start the next wave, and their seeds would be read as the king's own shot.
        sim.enemies().forEach { it.attackTimer = 9000f }
        val (hp, radius, contact) = WaveDirector.statsOf(kind)
        val king = sim.spawnOne(kind, hp = hp, radius = radius, contactDamage = contact)
        king.spawnGrace = 0f
        king.attackTimer = 0.05f
        return sim to king
    }

    /** One king for [frames] steps, with a look at the board after every one of them. */
    private fun watch(sim: BattleSim, frames: Int, onFrame: () -> Unit) {
        repeat(frames) {
            sim.update(1f / 60f)
            sim.drainEvents()
            onFrame()
        }
    }

    @Test
    @DisplayName("the maw king fights with his body, and has no vines")
    fun mawKingFightsDifferently() {
        val (sim, king) = kingOnly(EnemyKind.MAW_KING)
        val kinds = HashSet<BulletKind>()
        var lunged = false

        watch(sim, frames = 1800) {
            if (king.lungeTimer > 0f) lunged = true
            sim.bullets().forEach { kinds.add(it.kind) }
        }

        assertTrue(lunged, "the maw king never left his band, so he is only another shooter")
        assertTrue(BulletKind.SEED in kinds, "his fan of seeds is missing, got $kinds")
        assertTrue(BulletKind.PETAL in kinds, "his ring of petals is missing, got $kinds")
        assertTrue(BulletKind.VINE !in kinds, "the maw king sweeps brambles, which is the thorn king's move")
    }

    @Test
    @DisplayName("the thorn king walls the board off instead of charging")
    fun thornKingFightsDifferently() {
        val (sim, king) = kingOnly(EnemyKind.THORN_KING)
        val kinds = HashSet<BulletKind>()
        var caged = false

        watch(sim, frames = 1800) {
            sim.bullets().forEach { kinds.add(it.kind) }
            if (sim.bullets().any { it.stationary && it.kind == BulletKind.SPIKE }) caged = true
        }

        assertTrue(caged, "the thorn king never raised a cage of thorns around Sans")
        assertTrue(BulletKind.SPIKE in kinds, "no thorns at all, got $kinds")
        assertTrue(BulletKind.PETAL in kinds, "the spiral arms are missing, got $kinds")
        assertTrue(BulletKind.VINE in kinds, "the bramble never comes, and he is the only king who owns it")
        assertTrue(king.lungeTimer <= 0f, "the thorn king charges, and that is the maw king's move")
    }

    @Test
    @DisplayName("a bramble sweep is two rows of four segments")
    fun vineSweepStaysReadable() {
        val (sim, _) = kingOnly(EnemyKind.THORN_KING)

        // The sweep used to be fifteen green bullets crossing the board at once - a wall rather
        // than an attack, with no gap a jump or a dodge fits through.
        val segments = biggestCast(sim, frames = 2400) { it.kind == BulletKind.VINE }

        assertEquals(
            8,
            segments,
            "a sweep is two rows of four segments; the count read here is $segments",
        )
    }

    @Test
    @DisplayName("the angry sweep adds the tall row, and nothing past it")
    fun enragedVineSweepStaysReadable() {
        val (sim, king) = kingOnly(EnemyKind.THORN_KING)
        king.takeDamage(king.maxHp * 0.6f)
        sim.update(1f / 60f)
        sim.drainEvents()

        val segments = biggestCast(sim, frames = 2400) { it.kind == BulletKind.VINE }

        assertTrue(king.phase >= 1, "the king should be angry by now")
        assertEquals(
            12,
            segments,
            "the angry sweep adds the tall row only: three rows of four, got $segments",
        )
    }

    @Test
    @DisplayName("every king goes angry on his own, not just the first one")
    fun eachKingEnrages() {
        EnemyKind.entries.filter { it.isBoss }.forEach { kind ->
            val (sim, king) = kingOnly(kind)

            king.takeDamage(king.maxHp * 0.6f)
            sim.update(1f / 60f)
            sim.drainEvents()

            assertTrue(king.phase >= 1, "$kind did not cross into his second phase")
        }
    }

    @Test
    @DisplayName("the event of a fallen king names him")
    fun fallingKingIsNamed() {
        EnemyKind.entries.filter { it.isBoss }.forEach { kind ->
            val (sim, king) = kingOnly(kind)
            val recorder = Recorder(sim)

            king.takeDamage(king.maxHp + 1f)
            recorder.step(30)

            val killed = recorder.events.filter { it.type == SimEvent.ENEMY_KILLED }
            assertEquals(1, killed.size, "$kind was not the only plant to die")
            assertEquals(kind.ordinal.toFloat(), killed.single().extra, 0.01f)
            val won = recorder.events.single { it.type == SimEvent.RUN_WON }
            assertEquals(kind.ordinal.toFloat(), won.extra, 0.01f, "the victory toast gets the wrong king")
        }
    }

    @Test
    @DisplayName("the board says a king stands only while he stands")
    fun bossAliveIsTheMusicTrigger() {
        // Which of the two fight themes the screen plays is read off this predicate alone, and
        // the screen itself cannot be unit-tested, so what is pinned here is that it answers on
        // the right frames: no king yet means no finale, a king on the board means one, and the
        // frame he falls is the frame Megalovania comes back.
        val plain = testSim().apply { start(); makePlayerUntouchable() }
        assertFalse(plain.isBossAlive(), "the first wave has no king on it")

        val (sim, king) = kingOnly(EnemyKind.FLOWER_KING)
        assertTrue(sim.isBossAlive(), "a king stood on the board and the sim did not notice him")

        king.takeDamage(king.maxHp + 1f)
        sim.update(1f / 60f)
        sim.drainEvents()
        assertFalse(sim.isBossAlive(), "the finale outlived the king it was written for")
    }
}
