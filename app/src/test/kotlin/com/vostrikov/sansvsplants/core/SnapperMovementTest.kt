package com.vostrikov.sansvsplants.core

import kotlin.math.hypot
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The snapper has to lunge like a plant, not jump like a cursor. Its dash used to run
 * until the plant left the board, after which it was placed back inside the band by
 * hand: a hundred units in one frame, on top of an idle `hover` that wrote its target
 * straight into the position.
 */
class SnapperMovementTest {

    /** One immortal snapper on a board with an unkillable, unmoving Sans. */
    private fun rig(): Pair<BattleSim, Enemy> {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        val snapper = sim.spawnOne(EnemyKind.SNAPPER, hp = 100000f, radius = 11.5f, contactDamage = 1)
        snapper.spawnGrace = 0f
        snapper.attackTimer = 0.1f
        return sim to snapper
    }

    @Test
    @DisplayName("the whole lunge cycle moves every frame by a stride, never by a jump")
    fun dashIsNeverATeleport() {
        val (sim, snapper) = rig()
        val arena = sim.arena
        val bandLeft = sim.bandLeft()
        var worstStep = 0f
        var closest = Float.MAX_VALUE
        var sawDash = false
        var cameHome = false

        repeat(FRAMES) {
            val beforeX = snapper.x
            val beforeY = snapper.y
            sim.update(DT)

            worstStep = maxOf(worstStep, hypot(snapper.x - beforeX, snapper.y - beforeY))
            assertTrue(
                snapper.x >= arena.left - 0.5f && snapper.x <= arena.right + 0.5f &&
                    snapper.y >= arena.top - 0.5f && snapper.y <= arena.bottom + 0.5f,
                "the plant left the board at (${snapper.x}, ${snapper.y})",
            )
            closest = minOf(closest, hypot(snapper.x - sim.player.x, snapper.y - sim.player.y))
            if (snapper.lungeTimer > 0f) sawDash = true
            if (sawDash && snapper.lungeTimer <= 0f && snapper.x >= bandLeft) cameHome = true
        }

        assertTrue(worstStep < MAX_FRAME_STEP, "a single frame moved the plant by $worstStep units")
        assertTrue(sawDash, "the snapper is still supposed to lunge")
        assertTrue(closest < 90f, "the lunge has to reach Sans, closest approach was $closest")
        assertTrue(cameHome, "after the dash it has to fly back into the band it holds")
    }

    @Test
    @DisplayName("a stray plant is walked home instead of snapped to its anchor")
    fun offAnchorPlantGlidesHome() {
        val (sim, snapper) = rig()
        // Park it far from its anchor mid-board, the way a shove or a dash leaves it,
        // and keep it idle so only the way home is measured.
        snapper.x = sim.arena.left + 30f
        snapper.y = sim.arena.centerY
        snapper.vx = 0f
        snapper.vy = 0f
        snapper.attackTimer = 900f
        var worstStep = 0f
        var previousX = snapper.x

        repeat(FRAMES) {
            sim.update(DT)
            worstStep = maxOf(worstStep, kotlin.math.abs(snapper.x - previousX))
            previousX = snapper.x
        }

        assertTrue(worstStep < MAX_FRAME_STEP, "the first frame alone carried it $worstStep units")
        assertTrue(snapper.x >= sim.bandLeft(), "it must end up back in the band, got ${snapper.x}")
    }

    companion object {
        private const val DT = 1f / 60f

        /** Ten seconds: several full telegraph-dash-return cycles. */
        private const val FRAMES = 600

        /** The fastest legal per-frame move: the dash top speed of one 60 Hz frame, plus room. */
        private const val MAX_FRAME_STEP = 8f
    }
}
