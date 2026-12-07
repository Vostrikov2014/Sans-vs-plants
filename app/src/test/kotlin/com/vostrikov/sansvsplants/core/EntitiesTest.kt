package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.PI

/**
 * The entity rules on their own, without a running battle: how a plant absorbs damage,
 * what counts as "holding still", and how the bone remembers whom it already hit.
 */
class EntitiesTest {

    private fun enemy(hp: Float = 18f): Enemy {
        val e = Enemy(1, EnemyKind.SPROUT)
        e.maxHp = hp
        e.hp = hp
        return e
    }

    @Test
    @DisplayName("overkill never drives hit points below zero")
    fun overkillIsClamped() {
        val e = enemy(hp = 18f)

        val applied = e.takeDamage(1_000_000f)

        assertEquals(18f, applied, 0.001f, "only what was left is applied")
        assertEquals(0f, e.hp, 0.001f)
        assertFalse(e.alive)
        assertTrue(e.dying)
        assertEquals(0.42f, e.deathTimer, 0.001f, "the death animation has a fixed length")
    }

    @Test
    @DisplayName("a plant that is already dying cannot be hit again")
    fun deadPlantAbsorbsNothing() {
        val e = enemy(hp = 18f)
        e.takeDamage(1_000_000f)

        val second = e.takeDamage(9f)

        assertEquals(0f, second, 0.001f, "a corpse takes no damage")
        assertEquals(0.42f, e.deathTimer, 0.001f, "and its death animation is not restarted")
        assertFalse(e.killCounted, "crediting is the battle's job, not the entity's")
    }

    @Test
    @DisplayName("partial damage leaves the plant standing")
    fun partialDamage() {
        val e = enemy(hp = 46f)

        e.takeDamage(6f)

        assertTrue(e.alive)
        assertFalse(e.dying)
        assertEquals(40f, e.hp, 0.001f)
        assertEquals(0.16f, e.hitFlash, 0.001f, "the white flash is driven by this timer")
    }

    @Test
    @DisplayName("the health fraction is usable for a bar")
    fun hpFraction() {
        val e = enemy(hp = 50f)
        assertEquals(1f, e.hpFraction(), 0.001f)
        e.takeDamage(25f)
        assertEquals(0.5f, e.hpFraction(), 0.001f)
        e.takeDamage(25f)
        assertEquals(0f, e.hpFraction(), 0.001f)
        val broken = Enemy(2, EnemyKind.BUD)
        broken.maxHp = 0f
        broken.hp = 0f
        assertEquals(0f, broken.hpFraction(), 0.001f, "an empty maximum must not divide by zero")
    }

    @Test
    @DisplayName("stationary means motionless and not attacking")
    fun stationaryRule() {
        val e = enemy()
        assertTrue(e.isStationary())

        e.vx = 40f
        assertFalse(e.isStationary(), "a moving plant can read the throw")

        e.vx = 0f
        e.telegraph = 1.2f
        assertFalse(e.isStationary(), "a plant mid-attack is busy, not idle")

        e.telegraph = 0f
        e.vy = 8f
        assertTrue(e.isStationary(), "a slow drift still counts as holding still")

        e.dying = true
        assertFalse(e.isStationary())
    }

    @Test
    @DisplayName("the bone may hit every plant once per pass")
    fun boneHitTrackingPerPass() {
        val bone = Bone(7)

        assertEquals(BoneState.OUTBOUND, bone.state)
        assertTrue(bone.canHit(3))
        bone.registerHit(3)
        assertFalse(bone.canHit(3), "the same plant is not shot twice on the way out")
        assertTrue(bone.canHit(4), "another plant in the line still is")

        bone.state = BoneState.RETURNING
        assertTrue(bone.canHit(3), "coming back is a second pass with its own book")
        bone.registerHit(3)
        assertFalse(bone.canHit(3))
        assertTrue(bone.hitOnWayOut.contains(3), "the outbound record is kept")
    }

    @Test
    @DisplayName("a bullet only kills once its telegraph is over")
    fun bulletLiveness() {
        val spike = Bullet(1, BulletKind.SPIKE)
        spike.telegraph = 0.4f
        assertFalse(spike.isLive(), "the warning ring is not a hitbox yet")
        spike.telegraph = 0f
        assertTrue(spike.isLive())
    }

    @Test
    @DisplayName("the blaster beam end sits straight ahead of the skull")
    fun beamGeometry() {
        val blaster = Blaster(1)
        blaster.x = 100f
        blaster.y = 200f
        blaster.angle = 0f

        assertEquals(1000f, blaster.beamEndX(), 0.01f)
        assertEquals(200f, blaster.beamEndY(), 0.01f)

        blaster.angle = -PI.toFloat() / 2f
        assertEquals(100f, blaster.beamEndX(), 0.05f)
        assertTrue(blaster.beamEndY() < 200f, "aiming up must reach up in y-down space")
    }

    @Test
    @DisplayName("the three kings are the bosses, and nothing else is")
    fun bossFlag() {
        val kings = setOf(EnemyKind.FLOWER_KING, EnemyKind.MAW_KING, EnemyKind.THORN_KING)
        EnemyKind.entries.forEach { kind ->
            assertEquals(kind in kings, Enemy(1, kind).isBoss, "$kind should not be a king")
        }
    }

    @Test
    @DisplayName("a dead Sans counts as invulnerable")
    fun deathEndsHits() {
        val cfg = testConfig()
        val player = Player(cfg)
        assertFalse(player.isInvulnerable(), "a fresh Sans is fragile: one clean hit matters")

        player.invulnTimer = 1f
        assertTrue(player.isInvulnerable(), "the mercy window blocks hits")
        player.invulnTimer = 0f
        player.alive = false
        assertTrue(player.isInvulnerable(), "and so does death")
    }
}
