package com.vostrikov.sansvsplants.audio

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * The palette of instruments the synth can play.
 *
 * Every one of them is defined by its spectrum, and the spectra are deliberately tilted:
 * a square wave has every odd harmonic at `1/n`, which is the loudest possible way to say
 * "computer". A real instrument puts most of its energy into the first few partials and lets
 * the rest fall away, so the ear hears a body rather than a buzz. The profiles below are the
 * amplitude of harmonic `n` for each of those bodies, and [buildWaveTable] turns one into a
 * waveform that holds nothing above the sampling rate can carry.
 */
enum class Timbre {
    /** The singing lead: a tilted saw, bright at the hit and closed as it decays. */
    LEAD,

    /** Strings or organ bed: almost nothing above the fifth partial, so it never competes. */
    PAD,

    /** Plucked string: more top end than the pad, and it dies quickly. */
    PLUCK,

    /** Bass: the fundamental carries the note, the rest only colours it. */
    BASS,

    /** Flute: nearly pure, with the breath added by the voice rather than the spectrum. */
    WIND,

    /** Reed/clarinet: odd partials only, falling fast — woody and dark. */
    REED,

    /** Bell/celesta: not a table at all, but inharmonic partials that decay on their own. */
    BELL,
}

/** Any more than this is inaudible on a phone speaker and only costs time. */
private const val HARMONIC_LIMIT = 48

/** Below this an amplitude is silence with a number attached, so the loop stops. */
private const val NEGLIGIBLE = 0.0006f

/**
 * Amplitude of the [n]-th harmonic (1-based) of [timbre].
 *
 * The exponents are the whole design: `1/n^1.6` for the lead instead of the saw's `1/n`
 * takes the tenth partial from -20 dB to -32 dB, which is the difference between a buzz
 * and a note you can hum along to.
 */
internal fun harmonicAmplitude(timbre: Timbre, n: Int): Float {
    val x = n.toFloat()
    val amp = when (timbre) {
        Timbre.LEAD -> 1f / x.pow(1.6f)
        Timbre.PAD -> if (n <= 10) 1f / x.pow(2.7f) else 0f
        Timbre.PLUCK -> 1f / x.pow(2.0f)
        Timbre.BASS -> if (n == 1) 1f else 0.75f / x.pow(2.3f)
        Timbre.WIND -> when (n) {
            1 -> 1f
            2 -> 0.13f
            3 -> 0.045f
            else -> 0f
        }

        Timbre.REED -> if (n % 2 == 1) 1f / x.pow(2.1f) else 0f
        Timbre.BELL -> 0f
    }
    return if (amp < NEGLIGIBLE) 0f else amp
}

/**
 * How many harmonics a note at [fundamental] may hold: whatever the profile asks for, but
 * never one that would land above Nyquist, because that partial would fold back into the
 * audible band as a wrong note — the exact fizz the band-limiting exists to remove.
 */
internal fun harmonicCount(timbre: Timbre, fundamental: Float, sampleRate: Int): Int {
    val nyquist = sampleRate * 0.5f
    // 0.9 leaves room for the interpolation images of the table read.
    val safe = (nyquist * 0.9f / fundamental.coerceAtLeast(1f)).toInt()
    return safe.coerceIn(1, HARMONIC_LIMIT)
}

/** One cycle of [timbre] at [fundamental], band-limited and normalised to a peak of 1. */
internal fun buildWaveTable(
    timbre: Timbre,
    fundamental: Float,
    sampleRate: Int,
    size: Int = TABLE_SIZE,
): FloatArray {
    val limit = harmonicCount(timbre, fundamental, sampleRate)
    val table = FloatArray(size)
    var n = 1
    while (n <= limit) {
        val amp = harmonicAmplitude(timbre, n)
        if (amp > 0f) {
            // Each harmonic is walked with a rotation instead of a sin() call: a cycle is a
            // thousand samples, and a thousand sines per partial per table is what would put
            // the build on the audio thread's budget instead of on the startup's.
            val step = 6.2831853f * n / size
            val cosStep = cos(step)
            val sinStep = sin(step)
            var s = 0f
            var c = 1f
            var i = 0
            while (i < size) {
                table[i] += amp * s
                val next = s * cosStep + c * sinStep
                c = c * cosStep - s * sinStep
                s = next
                i++
            }
        }
        n++
    }
    var peak = 0f
    for (value in table) {
        val magnitude = abs(value)
        if (magnitude > peak) peak = magnitude
    }
    if (peak > 0f) {
        val trim = 1f / peak
        for (i in table.indices) table[i] *= trim
    }
    return table
}

/**
 * The table read with a cubic (Catmull-Rom) interpolation.
 *
 * Linear reads are one multiply cheaper and audibly worse: the straight segment between two
 * samples of a fast-moving partial adds its own odd-order images, which on a lead note is a
 * faint crunch on top of the tune. Four taps cost almost nothing and leave nothing to hear.
 */
internal fun readWaveTable(table: FloatArray, phase: Float): Float {
    val size = table.size
    val scaled = (phase - floor(phase)) * size
    val current = scaled.toInt()
    val t = scaled - current
    val before = if (current == 0) size - 1 else current - 1
    val after = if (current + 1 >= size) current + 1 - size else current + 1
    val beyond = if (current + 2 >= size) current + 2 - size else current + 2
    val y0 = table[before]
    val y1 = table[current]
    val y2 = table[after]
    val y3 = table[beyond]
    val t2 = t * t
    val t3 = t2 * t
    return 0.5f * (2f * y1 + (-y0 + y2) * t + (2f * y0 - 5f * y1 + 4f * y2 - y3) * t2 + (-y0 + 3f * y1 - 3f * y2 + y3) * t3)
}

/** A sine looked up rather than computed: partials are summed per sample, sines are not free. */
internal object Sines {
    private const val SIZE = 4096
    private val table = FloatArray(SIZE) { sin(6.2831853f * it / SIZE) }

    /** [phase] in turns; any value, positive or negative, whole or not. */
    fun at(phase: Float): Float {
        val scaled = (phase - floor(phase)) * SIZE
        val i = scaled.toInt()
        val t = scaled - i
        val a = table[i and (SIZE - 1)]
        val b = table[(i + 1) and (SIZE - 1)]
        return a + (b - a) * t
    }
}

/**
 * How loud a note of [timbre] still is at the end of its own body, and how fast it gets there.
 *
 * The pair is the shape of the instrument, not of the performance: a bow holds nearly all of
 * its level while the key is down (`sustain` close to 1, a gentle `decay`), a plucked string
 * is gone before the next one starts, and a struck bell falls hardest of all. Without this,
 * every timbre in the palette would be the same note wearing a different spectrum, and the
 * spectrum alone is not enough for the ear to tell a flute from a guitar.
 *
 * Returns `sustain to decay`, where `decay` is the rate constant of the fall — 1 leaves the
 * note at a third of its peak by the end of its duration, 7 has it almost inaudible.
 */
internal fun timbreEnvelope(timbre: Timbre): Pair<Float, Float> = when (timbre) {
    // A sung note swells and is still there when the next one takes over.
    Timbre.LEAD -> 0.4f to 2.6f
    // The bed must not die, or the space under the riff empties out between the bars.
    Timbre.PAD -> 0.62f to 1.1f
    Timbre.PLUCK -> 0.06f to 7f
    Timbre.BASS -> 0.12f to 6f
    // An air column keeps sounding while it is being blown, but it is never full level.
    Timbre.WIND -> 0.5f to 1.4f
    Timbre.REED -> 0.42f to 2f
    // Handled by [PartialSet] decays; the body is only the outline they fall inside.
    Timbre.BELL -> 0.85f to 0.5f
}

/**
 * The partials of a struck body, and how fast each of them dies.
 *
 * A bell is the reason a table is not enough: its partials are not multiples of the
 * fundamental, so the sound has no single period to repeat, and they decay at different
 * rates — the top ones go first, which is exactly what makes it read as metal rather than
 * as a sine with a wobble. Ratios are relative to the fundamental, decays relative to the
 * note's own decay rate.
 */
internal class PartialSet(val ratios: FloatArray, val amps: FloatArray, val decays: FloatArray) {

    /** Sum of the amplitudes, so a caller can hand the set a peak and get a peak back. */
    val ampSum: Float = amps.sum()

    companion object {
        /** Music box / celesta: the tune's saddest register. */
        val BELL = PartialSet(
            ratios = floatArrayOf(1f, 2.0f, 2.98f, 4.16f, 5.43f, 6.79f),
            amps = floatArrayOf(1f, 0.42f, 0.22f, 0.11f, 0.05f, 0.03f),
            decays = floatArrayOf(1f, 1.3f, 1.65f, 2.1f, 2.6f, 3.1f),
        )

        /** A bar of metal struck once: the catch of a thrown bone. */
        val CLANK = PartialSet(
            ratios = floatArrayOf(1f, 1.52f, 2.24f, 3.31f, 4.83f),
            amps = floatArrayOf(1f, 0.62f, 0.38f, 0.2f, 0.1f),
            decays = floatArrayOf(1f, 1.4f, 1.9f, 2.5f, 3.2f),
        )

        /** Wood or bone: a short, dead strike with the high partials gone first. */
        val IMPACT = PartialSet(
            ratios = floatArrayOf(1f, 2.41f, 4.16f, 6.25f),
            amps = floatArrayOf(1f, 0.5f, 0.26f, 0.12f),
            decays = floatArrayOf(1f, 1.9f, 3.1f, 4.6f),
        )

        /** Glass: high, thin and long enough to be heard as something breaking. */
        val SHATTER = PartialSet(
            ratios = floatArrayOf(1f, 1.78f, 2.65f, 3.94f, 5.51f, 7.2f),
            amps = floatArrayOf(1f, 0.7f, 0.5f, 0.3f, 0.16f, 0.08f),
            decays = floatArrayOf(1f, 1.1f, 1.25f, 1.4f, 1.6f, 1.8f),
        )

        fun forTimbre(timbre: Timbre): PartialSet? = if (timbre == Timbre.BELL) BELL else null
    }
}

internal const val TABLE_SIZE = 1024
