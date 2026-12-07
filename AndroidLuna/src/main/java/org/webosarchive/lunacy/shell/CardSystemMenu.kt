package org.webosarchive.lunacy.shell

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import org.webosarchive.lunacy.card.AppServer
import org.webosarchive.lunacy.card.LunacyService

/**
 * The system menu on a spun-out card's status bar ([CardActivity]), as the shell's chrome has
 * it (ShellChrome): the same [SystemMenu] and [SystemControls], right-aligned under the bar,
 * closed by a tap beside it. Only the system menu: a card's bar has no dashboards to drop down.
 */
class CardSystemMenu(
    private val activity: Activity,
    private val luna: Luna,
    private val bar: StatusBar,
    private val system: LunaSystem,
    askPermissions: (List<String>, (granted: Boolean, askAgain: Boolean) -> Unit) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val controls = SystemControls(activity, askPermissions, ::openAndroidPanel) { key, value -> system.displayService.write(key, value) }
    private val menu = SystemMenu(activity, luna, controls)
    private val scrim = View(activity).apply { visibility = View.GONE; setOnClickListener { close() } }

    val isOpen get() = menu.isOpen

    /** The scrim and the menu into [root], under where the bar goes; the bar is added after them, over both. */
    fun build(root: FrameLayout) {
        root.addView(scrim, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        controls.onChange = { menu.refresh() }
        controls.onConnected = { closeIn(1000) }
        menu.onCloseRequest = { closeIn(it) }
        menu.onBrightness = { v, done -> setBrightness(Math.round(v * 99) + 1, done) }
        controls.start()
        root.addView(menu, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = luna.px(StatusBar.HEIGHT); gravity = Gravity.TOP or Gravity.END
        })
        menu.translationX = luna.px(SystemMenu.EDGE_OFFSET).toFloat()
        bar.onSystemTap = { toggle() }
        bar.onSystemInfoChanged = { menu.batteryPercent = bar.batteryPercent }
    }

    fun toggle() {
        if (menu.isOpen) { close(); return }
        val root = scrim.parent as? View
        if (root != null && root.height > 0) menu.maxHeightPx = root.height - luna.px(StatusBar.HEIGHT) + luna.px(10)
        menu.batteryPercent = bar.batteryPercent
        menu.brightness = (system.displayService.brightnessPercent() - 1) / 99f
        scrim.visibility = View.VISIBLE
        bar.systemMenuOpen = true
        menu.open()
    }

    fun close() {
        closer?.let { handler.removeCallbacks(it) }; closer = null
        scrim.visibility = View.GONE
        bar.systemMenuOpen = false
        menu.close()
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        controls.stop()
    }

    /** SystemMenu.qml's closeMenuTimer. A menu closed and opened again meanwhile stays. */
    private var closer: Runnable? = null
    private fun closeIn(delayMs: Long) {
        closer?.let { handler.removeCallbacks(it) }
        if (!menu.isOpen) return
        val r = Runnable { closer = null; if (menu.isOpen) close() }
        closer = r
        handler.postDelayed(r, delayMs)
    }

    private val releaseBrightness = Runnable {
        activity.window.attributes = activity.window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }

    private fun setBrightness(percent: Int, done: Boolean) {
        val displayService = system.displayService
        displayService.setBrightnessPercent(percent)
        handler.removeCallbacks(releaseBrightness)
        activity.window.attributes = activity.window.attributes.apply { screenBrightness = displayService.overrideFromPercent(percent) }
        if (done) handler.postDelayed(releaseBrightness, ShellChrome.BRIGHTNESS_HOLD_MS)
    }

    private fun openAndroidPanel(panel: String) {
        val action = LunacyService.PANELS[panel] ?: return
        try {
            activity.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w(AppServer.TAG, "systemMenu: can't open Android's $panel settings", e)
            system.systemBanner("", "Couldn't open Android's settings")
        }
    }
}
