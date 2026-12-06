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
            wave == FINAL_WAVE -> listOf(
                spec(EnemyKind.FLOWER_KING, 0.86f, 0.42f, 1f, delay = 0f),
                spec(EnemyKind.SPROUT, 0.15f, 0.15f, scale, delay = 6f),
                spec(EnemyKind.SPROUT, 0.15f, 0.85f, scale, delay = 6f),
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
            else -> listOf(EnemyKind.BUD, EnemyKind.SPROUT, EnemyKind.THISTER, EnemyKind.SNAPPER)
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
        // Every second endless wave brings the boss back, much tougher.
        if (cycle == 3) {
            result.add(spec(EnemyKind.FLOWER_KING, 0.86f, 0.4f, scale * 1.25f, delay = 8f))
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
    }
}
