package com.vostrikov.sansvsplants.audio

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * The room, measured instead of listened to.
 *
 * A reverb is easy to get wrong in a way that is invisible in a code review: a feedback loop
 * that runs away turns the mix into mud within a bar, one that is too long smears the riff,
 * and one that is the same in both ears puts everything back in the middle of the field the
 * notes had just left. Each of those failures is a number here.
 */
class ReverbTest {

    private val rate = 44100

    /** How loud the room is between two frames: mean square, not peak, so the tail counts. */
    private fun rms(samples: FloatArray, from: Int, to: Int): Double {
        var sum = 0.0
        var count = 0
        for (i in from until minOf(to, samples.size)) {
            sum += samples[i].toDouble() * samples[i]
            count++
        }
        return if (count == 0) 0.0 else sqrt(sum / count)
    }

    private fun render(frames: Int, reverb: Reverb = Reverb(rate)): Pair<FloatArray, FloatArray> {
        val left = FloatArray(frames)
        val right = FloatArray(frames)
        for (i in 0 until frames) {
            // One sample of impulse, then silence: everything that comes after is the room.
            reverb.step(if (i == 0) 1f else 0f)
            left[i] = reverb.left
            right[i] = reverb.right
        }
        return left to right
    }

    private fun decibels(ratio: Double) = 20.0 * ln(ratio) / ln(10.0)

    @Test
    @DisplayName("the room arrives late, so the note keeps its own attack")
    fun preDelayHolds() {
        val (left, right) = render(6000)
        // Nothing at all may leave the room before the pre-delay has run through: an output
        // on frame zero would mean the reverb is doubling the dry signal, not surrounding it.
        for (i in 0 until 480) {
            assertTrue(left[i] == 0f && right[i] == 0f, "the room answered on frame $i")
        }
        val onset = (0 until 6000).firstOrNull { index ->
            abs(left[index]) + abs(right[index]) > 1e-6f
        }
        assertTrue(onset != null, "and then the room never arrived at all")
        // The build-up is the pre-delay plus the shortest comb plus the two diffusers, about
        // sixty milliseconds here. Under one sixteenth of the riff (125 ms) that reads as a
        // room closing around the note; past it, it would read as an echo, which is what the
        // delay bus is for.
        val ms = onset!! * 1000f / rate
        assertTrue(ms < 100f, "the room took ${"%.0f".format(ms)} ms to answer")
    }

    @Test
    @DisplayName("an impulse comes back as a tail, not as one echo")
    fun soundsLikeARoom() {
        val (left, _) = render(12000)
        // A single comb would answer with one click at one delay. Four combs of coprime
        // lengths answer with a smear whose energy keeps arriving for thousands of frames.
        var nonzero = 0
        for (i in 500 until 12000) if (abs(left[i]) > 1e-5f) nonzero++
        assertTrue(nonzero > 5000, "the tail held only $nonzero frames of substance")
    }

    @Test
    @DisplayName("the tail falls away inside the time of one riff bar")
    fun tailIsShortEnough() {
        val (left, _) = render(3 * rate)
        val early = rms(left, 500, 5000)
        val later = rms(left, 16000, 21000)
        assertTrue(early > 0.0, "nothing was ever in the room")
        val drop = decibels(early / later)
        assertTrue(drop > 8.0, "the tail only fell ${"%.1f".format(drop)} dB in 0.35 s")
        // And it is gone, not merely quiet: a residue this far out would still blur the loop.
        assertTrue(rms(left, 66000, 70000) < early * 0.01, "the room is still ringing at 1.5 s")
    }

    @Test
    @DisplayName("the reverberation time is the dial the constructor says it is")
    fun rt60Configurable() {
        val shortTail = render(2 * rate).first
        val longTail = render(2 * rate, Reverb(rate, rt60Seconds = 2f)).first
        val shortEnd = rms(shortTail, 60000, 65000)
        val longEnd = rms(longTail, 60000, 65000)
        assertTrue(longEnd > shortEnd * 10, "a two-second tail died as fast as a 0.8 s one")
    }

    @Test
    @DisplayName("the two ears get different tails")
    fun decorrelated() {
        val (left, right) = render(20000)
        assertTrue(rms(left, 500, 20000) > 0.0 && rms(right, 500, 20000) > 0.0)
        var dot = 0.0
        var normLeft = 0.0
        var normRight = 0.0
        for (i in 500 until 20000) {
            val a = left[i].toDouble()
            val b = right[i].toDouble()
            dot += a * b
            normLeft += a * a
            normRight += b * b
        }
        val correlation = dot / (sqrt(normLeft * normRight) + 1e-12)
        assertTrue(abs(correlation) < 0.98, "both ears hear the same room: r = $correlation")
    }

    @Test
    @DisplayName("a held signal does not run away")
    fun stableUnderInput() {
        val reverb = Reverb(rate)
        var worst = 0f
        for (i in 0 until 30000) {
            // A sustained send is the worst case for a feedback loop, and the mix has plenty
            // of it: the pad holds a whole bar while four other parts are sounding.
            reverb.step(1f)
            worst = maxOf(worst, abs(reverb.left), abs(reverb.right))
            assertTrue(reverb.left.isFinite() && reverb.right.isFinite(), "the room exploded on frame $i")
        }
        assertTrue(worst < 8f, "a unit send built up to $worst")
    }

    @Test
    @DisplayName("resetting empties the room, buffer and all")
    fun resetSilences() {
        val reverb = Reverb(rate)
        for (i in 0 until 5000) reverb.step(if (i == 0) 1f else 0f)
        assertTrue(abs(reverb.left) + abs(reverb.right) > 1e-6f, "the room was never ringing")
        reverb.reset()
        for (i in 0 until 4000) {
            reverb.step(0f)
            assertTrue(
                reverb.left == 0f && reverb.right == 0f,
                "frame $i after the reset still carries the old cue",
            )
        }
    }
}
