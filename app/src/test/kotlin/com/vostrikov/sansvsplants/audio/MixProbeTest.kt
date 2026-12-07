package com.vostrikov.sansvsplants.audio

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The mix, rendered on the build machine and measured.
 *
 * Nobody can hear the game from a test runner, which is exactly why this file exists: the
 * questions the ear would answer — is anything clipping, is the whole thing a fizz, did a
 * second cue come out silent, are two passes of the same riff identical — all have numbers
 * attached to them. [AudioEngine.renderBlock] is the real block chain, device left out, so
 * what is measured here is what the phone will play.
 */
class MixProbeTest {

    private val rate = 44100

    /** Renders [seconds] of [track] down to a mono curve, the way the phone would hear it. */
    private fun render(track: AudioEngine.Track, seconds: Float): FloatArray {
        val engine = AudioEngine()
        engine.renderOffline(track)
        val blocks = (seconds * rate / 512).toInt()
        val out = FloatArray(blocks * 512)
        for (b in 0 until blocks) {
            engine.renderBlock()
            val block = engine.lastBlock()
            for (i in 0 until 512) out[b * 512 + i] = (block[i * 2] + block[i * 2 + 1]) * 0.5f
        }
        return out
    }

    private fun rms(samples: FloatArray): Double {
        var sum = 0.0
        for (value in samples) sum += value.toDouble() * value
        return sqrt(sum / samples.size)
    }

    private fun peak(samples: FloatArray): Float {
        var worst = 0f
        for (value in samples) worst = maxOf(worst, abs(value))
        return worst
    }

    /**
     * How much of the signal is top end.
     *
     * A second difference is a filter whose gain rises with the square of frequency, so this
     * ratio is a cheap stand-in for "energy above the mids": a wave that is all edge scores
     * near one, a wave that is mostly body scores near zero.
     */
    private fun fizz(samples: FloatArray): Double {
        var signal = 0.0
        var high = 0.0
        for (i in 2 until samples.size) {
            val x = samples[i].toDouble()
            val d = x - 2.0 * samples[i - 1] + samples[i - 2]
            signal += x * x
            high += d * d
        }
        return sqrt(high / signal)
    }

    @Test
    @DisplayName("every cue renders to something audible and nothing renders to garbage")
    fun cuesAreAlive() {
        for (track in AudioEngine.Track.entries) {
            if (track == AudioEngine.Track.NONE) continue
            val samples = render(track, 4f)
            val level = rms(samples)
            assertTrue(
                samples.all { it.isFinite() },
                "$track produced a non-finite sample; the voice model is unstable",
            )
            assertTrue(level > 0.02, "$track renders to almost nothing: rms $level")
            assertTrue(level < 0.6, "$track is printed on the ceiling: rms $level")
            assertTrue(peak(samples) < 1f, "$track reaches ${peak(samples)} at its peak")
        }
    }

    @Test
    @DisplayName("the soft knee is a safety net, not where the mix lives")
    fun noPumpingFromTheLimiter() {
        val samples = render(AudioEngine.Track.BATTLE, 8f)
        // shapeBlock() compresses above 0.72. Held there, the master gain rides every beat
        // and the whole soundtrack pumps, which is the other meaning of "sounds digital".
        val inKnee = samples.count { abs(it) > 0.72f } / samples.size
        assertTrue(inKnee < 0.02, "the bus sat in the knee for ${(inKnee * 100).toInt()} % of the fight")
    }

    @Test
    @DisplayName("the fight has the dynamic range of a performance, not of a limited buzz")
    fun crestFactorIsMusical() {
        val mix = render(AudioEngine.Track.BATTLE, 8f)
        // The reference is what the soundtrack used to be made of: a band-limited square at
        // the pitch of the riff, which is one flat level from beginning to end — its peak is
        // 1.41 times its own average. A cue that cannot be louder than itself cannot swell.
        val reference = FloatArray(mix.size)
        var phase = 0f
        val step = 587f / rate
        for (i in reference.indices) {
            phase += step
            if (phase >= 1f) phase -= 1f
            reference[i] = bandLimitedPulse(phase, step, duty = 0.5f, high = 0.85f, low = -0.85f)
        }
        val crest = peak(mix) / rms(mix)
        val squareCrest = peak(reference) / rms(reference)
        assertTrue(
            crest > squareCrest * 2.5,
            "the fight only swings ${crest.toInt()} times its own average, against a square's $squareCrest",
        )
        assertTrue(crest < 12.0, "a crest of $crest means most of the cue is silence between hits")
        // And the top band does not own the mix: a hiss scores ~2.5 here, this sits near a
        // single held note, which is what leaves room for the cymbals to read as colour.
        val share = fizz(mix)
        assertTrue(share < 0.5, "the mix is mostly edge: fizz ratio $share (white noise is 2.45)")
    }

    @Test
    @DisplayName("a repeated pass of the same cue is not a copy of the last one")
    fun thePerformanceVaries() {
        val first = render(AudioEngine.Track.BATTLE, 1f)
        val second = render(AudioEngine.Track.BATTLE, 1f)
        var identical = 0
        for (i in first.indices) if (first[i] == second[i]) identical++
        val share = identical / first.size
        // Two engines read the same transcription and the same clock, so the only thing that
        // may separate them is the spread: velocity, micro-timing, intonation, starting phase.
        assertTrue(share < 0.5f, "the two passes agree on ${(share * 100).toInt()} % of samples — nothing is humanised")
    }

    @Test
    @DisplayName("the mix never goes dead between the notes")
    fun theRoomHoldsTheGaps() {
        val samples = render(AudioEngine.Track.BATTLE, 8f)
        // Sixteenth notes at 120 bpm leave 125 ms of grid to fill, and a staccato lead leaves
        // more than that. A bus with a room around it goes quiet but never silent; a dry one
        // has holes, and a hole between every note is the third thing that says "computer".
        var run = 0
        var longest = 0
        for (i in rate..samples.size) {
            if (abs(samples[i - 1]) < 0.002f) {
                run++
                if (run > longest) longest = run
            } else {
                run = 0
            }
        }
        val ms = longest * 1000L / rate
        assertTrue(longest < rate / 20, "the fight went silent for ${ms} ms in the middle of a bar")
    }
}
