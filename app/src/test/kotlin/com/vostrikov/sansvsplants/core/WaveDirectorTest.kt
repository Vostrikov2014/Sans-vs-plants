package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** The wave script: escalation, the boss slot and the endless generator. */
class WaveDirectorTest {

    @Test
    @DisplayName("wave one is a gentle introduction")
    fun waveOneIsSprouts() {
        val plan = WaveDirector.planFor(1)
        assertEquals(3, plan.size)
        assertTrue(plan.all { it.kind == EnemyKind.SPROUT })
        assertTrue(plan.all { it.delay >= 0f })
        assertTrue(plan.first().delay == 0f, "something must be on the board immediately")
    }

    @Test
    @DisplayName("wave two introduces the lunging and armoured plants")
    fun waveTwoMixesThreats() {
        val kinds = WaveDirector.planFor(2).map { it.kind }
        assertTrue(EnemyKind.SNAPPER in kinds)
        assertTrue(EnemyKind.THISTER in kinds)
        assertTrue(EnemyKind.SPROUT in kinds)
    }

    @Test
    @DisplayName("the final wave of the campaign carries the flower king")
    fun bossWave() {
        val plan = WaveDirector.planFor(WaveDirector.FINAL_WAVE)
        val boss = plan.single { it.kind == EnemyKind.FLOWER_KING }
        assertEquals(WaveDirector.statsOf(EnemyKind.FLOWER_KING).first, boss.hp, 0.01f)
        assertTrue(plan.filter { it !== boss }.all { boss.radius > it.radius }, "the boss is the biggest thing on the board")
        // In a sideways arena the king holds the far edge of the band, high enough
        // that its patterns can fan out over the whole board.
        assertTrue(boss.xFraction > 0.7f, "the king guards the right-hand edge")
        assertTrue(boss.yFraction < 0.5f)
    }

    @Test
    @DisplayName("plants get tougher every wave")
    fun escalation() {
        val sproutHp = (1..8).map { wave ->
            WaveDirector.planFor(wave).filter { it.kind == EnemyKind.SPROUT }.maxOf { it.hp }
        }
        for (i in 1 until sproutHp.size) {
            assertTrue(sproutHp[i] > sproutHp[i - 1], "sprout hit points must grow, got $sproutHp")
        }
    }

    @Test
    @DisplayName("the endless generator never runs dry")
    fun endlessKeepsSpawning() {
        for (wave in WaveDirector.FINAL_WAVE + 1..WaveDirector.FINAL_WAVE + 12) {
            val plan = WaveDirector.planFor(wave)
            assertTrue(plan.isNotEmpty(), "wave $wave would be empty")
            assertTrue(plan.all { it.hp >= 1f }, "wave $wave has a plant with no hit points")
            assertTrue(plan.all { it.radius > 0f })
            assertTrue(plan.none { it.delay < 0f })
        }
    }

    @Test
    @DisplayName("the boss returns every fourth endless wave")
    fun bossReturnsInEndless() {
        val withBoss = (WaveDirector.FINAL_WAVE + 1..WaveDirector.FINAL_WAVE + 4)
            .filter { wave -> WaveDirector.planFor(wave).any { it.kind == EnemyKind.FLOWER_KING } }
        assertEquals(listOf(WaveDirector.FINAL_WAVE + 4), withBoss)
    }

    @Test
    @DisplayName("the score values rank with the difficulty")
    fun scoreRanking() {
        val bud = WaveDirector.scoreFor(EnemyKind.BUD)
        val sprout = WaveDirector.scoreFor(EnemyKind.SPROUT)
        val snapper = WaveDirector.scoreFor(EnemyKind.SNAPPER)
        val thister = WaveDirector.scoreFor(EnemyKind.THISTER)
        val king = WaveDirector.scoreFor(EnemyKind.FLOWER_KING)
        assertTrue(bud < sprout && sprout < snapper && snapper < thister && thister < king)
    }

    @Test
    @DisplayName("every kind has usable statistics")
    fun statsExist() {
        EnemyKind.entries.forEach { kind ->
            val (hp, radius, _) = WaveDirector.statsOf(kind)
            assertTrue(hp > 0f, "$kind has no hit points")
            assertTrue(radius >= 5f, "$kind is too small to hit")
        }
    }
}
