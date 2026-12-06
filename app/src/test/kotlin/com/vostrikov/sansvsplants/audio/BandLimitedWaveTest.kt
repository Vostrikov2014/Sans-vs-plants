package com.vostrikov.sansvsplants.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * The synth shapes its own waves, and that is exactly where the noise came from: a square or
 * a saw that leaps its full amplitude in one sample is a click repeated at the note's pitch,
 * which is what the ear hears as fizz on top of the tune. These checks pin the properties the
 * band-limiting exists to give — the edge passes through the midpoint of its own jump instead
 * of skipping it — so a retune that quietly drops the correction fails instead of only
 * sounding harsh.
 */
class BandLimitedWaveTest {

    private val sampleRate = 44100f

    /** A4, the pitch the lead of every cue is written around. */
    private val step = 440f / sampleRate

    /** The two levels the engine uses for its square, and their distance. */
    private val high = 0.85f
    private val low = -0.85f

    private fun square(phase: Float, perStep: Float): Float =
        bandLimitedPulse(phase, perStep, duty = 0.5f, high = high, low = low)

    /**
     * Biggest step between neighbouring samples of one whole period, the wrap included:
     * an uncorrected wave is caught by it, because that step is the discontinuity.
     */
    private fun widestJump(values: FloatArray): Float {
        var worst = 0f
        for (index in values.indices) {
            val delta = abs(values[(index + 1) % values.size] - values[index])
            if (delta > worst) worst = delta
        }
        return worst
    }

    /** Walks one period at [freq], returning the samples the mixer would write. */
    private fun period(freq: Float, shape: (phase: Float, step: Float) -> Float): FloatArray {
        val perStep = freq / sampleRate
        val count = (1f / perStep).toInt()
        return FloatArray(count) { shape((it * perStep) % 1f, perStep) }
    }

    @Test
    @DisplayName("the correction is -1 at the edge, silent away from it, +1 before the wrap")
    fun blepShape() {
        assertEquals(-1f, polyBlep(0f, step), 1e-4f, "the whole jump is still ahead")
        assertEquals(0f, polyBlep(step, step), 1e-4f, "one sample later the edge is behind")
        assertEquals(0f, polyBlep(0.5f, step), 1e-4f, "midway through the period nothing happens")
        // The window on this side mirrors the one at zero: half a sample early, half done.
        assertEquals(0.25f, polyBlep(1f - step * 0.5f, step), 1e-4f, "the next edge is being anticipated")
        assertEquals(1f, polyBlep(1f - step * 0.001f, step), 0.01f, "fully committed at the wrap")
        assertEquals(0f, polyBlep(0.5f, 0f), 1e-4f, "a voice that does not move gets no correction")
    }

    @Test
    @DisplayName("the square spends the sample on its edge between its two levels")
    fun edgeIsInterpolated() {
        // A sampled band-limited square has to show the average of the two levels at the
        // discontinuity, not either of them: that average is what removes the alias.
        assertEquals(0f, square(0f, step), 1e-4f, "value at the rising edge")
        assertEquals(0f, square(0.5f, step), 1e-4f, "value at the falling edge")
        assertEquals(high, square(step, step), 1e-4f, "one sample later the level is reached")
        assertEquals(low, square(0.5f + step, step), 1e-4f, "and the same for the fall")
        assertEquals(high, square(0.25f, step), 1e-4f, "away from an edge it is a plain square")
    }

    @Test
    @DisplayName("a square never jumps its full amplitude in one sample")
    fun squareHasNoStep() {
        val naive = widestJump(period(440f) { phase, perStep -> if (phase < 0.5f) high else low })
        assertEquals(high - low, naive, 0.05f, "the raw wave does jump everything at once")

        val shaped = widestJump(period(440f) { phase, perStep -> square(phase, perStep) })
        assertTrue(shaped < naive * 0.65f, "corrected jump $shaped against a naive $naive")
    }

    @Test
    @DisplayName("a saw is continuous across the wrap")
    fun sawHasNoStep() {
        val naive = widestJump(period(300f) { phase, _ -> 2f * phase - 1f })
        assertEquals(2f, naive, 0.1f, "the raw ramp drops by two at the wrap")

        val shaped = period(300f) { phase, perStep -> bandLimitedSaw(phase, perStep) }
        assertTrue(widestJump(shaped) < naive * 0.65f, "corrected jump ${widestJump(shaped)}")
        assertEquals(0f, bandLimitedSaw(0f, step), 1e-4f, "the ramp meets its own end at the midpoint")
        // The pitch is what the tune asks for, correction aside.
        assertEquals(0.99f, shaped.max(), 0.05f, "the peak is still the peak")
    }

    @Test
    @DisplayName("a 25% pulse keeps its duty tone and loses its jump")
    fun pulseKeepsItsShape() {
        val values = period(500f) { phase, perStep ->
            bandLimitedPulse(phase, perStep, duty = 0.25f, high = 0.92f, low = -0.42f)
        }
        assertTrue(widestJump(values) < 1.0f, "the pulse edge is a jump, not a step")
        // Its mean is the duty ratio of the two levels: the correction only touches edges.
        val expected = 0.25f * 0.92f + 0.75f * -0.42f
        assertEquals(expected, values.average().toFloat(), 0.05f, "a 25% pulse stays 25% bright")
    }

    @Test
    @DisplayName("the highest note of the soundtrack is still corrected, not aliased")
    fun topOfTheRiff() {
        // D6 is the leap the Megalovania riff lands on; near Nyquist a naive square would
        // put more energy above the audible band than inside it.
        val perStep = 1174.66f / sampleRate
        val atEdge = bandLimitedPulse(0f, perStep, duty = 0.5f, high = high, low = low)
        assertEquals(0f, atEdge, 1e-3f, "even the top of the riff passes through its midpoint")
    }
}
