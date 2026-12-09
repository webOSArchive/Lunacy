package org.webosarchive.lunacy.shell

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import org.webosarchive.lunacy.card.DisplayService

/**
 * The system menu's brightness slider, the shell's and a spun-out card's alike, which on the
 * TouchPad set the backlight at once.
 *
 * With Android's adaptive brightness on, the slider writes Android's setting as it moves, as
 * Android's own slider does, and nothing else. Android learns each value as the user's choice
 * for the light around it and holds it. A window brightness override, which this once held
 * while the slider moved and for 3 s after, turns adaptive brightness and its light sensor off:
 * a value written meanwhile, or in the moment after the override goes while Android waits for
 * a fresh light reading, is noted and never learned, and the screen went back to adaptive
 * brightness's old level a couple of seconds after the finger lifted (codepoet, 2026-12-09;
 * measured on the Surface Duo, Android 15, reason override, then manual, then automatic at the
 * old value). Without it the screen follows in about a second there, up or down. The override
 * came in for a ramp measured at about 0.02 a second on the Fold3 and the Pixel Tablet: to be
 * measured again on those.
 *
 * With adaptive brightness off there is nothing to learn: the window's override holds the
 * slider's value while it moves and 3 s after, and the setting takes the same value, so it
 * lasts outside Lunacy and Android's slider agrees.
 */
class MenuBrightness(private val activity: Activity, private val display: () -> DisplayService) {
    private val handler = Handler(Looper.getMainLooper())
    private val release = Runnable {
        val a = activity.window.attributes
        if (a.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
            activity.window.attributes = a.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }

    /** The slider at [percent], 1 to 100; [done] when the finger has lifted. */
    fun set(percent: Int, done: Boolean) {
        val display = display()
        display.setBrightnessPercent(percent)
        handler.removeCallbacks(release)
        if (display.automaticBrightness()) { release.run(); return }
        activity.window.attributes = activity.window.attributes.apply { screenBrightness = display.overrideFromPercent(percent) }
        if (done) handler.postDelayed(release, HOLD_MS)
    }

    companion object {
        /** How long the override holds the screen after the finger lifts, adaptive brightness off. */
        const val HOLD_MS = 3000L
    }
}
