package org.webosarchive.lunacy.card

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import java.util.Collections
import java.util.WeakHashMap

/**
 * Lunacy's window and Android's keyboard while an Android card is open (AndroidTaskWindow).
 *
 * Android's keyboard service serves only the window that last claimed the keyboard, and a
 * window claims it as it gains the focus, if it may use the keyboard. An Android card's app
 * is on a display with its own focus (CardShell, OWN_FOCUS), so its window keeps the focus and
 * claims the keyboard only when it first gains it; Lunacy's window gains the focus back after
 * every touch on the card (AndroidTaskWindow.focusBack). Once it had claimed the keyboard that
 * way, Android refused every later request of the app's ("display ID mismatch"), so a field
 * tapped a second time got no keyboard (Fold3, Android 15, 2026-12-17).
 *
 * So Lunacy's window, about to take the focus back from a card's display, may not use the
 * keyboard ([leave]: FLAG_ALT_FOCUSABLE_IM), and gains the focus without claiming it: the
 * app's claim stands. It may use the keyboard again ([take]) as soon as it has lost the focus
 * to a touch on the card, because Android draws the keyboard over the window of Lunacy's
 * display that may use it and nowhere else; it doesn't claim the keyboard then, not having
 * the focus. It takes the keyboard back for itself, claiming it at once, only when something
 * of its own may want it: a touch on a webOS app's window (AppWindow.dispatchTouchEvent),
 * which a page needs before its field puts the keyboard up, or one of the shell's own fields
 * (Just Type's) taking the focus ([watch]). The card view, the launcher or a webOS card only
 * looked at leave the app's claim alone.
 *
 * Left open: once Lunacy has taken the keyboard back, the app's field that already had the
 * focus gets it again only when the app's window gains the focus anew (a new screen or
 * dialog); another field, tapped, claims it, as a field taking the focus does. Android has no
 * other way to make the app's window claim it: neither a window of Lunacy's (a presentation,
 * which needs the display to be one for presentations, so every app's media could go there)
 * nor one of the shell user's (CardShell's process is no app process to the window manager)
 * may go on the card's display.
 */
object ShellKeyboard {
    private const val NO_KEYBOARD = WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM

    /** The windows watched ([watch]). */
    private val watched: MutableSet<Window> = Collections.newSetFromMap(WeakHashMap())
    /** A touch on a card has lent its display the focus: Lunacy's window, losing it, may use the keyboard again. */
    private var lent = false

    /** Lunacy's window (that of [context]'s activity), about to take the focus back from a card's display, leaves the keyboard to the card's app. */
    fun leave(context: Context) {
        val window = windowOf(context) ?: return
        watch(window)
        lent = false
        if (window.attributes.flags and NO_KEYBOARD == 0) window.addFlags(NO_KEYBOARD)
    }

    /** A touch on a card, which lends its display the focus. */
    fun lend(context: Context) {
        val window = windowOf(context) ?: return
        lent = true
        if (!window.decorView.hasWindowFocus()) take(window)
    }

    /** Lunacy's window may use the keyboard: it claims it at once if it has the focus. */
    fun take(context: Context) { windowOf(context)?.let(::take) }

    private fun take(window: Window) {
        if (window.attributes.flags and NO_KEYBOARD != 0) window.clearFlags(NO_KEYBOARD)
    }

    /**
     * [window]'s focus lost to a card's display, and its own fields taking the focus, watched.
     * A field of the shell's taps into the focus before the window's change reaches the
     * keyboard service, so the keyboard is asked for again once it has.
     */
    private fun watch(window: Window) {
        if (!watched.add(window)) return
        val tree = window.decorView.viewTreeObserver
        tree.addOnWindowFocusChangeListener { has -> if (!has && lent) take(window) }
        tree.addOnGlobalFocusChangeListener { _, now ->
            if (now == null || !now.onCheckIsTextEditor() || window.attributes.flags and NO_KEYBOARD == 0) return@addOnGlobalFocusChangeListener
            take(window)
            now.post { showFor(now) }
        }
    }

    private fun showFor(view: View) {
        if (view.hasFocus()) (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(view, 0)
    }

    private fun windowOf(context: Context): Window? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c.window
            c = c.baseContext
        }
        return null
    }
}
