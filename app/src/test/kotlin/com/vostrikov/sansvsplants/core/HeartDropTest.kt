package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * The way back: a plant that dies can leave a heart, and walking into one hands a life back.
 * Without these drops three hearts are only a longer version of dying once; with them a mistake
 * can be paid for, and a run that plays well outlives the three it started with.
 */
class HeartDropTest {

    /** A board where every plant is guaranteed to drop, so the rule is what is under test. */
    private fun alwaysDrops() = testConfig().copy(
        heartChances = EnemyKind.values().associateWith { 1f },
    )

    private fun killSim(config: GameConfig = alwaysDrops()): BattleSim {
        val sim = testSim(config)
        sim.start()
        sim.makePlayerUntouchable()
        return sim
    }

    @Test
    @DisplayName("a plant that dies can leave a heart behind")
    fun killDropsAHeart() {
        val sim = killSim()
        val plant = sim.spawnOne(EnemyKind.SPROUT, hp = 20f)
        sim.freeze(plant, sim.viewWidthForAi() * 0.6f, sim.arena.centerY, hp = 20f)
        val rec = Recorder(sim)

        plant.takeDamage(999f)
        rec.step(2)

        assertEquals(1, sim.pickups().size, "the drop chance of this rig is one")
        assertTrue(rec.happened(SimEvent.HEART_DROPPED))
        // It appears where the plant went down, not where Sans happens to be standing.
        assertEquals(plant.x, sim.pickups().first().x, 0.01f)
    }

    @Test
    @DisplayName("the board never fills up with hearts")
    fun boardHoldsOnlySoManyHearts() {
        val cfg = alwaysDrops()
        val sim = killSim(cfg)
        val rec = Recorder(sim)

        repeat(cfg.maxHeartsOnBoard + 2) {
            val plant = sim.spawnOne(EnemyKind.SPROUT, hp = 20f)
            sim.freeze(plant, sim.viewWidthForAi() * 0.6f, sim.arena.centerY, hp = 20f)
            plant.takeDamage(999f)
            rec.step(3)
        }

        assertEquals(cfg.maxHeartsOnBoard, sim.pickups().size, "a littered board stops being a choice")
        assertEquals(cfg.maxHeartsOnBoard, rec.occurrences(SimEvent.HEART_DROPPED))
    }

    @Test
    @DisplayName("a plant that never drops leaves nothing")
    fun kingDropsNothingOnKill() {
        val sim = killSim(testConfig())
        val king = sim.spawnOne(EnemyKind.FLOWER_KING, hp = 400f, radius = 21f)
        sim.freeze(king, sim.viewWidthForAi() * 0.62f, sim.arena.centerY, hp = 400f)
        val rec = Recorder(sim)

        king.takeDamage(9999f)
        rec.step(3)

        assertTrue(sim.pickups().isEmpty(), "the run ends with the king, so a heart there is wasted")
    }

    @Test
    @DisplayName("the angry phase of the king hands a heart back")
    fun bossPhaseTwoDropsAHeart() {
        val sim = killSim(testConfig())
        val king = sim.spawnOne(EnemyKind.FLOWER_KING, hp = 400f, radius = 21f)
        sim.freeze(king, sim.viewWidthForAi() * 0.62f, sim.arena.centerY, hp = 400f)
        val rec = Recorder(sim)

        sim.enterBossPhaseTwo(king)
        rec.step(1)

        assertTrue(rec.happened(SimEvent.BOSS_PHASE_TWO))
        assertEquals(1, sim.pickups().size)
        // Only once: the phase is a state, and a heart per frame would be a joke.
        rec.reset()
        sim.enterBossPhaseTwo(king)
        rec.step(1)
        assertEquals(0, rec.occurrences(SimEvent.HEART_DROPPED))
    }

    @Test
    @DisplayName("a heart dropped up in the plant rows falls down to the grass")
    fun dropComesToRestOnTheGrass() {
        val cfg = alwaysDrops()
        val sim = killSim(cfg)
        // The plants hold rows far above the player. A heart left hanging where the plant went
        // down is something to look at and never to touch, so it comes down to his row instead.
        val high = sim.arena.top + 2f
        val plant = sim.spawnOne(EnemyKind.SPROUT, hp = 20f)
        sim.freeze(plant, sim.viewWidthForAi() * 0.6f, high, hp = 20f)
        val rec = Recorder(sim)

        plant.takeDamage(999f)
        rec.step(2)

        assertEquals(1, sim.pickups().size)
        val heart = sim.pickups().first()
        val rest = sim.arena.bottom - cfg.heartRestHeight
        assertEquals(plant.x, heart.x, 0.01f, "it is shed where the plant went down")
        assertTrue(heart.y < rest, "a heart shed at y ${heart.y} starts below the row it should rest in")
        assertFalse(heart.landed, "and it has not reached the grass yet")

        rec.step(120)

        assertTrue(heart.landed, "the heart never came to rest")
        assertEquals(rest, heart.anchorY, 0.001f)
        assertTrue(rec.happened(SimEvent.HEART_LANDED), "where it settles is worth a cue")
        // Rested within a step of it: the centre of a standing Sans is close enough that the
        // heart is taken by walking into it, which is the whole point of dropping it.
        val standY = sim.arena.standY(cfg.playerStandHeight)
        assertTrue(
            abs(heart.anchorY - standY) < cfg.playerRadius + heart.radius,
            "a heart resting at y ${heart.anchorY} is out of reach of a Sans standing at y $standY",
        )
        assertTrue(heart.y <= sim.arena.bottom, "and it does not sink into the grass either")
    }

    @Test
    @DisplayName("a heart bobs only once it has come to rest")
    fun bobStartsAfterTheLanding() {
        val sim = killSim(alwaysDrops())
        val plant = sim.spawnOne(EnemyKind.SPROUT, hp = 20f)
        sim.freeze(plant, sim.viewWidthForAi() * 0.6f, sim.arena.top + 2f, hp = 20f)
        val rec = Recorder(sim)

        plant.takeDamage(999f)
        rec.step(1)
        val heart = sim.pickups().first()
        val shed = heart.y

        // Coming down, no frame may take it back up: a heart that drifts upwards on its way out
        // of the plant would never read as a drop. The kill freezes the board for a few frames
        // of hit stop, so those hold it still rather than move it.
        val path = ArrayList<Float>()
        repeat(20) {
            rec.step(1)
            path.add(heart.y)
        }
        assertTrue(path.zipWithNext().all { (from, to) -> to >= from }, "the fall went back up: $path")
        assertTrue(path.last() > shed, "the heart is still hanging at y $shed where the plant died")

        // Rested, and only now the bob rides on top of the anchor - the draw and the pick-up
        // test read the same [Pickup.y], so the swing has to stay inside what a step covers.
        rec.step(120)
        repeat(60) {
            rec.step(1)
            assertTrue(abs(heart.y - heart.anchorY) <= 2.5f, "it swings out of the row it rests in")
        }
    }

    @Test
    @DisplayName("walking into a heart gives the heart back and ends the last breath")
    fun pickupRestoresAHeart() {
        val cfg = testConfig()
        val sim = killSim(cfg)
        sim.player.hearts = 1
        assertTrue(sim.player.lastBreath)
        val speedBoosted = sim.player.currentSpeed()
        sim.spawnHeart(sim.player.x, sim.player.y)
        val rec = Recorder(sim)

        rec.step(1)

        assertTrue(sim.pickups().isEmpty(), "the heart is spent")
        assertEquals(2, sim.player.hearts)
        assertFalse(sim.player.lastBreath, "the boost is a state of the counter, not a reward kept")
        assertEquals(cfg.playerSpeed, sim.player.currentSpeed(), 0.001f)
        assertTrue(speedBoosted > sim.player.currentSpeed())
        assertEquals(1f, sim.player.damageMultiplier(), 0.001f)
        // amount: what the bank holds after the pick, which is what the HUD shows as the total.
        assertEquals(listOf(2f), rec.amounts(SimEvent.HEART_PICKED))
        assertEquals(1, sim.heartsPicked)
    }

    @Test
    @DisplayName("a heart walked into at a full row of hearts is still a life, not a payout")
    fun pickupAtAFullRowIsStillALife() {
        val cfg = testConfig()
        val sim = killSim(cfg)
        sim.player.attention = 0f
        assertEquals(cfg.startingHearts, sim.player.hearts, "the row starts full")
        sim.spawnHeart(sim.player.x, sim.player.y)
        val rec = Recorder(sim)

        rec.step(1)

        assertEquals(cfg.startingHearts + 1, sim.player.hearts, "the bank has no ceiling")
        assertEquals(listOf(4f), rec.amounts(SimEvent.HEART_PICKED))
        // The heart used to be traded for attention once the row was full. Now it is worth the
        // same at any bank size, so the only movement on the gauge is the regen of one step.
        assertTrue(
            sim.player.attention <= cfg.attentionRegenPerSecond / 30f,
            "the heart also paid out ${sim.player.attention} attention",
        )
    }

    @Test
    @DisplayName("the bank keeps every heart: as many collected as lives held")
    fun heartsKeepAccumulating() {
        val cfg = testConfig()
        val sim = killSim(cfg)
        val rec = Recorder(sim)

        val totals = ArrayList<Int>()
        repeat(5) {
            sim.spawnHeart(sim.player.x, sim.player.y)
            rec.step(1)
            totals.add(sim.player.hearts)
        }

        assertEquals(listOf(4, 5, 6, 7, 8), totals, "a heart stopped joining the bank")
        assertEquals(listOf(4f, 5f, 6f, 7f, 8f), rec.amounts(SimEvent.HEART_PICKED))
        assertEquals(5, sim.heartsPicked, "the run can say how many it walked into")
    }

    @Test
    @DisplayName("hearts banked are hits bought later: the last breath falls from the bank")
    fun bankedHeartsDelayTheLastBreath() {
        val cfg = testConfig()
        val sim = killSim(cfg)
        val rec = Recorder(sim)

        repeat(2) {
            sim.spawnHeart(sim.player.x, sim.player.y)
            rec.step(1)
        }
        assertEquals(cfg.startingHearts + 2, sim.player.hearts)

        // The hearts the run started with go out first, and none of them is the last one.
        repeat(cfg.startingHearts) {
            sim.forcePlayerHitForTest()
            rec.collect()
        }
        assertEquals(2, sim.player.hearts)
        assertFalse(sim.player.lastBreath, "a bank of two is not a bank of one")
        assertEquals(0, rec.occurrences(SimEvent.LAST_BREATH))

        sim.forcePlayerHitForTest()
        rec.collect()
        assertTrue(sim.player.lastBreath)
        assertEquals(1, rec.occurrences(SimEvent.LAST_BREATH), "the boost arrives on the last heart only")

        sim.forcePlayerHitForTest()
        assertEquals(RunState.LOST, sim.state)
    }

    @Test
    @DisplayName("a heart fades if it is left lying around")
    fun heartExpires() {
        val cfg = testConfig()
        val sim = killSim(cfg)
        sim.spawnHeart(sim.arena.right - 4f, sim.arena.centerY)

        sim.player.x = sim.arena.left + 4f
        sim.update(1f / 60f)
        assertEquals(1, sim.pickups().size, "the fall moves it, the player is nowhere near it")

        // More than its whole life, one frame at a time.
        repeat(((cfg.heartLifetime + 1f) * 60).toInt()) { sim.update(1f / 60f) }
        assertTrue(sim.pickups().isEmpty(), "a pickup that cannot be reached has to leave")
    }

    @Test
    @DisplayName("a dead Sans picks nothing up")
    fun deathEndsThePickups() {
        val sim = killSim(testConfig())
        sim.player.hearts = 1
        sim.spawnHeart(sim.player.x, sim.player.y)
        val rec = Recorder(sim)

        sim.forcePlayerHitForTest()
        rec.step(10)

        assertEquals(RunState.LOST, sim.state)
        assertEquals(0, rec.occurrences(SimEvent.HEART_PICKED))
        assertEquals(1, sim.pickups().size, "the heart is still there, it simply no longer helps")
    }
}
