package com.vostrikov.sansvsplants.audio

import kotlin.math.pow

/**
 * A small room.
 *
 * Dry synthesis is one of the two reasons the soundtrack reads as a computer: every note
 * arrives with no air around it and stops dead, which is not how anything sounds in a place.
 * This is the classic pair of stages — four damped comb filters per ear feeding two
 * all-passes — which costs a handful of reads and writes per sample and turns "a tone" into
 * "a tone in a meadow".
 *
 * The tail is deliberately short and damped: the game is outdoors, and a two-second hall
 * would smear the sixteenth notes of the riff into a wash.
 */
internal class Reverb(
    private val sampleRate: Int,
    /** Time for the tail to fall by 60 dB, in seconds. */
    private val rt60Seconds: Float = 0.8f,
    /** How quickly the repeats lose their top end: 0 keeps them bright, 1 kills them. */
    private val damping: Float = 0.42f,
) {

    /** One comb: a delay line that feeds itself through a one-pole. */
    private class Comb(private val size: Int, private val feedback: Float, private val damp: Float) {
        private val buffer = FloatArray(size)
        private var index = 0
        private var state = 0f

        fun process(input: Float): Float {
            val out = buffer[index]
            buffer[index] = input + out * feedback
            state = out * (1f - damp) + state * damp
            index = if (index + 1 >= size) 0 else index + 1
            return state
        }

        fun clear() {
            for (i in buffer.indices) buffer[i] = 0f
            index = 0
            state = 0f
        }
    }

    /** One all-pass: it moves the energy around without changing its loudness. */
    private class Allpass(private val size: Int, private val gain: Float) {
        private val buffer = FloatArray(size)
        private var index = 0

        fun process(input: Float): Float {
            val out = buffer[index]
            buffer[index] = input + out * gain
            index = if (index + 1 >= size) 0 else index + 1
            return out - input * gain
        }

        fun clear() {
            for (i in buffer.indices) buffer[i] = 0f
            index = 0
        }
    }

    private fun delayAt(base: Int, offset: Int) = (base * sampleRate / 44100 + offset).coerceAtLeast(8)

    /**
     * The delays are the tuning of the original room algorithm, scaled to this sample rate.
     * They are deliberately not multiples of each other: two combs with the same length would
     * beat, and the tail would hum at one pitch instead of ringing as a space.
     */
    private fun combAt(base: Int, offset: Int) = Comb(
        size = delayAt(base, offset),
        // After rt60 seconds the loop has turned over rt60/delay times and must be at -60 dB.
        feedback = 10f.pow(-3f * (base.toFloat() / sampleRate) / rt60Seconds),
        damp = damping,
    )

    private val combsLeft = arrayOf(combAt(1580, 0), combAt(1492, 5), combAt(4237, 11), combAt(3992, 7))
    private val combsRight = arrayOf(combAt(1580, 53), combAt(1492, 71), combAt(4237, 97), combAt(3992, 79))

    private val allpassLeft = arrayOf(Allpass(delayAt(225, 0), 0.5f), Allpass(delayAt(556, 0), 0.5f))
    private val allpassRight = arrayOf(Allpass(delayAt(233, 3), 0.5f), Allpass(delayAt(579, 5), 0.5f))

    /**
     * A short gap before the room starts, so the direct note keeps its attack.
     *
     * Read before write: the slot holds the frame that came in one buffer-length ago, which
     * is what turns this from an extra reflection into the actual delay the ear needs to
     * hear a note and its own echo as two events.
     */
    private val preDelay = FloatArray((sampleRate * 0.011f).toInt().coerceAtLeast(1))
    private var preIndex = 0

    /** The last frame rendered by [step]. */
    var left = 0f
        private set
    var right = 0f
        private set

    /** Pushes one mono frame of send into the room; read [left] and [right] for what comes out. */
    fun step(input: Float) {
        val delayed = preDelay[preIndex]
        preDelay[preIndex] = input
        preIndex = if (preIndex + 1 >= preDelay.size) 0 else preIndex + 1

        var sumLeft = 0f
        for (comb in combsLeft) sumLeft += comb.process(delayed)
        var sumRight = 0f
        for (comb in combsRight) sumRight += comb.process(delayed)

        // Four combs summed grow the peak fourfold; the trim keeps a send of 0.3 honest.
        var outLeft = sumLeft * 0.25f
        var outRight = sumRight * 0.25f
        for (allpass in allpassLeft) outLeft = allpass.process(outLeft)
        for (allpass in allpassRight) outRight = allpass.process(outRight)

        left = outLeft
        right = outRight
    }

    /** Empties the room, so a restarted track does not leak the tail of the old one. */
    fun reset() {
        for (i in preDelay.indices) preDelay[i] = 0f
        preIndex = 0
        for (comb in combsLeft) comb.clear()
        for (comb in combsRight) comb.clear()
        for (allpass in allpassLeft) allpass.clear()
        for (allpass in allpassRight) allpass.clear()
        left = 0f
        right = 0f
    }
}
