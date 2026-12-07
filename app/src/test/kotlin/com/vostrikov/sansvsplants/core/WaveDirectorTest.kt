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
        val boss = plan.single { it.kind.isBoss }
        assertEquals(EnemyKind.FLOWER_KING, boss.kind, "the first king the player meets")
        assertEquals(WaveDirector.statsOf(EnemyKind.FLOWER_KING).first, boss.hp, 0.01f)
        assertTrue(plan.all { it.radius <= boss.radius }, "the king is the only thing on the board")
        // In a sideways arena the king holds the far edge of the band, high enough
        // that its patterns can fan out over the whole board.
        assertTrue(boss.xFraction > 0.7f, "the king guards the right-hand edge")
        assertTrue(boss.yFraction < 0.5f)
    }

    @Test
    @DisplayName("plants get tougher every wave")
    fun escalation() {
        // The final wave is the king alone, so a wave without sprouts is not a broken script:
        // the growth is checked over the waves that do carry one.
        val sproutHp = (1..8).mapNotNull { wave ->
            WaveDirector.planFor(wave).filter { it.kind == EnemyKind.SPROUT }.maxOfOrNull { it.hp }
        }
        assertTrue(sproutHp.size >= 6, "only $sproutHp waves carry a sprout, the check means nothing")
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
            .filter { wave -> WaveDirector.planFor(wave).any { it.kind.isBoss } }
        assertEquals(listOf(WaveDirector.FINAL_WAVE + 4), withBoss)
    }

    @Test
    @DisplayName("a returning king is not the king already beaten")
    fun kingsRotate() {
        // Three kings, one per boss wave, and the rotation only starts over once all three
        // have been fought: wave 3, 7 and 11 are three different fights.
        assertEquals(
            listOf(
                EnemyKind.FLOWER_KING, EnemyKind.MAW_KING, EnemyKind.THORN_KING,
                EnemyKind.FLOWER_KING,
            ),
            (3..15 step 4).map { WaveDirector.bossFor(it) },
        )
        // Every wave the director calls a boss wave does carry exactly one king, and no other
        // wave sneaks one in - the HUD labels and the victory toast both hang off this.
        for (wave in 1..30) {
            val kings = WaveDirector.planFor(wave).count { it.kind.isBoss }
            assertEquals(if (WaveDirector.isBossWave(wave)) 1 else 0, kings, "wave $wave")
        }
    }

    @Test
    @DisplayName("the kings differ in more than their names")
    fun kingsAreDistinct() {
        val kings = listOf(EnemyKind.FLOWER_KING, EnemyKind.MAW_KING, EnemyKind.THORN_KING)
        assertEquals(3, kings.map { WaveDirector.statsOf(it).first }.distinct().size, "hit points")
        assertEquals(3, kings.map { WaveDirector.scoreFor(it) }.distinct().size, "scores")
        // The maw king is the one whose own body hits: the only king with contact damage, which
        // is what makes a lunge a threat rather than a traversal.
        assertEquals(listOf(EnemyKind.MAW_KING), kings.filter { WaveDirector.statsOf(it).third > 0 })
    }

    @Test
    @DisplayName("the score values rank with the difficulty")
    fun scoreRanking() {
        val bud = WaveDirector.scoreFor(EnemyKind.BUD)
        val sprout = WaveDirector.scoreFor(EnemyKind.SPROUT)
        val snapper = WaveDirector.scoreFor(EnemyKind.SNAPPER)
        val thister = WaveDirector.scoreFor(EnemyKind.THISTER)
        val flower = WaveDirector.scoreFor(EnemyKind.FLOWER_KING)
        val maw = WaveDirector.scoreFor(EnemyKind.MAW_KING)
        val thorn = WaveDirector.scoreFor(EnemyKind.THORN_KING)
        assertTrue(bud < sprout && sprout < snapper && snapper < thister && thister < flower)
        // The later king is the harder answer, not merely the tougher target.
        assertTrue(flower < maw && maw < thorn, "the kings must be worth what they cost to beat")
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
