package org.webosarchive.lunacy.shell

import android.content.Context
import android.os.Build

/**
 * Screen & Lock's "Edge Swipe for Home" (sysUiEnableNextPrevGestures, on by default), one rule
 * everywhere (codepoet, 2026-12-10; luna-deltas.md B15): a swipe in from a side edge is webOS's
 * Home with the setting on, and webOS's back gesture with it off. With Android's gesture
 * navigation that swipe is Android's back gesture; with three-button navigation it is Lunacy's
 * own side bands. In the shell and in a spun-out card alike.
 */
object EdgeSwipe {
    /** Android's gesture navigation is on: Android has the side edges, as its back gesture (Android 10 and later). */
    fun gestureNavigation(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 &&
            android.provider.Settings.Secure.getInt(context.contentResolver, "navigation_mode", 0) == 2

    /** The setting's value as systemService holds it: on unless it is false. */
    fun isHome(value: Any?): Boolean = value != false
}
