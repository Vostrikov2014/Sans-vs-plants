package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * A sprout is the plant the player meets first, and its shot used to be a fan of three seeds.
 * Nothing else in the suite counts how many projectiles one attack is allowed to put on the
 * board, so a regression here - a fourth offset added back, a loop revived - would only show
 * up as a wall of balls on the first wave. These tests watch a single plant fire.
 */
class SproutFireTest {

    /** One sprout on an otherwise empty board, its opening delay spent. */
    private fun rigWithSprout(): BattleSim {
        val sim = testSim()
        sim.start()
        sim.makePlayerUntouchable()
        // The wave brings its own plants. They are not removed - that would let the director
        // start the next one - but their timers are parked far beyond the test, so the bullet
        // list can only ever hold seeds of the shot under test.
        sim.enemies().forEach { it.attackTimer = 9000f }
        val sprout = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sprout.spawnGrace = 0f
        sprout.attackTimer = 0.01f
        return sim
    }

    @Test
    @DisplayName("one sprout shot puts exactly one seed on the board")
    fun oneSeedPerShot() {
        val sim = rigWithSprout()
        val recorder = Recorder(sim)

        // telegraphTime is 0.05 s in the test config, so the wind-up costs three frames.
        var frame = 0
        while (sim.bullets().isEmpty() && frame < 30) {
            recorder.step(1)
            frame++
        }

        val shot = sim.bullets()
        assertEquals(1, shot.size, "expected a single seed, got ${shot.map { it.kind }}")
        assertEquals(BulletKind.SEED, shot.first().kind)
    }

    @Test
    @DisplayName("the rest of the volley does not trickle in behind the first seed")
    fun noSecondSeedFollowsTheShot() {
        val sim = rigWithSprout()
        val recorder = Recorder(sim)
        var frame = 0
        while (sim.bullets().isEmpty() && frame < 30) {
            recorder.step(1)
            frame++
        }
        assertEquals(1, sim.bullets().size, "the shot itself is already checked by the test above")

        // Half a second later the next shot cannot be due yet: the cooldown is 2.1 s at
        // least, so any seed appearing now would be left over from the one just fired.
        recorder.step(30)
        assertEquals(1, sim.bullets().count { it.kind == BulletKind.SEED }, "a sprout fires once per shot")
    }
}
