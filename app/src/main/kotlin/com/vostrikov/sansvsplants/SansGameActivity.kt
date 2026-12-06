package com.vostrikov.sansvsplants

import android.os.Bundle
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration

/**
 * Single entry point of the game.
 *
 * libGDX owns the whole window: this activity only configures the GL surface,
 * keeps the screen awake during a battle and hides the system bars so the
 * portrait arena uses every available pixel.
 */
class SansGameActivity : AndroidApplication() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val config = AndroidApplicationConfiguration().apply {
            // OpenGL ES 2.0 is enough for a 2D sprite batch and keeps older
            // devices supported; the 3.x context brings no benefit here.
            useGL30 = false
            useImmersiveMode = true
            useWakelock = true
            // Pixel art must stay crisp: no multisampling, no linear filtering.
            numSamples = 0
            // Let the arena draw under a notch/cutout; the HUD pads itself.
            renderUnderCutout = true
        }

        initialize(SansGame(), config)
    }
}
