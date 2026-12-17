package org.webosarchive.lunacy.shell

import android.content.Context
import org.webosarchive.lunacy.card.AndroidCards

/**
 * Screen & Lock's Cards on "Android Cards" ("Use Android Cards", a switch of its own, before
 * Android apps in webOS cards joined it), off by default: every app's card opens as an Android task
 * of its own ([SpunOut], [CardActivity]) instead of in the shell's card view, from the launcher,
 * the dock, Just Type and Android's home screen alike. The shell stays as the launcher.
 *
 * While it is on the shell gives the swipe up from the bottom edge to Android, whose own
 * gestures would otherwise compete with it; the edge swipe for home stays, in the shell and
 * in each spun-out card (codepoet, 2026-12-06). Windows already open keep the front they
 * were made in; only what opens next follows the setting. Dashboards, alerts and banners are
 * the exception: they go where the setting says whichever front opened them (LunaSystem.notesFront).
 *
 * Its opposite, Android's apps in the shell's card view (AndroidCards), is never on with it:
 * apps of both kinds would trade switchers. Turning either on turns the other off.
 */
object SpunOutCards {
    private const val PREFS = "spunoutcards"
    private const val KEY = "on"

    fun isOn(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setOn(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        if (on && AndroidCards.on) AndroidCards.set(context, false)
        changed()
    }

    /** [notificationsInCards] may have changed: the dashboards and alerts showing move (SpunOut). */
    var onNotificationsChanged: (() -> Unit)? = null
    private fun changed() { onNotificationsChanged?.let { android.os.Handler(android.os.Looper.getMainLooper()).post(it) } }

    private const val NOTIFICATIONS_KEY = "notifications"

    /**
     * Screen & Lock's "Notifications in Cards", under Use Android Cards and on by default with
     * it: dashboards and popup alerts show in the status bar of the spun-out card in front, as
     * webOS's one status bar had them whichever app was up, instead of only in the shell's
     * (codepoet, 2026-12-09). Banners show there either way. [notificationsSetting] is the
     * switch itself, kept while Use Android Cards is off.
     */
    fun notificationsInCards(context: Context): Boolean = isOn(context) && notificationsSetting(context)

    fun notificationsSetting(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(NOTIFICATIONS_KEY, true)

    fun setNotificationsSetting(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(NOTIFICATIONS_KEY, on).apply()
        changed()
    }
}
