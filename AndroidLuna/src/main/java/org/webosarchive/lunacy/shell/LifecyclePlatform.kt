package org.webosarchive.lunacy.shell

import android.app.Activity
import android.os.Handler
import android.os.Looper
import org.webosarchive.lunacy.card.AppWindow
import org.webosarchive.lunacy.card.WindowHost
import org.webosarchive.lunacy.core.Scheduler

/** The apps' lifecycle (LunaCore's, shared with Luna DE) over Android's windows. */
typealias AppLifecycle = org.webosarchive.lunacy.card.AppLifecycle<AppWindow>

/**
 * The shell as a front of the system (LunaSystem.Front): where AppLifecycle's windows go when
 * they are the shell's. A card's place is [CardHost]'s, a dock window's the Exhibition
 * controller's and a dashboard's or an alert's the notification host's. What this needs of the
 * rest of the shell comes through [Shell]; the platform's side (new windows, Android's apps,
 * settings shortcuts) is LunaSystem's, since the spun-out cards spike.
 */
class LifecyclePlatform(
    private val activity: Activity,
    /** What every window this starts talks to: the shell. */
    override val windowHost: WindowHost,
    private val cardHost: CardHost,
    private val shell: Shell,
) : LunaSystem.Front {
    interface Shell {
        val exhibitions: ExhibitionController
        val notificationHost: NotificationHost
        fun closeMenu()
    }

    override fun windowContext(): android.content.Context = activity
    override val holdsNothing get() = !cardHost.built || (cardHost.cards.cards.isEmpty() && cardHost.hidden.childCount == 0)

    // ---- where a window goes (AppLifecycle.Screen) ----

    override fun launchedBy(appId: String, launchedBy: String?) = cardHost.launchedBy(appId, launchedBy)
    override fun openDirect(appId: String) = cardHost.openDirect(appId)
    override fun bringForward(appId: String) = cardHost.bringForward(appId)
    override fun showAsCard(w: AppWindow, parent: AppWindow?, placeholder: Boolean, splash: Boolean) = cardHost.showAsCard(w, parent, placeholder, splash)
    override fun cardOpened(parent: AppWindow, child: AppWindow) = cardHost.cardOpened(parent, child)
    override fun showChildCard(w: AppWindow) = cardHost.showChildCard(w)
    override fun hide(w: AppWindow) = cardHost.hide(w)
    override fun isHidden(w: AppWindow) = cardHost.isHidden(w)

    override fun showDashboard(w: AppWindow) {
        val notificationHost = shell.notificationHost
        notificationHost.notifications.addDashboard(w, notificationHost.icon(w.attributes.optString("icon"), w.appId))
    }

    override fun showAlert(w: AppWindow) {
        val notificationHost = shell.notificationHost
        // A phone's list gives way to the alert in the same area: closed by the shell,
        // so the scrim over the rest goes with it, or it would eat the next tap.
        if (notificationHost.notificationsAtBottom) shell.closeMenu()
        notificationHost.notifications.popups.show(w, notificationHost.alertHeight(w))
    }

    override fun showInDock(w: AppWindow) = shell.exhibitions.addDockWindow(w)

    /** The dashboards (false) and popup alerts (true) the shell is showing now, oldest first. */
    val notesShown: List<Pair<AppWindow, Boolean>> get() {
        val notifications = shell.notificationHost.notifications
        return notifications.dashboards.map { it to false } + notifications.popups.windows.map { it to true }
    }

    /** A dashboard or popup alert the spun-out cards lent, taken back to show in a card (SpunOut); the window goes on. */
    fun takeBack(w: AppWindow) {
        val notifications = shell.notificationHost.notifications
        notifications.removeDashboard(w)
        notifications.popups.remove(w)
        (w.parent as? android.view.ViewGroup)?.removeView(w)
    }

    override fun windowClosed(w: AppWindow) {
        shell.exhibitions.windowClosed(w)
        cardHost.windowClosed(w)
        val notifications = shell.notificationHost.notifications
        notifications.removeDashboard(w)
        notifications.popups.remove(w)
    }

    override fun detach(w: AppWindow) { (w.parent as? android.view.ViewGroup)?.removeView(w) }

    override val empty get() = cardHost.cards.cards.isEmpty() && !shell.exhibitions.exhibitionOn
    override val slideMs get() = CardLayer.Params.SLIDE_MS
}

/**
 * Android saying memory is short (onTrimMemory), as the state LunaSysMgr's MemoryWatcher told
 * the apps: "low" or "critical". A level that is neither says nothing.
 */
fun AppLifecycle.trimMemory(level: Int) {
    memoryPressure(when (level) {
        android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> "critical"
        android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE -> "low"
        else -> return
    })
}

/** A handler as LunaCore's main thread: what the lifecycle posts goes with the system (LunaSystem.stop clears it). */
class HandlerScheduler(private val handler: Handler) : Scheduler {
    override fun isMainThread() = Looper.myLooper() == handler.looper
    override fun post(r: Runnable) { handler.post(r) }
    override fun postDelayed(r: Runnable, delayMs: Long) { handler.postDelayed(r, delayMs) }
    override fun cancel(r: Runnable) { handler.removeCallbacks(r) }
}
