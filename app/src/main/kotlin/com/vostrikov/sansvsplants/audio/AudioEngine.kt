package com.vostrikov.sansvsplants.audio

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.AudioDevice
import com.badlogic.gdx.math.MathUtils
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/**
 * A small software synthesiser that streams the entire soundtrack and every
 * sound effect. The project ships no audio files: music comes from the patterns
 * in [MusicLibrary] (Megalovania plus the original cues around it) and effects
 * are shaped from oscillators and noise. Streaming gives two things a game like
 * this needs — the "last breath" theme can cut in on the exact frame the hit
 * lands, and there is zero loading time.
 *
 * Everything about the sound is aimed at the same goal: not to sound like a
 * computer. Four things make a synthesised note read as machine-made, and this
 * engine does the opposite of each.
 *
 *  - **Spectrum.** A square wave is all odd harmonics at `1/n`, which is a buzz. Each
 *    [Timbre] here is a tilted harmonic profile, built into a table that holds nothing
 *    above what the sample rate can carry (see [buildWaveTable]).
 *  - **Brightness over time.** A real note is brightest the moment it is struck and
 *    darkens as it dies, because the energy that leaves first is the high end. Every voice
 *    therefore runs through a resonant lowpass whose cutoff falls from `filterOpen` to
 *    `filterClose` on its own clock, not a static one.
 *  - **Regularity.** A machine puts every note on the grid at the same level and the same
 *    intonation. `humanize` spreads all three, and drums get accents and ghost notes.
 *  - **Dryness.** Nothing in the world stops vibrating the instant its envelope does, and
 *    nothing sits in an anechoic box. There is a delay bus, a room (see [Reverb]), and the
 *    vibrato of a held note arrives a tenth of a second late, the way it does on a string.
 *
 * Threading: one dedicated audio thread owns the sequencer and the voice pool.
 * The render thread only appends commands to a concurrent queue, so nothing is
 * ever locked while samples are produced.
 *
 * Signal chain, in the order a block is built:
 *   1. [renderMusic] schedules the notes of the cue with their human spread, scaled by
 *      its level;
 *   2. [renderVoices] mixes every voice: table or partials, the filter envelope, the
 *      amplitude envelope, pan, and the two sends;
 *   3. [applyEcho] folds in the delay bus, damped on each repeat;
 *   4. [applyReverb] folds in the room, fed by the sends of step 2;
 *   5. [applyDuck] pulls the whole block down for a beat after a hit;
 *   6. [shapeBlock] trims the bus, blocks its DC and saturates the peaks, so a
 *      busy frame gets compressed rather than chopped into clicks.
 */
class AudioEngine {

    /**
     * What the soundtrack plays. [BATTLE] is Megalovania and [FINALE] the cue of a duel with a
     * king: the fight owns one of the two, and which one it owns is decided by whether a plant
     * still stands on the board - see `BattleScreen.fightTrack`. [LAST_BREATH] is the same riff
     * taken apart, and the rest are the menu and the two endings.
     */
    enum class Track { NONE, TITLE, BATTLE, FINALE, LAST_BREATH, GAME_OVER, VICTORY }

    /** One-shot sounds; each is expanded into voices in [playEffect]. */
    enum class Sfx {
        BONE_SWING, BONE_THROW, BONE_CATCH, BONE_HIT, BONE_HIT_CRIT, BLASTER_SUMMON, BLASTER_FIRE,
        MODE_ENTER, MODE_EXIT, ENEMY_HURT, ENEMY_DIE, BULLET_DESTROY, PLAYER_HURT,
        LAST_BREATH_STING, DEATH, WAVE_CLEAR, UI_ARPEGGIO, UI_MOVE, UI_SELECT, UI_BACK,
        HEARTBEAT, HEARTBEAT_ECHO, VINE_SWEEP, HEART_DROP, HEAL,
    }

    private val sampleRate = 44100
    private val blockSize = 512
    private val secondsPerBlock = blockSize.toFloat() / sampleRate

    private var device: AudioDevice? = null
    private var thread: Thread? = null

    @Volatile
    var musicVolume = 1f

    @Volatile
    var sfxVolume = 1f

    @Volatile
    private var running = false

    @Volatile
    private var requestedTrack = Track.NONE

    private val pendingEffects = java.util.concurrent.ConcurrentLinkedQueue<DeferredEffect>()

    /** Time-ordered one-shots so arpeggios and heartbeats can be staggered. */
    private class DeferredEffect(val sfx: Sfx, val variation: Float, var delay: Float)

    /**
     * 48 rather than 32: every voice the pool cannot give away has to be stolen, and a
     * stolen voice is a note cut off mid-cycle — one click per steal, which is what the
     * mix used to sound like.
     */
    private val voicePool = Array(48) { Voice() }
    private val block = FloatArray(blockSize * 2)

    // Echo bus: a mono delay line folded into both channels.
    private val echoBuffer = FloatArray(sampleRate)
    private var echoWrite = 0
    private val echoDelaySamples = (sampleRate * 0.215f).toInt()
    private val echoFeedback = 0.28f
    private val echoMix = 0.36f

    /** State of the one-pole that darkens the repeats (see [applyEcho]). */
    private var echoState = 0f

    /**
     * The room. Filled per block by the voices' own sends, so a part that wants no space
     * gets none instead of a share of the master.
     */
    private val reverb = Reverb(sampleRate, rt60Seconds = 0.8f, damping = 0.45f)
    private val reverbIn = FloatArray(blockSize)

    // DC blocker state of the master stage (see [shapeBlock]).
    private var dcPrevIn = 0f
    private var dcPrevOut = 0f

    private var noiseState = 0x2545F491.toInt()
    private var elapsed = 0f
    private var duckAmount = 0f

    /**
     * One cycle of a timbre at one pitch, reused: the notes of a cue come from a fixed
     * transcription, so after the first pass every table this map holds is a hit, and
     * building one costs a few tens of thousands of adds.
     */
    private val tableCache = HashMap<Int, FloatArray>()

    private var parsedTitle: ParsedTrack? = null
    private var parsedBattle: ParsedTrack? = null
    private var parsedFinale: ParsedTrack? = null
    private var parsedLastBreath: ParsedTrack? = null
    private var parsedGameOver: ParsedTrack? = null
    private var parsedVictory: ParsedTrack? = null

    // Sequencer state, touched by the audio thread only.
    private var sequence: ParsedTrack? = null
    private var pendingSequence: ParsedTrack? = null
    private var stepFloat = 0f
    private var lastStep = -1
    private var musicGain = 0f
    private var musicTarget = 0f

    /**
     * Creates the audio device. Call it from the GL thread (libGDX requirement);
     * any failure degrades to silence instead of crashing the game.
     */
    fun start() {
        try {
            prepareTracks()
            // Stereo is not decoration: the whole mixer writes interleaved pairs
            // (block[i * 2], block[i * 2 + 1]) and the block clock assumes 512 frames.
            // A mono device would play every buffer twice as fast and smear the pan.
            device = Gdx.audio.newAudioDevice(sampleRate, true)
            running = true
            thread = Thread(::audioLoop, "sans-audio").apply {
                isDaemon = true
                // An audio thread that loses the CPU starves the device, and an underrun
                // sounds exactly like the crackle the mix was blamed for.
                priority = Thread.MAX_PRIORITY
                start()
            }
        } catch (t: Throwable) {
            Gdx.app?.log(TAG, "audio unavailable: ${t.message}")
            running = false
        }
    }

    private fun prepareTracks() {
        parsedTitle = MusicLibrary.TITLE.parse()
        parsedBattle = MusicLibrary.MEGALOVANIA.parse()
        parsedFinale = MusicLibrary.FINALE.parse()
        parsedLastBreath = MusicLibrary.LAST_BREATH.parse()
        parsedGameOver = MusicLibrary.GAME_OVER.parse()
        parsedVictory = MusicLibrary.VICTORY.parse()
    }

    fun stop() {
        running = false
        try {
            thread?.join(500)
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        thread = null
        device?.runCatching { dispose() }
        device = null
    }

    fun isAvailable(): Boolean = device != null && running

    fun currentTrack(): Track = requestedTrack

    fun playTrack(track: Track) {
        if (track == requestedTrack) return
        requestedTrack = track
        pendingSequence = when (track) {
            Track.TITLE -> parsedTitle
            Track.BATTLE -> parsedBattle
            Track.FINALE -> parsedFinale
            Track.LAST_BREATH -> parsedLastBreath
            Track.GAME_OVER -> parsedGameOver
            Track.VICTORY -> parsedVictory
            Track.NONE -> null
        }
        pendingSwitch = true
    }

    fun stopMusic() = playTrack(Track.NONE)

    @Volatile
    private var pendingSwitch = false

    fun playSfx(sfx: Sfx, variation: Float = 1f) {
        if (!running) return
        pendingEffects.add(DeferredEffect(sfx, variation.coerceIn(0.6f, 1.7f), 0f))
    }

    /** Lowers the music for a moment; used on death and on the last breath. */
    fun duckMusic(amount: Float) {
        duckAmount = amount.coerceIn(0f, 1f)
    }

    // ---------------------------------------------------------------------
    // Audio thread
    // ---------------------------------------------------------------------

    private fun audioLoop() {
        val output = device ?: return
        while (running) {
            drainCommands()
            renderBlock()
            try {
                output.writeSamples(block, 0, block.size)
            } catch (t: Throwable) {
                Gdx.app?.log(TAG, "write failed: ${t.message}")
                running = false
            }
        }
    }

    /**
     * One block of the whole chain: everything that runs eighty-five times a second, with
     * the sound card left out.
     *
     * Split out of the loop so the mix can be rendered and measured on a build machine, where
     * there is nothing to listen to — peak level, how much of the energy is in the fizz band,
     * whether a cue is audible at all. See the offline probe in the tests.
     */
    internal fun renderBlock() {
        java.util.Arrays.fill(block, 0f)
        java.util.Arrays.fill(reverbIn, 0f)
        elapsed += secondsPerBlock
        renderMusic()
        renderVoices()
        applyEcho()
        applyReverb()
        applyDuck()
        shapeBlock()
    }

    /** Prepares the engine for [renderBlock] without a device, for the same probe. */
    internal fun renderOffline(track: Track) {
        prepareTracks()
        playTrack(track)
        drainCommands()
    }

    /** The interleaved stereo frames [renderBlock] last produced. */
    internal fun lastBlock(): FloatArray = block

    private fun drainCommands() {
        if (pendingSwitch) {
            pendingSwitch = false
            sequence = pendingSequence
            stepFloat = 0f
            lastStep = -1
            musicTarget = if (sequence == null) 0f else 1f
            musicGain = 0f
            reverb.reset()
        }
        while (true) {
            val effect = pendingEffects.poll() ?: break
            if (effect.delay > 0f) {
                // Re-queue the same object with a shortened delay; the loop runs ~85
                // times/s so this is precise enough for musical staggering, and it keeps
                // the audio thread free of the garbage a fresh object per block would add.
                effect.delay -= secondsPerBlock
                pendingEffects.add(effect)
            } else {
                playEffect(effect.sfx, effect.variation)
            }
        }
    }

    private fun renderMusic() {
        val track = sequence ?: run {
            musicGain += (0f - musicGain) * FADE_RATE
            return
        }
        musicGain += (musicTarget - musicGain) * FADE_RATE
        // The per-track level is what makes the last breath land harder than the fight:
        // without it every cue would play at the same loudness whatever it declares.
        val level = track.level
        stepFloat += secondsPerBlock / track.stepSeconds
        if (stepFloat >= track.steps) {
            stepFloat -= track.steps
            lastStep = -1
        }
        val step = floor(stepFloat).toInt()
        if (step == lastStep) return
        lastStep = step

        for (part in track.parts) {
            for (event in part.events) {
                if (event.step != step) continue
                // The three ways a player is not a clock: the note arrives a hair late, at
                // a hair different level, and stopped a hair off pitch. None of them is
                // audible on its own; together they are the difference between a sequencer
                // and a performance.
                val spread = part.humanize
                val velocity = if (spread > 0f) 1f - spread * 0.16f + MathUtils.random(0f, spread * 0.32f) else 1f
                val late = if (spread > 0f) MathUtils.random(0f, spread * 0.009f) else 0f
                val cents = if (spread > 0f) MathUtils.random(-spread * 7f, spread * 7f) else 0f
                val freq = event.freq * 2f.pow(cents / 1200f)
                spawnVoice(
                    music = true,
                    timbre = part.timbre,
                    freq = freq,
                    freqEnd = event.freq,
                    duration = event.duration,
                    gain = event.gain * velocity * musicGain * level,
                    pan = part.pan + if (spread > 0f) MathUtils.random(-0.04f, 0.04f) else 0f,
                    echo = part.echo,
                    reverb = part.reverb,
                    attack = part.attack,
                    release = part.release,
                    vibrato = part.vibrato,
                    vibRate = part.vibRate,
                    vibDelay = part.vibDelay,
                    detune = part.detune,
                    fcOpen = part.filterOpen,
                    fcClose = part.filterClose,
                    fcDecay = part.filterDecay,
                    resonance = part.resonance,
                    breath = part.breath,
                    decay = part.decay,
                    preDelay = late,
                    bend = 1f,
                )
            }
        }
        for (hit in track.kicks) if (hit.step == step) drumKick(hit, 0.22f * musicGain * level)
        for (hit in track.snares) if (hit.step == step) drumSnare(hit, 0.115f * musicGain * level)
        for (hit in track.hats) if (hit.step == step) drumHat(hit, 0.05f * musicGain * level)
    }

    private fun renderVoices() {
        val dt = 1f / sampleRate
        for (v in voicePool) {
            if (!v.active) continue
            renderVoice(v, dt)
        }
    }

    private fun renderVoice(v: Voice, dt: Float) {
        val total = v.dur + v.release
        // The cutoff is recomputed once per block, not once per sample: the envelope that
        // moves it takes a tenth of a second, and 11.6 ms is far below what the ear can
        // follow in a filter sweep.
        updateFilter(v)
        var index = 0
        while (index < blockSize) {
            if (v.preDelay > 0f) {
                v.preDelay -= dt
                index++
                continue
            }
            v.age += dt
            if (v.age >= total) {
                v.active = false
                return
            }
            advanceEnvelope(v)
            val t = (v.age / total).coerceIn(0f, 1f)
            val bend = if (v.bendExponent == 1f) t else t.pow(v.bendExponent)
            var freq = (v.freq + (v.freqEnd - v.freq) * bend).coerceAtLeast(1f)
            if (v.vibrato > 0f) {
                v.vibPhase += v.vibRate * dt
                if (v.vibPhase >= 1f) v.vibPhase -= floor(v.vibPhase)
                // A held note starts straight and starts wobbling about a tenth of a second
                // later; from the first millisecond the wobble is a tremolo, and a tremolo on
                // a lead is one more thing that sounds like a synth.
                val onset = ((v.age - v.vibDelay) / VIBRATO_RAMP).coerceIn(0f, 1f)
                if (onset > 0f) freq *= 1f + v.vibrato * onset * Sines.at(v.vibPhase)
            }
            v.phase += freq * dt
            if (v.phase >= 1f) v.phase -= floor(v.phase)

            val mixed = source(v, freq, dt) * (1f - v.noiseMix) + whiteNoise() * v.noiseMix
            val sample = filterSample(v, mixed) * envelope(v) * v.gain *
                if (v.isMusic) musicVolume else sfxVolume

            val left = if (v.pan <= 0f) sample else sample * (1f - v.pan)
            val right = if (v.pan >= 0f) sample else sample * (1f - v.pan)
            block[index * 2] += left
            block[index * 2 + 1] += right
            if (v.echo > 0f) {
                // One slot per sample. Every sample of the block used to land in the same
                // bin, so the echo bus fired a single sum-of-512 impulse each block: a
                // hard-clipped click on top of everything else.
                var slot = echoWrite + index
                if (slot >= echoBuffer.size) slot -= echoBuffer.size
                echoBuffer[slot] += sample * v.echo
            }
            if (v.reverb > 0f) reverbIn[index] += sample * v.reverb
            index++
        }
    }

    /**
     * What the voice actually generates: a band-limited table, a set of ringing partials,
     * or one of the plain waves the effects still ask for.
     */
    private fun source(v: Voice, freq: Float, dt: Float): Float {
        val set = v.partials
        if (set != null) return partialSample(v, set)
        val table = v.table
        if (table != null) {
            var out = readWaveTable(table, v.phase)
            if (v.detune > 0f) {
                // The same wave a few cents apart: two of anything in unison is never quite
                // in unison, and the small beating that follows is what fills a stereo field
                // without any panning at all.
                v.phase2 += freq * 2f.pow(v.detune / 1200f) * dt
                if (v.phase2 >= 1f) v.phase2 -= floor(v.phase2)
                out = (out + readWaveTable(table, v.phase2)) * 0.5f
            }
            return out
        }
        return oscillate(v, freq / sampleRate)
    }

    /** A struck body: every partial decays at its own rate, which is what metal and bone do. */
    private fun partialSample(v: Voice, set: PartialSet): Float {
        val levels = v.partialLevels ?: return 0f
        val factors = v.partialFactors ?: return 0f
        var sum = 0f
        for (i in set.ratios.indices) {
            levels[i] *= factors[i]
            sum += levels[i] * Sines.at(v.phase * set.ratios[i])
        }
        return sum / set.ampSum
    }

    /**
     * The filter envelope, refreshed at block rate.
     *
     * A voice with no open cutoff keeps the old one-pole: the effects that were written
     * before there was a filter envelope still sound the way they were tuned to.
     */
    private fun updateFilter(v: Voice) {
        if (v.fcOpen <= 0f) {
            v.svfF = 0f
            return
        }
        val fc = if (v.fcDecay > 0f) {
            v.fcClose + (v.fcOpen - v.fcClose) * exp(-v.age / v.fcDecay)
        } else {
            v.fcOpen
        }.toFloat()
        // Chamberlin's state variable filter only stays stable below a sixth of the rate.
        val hz = fc.coerceIn(80f, MAX_FILTER_HZ)
        v.svfF = 2f * sin(3.1415927f * hz / sampleRate)
        val q = 0.707f + v.resonance * 5f
        v.svfDamp = (1f / q).coerceAtLeast(v.svfF * 0.5f + 0.04f)
    }

    private fun filterSample(v: Voice, input: Float): Float {
        if (v.svfF <= 0f) {
            v.state += (input - v.state) * v.filter
            return v.state
        }
        val high = input - v.svfLow - v.svfDamp * v.svfBand
        v.svfBand += v.svfF * high
        v.svfLow += v.svfF * v.svfBand
        return if (v.bandpass) v.svfBand else v.svfLow
    }

    /**
     * The amplitude of a voice: a smooth attack, an exponential body and an exponential
     * release.
     *
     * Straight lines were the second thing that made every note sound digital. A plucked,
     * struck or blown body loses its loudness on a curve — fast at first, then slowly — and
     * an attack that starts and ends with a corner is a click waiting to be heard. Both
     * edges here are curves: a smoothstep in, an exponential out, meeting without a step.
     *
     * A read, not a clock: the two curves move on [advanceEnvelope], so that asking a voice
     * how loud it is — which [freeVoice] does when it has to steal one — cannot change it.
     */
    private fun envelope(v: Voice): Float {
        if (v.age < v.attack) {
            val x = if (v.attack <= 0f) 1f else v.age / v.attack
            return x * x * (3f - 2f * x)
        }
        val body = v.sustain + v.body
        if (v.age <= v.dur) return body
        return body * (1f - (1f - v.relRemain) * v.releaseTrim)
    }

    /**
     * One sample of the two exponential curves.
     *
     * An exponential measured at a fixed rate is a geometric progression, so each voice
     * carries its own ratio: multiplying by it draws the same curve that two calls to exp()
     * per sample per voice used to draw, and exp() was the largest single cost on the audio
     * thread. [Voice.body] stops moving once the note ends — that is the level the release
     * fades from.
     */
    private fun advanceEnvelope(v: Voice) {
        if (v.age < v.attack) return
        if (v.age <= v.dur) {
            v.body *= v.bodyMul
            return
        }
        v.relRemain *= v.relMul
    }

    /**
     * The wave of a voice, band-limited where it matters. [step] is the phase advance per
     * sample (freq / sampleRate), which is exactly the width of the correction window.
     */
    private fun oscillate(v: Voice, step: Float): Float {
        val p = v.phase
        return when (v.wave) {
            Wave.SQUARE -> bandLimitedPulse(p, step, duty = 0.5f, high = 0.85f, low = -0.85f)
            Wave.PULSE25 -> bandLimitedPulse(p, step, duty = 0.25f, high = 0.92f, low = -0.42f)
            Wave.TRI -> 4f * abs(p - 0.5f) - 1f
            Wave.SAW -> bandLimitedSaw(p, step)
            Wave.SINE -> Sines.at(p)
            Wave.NOISE -> whiteNoise()
        }
    }

    private fun whiteNoise(): Float {
        var x = noiseState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        noiseState = x
        return (x / 2147483648.0f)
    }

    private fun applyEcho() {
        var read = echoWrite - echoDelaySamples
        if (read < 0) read += echoBuffer.size
        for (i in 0 until blockSize) {
            val raw = echoBuffer[read]
            echoBuffer[read] = 0f
            // A one-pole inside the feedback loop: each repeat loses its top end, so the
            // tail reads as a room instead of as hiss on top of the note.
            echoState += (raw - echoState) * ECHO_DAMP
            val echoed = echoState
            if (echoed != 0f) {
                block[i * 2] += echoed * echoMix
                block[i * 2 + 1] += echoed * echoMix * 0.72f
                echoBuffer[echoWrite] += echoed * echoFeedback
            }
            echoWrite = if (echoWrite + 1 >= echoBuffer.size) 0 else echoWrite + 1
            read = if (read + 1 >= echoBuffer.size) 0 else read + 1
        }
    }

    /**
     * The room, folded in from what each voice asked for. Stereo because the two ears get
     * different comb lengths: a mono tail would put every note back in the middle of the
     * field it just left.
     */
    private fun applyReverb() {
        for (i in 0 until blockSize) {
            // The room keeps ringing after the last send goes silent, so it is stepped
            // whether or not there is anything new in it — that tail is the whole point.
            reverb.step(reverbIn[i] * REVERB_SEND)
            val roomLeft = reverb.left
            val roomRight = reverb.right
            if (roomLeft != 0f || roomRight != 0f) {
                block[i * 2] += roomLeft * REVERB_MIX
                block[i * 2 + 1] += roomRight * REVERB_MIX
            }
        }
    }

    private fun applyDuck() {
        if (duckAmount <= 0f) return
        duckAmount = (duckAmount - 0.012f).coerceAtLeast(0f)
        val factor = 1f - duckAmount * 0.6f
        for (i in block.indices) block[i] *= factor
    }

    /**
     * Master stage. A hard clamp turns any overloaded frame into a square edge — broadband
     * crackle exactly on the beats — so the block is saturated instead: linear below the
     * knee, and above it a curve that approaches ±1 without ever reaching it.
     */
    private fun shapeBlock() {
        for (i in block.indices) {
            val raw = block[i] * MASTER_GAIN
            // The 25% pulse carries a constant offset; a DC blocker keeps it from eating
            // the headroom the transients need.
            val ac = raw - dcPrevIn + DC_POLE * dcPrevOut
            dcPrevIn = raw
            dcPrevOut = ac
            val magnitude = abs(ac)
            block[i] = if (magnitude <= CLIP_KNEE) {
                ac
            } else {
                val over = magnitude - CLIP_KNEE
                val span = 1f - CLIP_KNEE
                val shaped = CLIP_KNEE + span * over / (over + span)
                if (ac < 0f) -shaped else shaped
            }
        }
    }

    // ---------------------------------------------------------------------
    // Voice allocation
    // ---------------------------------------------------------------------

    private fun freeVoice(): Voice {
        for (v in voicePool) if (!v.active) return v
        // Nothing is free. A stolen voice is restarted instantly, so it stops without a
        // fade and clicks: take whichever is quietest at this very moment, not whichever
        // is oldest, because the click is proportional to the level being cut.
        var victim = voicePool[0]
        var quietest = Float.MAX_VALUE
        for (v in voicePool) {
            val level = envelope(v) * v.gain
            if (level < quietest) {
                quietest = level
                victim = v
            }
        }
        return victim
    }

    /**
     * The one cycle of [timbre] at this pitch, from the cache or built now.
     *
     * Keyed by the nearest semitone rather than the exact hertz: the transcription is in
     * tune, so a cue asks for a few dozen tables in its first pass and for none after it,
     * while the detune and the vibrato still move the pitch freely between the reads.
     *
     * Callers hand it the top of a sweep, not its start: a table holds a fixed number of
     * harmonics, so one built for the low end of a rising note would start aliasing the
     * moment the pitch climbs past the pitch it was cut for.
     */
    private fun tableFor(timbre: Timbre, freq: Float): FloatArray {
        val semitone = (69 + 12 * ln(freq / 440f) / ln(2f)).toInt()
        val key = timbre.ordinal * 256 + semitone
        val cached = tableCache[key]
        if (cached != null) return cached
        // 512 and not a token cap: seven timbres across the roughly fifty semitones a cue
        // uses is about three hundred and fifty keys, and a cache that clears itself halfway
        // through a song rebuilds forty-eight-harmonic tables on the audio thread.
        if (tableCache.size > 512) tableCache.clear()
        val built = buildWaveTable(timbre, freq, sampleRate)
        tableCache[key] = built
        return built
    }

    @Suppress("LongParameterList")
    private fun spawnVoice(
        music: Boolean = false,
        timbre: Timbre? = null,
        wave: Wave = Wave.SINE,
        partials: PartialSet? = null,
        freq: Float,
        freqEnd: Float = freq,
        duration: Float,
        gain: Float,
        pan: Float = 0f,
        echo: Float = 0f,
        reverb: Float = 0f,
        attack: Float = 0.004f,
        release: Float = 0.07f,
        vibrato: Float = 0f,
        vibRate: Float = 5.4f,
        vibDelay: Float = 0.14f,
        detune: Float = 0f,
        bend: Float = 1f,
        fcOpen: Float = 0f,
        fcClose: Float = 0f,
        fcDecay: Float = 0.12f,
        resonance: Float = 0.3f,
        bandpass: Boolean = false,
        noiseMix: Float = 0f,
        breath: Float = 0f,
        decay: Float = 0f,
        sustain: Float = -1f,
        preDelay: Float = 0f,
        filter: Float = 0.55f,
    ) {
        if (gain <= 0.0005f) return
        val v = freeVoice()
        v.isMusic = music
        v.active = true
        v.wave = wave
        v.partials = partials
        v.table = if (partials == null && timbre != null) tableFor(timbre, maxOf(freq, freqEnd)) else null
        v.freq = freq
        v.freqEnd = freqEnd
        v.phase = MathUtils.random(0f, 1f)
        v.phase2 = MathUtils.random(0f, 1f)
        v.vibPhase = 0f
        v.age = 0f
        v.preDelay = preDelay
        v.dur = duration.coerceAtLeast(0.02f)
        v.gain = gain
        v.pan = pan
        v.echo = echo
        v.reverb = reverb
        // A note starts at a random phase, so its first sample is not zero: an attack
        // measured in samples would turn that jump into a click. Eight milliseconds is
        // too short to hear as softness and long enough to hide the step.
        v.attack = attack.coerceAtLeast(if (music) MUSIC_MIN_ATTACK else 0.001f)
        v.release = release.coerceAtLeast(0.01f)
        v.releaseCurve = RELEASE_CURVE
        v.releaseTrim = 1f / (1f - exp(-RELEASE_CURVE))
        val (timbreSustain, timbreDecay) = timbre?.let { timbreEnvelope(it) } ?: (0.3f to 3f)
        v.sustain = if (sustain >= 0f) sustain else timbreSustain
        v.decay = if (decay > 0f) decay else timbreDecay
        v.body = 1f - v.sustain
        v.bodyMul = exp(-v.decay / sampleRate)
        v.relRemain = 1f
        v.relMul = exp(-v.releaseCurve / sampleRate)
        v.noiseMix = (noiseMix + breath).coerceIn(0f, 0.85f)
        v.vibrato = vibrato
        v.vibRate = vibRate
        v.vibDelay = vibDelay
        v.detune = detune
        v.bendExponent = bend
        v.filter = filter
        v.fcOpen = fcOpen
        v.fcClose = fcClose
        v.fcDecay = fcDecay
        v.resonance = resonance
        v.bandpass = bandpass
        v.state = 0f
        v.svfLow = 0f
        v.svfBand = 0f
        v.svfF = 0f
        if (partials != null) {
            // Each partial of a struck body starts at its own level and dies at its own
            // rate, as a multiplier applied once per sample: no exponent calls in the loop.
            val levels = v.partialLevels
                ?.takeIf { it.size == partials.ratios.size }
                ?: FloatArray(partials.ratios.size).also { v.partialLevels = it }
            val factors = v.partialFactors
                ?.takeIf { it.size == partials.ratios.size }
                ?: FloatArray(partials.ratios.size).also { v.partialFactors = it }
            val rate = PARTIAL_DECAY / v.dur
            for (i in partials.ratios.indices) {
                levels[i] = partials.amps[i]
                factors[i] = exp(-rate * partials.decays[i] / sampleRate)
            }
        } else {
            v.partialLevels = null
            v.partialFactors = null
        }
    }

    /**
     * Air dragged through a band that moves.
     *
     * Whooshes, rustles and the body of a strike are not a tone: they are noise with a
     * centre frequency, and the centre is what carries the gesture - up for a swing, down
     * for something landing. A raw noise burst with no band at all is the hiss that made
     * the old effects read as a dropped connection rather than as an event.
     */
    private fun air(
        level: Float,
        fromKhz: Float,
        toKhz: Float,
        duration: Float = 0.1f,
        release: Float = 0.06f,
        q: Float = 0.5f,
        attack: Float = 0.006f,
        pan: Float = MathUtils.random(-0.2f, 0.2f),
        echo: Float = 0f,
        reverb: Float = 0f,
        preDelay: Float = 0f,
        music: Boolean = false,
    ) = spawnVoice(
        music = music, wave = Wave.NOISE, noiseMix = 1f,
        freq = 1000f, freqEnd = 1000f, duration = duration, gain = level,
        attack = attack, release = release, pan = pan, echo = echo, reverb = reverb,
        fcOpen = fromKhz * 1000f, fcClose = toKhz * 1000f,
        fcDecay = (duration + release) * 0.55f, resonance = q, bandpass = true,
        sustain = 0f, decay = 5f, preDelay = preDelay,
    )

    /** A struck body: the partials of the material itself, ringing down on their own clocks. */
    private fun bell(
        level: Float,
        hz: Float,
        endHz: Float = hz,
        set: PartialSet = PartialSet.BELL,
        duration: Float = 0.05f,
        release: Float = 0.4f,
        attack: Float = 0.002f,
        pan: Float = 0f,
        echo: Float = 0f,
        reverb: Float = 0.4f,
        preDelay: Float = 0f,
        music: Boolean = false,
    ) = spawnVoice(
        music = music, partials = set,
        freq = hz, freqEnd = endHz, duration = duration, gain = level,
        attack = attack, release = release, pan = pan, echo = echo, reverb = reverb,
        sustain = 0.9f, decay = 0.4f, preDelay = preDelay,
    )

    /** One drum head: the click of the beater, the note of the shell, the thud of the air. */
    private fun thump(level: Float, click: Float, pitch: Float = 1f, music: Boolean = false) {
        if (click > 0f) {
            air(click, 2.2f, 0.9f, duration = 0.006f, release = 0.004f, q = 0.3f, music = music)
        }
        // The pitch of a kick falls by nearly an octave in a sixth of a second, which is
        // what a tensioned head actually does; a fixed sine is a beep with extra steps.
        spawnVoice(
            music = music, wave = Wave.SINE,
            freq = 118f * pitch * MathUtils.random(0.99f, 1.01f), freqEnd = 42f * pitch,
            duration = 0.17f, gain = level, attack = 0.004f, release = 0.11f,
            bend = 2.4f, sustain = 0f, decay = 7f,
            fcOpen = 1400f, fcClose = 160f, fcDecay = 0.08f, resonance = 0.2f,
        )
        spawnVoice(
            music = music, wave = Wave.TRI, freq = 55f * pitch, freqEnd = 38f * pitch,
            duration = 0.06f, gain = level * 0.45f, attack = 0.003f, release = 0.05f,
            sustain = 0f, decay = 9f, fcOpen = 700f, fcClose = 120f, fcDecay = 0.05f,
        )
    }

    // The sequenced drums belong to the music: they follow the music volume, so muting the
    // soundtrack does not leave a beat behind. Each one takes its accent from the pattern,
    // because a drum machine that hits every note at the same level is the loudest clue
    // that nobody is playing.
    private fun drumKick(hit: DrumHit, level: Float) =
        thump(level * hit.level, click = 0.16f * level * hit.level, music = true)

    private fun drumSnare(hit: DrumHit, level: Float) {
        val accent = hit.level * level
        // The wires first: band-passed noise, bright and short, and it is the snare's note
        // as much as its hiss - a shell alone is a tom.
        air(accent, 2.4f, 1.3f, duration = 0.09f, release = 0.07f, q = 0.45f,
            echo = 0.06f, reverb = 0.2f, music = true)
        spawnVoice(
            music = true, wave = Wave.TRI, freq = 190f * MathUtils.random(0.97f, 1.03f), freqEnd = 165f,
            duration = 0.07f, gain = accent * 0.55f, attack = 0.003f, release = 0.05f,
            sustain = 0f, decay = 8f, fcOpen = 2600f, fcClose = 500f, fcDecay = 0.05f,
        )
        spawnVoice(
            music = true, wave = Wave.TRI, freq = 255f, freqEnd = 220f,
            duration = 0.055f, gain = accent * 0.4f, attack = 0.003f, release = 0.04f,
            sustain = 0f, decay = 10f, pan = 0.15f,
        )
    }

    private fun drumHat(hit: DrumHit, level: Float) {
        val ring = if (hit.open) 0.16f else 0.035f
        val tail = if (hit.open) 0.12f else 0.02f
        val accent = hit.level * level
        air(accent, 8.2f, 6.4f, duration = ring, release = tail, q = 0.35f,
            pan = MathUtils.random(-0.12f, 0.12f), reverb = 0.12f, music = true)
        // The alloy's own ping, barely above the hiss: without it a hat is a hiss.
        spawnVoice(
            music = true, wave = Wave.SINE, freq = 5100f, freqEnd = 5100f,
            duration = ring * 0.6f, gain = accent * 0.14f, attack = 0.002f, release = tail * 0.5f,
            sustain = 0f, decay = 12f, pan = 0.2f,
        )
    }

    // ---------------------------------------------------------------------
    // Sound effects
    // ---------------------------------------------------------------------

    private fun playEffect(sfx: Sfx, v: Float) {
        when (sfx) {
            Sfx.BONE_SWING -> {
                // The whoosh of a swing: air rising through the arc, over a low body so the
                // finisher (higher [v]) reads as heavier rather than only as higher.
                air(0.11f, 0.45f, 2.2f * v, duration = 0.11f, release = 0.07f, q = 0.5f,
                    echo = 0.06f, reverb = 0.16f)
                spawnVoice(
                    wave = Wave.TRI, freq = 240f * v, freqEnd = 420f * v, duration = 0.1f,
                    gain = 0.05f, release = 0.06f, sustain = 0f, decay = 6f,
                    fcOpen = 1200f, fcClose = 300f, fcDecay = 0.1f, echo = 0.08f,
                )
            }
            Sfx.BONE_THROW -> {
                air(0.09f, 1.6f, 0.5f, duration = 0.13f, release = 0.09f, q = 0.5f, reverb = 0.2f)
                bell(0.13f, 620f * v, 470f * v, set = PartialSet.CLANK, duration = 0.05f,
                    release = 0.1f, reverb = 0.3f, echo = 0.15f)
            }
            Sfx.BONE_CATCH -> {
                bell(0.2f, 760f * v, 690f * v, set = PartialSet.CLANK, duration = 0.045f,
                    release = 0.14f, reverb = 0.35f, echo = 0.12f)
                air(0.06f, 3.4f, 1.6f, duration = 0.03f, release = 0.02f, q = 0.4f)
            }
            Sfx.BONE_HIT -> {
                bell(0.24f, 235f * v, 175f * v, set = PartialSet.IMPACT, duration = 0.08f,
                    release = 0.12f, reverb = 0.25f, echo = 0.1f)
                air(0.1f, 1.3f, 0.4f, duration = 0.05f, release = 0.04f, q = 0.6f)
            }
            Sfx.BONE_HIT_CRIT -> {
                bell(0.2f, 300f * v, 210f * v, set = PartialSet.IMPACT, duration = 0.09f,
                    release = 0.16f, reverb = 0.3f)
                air(0.12f, 2.6f, 0.8f, duration = 0.07f, release = 0.06f, q = 0.55f,
                    echo = 0.15f, reverb = 0.3f)
                // The ring on top is what says "that one counted": a struck bell, not a beep.
                bell(0.1f, 1580f * v, 1500f * v, duration = 0.06f, release = 0.5f,
                    reverb = 0.5f, echo = 0.3f)
            }
            Sfx.BLASTER_SUMMON -> {
                // A charge that climbs and brightens, with the wobble arriving only near the
                // top - a siren held at one brightness is an alarm, this is a weapon.
                spawnVoice(
                    timbre = Timbre.LEAD, wave = Wave.SAW,
                    freq = 190f * v, freqEnd = 920f * v, duration = 0.42f,
                    gain = 0.13f, release = 0.12f, bend = 2.4f, sustain = 0.8f, decay = 0.8f,
                    vibrato = 0.012f, vibRate = 7f, vibDelay = 0.2f, detune = 9f,
                    fcOpen = 600f, fcClose = 3800f, fcDecay = 0.3f, resonance = 0.55f,
                    echo = 0.2f, reverb = 0.3f,
                )
                bell(0.05f, 1200f * v, duration = 0.08f, release = 0.4f, reverb = 0.5f,
                    preDelay = 0.3f)
            }
            Sfx.BLASTER_FIRE -> {
                air(0.16f, 4.5f, 0.7f, duration = 0.3f, release = 0.2f, q = 0.5f,
                    echo = 0.2f, reverb = 0.35f)
                spawnVoice(
                    wave = Wave.SINE, freq = 100f, freqEnd = 45f, duration = 0.32f,
                    gain = 0.26f, release = 0.16f, bend = 0.5f, sustain = 0f, decay = 4f,
                )
                spawnVoice(
                    wave = Wave.SAW, freq = 520f * v, freqEnd = 200f * v, duration = 0.26f,
                    gain = 0.1f, release = 0.14f, bend = 0.5f, sustain = 0f, decay = 5f,
                    fcOpen = 3200f, fcClose = 400f, fcDecay = 0.2f, reverb = 0.25f, echo = 0.15f,
                )
            }
            Sfx.MODE_ENTER -> {
                // A chord that arrives one note at a time rather than a sweep that beeps.
                val ratios = floatArrayOf(1f, 1.2f, 1.5f)
                ratios.forEachIndexed { index, ratio ->
                    bell(0.075f, 660f * ratio * v, duration = 0.05f, release = 0.4f,
                        reverb = 0.55f, echo = 0.3f, pan = (index - 1) * 0.25f,
                        preDelay = index * 0.045f)
                }
                spawnVoice(
                    timbre = Timbre.LEAD, wave = Wave.SAW,
                    freq = 200f * v, freqEnd = 600f * v, duration = 0.3f,
                    gain = 0.08f, release = 0.2f, bend = 2.2f, sustain = 0.5f, decay = 1.5f,
                    detune = 10f, fcOpen = 700f, fcClose = 2600f, fcDecay = 0.25f,
                    reverb = 0.4f,
                )
            }
            Sfx.MODE_EXIT -> {
                spawnVoice(
                    wave = Wave.TRI, freq = 600f * v, freqEnd = 160f * v, duration = 0.22f,
                    gain = 0.12f, release = 0.14f, bend = 0.5f, sustain = 0f, decay = 4f,
                    fcOpen = 2400f, fcClose = 400f, fcDecay = 0.2f, reverb = 0.3f, echo = 0.15f,
                )
                air(0.05f, 1.4f, 0.4f, duration = 0.1f, release = 0.08f)
            }
            Sfx.ENEMY_HURT -> {
                air(0.12f, 1.7f, 0.5f, duration = 0.07f, release = 0.05f, q = 0.6f)
                spawnVoice(
                    wave = Wave.TRI, freq = 480f * v, freqEnd = 200f * v, duration = 0.08f,
                    gain = 0.09f, release = 0.06f, sustain = 0f, decay = 8f,
                    fcOpen = 1800f, fcClose = 500f, fcDecay = 0.06f,
                )
            }
            Sfx.ENEMY_DIE -> {
                // Something tearing and then falling: air closing around a body that drops.
                air(0.16f, 1.5f, 0.28f, duration = 0.26f, release = 0.2f, q = 0.55f,
                    reverb = 0.35f, echo = 0.15f)
                spawnVoice(
                    wave = Wave.TRI, freq = 600f * v, freqEnd = 90f * v, duration = 0.28f,
                    gain = 0.11f, release = 0.18f, bend = 0.4f, sustain = 0f, decay = 4f,
                    fcOpen = 2200f, fcClose = 260f, fcDecay = 0.25f,
                )
                bell(0.12f, 150f, 120f, set = PartialSet.IMPACT, duration = 0.1f,
                    release = 0.15f, reverb = 0.25f)
            }
            Sfx.BULLET_DESTROY -> {
                bell(0.075f, 2100f * v, 1900f * v, set = PartialSet.CLANK, duration = 0.02f,
                    release = 0.07f, reverb = 0.3f)
                air(0.05f, 4.2f, 2f, duration = 0.03f, release = 0.02f)
            }
            Sfx.PLAYER_HURT -> {
                // A hit on the body is felt below the ears first, and the glass on top is
                // the heart cracking: the low thud and the high ring, not one saw sweep.
                bell(0.26f, 130f * v, 95f * v, set = PartialSet.IMPACT, duration = 0.14f,
                    release = 0.2f, reverb = 0.3f)
                air(0.14f, 2.8f, 0.6f, duration = 0.18f, release = 0.14f, q = 0.5f)
                bell(0.08f, 1750f * v, 1500f * v, set = PartialSet.SHATTER, duration = 0.1f,
                    release = 0.6f, reverb = 0.5f, pan = -0.2f, preDelay = 0.02f)
            }
            Sfx.LAST_BREATH_STING -> {
                // A minor triad swelling on strings with air around it: the moment the eye
                // ignites should feel like a room filling, not like three beeps starting.
                val ratios = floatArrayOf(1f, 1.1892f, 1.4983f)
                ratios.forEachIndexed { index, ratio ->
                    spawnVoice(
                        timbre = Timbre.LEAD, wave = Wave.SAW,
                        freq = 440f * ratio * v, freqEnd = 420f * ratio * v,
                        duration = 0.9f, gain = 0.085f, release = 0.7f,
                        pan = (index - 1) * 0.3f, echo = 0.25f, reverb = 0.5f,
                        detune = 9f, sustain = 0.55f, decay = 1.2f, attack = 0.06f,
                        vibrato = 0.005f, vibDelay = 0.3f,
                        fcOpen = 2200f, fcClose = 700f, fcDecay = 0.8f,
                    )
                }
                spawnVoice(
                    wave = Wave.SINE, freq = 90f, freqEnd = 45f, duration = 1.1f,
                    gain = 0.3f, release = 0.7f, sustain = 0.3f, decay = 1.5f,
                )
                bell(0.07f, 880f, duration = 0.08f, release = 1.2f, reverb = 0.6f,
                    preDelay = 0.05f)
                air(0.1f, 1.2f, 0.35f, duration = 0.5f, release = 0.4f, reverb = 0.4f)
            }
            Sfx.DEATH -> {
                air(0.3f, 3.2f, 0.4f, duration = 1.2f, release = 0.9f, q = 0.4f, reverb = 0.5f)
                spawnVoice(
                    timbre = Timbre.LEAD, wave = Wave.SAW,
                    freq = 500f * v, freqEnd = 70f * v, duration = 1.1f,
                    gain = 0.16f, release = 0.8f, bend = 0.45f, sustain = 0.25f, decay = 2f,
                    fcOpen = 2600f, fcClose = 200f, fcDecay = 0.9f,
                    echo = 0.25f, reverb = 0.45f,
                )
                // One low bell under all of it: the soul cracking is a struck thing.
                bell(0.12f, 110f, 105f, set = PartialSet.IMPACT, duration = 0.4f,
                    release = 1.6f, reverb = 0.6f)
                duckMusic(1f)
            }
            Sfx.WAVE_CLEAR -> {
                val ratios = floatArrayOf(1f, 1.2599f, 1.4983f, 2f)
                ratios.forEachIndexed { index, ratio ->
                    pendingEffects.add(
                        DeferredEffect(Sfx.UI_ARPEGGIO, ratio * v, index * 0.09f)
                    )
                }
            }
            Sfx.UI_ARPEGGIO -> {
                bell(0.085f, 660f * v, duration = 0.05f, release = 0.5f, reverb = 0.5f,
                    echo = 0.25f)
                if (v > 1.9f) {
                    bell(0.06f, 1320f, duration = 0.04f, release = 0.8f, reverb = 0.6f,
                        echo = 0.35f, pan = 0.2f)
                }
            }
            Sfx.UI_MOVE -> {
                // A tick, not a beep: short, closed, and quiet enough that scrolling a list
                // does not turn into an alarm.
                spawnVoice(
                    wave = Wave.TRI, freq = 420f, freqEnd = 400f, duration = 0.03f,
                    gain = 0.09f, release = 0.03f, attack = 0.008f,
                    sustain = 0f, decay = 12f, fcOpen = 2200f, fcClose = 900f, fcDecay = 0.02f,
                )
            }
            Sfx.UI_SELECT -> {
                bell(0.07f, 660f * v, duration = 0.04f, release = 0.3f, reverb = 0.45f, echo = 0.2f)
                bell(0.06f, 990f * v, duration = 0.04f, release = 0.45f, reverb = 0.5f,
                    echo = 0.25f, pan = 0.15f, preDelay = 0.06f)
            }
            Sfx.UI_BACK -> {
                bell(0.06f, 560f * v, 420f * v, duration = 0.05f, release = 0.25f, reverb = 0.35f)
                air(0.04f, 1.2f, 0.5f, duration = 0.05f, release = 0.05f)
            }
            Sfx.HEARTBEAT -> {
                // No click at all: a heartbeat is a fist against a chest, and the second
                // beat of the pair is always softer than the first.
                thump(0.3f, click = 0f, pitch = 1.05f)
                pendingEffects.add(DeferredEffect(Sfx.HEARTBEAT_ECHO, 1f, 0.19f))
            }
            Sfx.HEARTBEAT_ECHO -> thump(0.17f, click = 0f, pitch = 0.95f)
            Sfx.VINE_SWEEP -> {
                // Two layers of leaves, one close and one away, so the sweep has a width.
                air(0.13f, 2.4f, 0.9f, duration = 0.3f, release = 0.2f, q = 0.5f, reverb = 0.3f)
                air(0.07f, 0.9f, 0.3f, duration = 0.38f, release = 0.22f, q = 0.6f,
                    pan = -0.2f, reverb = 0.2f)
            }
            Sfx.HEART_DROP -> {
                // A small bell falling in pitch: something landed on the grass, and it is
                // quiet enough that a whole wave of them never turns into a chime storm.
                bell(0.075f, 1320f * v, 1150f * v, duration = 0.05f, release = 0.4f,
                    reverb = 0.5f, echo = 0.25f)
            }
            Sfx.HEAL -> {
                // Three bells rising a fifth apart, each later than the last, over a swell:
                // something being given back arrives gradually.
                bell(0.07f, 660f * v, duration = 0.04f, release = 0.4f, reverb = 0.55f, echo = 0.3f)
                bell(0.065f, 990f * v, duration = 0.04f, release = 0.5f, reverb = 0.6f,
                    echo = 0.3f, pan = 0.15f, preDelay = 0.09f)
                bell(0.055f, 1320f * v, duration = 0.04f, release = 0.7f, reverb = 0.65f,
                    echo = 0.35f, pan = -0.15f, preDelay = 0.18f)
                spawnVoice(
                    wave = Wave.SINE, freq = 110f * v, freqEnd = 220f * v, duration = 0.4f,
                    gain = 0.14f, release = 0.3f, bend = 1.6f, sustain = 0.35f, decay = 2f,
                    attack = 0.05f, reverb = 0.4f,
                )
            }
        }
    }

    companion object {
        private const val TAG = "SansAudio"

        /** Exponential approach per block: ~0.1 s to cover most of a change. */
        private const val FADE_RATE = 0.14f

        /** Shortest attack of a sequenced note, in seconds. */
        private const val MUSIC_MIN_ATTACK = 0.008f

        /** How long the vibrato of a note takes to reach its full width. */
        private const val VIBRATO_RAMP = 0.12f

        /** Steepness of the release tail; higher is a longer, softer stop. */
        private const val RELEASE_CURVE = 5f

        /** How far the partials of a struck body fall during one note. */
        private const val PARTIAL_DECAY = 5.5f

        /** Above this a Chamberlin filter is no longer stable at 44.1 kHz. */
        private const val MAX_FILTER_HZ = 7000f

        /** What one unit of send becomes on the way into the room. */
        private const val REVERB_SEND = 0.4f

        /** What comes back out of the room. */
        private const val REVERB_MIX = 0.85f

        /** Trim of the master bus; the soft knee below is what makes it safe. */
        private const val MASTER_GAIN = 1.05f

        /** Level up to which the output stays linear. */
        private const val CLIP_KNEE = 0.72f

        /** One-pole of the DC blocker: ~26 Hz at 44.1 kHz. */
        private const val DC_POLE = 0.997f

        /** Damping of the echo feedback: the repeats lose their top end as they fade. */
        private const val ECHO_DAMP = 0.42f
    }
}

// ---------------------------------------------------------------------------
// Band-limited oscillators
// ---------------------------------------------------------------------------

/**
 * PolyBLEP: the correction that turns a naive waveform's discontinuity into something a
 * digital signal can carry.
 *
 * A raw square or saw jumps an entire amplitude in a single sample. That step is infinite
 * harmonic content folded back over Nyquist, which is the metallic fizz every naive
 * chiptune synth has been blamed for. The fix is to add a copy of this curve at every edge:
 * it carries the same jump in the opposite direction, smoothed over the one sample that
 * straddles the edge, so the two cancel and the wave passes through its midpoint there
 * instead of leaping - exactly what an analogue output would do.
 *
 * [t] is the phase since the edge, in [0, 1); [step] is how far one sample moves that
 * phase. The curve drops from +1 to -1 across the wrap, so a jump of [jump] needs a
 * coefficient of `jump / 2` in front of it.
 */
internal fun polyBlep(t: Float, step: Float): Float {
    if (step <= 0f) return 0f
    // Past 0.4 of a period the two windows of one edge overlap and the correction starts
    // adding energy instead of removing it; that pitch is at Nyquist anyway.
    val w = step.coerceAtMost(0.4f)
    if (t < w) {
        val x = t / w
        return x + x - x * x - 1f
    }
    if (t > 1f - w) {
        val x = (t - 1f) / w
        return x + x + x * x + 1f
    }
    return 0f
}

/** Sawtooth: the ramp minus the jump of two it takes at the wrap. */
internal fun bandLimitedSaw(phase: Float, step: Float): Float =
    (2f * phase - 1f) - polyBlep(phase, step)

/**
 * Pulse of width [duty]: [high] until [duty], [low] after it, with both edges corrected.
 * A square is the same call with [duty] = 0.5.
 */
internal fun bandLimitedPulse(
    phase: Float,
    step: Float,
    duty: Float,
    high: Float,
    low: Float,
): Float {
    val halfJump = (high - low) * 0.5f
    var sinceFallingEdge = phase - duty
    if (sinceFallingEdge < 0f) sinceFallingEdge += 1f
    val naive = if (phase < duty) high else low
    return naive + halfJump * polyBlep(phase, step) - halfJump * polyBlep(sinceFallingEdge, step)
}

/** One oscillator + envelope instance in the mixing pool. */
private class Voice {
    var active = false
    var isMusic = true
    var wave = Wave.SQUARE

    /** Non-null for a sequenced note: the cycle the voice reads from. */
    var table: FloatArray? = null

    /** Non-null for a struck body: the partials ring instead of a cycle repeating. */
    var partials: PartialSet? = null
    var partialLevels: FloatArray? = null
    var partialFactors: FloatArray? = null

    var freq = 440f
    var freqEnd = 440f
    var phase = 0f
    var phase2 = 0f
    var vibPhase = 0f
    var age = 0f
    var preDelay = 0f
    var dur = 0.2f
    var gain = 0.2f
    var pan = 0f
    var echo = 0f
    var reverb = 0f
    var attack = 0.005f
    var release = 0.07f
    var releaseCurve = 5f
    var releaseTrim = 1f

    /** Level the note settles at, and how fast it gets there. */
    var sustain = 0.3f
    var decay = 3f

    /** The envelope's two exponential curves, held as state so the loop never calls exp(). */
    var body = 0.7f
    var bodyMul = 0.9999f
    var relRemain = 1f
    var relMul = 0.9999f

    var noiseMix = 0f
    var vibrato = 0f
    var vibRate = 5.4f
    var vibDelay = 0.14f
    var detune = 0f
    var bendExponent = 1f

    /** The legacy one-pole, kept for the voices that ask for no filter envelope. */
    var filter = 0.6f
    var state = 0f

    var fcOpen = 0f
    var fcClose = 0f
    var fcDecay = 0.12f
    var resonance = 0.3f
    var bandpass = false
    var svfF = 0f
    var svfDamp = 0f
    var svfLow = 0f
    var svfBand = 0f
}
