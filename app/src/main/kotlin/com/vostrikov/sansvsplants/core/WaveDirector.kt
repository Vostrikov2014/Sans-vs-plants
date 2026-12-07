package com.vostrikov.sansvsplants.core

/**
 * Wave script for the fight: which plants appear, where and when.
 *
 * The campaign is three waves long and ends with the flower boss; after that the
 * same generator keeps producing harder waves for the endless mode.
 */
object WaveDirector {

    /** Wave on which the boss shows up and the campaign ends. */
    const val FINAL_WAVE = 3

    /**
     * The kings, in the order the player meets them. The campaign only ever shows the first one
     * - it ends on wave three - and the returning boss waves walk through the list from there, so
     * a run that goes on far enough meets each of them again and again, never twice in a row.
     */
    private val KINGS = listOf(EnemyKind.FLOWER_KING, EnemyKind.MAW_KING, EnemyKind.THORN_KING)

    /** The waves a king stands on: the last campaign wave and every fourth one after it. */
    fun isBossWave(wave: Int): Boolean =
        wave >= FINAL_WAVE && (wave - FINAL_WAVE) % 4 == 0

    /**
     * Which king a boss wave brings. Only meaningful on a [isBossWave] wave; anywhere earlier
     * there is no boss at all and the first of the roster is handed back.
     */
    fun bossFor(wave: Int): EnemyKind {
        val encounter = (wave - FINAL_WAVE) / 4
        val index = encounter % KINGS.size
        return KINGS[if (index < 0) 0 else index]
    }

    /** Minimum statistics of every plant, scaled later by the wave number. */
    data class EnemySpec(
        val kind: EnemyKind,
        val xFraction: Float,
        val yFraction: Float,
        val hp: Float,
        val radius: Float,
        var delay: Float,
        val contactDamage: Int,
        val phase: Int,
    )

    internal fun statsOf(kind: EnemyKind): Triple<Float, Float, Int> = when (kind) {
        EnemyKind.SPROUT -> Triple(18f, 12.5f, 0)
        EnemyKind.SNAPPER -> Triple(16f, 11.5f, 1)
        EnemyKind.THISTER -> Triple(46f, 15f, 0)
        EnemyKind.BUD -> Triple(8f, 8f, 1)
        EnemyKind.FLOWER_KING -> Triple(260f, 21f, 0)
        // The maw king is the only one whose body hurts, so his hit points are not the whole
        // price of the fight: the player has to keep the distance from him, not only shoot.
        EnemyKind.MAW_KING -> Triple(300f, 22f, 1)
        // The thorn king is the tank: the most hit points and the largest body, paid for with
        // the slowest movement on the board.
        EnemyKind.THORN_KING -> Triple(420f, 24f, 0)
    }

    fun planFor(wave: Int): List<EnemySpec> {
        val scale = hpScale(wave)
        return when {
            wave == 1 -> listOf(
                spec(EnemyKind.SPROUT, 0.22f, 0.15f, scale, delay = 0f),
                spec(EnemyKind.SPROUT, 0.78f, 0.25f, scale, delay = 0.4f),
                spec(EnemyKind.SPROUT, 0.50f, 0.75f, scale, delay = 1.1f),
            )
            wave == 2 -> listOf(
                spec(EnemyKind.SNAPPER, 0.28f, 0.20f, scale, delay = 0f),
                spec(EnemyKind.SPROUT, 0.72f, 0.10f, scale, delay = 0.2f),
                spec(EnemyKind.THISTER, 0.50f, 0.85f, scale, delay = 1.6f),
                spec(EnemyKind.SNAPPER, 0.86f, 0.55f, scale, delay = 3.4f),
            )
            // The king is a duel: nothing else stands on the board with him, so every row of
            // shot on it is his, and the player reads one plant instead of sorting a crowd.
            wave == FINAL_WAVE -> listOf(
                spec(bossFor(wave), 0.86f, 0.42f, 1f, delay = 0f),
            )
            else -> endlessPlan(wave, scale)
        }
    }

    /** Endless mode: mixes the roster and keeps buffing it. */
    private fun endlessPlan(wave: Int, scale: Float): List<EnemySpec> {
        val cycle = (wave - FINAL_WAVE - 1) % 4
        val pool = when (cycle) {
            0 -> listOf(EnemyKind.SPROUT, EnemyKind.BUD, EnemyKind.SNAPPER, EnemyKind.SPROUT)
            1 -> listOf(EnemyKind.THISTER, EnemyKind.SNAPPER, EnemyKind.SPROUT, EnemyKind.BUD)
            2 -> listOf(EnemyKind.SNAPPER, EnemyKind.SNAPPER, EnemyKind.THISTER, EnemyKind.SPROUT)
            // The wave the king comes back on: no buds in its escort either, a boss fight is a
            // boss fight even here.
            else -> listOf(EnemyKind.SPROUT, EnemyKind.SPROUT, EnemyKind.THISTER, EnemyKind.SNAPPER)
        }
        val result = ArrayList<EnemySpec>(pool.size + 1)
        pool.forEachIndexed { index, kind ->
            result.add(
                spec(
                    kind = kind,
                    xFraction = 0.18f + 0.64f * ((index + 1) / (pool.size + 1).toFloat()),
                    yFraction = ((index * 37) % 100) / 100f,
                    hpMultiplier = scale,
                    delay = index * 0.9f,
                )
            )
        }
        // Every second endless wave brings a king back, much tougher, and it is not always the
        // same one: a returning boss that is the same fight every time is not a returning boss.
        if (cycle == 3) {
            result.add(spec(bossFor(wave), 0.86f, 0.4f, scale * 1.25f, delay = 8f))
        }
        return result
    }

    private fun hpScale(wave: Int): Float = 1f + (wave - 1) * 0.34f

    private fun spec(
        kind: EnemyKind,
        xFraction: Float,
        yFraction: Float,
        hpMultiplier: Float,
        delay: Float,
    ): EnemySpec {
        val (baseHp, radius, contact) = statsOf(kind)
        return EnemySpec(
            kind = kind,
            xFraction = xFraction,
            yFraction = yFraction,
            hp = (baseHp * hpMultiplier).coerceAtLeast(1f),
            radius = radius,
            delay = delay,
            contactDamage = contact,
            phase = 0,
        )
    }

    fun scoreFor(kind: EnemyKind): Long = when (kind) {
        EnemyKind.SPROUT -> 120L
        EnemyKind.SNAPPER -> 165L
        EnemyKind.THISTER -> 280L
        EnemyKind.BUD -> 60L
        EnemyKind.FLOWER_KING -> 3000L
        // The kings are worth more in the order they are harder to answer, which is the order
        // the player meets them in rather than the order of their hit points: the maw king closes
        // the distance himself, and the thorn king walls the board off.
        EnemyKind.MAW_KING -> 3600L
        EnemyKind.THORN_KING -> 4200L
    }
}
