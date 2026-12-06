package com.vostrikov.sansvsplants

import com.badlogic.gdx.Game
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Screen
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.vostrikov.sansvsplants.audio.AudioEngine
import com.vostrikov.sansvsplants.core.Progress
import com.vostrikov.sansvsplants.platform.GdxProgressStore
import com.vostrikov.sansvsplants.render.ArtAtlas
import com.vostrikov.sansvsplants.render.PixelFont
import com.vostrikov.sansvsplants.screens.BaseScreen
import com.vostrikov.sansvsplants.screens.BattleScreen
import com.vostrikov.sansvsplants.screens.HowToScreen
import com.vostrikov.sansvsplants.screens.TitleScreen

/**
 * Game root: owns the long-lived services (baked art, pixel font, audio engine,
 * saved progress, the shared sprite batch) and switches between screens.
 *
 * Everything GL related is created in [create] on the render thread and destroyed
 * in [dispose]. Screen transitions go through the private [goTo] helper, because
 * [Game.setScreen] only calls `hide()` on the outgoing screen: without an explicit
 * `dispose()`, every retry would leak a sprite batch.
 */
class SansGame : Game() {

    private lateinit var services: Services

    val atlas: ArtAtlas get() = services.atlas
    val font: PixelFont get() = services.font
    val audio: AudioEngine get() = services.audio
    val progress: Progress get() = services.progress
    val batch: SpriteBatch get() = services.batch

    /** Keeps the shared menu batch in the same y-down reference space as the battle camera. */
    private val uiCamera = OrthographicCamera()
    private var uiWidth = -1f
    private var uiHeight = -1f

    /** The track that was playing when Android backgrounded the app. */
    private var suspendedTrack: AudioEngine.Track = AudioEngine.Track.NONE

    override fun create() {
        services = Services()
        setScreen(TitleScreen(this))
    }

    override fun render() {
        applyUiProjection()
        super.render()
    }

    private fun applyUiProjection() {
        val current = screen as? BaseScreen ?: return
        if (current.viewWidth == uiWidth && current.viewHeight == uiHeight) return
        uiWidth = current.viewWidth
        uiHeight = current.viewHeight
        // y-down: the simulation, the baked sprites and the font all work in screen
        // coordinates, so the menu batch must use the same convention.
        uiCamera.setToOrtho(true, uiWidth, uiHeight)
        batch.projectionMatrix = uiCamera.combined
    }

    /** Clears the frame with the menu background colour. Screens draw on top. */
    fun clearScreen() {
        Gdx.gl.glClearColor(BACKGROUND.r, BACKGROUND.g, BACKGROUND.b, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
    }

    fun startBattle() = goTo { BattleScreen(this) }
    fun showTitle() = goTo { TitleScreen(this) }
    fun showHowTo() = goTo { HowToScreen(this) }

    private inline fun goTo(factory: () -> Screen) {
        val previous = screen
        setScreen(factory())
        previous?.dispose()
    }

    override fun pause() {
        // The audio thread is a daemon that keeps pulling CPU while the activity is
        // backgrounded, and Android may revoke the output. Stop it, remember the
        // track, and restart cleanly on resume.
        if (::services.isInitialized) suspendedTrack = audio.currentTrack()
        services.audio.stop()
        super.pause()
    }

    override fun resume() {
        super.resume()
        services.audio.start()
        if (suspendedTrack != AudioEngine.Track.NONE) {
            // Two calls: NONE flushes the stale sequencer state, then the track is
            // (re)requested from its first step.
            services.audio.playTrack(AudioEngine.Track.NONE)
            services.audio.playTrack(suspendedTrack)
        }
        suspendedTrack = AudioEngine.Track.NONE
    }

    override fun dispose() {
        Gdx.input.inputProcessor = null
        screen?.dispose()
        screen = null
        if (::services.isInitialized) services.dispose()
    }

    companion object {
        private val BACKGROUND = Color(0.043f, 0.047f, 0.086f, 1f)
    }
}

/**
 * The services are built once per process and shared by every screen. They are
 * wrapped in a holder so the game can expose them as read-only properties.
 */
private class Services {
    val progress: Progress = Progress(GdxProgressStore.create())
    val atlas: ArtAtlas = ArtAtlas().apply { build() }
    val font: PixelFont = PixelFont().apply { build() }
    val audio: AudioEngine = AudioEngine().apply {
        musicVolume = if (progress.musicEnabled) DEFAULT_VOLUME else 0f
        sfxVolume = if (progress.sfxEnabled) DEFAULT_VOLUME else 0f
        start()
    }
    val batch: SpriteBatch = SpriteBatch(MAX_MENU_SPRITES)

    fun dispose() {
        batch.dispose()
        atlas.dispose()
        font.dispose()
        audio.stop()
    }

    companion object {
        private const val DEFAULT_VOLUME = 1f

        /**
         * Sized for a full menu frame (animated cast, buttons, backdrop stripes).
         * SpriteBatch auto-flushes when it overflows, so this is only a trade of
         * memory for fewer flushes; 2000 quads is a few tens of KB.
         */
        private const val MAX_MENU_SPRITES = 2000
    }
}