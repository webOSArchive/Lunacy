package org.webosarchive.lunacy.shell

import android.content.Context

/**
 * Screen & Lock's "Use Android Cards", off by default: every app's card opens as an Android task
 * of its own ([SpunOut], [CardActivity]) instead of in the shell's card view, from the launcher,
 * the dock, Just Type and Android's home screen alike. The shell stays as the launcher.
 *
 * While it is on the shell gives the swipe up from the bottom edge to Android, whose own
 * gestures would otherwise compete with it; the edge swipe for home stays, in the shell and
 * in each spun-out card (codepoet, 2026-12-06). Windows already open keep the front they
 * were made in; only what opens next follows the setting.
 */
object SpunOutCards {
    private const val PREFS = "spunoutcards"
    private const val KEY = "on"

    fun isOn(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setOn(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }
}
