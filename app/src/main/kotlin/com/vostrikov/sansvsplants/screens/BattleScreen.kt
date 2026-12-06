package com.vostrikov.sansvsplants.screens

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.Color
import com.vostrikov.sansvsplants.SansGame
import com.vostrikov.sansvsplants.audio.AudioEngine
import com.vostrikov.sansvsplants.core.BattleEvent
import com.vostrikov.sansvsplants.core.BattleSim
import com.vostrikov.sansvsplants.core.BulletKind
import com.vostrikov.sansvsplants.core.CombatMode
import com.vostrikov.sansvsplants.core.RunState
import com.vostrikov.sansvsplants.core.SimEvent
import com.vostrikov.sansvsplants.core.WaveDirector
import com.vostrikov.sansvsplants.render.Art
import com.vostrikov.sansvsplants.render.BattleRenderer
import com.vostrikov.sansvsplants.render.Effects
import com.vostrikov.sansvsplants.render.ParticleField
import com.vostrikov.sansvsplants.render.Palette
import com.vostrikov.sansvsplants.render.PixelFont
import com.vostrikov.sansvsplants.ui.Hud
import com.vostrikov.sansvsplants.ui.TouchControls
import com.vostrikov.sansvsplants.ui.UiRect
import kotlin.math.abs
import kotlin.random.Random

/**
 * The fight itself: drives the simulation, turns its events into sound, particles
 * and screen feedback, and hosts the pause / death / victory overlays.
 *
 * Overlays live inside this screen instead of being separate screens on purpose:
 * the board stays visible behind them, and the run state never has to be copied.
 */
class BattleScreen(game: SansGame) : BaseScreen(game) {

    private enum class Phase { INTRO, PLAYING, PAUSED, DEAD, WON }

    private val renderer = BattleRenderer(atlas, font)
    private val field = ParticleField(340)
    private val controls = TouchControls()
    private val hud = Hud(atlas, font)
    private val sim = BattleSim(rng = Random(System.currentTimeMillis()))

    private var phase = Phase.INTRO
    private var phaseTimer = 1.15f
    private var overlayOpen = false
    private var recordRun = false
    private var submitted = false
    private var elapsed = 0f

    override fun show() {
        super.show()
        renderer.resize(viewWidth, viewHeight)
        controls.resize(viewWidth, viewHeight)
        hud.resize(viewWidth, viewHeight)
        sim.setViewport(viewWidth, viewHeight)
        hud.bestScore = progress.bestScore
        audio.playTrack(AudioEngine.Track.BATTLE)
        sim.start()
        phase = Phase.INTRO
        phaseTimer = 1.15f
        hud.toast("THE PLANTS ARE COMING", Palette.PETAL, duration = 1.6f, big = false)
    }

    override fun onResize() {
        renderer.resize(viewWidth, viewHeight)
        controls.resize(viewWidth, viewHeight)
        hud.resize(viewWidth, viewHeight)
        sim.setViewport(viewWidth, viewHeight)
        rebuildOverlayButtons()
    }

    // ---------------------------------------------------------------------
    // Frame
    // ---------------------------------------------------------------------

    override fun render(delta: Float) {
        val dt = delta.coerceAtMost(1f / 15f)
        elapsed += dt

        when (phase) {
            Phase.INTRO -> {
                phaseTimer -= dt
                if (phaseTimer <= 0f) {
                    phase = Phase.PLAYING
                    hud.toast("FIGHT!", COLOR_GOLD, duration = 0.9f, big = true)
                }
            }
            Phase.PLAYING -> {
                controls.applyTo(sim.input)
                pollKeyboard()
                sim.update(dt)
                controls.consumeTaps()
            }
            Phase.DEAD, Phase.WON -> sim.update(dt)
            Phase.PAUSED -> Unit
        }

        handleEvents(sim.drainEvents())

        val effectDt = if (phase == Phase.PAUSED) 0f else dt
        field.update(effectDt)
        renderer.update(effectDt)
        hud.update(effectDt)

        if (!submitted && (phase == Phase.DEAD || phase == Phase.WON)) finishRun()
        if ((phase == Phase.DEAD || phase == Phase.WON) && !overlayOpen) {
            phaseTimer -= dt
            if (phaseTimer <= 0f) openOverlay()
        }

        game.clearScreen()
        renderer.render(sim, field)

        batch.begin()
        hud.draw(batch, sim)
        if (phase == Phase.PLAYING || phase == Phase.INTRO) {
            controls.draw(batch, atlas, font, sim)
        }
        if (phase == Phase.INTRO) drawIntro()
        batch.end()

        if (overlayOpen) drawOverlay()
    }

    private fun drawIntro() {
        val t = 1f - (phaseTimer / 1.15f).coerceIn(0f, 1f)
        color.set(COLOR_DIM)
        color.a = 0.5f + 0.5f * t
        font.draw(
            batch,
            "WAVE 1",
            sim.arena.centerX,
            sim.arena.centerY - 40f,
            3.2f,
            color,
            PixelFont.Align.CENTER,
            shadow = 2f,
            alpha = t.coerceIn(0.2f, 1f),
        )
        batch.color = Color.WHITE
    }

    // ---------------------------------------------------------------------
    // Events -> sound, particles, screen feel
    // ---------------------------------------------------------------------

    private fun handleEvents(events: List<BattleEvent>) {
        for (event in events) {
            val blue = sim.player.mode == CombatMode.BLUE
            when (event.type) {
                SimEvent.BONE_THROWN -> {
                    audio.playSfx(AudioEngine.Sfx.BONE_THROW, if (event.amount > 0.5f) 1.3f else 1f)
                    Effects.boneTrail(atlas, field, event.x, event.y, event.amount > 0.5f)
                    renderer.addShake(0.7f)
                }
                SimEvent.BONE_CAUGHT -> audio.playSfx(AudioEngine.Sfx.BONE_CATCH)
                SimEvent.BLASTER_SUMMONED -> {
                    audio.playSfx(AudioEngine.Sfx.BLASTER_SUMMON)
                    Effects.modeShift(atlas, field, event.x, event.y)
                }
                SimEvent.BLASTER_CHARGED -> {
                    audio.playSfx(AudioEngine.Sfx.BLASTER_SUMMON, 1.6f)
                    Effects.blasterCharge(atlas, field, event.x, event.y)
                }
                SimEvent.BLASTER_FIRED -> {
                    audio.playSfx(AudioEngine.Sfx.BLASTER_FIRE)
                    Effects.blasterMuzzle(atlas, field, event.x, event.y, beamAngleNear(event.x, event.y))
                    renderer.addFlash(COLOR_BEAM_FLASH, 0.22f)
                    renderer.addShake(3.2f)
                }
                SimEvent.ENEMY_HIT -> {
                    val critical = event.amount >= 20f
                    audio.playSfx(if (critical) AudioEngine.Sfx.BONE_HIT_CRIT else AudioEngine.Sfx.ENEMY_HURT, if (blue) 1.2f else 1f)
                    Effects.plantHit(atlas, field, event.x, event.y)
                    Effects.boneImpact(atlas, field, event.x, event.y, blue, critical)
                    field.addPop(event.x, event.y - 12f, event.amount.toInt().toString(), if (critical) COLOR_GOLD else Palette.BONE, big = critical)
                    renderer.addShake(if (critical) 2.4f else 1.1f)
                }
                SimEvent.ENEMY_STUNNED -> {
                    field.addPop(event.x, event.y - 24f, "STUN", Palette.CYAN)
                    audio.playSfx(AudioEngine.Sfx.MODE_ENTER, 1.5f)
                }
                SimEvent.ENEMY_KILLED -> {
                    val big = event.amount >= 100f
                    audio.playSfx(AudioEngine.Sfx.ENEMY_DIE, if (big) 0.7f else 1.1f)
                    Effects.plantDeath(atlas, field, event.x, event.y, big)
                    field.addPop(event.x, event.y - 16f, "+" + killedScore(event.amount), COLOR_GOLD, big = big)
                    if (big) {
                        renderer.addShake(7f)
                        renderer.addFlash(COLOR_GOLD, 0.45f)
                    }
                }
                SimEvent.ENEMY_SPAWNED -> {
                    field.spawn(
                        event.x, event.y, atlas.region(Art.RING), count = 1,
                        speedMin = 0f, speedMax = 1f, size = 14f, life = 0.4f,
                        color = Palette.LEAF_LIGHT, growth = 60f, drag = 0f,
                    )
                }
                SimEvent.ATTACK_TELEGRAPH -> if (sim.isBossAlive()) audio.playSfx(AudioEngine.Sfx.VINE_SWEEP, 1.2f)
                // Every hostile projectile reports its spawn, but the renderer already
                // draws the telegraph ring for it: a sound here would only be noise.
                SimEvent.BULLET_SPAWNED -> Unit
                SimEvent.BULLET_DESTROYED -> {
                    audio.playSfx(AudioEngine.Sfx.BULLET_DESTROY)
                    Effects.bulletDestroyed(atlas, field, event.x, event.y, BulletKind.SEED)
                }
                SimEvent.PLAYER_HIT -> {
                    audio.playSfx(AudioEngine.Sfx.PLAYER_HURT)
                    audio.duckMusic(0.45f)
                    Effects.playerHurt(atlas, field, event.x, event.y)
                    renderer.addShake(7.5f)
                    renderer.addFlash(COLOR_DAMAGE, 0.6f)
                }
                SimEvent.LAST_BREATH -> {
                    audio.playTrack(AudioEngine.Track.LAST_BREATH)
                    audio.playSfx(AudioEngine.Sfx.LAST_BREATH_STING)
                    audio.playSfx(AudioEngine.Sfx.HEARTBEAT)
                    audio.playSfx(AudioEngine.Sfx.HEARTBEAT_ECHO)
                    hud.toast("LAST BREATH", COLOR_LAST_BREATH, duration = 1.9f, big = true)
                    renderer.addFlash(COLOR_LAST_BREATH, 0.85f)
                    renderer.addShake(9f)
                }
                SimEvent.PLAYER_DIED -> {
                    audio.playSfx(AudioEngine.Sfx.DEATH)
                    audio.playTrack(AudioEngine.Track.GAME_OVER)
                    renderer.addFlash(COLOR_DAMAGE, 0.95f)
                    renderer.addShake(10f)
                    field.spawn(
                        event.x, event.y, atlas.region(Art.SOUL), count = 4,
                        speedMin = 20f, speedMax = 70f, size = 9f, life = 1.4f,
                        color = Palette.CYAN, gravity = 120f, drag = 0.9f,
                    )
                    phase = Phase.DEAD
                    phaseTimer = 1.25f
                }
                SimEvent.MODE_ENTERED -> {
                    audio.playSfx(AudioEngine.Sfx.MODE_ENTER)
                    Effects.modeShift(atlas, field, event.x, event.y)
                    hud.toast("BLUE MODE", Palette.CYAN, duration = 1.1f)
                    renderer.addFlash(COLOR_BEAM_FLASH, 0.35f)
                    renderer.addShake(3f)
                }
                SimEvent.MODE_EXITED -> {
                    audio.playSfx(AudioEngine.Sfx.MODE_EXIT)
                    hud.toast("ATTENTION SPENT", COLOR_DIM, duration = 0.9f)
                }
                SimEvent.WAVE_STARTED -> {
                    audio.playSfx(AudioEngine.Sfx.UI_ARPEGGIO)
                    hud.toast(waveLabel(event.amount.toInt()), COLOR_GOLD, duration = 1.2f)
                }
                SimEvent.WAVE_CLEARED -> {
                    audio.playSfx(AudioEngine.Sfx.WAVE_CLEAR)
                    hud.toast("WAVE CLEAR", COLOR_TEXT, duration = 1.4f, big = true)
                }
                SimEvent.BOSS_PHASE_TWO -> {
                    audio.playSfx(AudioEngine.Sfx.LAST_BREATH_STING, 1.4f)
                    hud.toast("THE KING IS ANGRY", COLOR_DANGER, duration = 1.6f, big = true)
                    renderer.addFlash(COLOR_DANGER, 0.5f)
                    renderer.addShake(6f)
                }
                SimEvent.RUN_WON -> {
                    if (phase == Phase.WON) continue
                    audio.playTrack(AudioEngine.Track.VICTORY)
                    audio.playSfx(AudioEngine.Sfx.WAVE_CLEAR)
                    hud.toast("THE FLOWER KING FALLS", COLOR_GOLD, duration = 2.2f, big = true)
                    renderer.addFlash(COLOR_GOLD, 0.7f)
                    renderer.addShake(6f)
                    phase = Phase.WON
                    phaseTimer = 1.6f
                }
            }
        }
    }

    private fun beamAngleNear(x: Float, y: Float): Float {
        val blaster = sim.blasters().firstOrNull { abs(it.x - x) < 3f && abs(it.y - y) < 3f }
        return blaster?.angle ?: sim.player.aimAngle
    }

    private fun killedScore(maxHp: Float): Long = when {
        maxHp >= 200f -> 3000L
        maxHp >= 40f -> 280L
        maxHp >= 14f -> 165L
        else -> 120L
    }

    private fun waveLabel(wave: Int): String = when {
        wave >= WaveDirector.FINAL_WAVE && !sim.endless -> "FLOWER KING"
        sim.endless -> "ENDLESS " + wave
        else -> "WAVE " + wave
    }

    // ---------------------------------------------------------------------
    // Run bookkeeping
    // ---------------------------------------------------------------------

    private fun finishRun() {
        submitted = true
        recordRun = progress.submitRun(sim.score, sim.wave, sim.kills, sim.combo)
    }

    private fun openOverlay() {
        overlayOpen = true
        rebuildOverlayButtons()
    }

    private fun rebuildOverlayButtons() {
        buttons.clear()
        if (!overlayOpen) return
        val width = 224f
        val x = (viewWidth - width) * 0.5f
        var y = viewHeight * 0.56f
        val step = 46f
        when (phase) {
            Phase.DEAD -> {
                buttons.add(Button(UiRect(x, y, width, 44f), "RETRY", pixel = 2.2f) { restart() })
                y += step
                buttons.add(Button(UiRect(x, y, width, 40f), "MAIN MENU", pixel = 1.8f) { game.showTitle() })
            }
            Phase.WON -> {
                buttons.add(Button(UiRect(x, y, width, 44f), "KEEP FIGHTING", pixel = 2.2f) { continueEndless() })
                y += step
                buttons.add(Button(UiRect(x, y, width, 40f), "END RUN", pixel = 1.8f) { game.showTitle() })
                y += step
                buttons.add(Button(UiRect(x, y, width, 40f), "MAIN MENU", pixel = 1.8f) { game.showTitle() })
            }
            Phase.PAUSED -> {
                buttons.add(Button(UiRect(x, y, width, 44f), "RESUME", pixel = 2.2f) { resumeFight() })
                y += step
                buttons.add(Button(UiRect(x, y, width, 40f), "RESTART", pixel = 1.8f) { restart() })
                y += step
                buttons.add(Button(UiRect(x, y, width, 40f), "MAIN MENU", pixel = 1.8f) { game.showTitle() })
            }
            else -> Unit
        }
    }

    private fun restart() {
        audio.playSfx(AudioEngine.Sfx.UI_SELECT)
        game.startBattle()
    }

    private fun continueEndless() {
        audio.playSfx(AudioEngine.Sfx.UI_SELECT)
        audio.playTrack(AudioEngine.Track.BATTLE)
        overlayOpen = false
        buttons.clear()
        sim.continueEndless()
        phase = Phase.PLAYING
        hud.toast("ENDLESS", COLOR_GOLD, duration = 1.4f, big = true)
    }

    private fun pauseFight() {
        if (phase != Phase.PLAYING) return
        controls.touchCancelled()
        phase = Phase.PAUSED
        overlayOpen = true
        rebuildOverlayButtons()
        audio.playSfx(AudioEngine.Sfx.UI_BACK)
    }

    private fun resumeFight() {
        phase = Phase.PLAYING
        overlayOpen = false
        buttons.clear()
        audio.playSfx(AudioEngine.Sfx.UI_SELECT)
    }

    private fun drawOverlay() {
        // Dim the live board instead of hiding it: the player can read the state.
        batch.begin()
        color.set(COLOR_BLACK)
        color.a = 0.66f
        // The assignment is not optional: without it the batch keeps its white tint and
        // the "pixel" region turns the overlay into a blank white page.
        batch.color = color
        batch.draw(atlas.region(Art.PIXEL), 0f, 0f, viewWidth, viewHeight)
        batch.color = Color.WHITE

        val title = when (phase) {
            Phase.DEAD -> "YOUR SOUL SHATTERED"
            Phase.WON -> "VICTORY"
            else -> "PAUSED"
        }
        color.set(if (phase == Phase.DEAD) COLOR_DANGER else if (phase == Phase.WON) COLOR_GOLD else COLOR_TEXT)
        font.draw(batch, title, viewWidth * 0.5f, viewHeight * 0.20f, 3.0f, color, PixelFont.Align.CENTER, shadow = 2f)

        drawStats()
        buttons.forEach { drawButton(it, if (phase == Phase.DEAD) COLOR_BUTTON_RED else COLOR_BUTTON) }
        batch.end()
    }

    private fun drawStats() {
        val centerX = viewWidth * 0.5f
        var y = viewHeight * 0.30f
        val rows = listOf(
            "SCORE" to sim.score.toString(),
            "BEST" to maxOf(progress.bestScore, sim.score).toString(),
            "WAVE" to sim.wave.toString(),
            "KILLS" to sim.kills.toString(),
            "BEST COMBO" to "X" + maxOf(sim.combo, progress.bestCombo),
        )
        for ((label, value) in rows) {
            batch.color = COLOR_DIM
            font.draw(batch, label, centerX - 90f, y, 1.5f, COLOR_DIM)
            batch.color = COLOR_TEXT
            font.draw(batch, value, centerX + 90f, y, 1.5f, COLOR_TEXT, PixelFont.Align.RIGHT)
            y += 20f
        }
        if (recordRun) {
            color.set(COLOR_GOLD)
            color.a = 0.6f + 0.4f * kotlin.math.sin(elapsed * 5f)
            font.draw(batch, "NEW RECORD", centerX, y + 6f, 2.0f, color, PixelFont.Align.CENTER, shadow = 1f)
        }
        batch.color = Color.WHITE
    }

    // ---------------------------------------------------------------------
    // Input
    // ---------------------------------------------------------------------

    /** Keyboard is a debugging aid on the emulator, harmless on a phone. */
    private fun pollKeyboard() {
        val input = sim.input
        var kx = 0f
        var ky = 0f
        if (Gdx.input.isKeyPressed(Input.Keys.LEFT) || Gdx.input.isKeyPressed(Input.Keys.A)) kx -= 1f
        if (Gdx.input.isKeyPressed(Input.Keys.RIGHT) || Gdx.input.isKeyPressed(Input.Keys.D)) kx += 1f
        if (Gdx.input.isKeyPressed(Input.Keys.UP) || Gdx.input.isKeyPressed(Input.Keys.W)) ky -= 1f
        if (Gdx.input.isKeyPressed(Input.Keys.DOWN) || Gdx.input.isKeyPressed(Input.Keys.S)) ky += 1f
        controls.setKeyboardAxis(kx, ky)
        if (Gdx.input.isKeyJustPressed(Input.Keys.SPACE) || Gdx.input.isKeyJustPressed(Input.Keys.J)) input.wantThrow = true
        if (Gdx.input.isKeyJustPressed(Input.Keys.E)) input.wantModeToggle = true
        if (Gdx.input.isKeyJustPressed(Input.Keys.F) || Gdx.input.isKeyJustPressed(Input.Keys.R)) input.wantBlaster = true
    }

    override fun touchDown(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
        if (phase == Phase.PLAYING || phase == Phase.INTRO) {
            val x = toLogicalX(screenX)
            val y = toLogicalY(screenY)
            if (hud.pauseButton().inflatedBy(8f).contains(x, y)) {
                pauseFight()
                return true
            }
            return controls.touchDown(pointer, x, y)
        }
        return super.touchDown(screenX, screenY, pointer, button)
    }

    override fun touchDragged(screenX: Int, screenY: Int, pointer: Int): Boolean {
        if (phase == Phase.PLAYING || phase == Phase.INTRO) {
            controls.touchDragged(pointer, toLogicalX(screenX), toLogicalY(screenY))
            return true
        }
        return super.touchDragged(screenX, screenY, pointer)
    }

    override fun touchUp(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
        if (phase == Phase.PLAYING || phase == Phase.INTRO) {
            controls.touchUp(pointer)
            return true
        }
        return super.touchUp(screenX, screenY, pointer, button)
    }

    override fun touchCancelled(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
        controls.touchUp(pointer)
        return super.touchCancelled(screenX, screenY, pointer, button)
    }

    override fun onBack() {
        when (phase) {
            Phase.PLAYING, Phase.INTRO -> pauseFight()
            Phase.PAUSED -> resumeFight()
            else -> game.showTitle()
        }
    }

    override fun keyDown(keycode: Int): Boolean {
        if (keycode == Input.Keys.P && phase == Phase.PLAYING) {
            pauseFight()
            return true
        }
        return super.keyDown(keycode)
    }

    override fun dispose() {
        renderer.dispose()
        buttons.clear()
    }

    override fun buttonsReleased() {
        super.buttonsReleased()
        controls.touchCancelled()
    }

    companion object {
        private val COLOR_TEXT = Color(0.95f, 0.97f, 1f, 1f)
        private val COLOR_DIM = Color(0.62f, 0.68f, 0.82f, 1f)
        private val COLOR_GOLD = Palette.PETAL
        private val COLOR_LAST_BREATH = Color(0.5f, 0.88f, 1f, 1f)
        private val COLOR_DAMAGE = Color(1f, 0.25f, 0.3f, 1f)
        private val COLOR_DANGER = Color(1f, 0.45f, 0.5f, 1f)
        private val COLOR_BEAM_FLASH = Color(0.55f, 0.85f, 1f, 1f)
        private val COLOR_BLACK = Color(0f, 0f, 0f, 1f)
        private val COLOR_BUTTON_RED = Color(0.55f, 0.16f, 0.24f, 1f)
    }
}
