package org.webosarchive.lunacy.shell

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import org.webosarchive.lunacy.card.AppServer
import org.webosarchive.lunacy.card.AppWindow
import org.webosarchive.lunacy.card.FormFactor
import org.webosarchive.lunacy.card.HybridPlugins
import org.webosarchive.lunacy.card.PageHooks
import org.webosarchive.lunacy.card.WindowHost
import org.webosarchive.lunacy.card.jsString

/**
 * Spun-out cards (spike, branch spike/spun-out-cards): each card an Android task of its own,
 * in Android's Recents beside Android's apps, with no webOS shell around it. The opposite of
 * launcher mode's gap (Docs/roadmap.md): Lunacy's cards among Android's, not Android's among
 * Lunacy's.
 *
 * A window is made before Android has an activity to put it in (the lifecycle makes it as the
 * launch goes), so it is made on a [MutableContextWrapper] over the application, and the
 * [CardActivity] that shows it becomes its base when it arrives. A card's activity is a
 * document ([Intent.FLAG_ACTIVITY_NEW_DOCUMENT]): a task of its own, its title and icon the
 * app's. Throwing the task away in Recents closes the card; the app closing its window ends
 * the task.
 *
 * Headless pages live in a 1 px holder on whichever of Lunacy's screens is in front (a card's
 * activity or the shell: [follow]), else in the newest card's activity; with none, they are left
 * unattached until one comes. A page in a window off the screen runs nothing posted to it, so
 * one left in a card's activity in the background never heard a relaunch (Calendar's root,
 * after its card was thrown away in Recents: 2026-12-07, the Surface Duo and the Pixel Tablet).
 *
 * Dashboards and popup alerts show in the screen in front, a card's or the shell's, with
 * Screen & Lock's Notifications in Cards ([SpunOutCards.notificationsInCards]); off, in the
 * shell's, as before. With no screen up they run out of sight until one comes.
 *
 * Not in the spike's first step: a Mojo cross-app scene over its card (it gets a card of its own),
 * emulated cards' frame, the startup card. Each is a question for codepoet, under rule 0.
 */
class SpunOut(private val app: Application, private val system: LunaSystem) : LunaSystem.Front, WindowHost {
    /** The cards' activities, oldest first. */
    private val activities = ArrayList<CardActivity>()
    /** A card's activity, by the window it shows. */
    private val cardOf = HashMap<AppWindow, CardActivity>()
    /** Windows waiting for the activity started to show them, by that activity's key. */
    private val pending = HashMap<Int, AppWindow>()
    private var nextKey = 1
    /** An activity started for an app (its icon on Android's home screen) waiting for the app's first card, by app id. */
    private val waiting = HashMap<String, CardActivity>()
    /** Headless windows: a noWindow app's root, or one whose card withdrew. */
    private val hidden = LinkedHashSet<AppWindow>()
    /** Dashboards and alerts given to the shell to show, while it is up. */
    private val lent = HashSet<AppWindow>()
    /** A headless app's root shown as its card until the app opens a card of its own. */
    private val placeholders = HashSet<AppWindow>()
    /** Windows shown without the launching placeholder (a card remade, not launched). */
    private val noSplash = java.util.Collections.newSetFromMap(java.util.WeakHashMap<AppWindow, Boolean>())

    init {
        // Screen & Lock's Notifications in Cards (or Use Android Cards) changed: they move at once.
        SpunOutCards.onNotificationsChanged = { system.notesSettingChanged() }
    }

    /**
     * The cards' Luna, in the layout the shell shows. A Duo or a Fold changes it under the
     * cards (ShellChrome.reshell): [layoutChanged] makes a new one, and each card builds its bar
     * and notifications again with it, as the shell does.
     */
    val luna: Luna get() = lunaNow ?: Luna(app, FormFactor.isPhone(app)).also { lunaNow = it }
    private var lunaNow: Luna? = null

    /** The shell went to the other layout: the cards follow it. */
    fun layoutChanged() {
        val was = lunaNow ?: return
        val phone = FormFactor.isPhone(app)
        if (phone == was.phone) return
        lunaNow = Luna(app, phone)
        Log.i(AppServer.TAG, "spun out: the cards follow the shell to the ${if (phone) "phone" else "tablet"} layout")
        activities.toList().forEach { if (!it.isFinishing) it.layoutChanged() }
    }
    private val facts by lazy { WindowFacts(app) { luna.density } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    // ---- the front (LunaSystem.Front) ----

    override val windowHost: WindowHost get() = this
    override fun windowContext(): Context = MutableContextWrapper(app)
    override val holdsNothing get() = activities.isEmpty() && hidden.isEmpty() && pending.isEmpty()
    override val empty get() = cardOf.isEmpty() && pending.isEmpty()
    // The page loads at once: there is no card view for a startup card to slide into.
    override val slideMs get() = 0L

    override fun launchedBy(appId: String, launchedBy: String?) {}
    override fun openDirect(appId: String) {}

    override fun bringForward(appId: String) {
        val holder = cardOf.entries.firstOrNull { it.key.appId == appId && it.key !in placeholders }?.value ?: return
        val waiter = waiting.remove(appId)
        if (waiter != null && waiter !== holder) waiter.finishAndRemoveTask()
        holder.toFront()
    }

    override fun showAsCard(w: AppWindow, parent: AppWindow?, placeholder: Boolean, splash: Boolean) {
        if (placeholder) placeholders += w
        if (!splash) noSplash += w
        val waiter = waiting.remove(w.appId)
        if (waiter != null && !waiter.isFinishing) { show(waiter, w); return }
        val key = nextKey++
        pending[key] = w
        val title = system.registry.get(w.appId)?.title ?: w.appId
        Log.i(AppServer.TAG, "spun out: ${w.appId} gets a task of its own ($title)")
        // A new task always: started from a card's activity without it, Android 5 handed the
        // intent to that (singleTop) activity instead of making a document of its own.
        val intent = CardActivity.intent(app, w.appId, key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // From the card in front, if there is one: Android 10 and later refuse an activity
        // started from the background, and a card on screen is the foreground.
        val from: Context = system.foreground?.activity ?: app
        from.startActivity(intent)
    }

    override fun cardOpened(parent: AppWindow, child: AppWindow) {
        val holder = cardOf[parent]
        if (parent in placeholders && holder != null) {
            // A headless app's first card fills the card its launch put up; the root goes on headless.
            placeholders -= parent
            cardOf.remove(parent)
            show(holder, child)
            hide(parent)
        } else showAsCard(child, parent)
    }

    override fun hide(w: AppWindow) {
        hidden += w
        place(w, headlessHome())
    }

    /** Where a headless page goes now: the screen in front, else the newest card's activity, other than [except]. */
    private fun headlessHome(except: Any? = null): Pair<ViewGroup, Context>? {
        system.foreground?.takeIf { it !== except }?.let { return it.headlessHolder to it.activity }
        activities.lastOrNull { it !== except }?.let { return it.holder to it }
        return null
    }

    /** [w] into [home]'s holder, its context that screen's; with no home, unattached until one comes. */
    private fun place(w: AppWindow, home: Pair<ViewGroup, Context>?) {
        if (home != null && w.parent === home.first) return
        (w.parent as? ViewGroup)?.removeView(w)
        if (home == null) { rebase(w, app); return }
        rebase(w, home.second)
        home.first.addView(w, FrameLayout.LayoutParams(1, 1))
    }

    /** [ui] has come to the front: the headless pages go with it, so they go on running; so do the dashboards and alerts, with Notifications in Cards. */
    fun follow(ui: LunaSystem.ForegroundUi) {
        notesScreen = ui
        moveNotes()
        if (hidden.isEmpty()) return
        val home = ui.headlessHolder to (ui.activity as Context)
        for (w in hidden) place(w, home)
    }

    /** [ui] has gone (the shell): the headless pages it held go elsewhere. */
    fun released(ui: LunaSystem.ForegroundUi) {
        if (notesScreen === ui) notesScreen = null
        // Those lent to the shell come back; the shell's own notifications go with it.
        for ((w, at) in noteAt.entries.toList()) if (at is LifecyclePlatform) { noteAt.remove(w); lent -= w }
        val home = headlessHome(except = ui)
        for (w in hidden.toList()) if (w.parent === ui.headlessHolder) place(w, home)
        moveNotes()
    }

    override fun isHidden(w: AppWindow) = w in hidden

    override fun showDashboard(w: AppWindow) { notes[w] = false; placeNote(w) }
    override fun showAlert(w: AppWindow) { notes[w] = true; placeNote(w) }
    override fun showInDock(w: AppWindow) = lend(w, "dock window") { it.showInDock(w) }

    // ---- dashboards and popup alerts ----

    /** The dashboards (false) and popup alerts (true) the spun-out cards' apps have open, oldest first. */
    private val notes = LinkedHashMap<AppWindow, Boolean>()
    /** Where each is shown: a card's activity, the shell's front (lent to it), or [PARKED]. */
    private val noteAt = HashMap<AppWindow, Any>()
    /**
     * Where they show while Notifications in Cards is on ([SpunOutCards.notificationsInCards]):
     * the screen last in front, a card's activity or the shell, so a card's bar has them as
     * webOS's one bar did whichever app was up. Off, they are the shell's, as before.
     */
    private var notesScreen: LunaSystem.ForegroundUi? = null

    /** Where [notes] belong now: a card's activity, the shell's front, or [PARKED] (running, out of sight). */
    private fun notesHome(): Any {
        val shellFront = system.shell?.front
        if (!SpunOutCards.notificationsInCards(app)) return shellFront ?: PARKED
        when (val s = notesScreen) {
            is CardActivity -> if (!s.isFinishing && s in activities) return s
            is ShellActivity -> if (s === system.shell) return s.front
        }
        return frontCard() ?: shellFront ?: activities.lastOrNull { !it.isFinishing } ?: PARKED
    }

    /** [w] shown where [notes] belong. */
    private fun placeNote(w: AppWindow) {
        val alert = notes[w] ?: return
        val to = notesHome()
        val at = noteAt[w]
        if (at === to) return
        if (at != null) takeOut(w, at, alert)
        putIn(w, to, alert)
        // Where a note went, for a device pass (Workbench/device-test.sh, section 16).
        Log.i(AppServer.TAG, "notes: ${w.appId}'s ${if (alert) "alert" else "dashboard"} to ${when (to) { is CardActivity -> "a spun-out card"; PARKED -> "nowhere (parked)"; else -> "the shell" }}")
    }

    /** Every dashboard and alert moved to where they belong now: another screen came to the front, one went, or the setting changed. */
    fun moveNotes() { for (w in notes.keys.toList()) placeNote(w) }

    private fun putIn(w: AppWindow, to: Any, alert: Boolean) {
        noteAt[w] = to
        when (to) {
            is CardActivity -> {
                (w.parent as? ViewGroup)?.removeView(w)
                rebase(w, to)
                if (alert && to.notificationsAtBottom) to.closeDropDown()
                if (alert) to.notifications.popups.show(w, w.attributes.optInt("height", DEFAULT_ALERT_HEIGHT))
                else to.notifications.addDashboard(w, bannerIcon(w.attributes.optString("icon"), w.appId))
                // As the shell's: a dashboard hears its focus with the drop-down's (DashboardMenu.add).
            }
            is LifecyclePlatform -> {
                (w.parent as? ViewGroup)?.removeView(w)
                system.shell?.let { rebase(w, it) }
                lent += w
                if (alert) to.showAlert(w) else to.showDashboard(w)
            }
            else -> {
                Log.i(AppServer.TAG, "spun out: no screen for ${w.appId}'s ${if (alert) "alert" else "dashboard"}; it runs out of sight")
                place(w, headlessHome())
            }
        }
    }

    private fun takeOut(w: AppWindow, at: Any, alert: Boolean) {
        noteAt.remove(w)
        when (at) {
            is CardActivity -> if (alert) at.notifications.popups.remove(w) else at.notifications.removeDashboard(w)
            is LifecyclePlatform -> { lent -= w; at.takeBack(w) }
            else -> (w.parent as? ViewGroup)?.removeView(w)
        }
    }

    /** Whether [w] is a dashboard or alert of the spun-out cards' placement. */
    fun holdsNote(w: AppWindow) = w in notes
    /** How many dashboards and alerts the spun-out cards hold (the log, for device-test.sh). */
    val noteCount get() = notes.size

    /**
     * Another front's window shown here as a note (LunaSystem.notesFront) has closed or
     * detached: out of wherever it was shown. False when it wasn't one.
     */
    fun dropNote(w: AppWindow): Boolean = forgetNote(w)

    /** A dashboard or alert that has closed or is closing: out of wherever it was shown. */
    private fun forgetNote(w: AppWindow): Boolean {
        val alert = notes.remove(w) ?: return false
        noteAt[w]?.let { takeOut(w, it, alert) }
        return true
    }

    /** A dashboard, an alert or a dock window goes to the shell, if it is up; headless otherwise. */
    private fun lend(w: AppWindow, what: String, show: (LunaSystem.Front) -> Unit) {
        val shellFront = system.shell?.front
        if (shellFront != null) { lent += w; show(shellFront); return }
        Log.i(AppServer.TAG, "spun out: no shell for ${w.appId}'s $what; it runs headless")
        hide(w)
    }

    override fun windowClosed(w: AppWindow) {
        if (forgetNote(w)) return
        if (lent.remove(w)) { system.shell?.front?.windowClosed(w); return }
        hidden -= w
        placeholders -= w
        noSplash -= w
        pending.entries.removeAll { it.value == w }
        cardOf.remove(w)?.let { a -> if (!a.isFinishing) { a.closedBySystem = true; a.finishAndRemoveTask() } }
    }

    override fun detach(w: AppWindow) {
        if (forgetNote(w)) return
        if (w in lent) { system.shell?.front?.detach(w); return }
        (w.parent as? ViewGroup)?.removeView(w)
    }

    /** [window] has closed: whatever it held of its activity (the screen kept on) goes. */
    fun windowGone(window: AppWindow) {
        cardOf[window]?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ---- the cards' activities ----

    /**
     * A card's activity has been made: for the window it was started for ([key]), or for an
     * app (its icon on Android's home screen, or Android bringing a task back from Recents
     * after Lunacy's process had gone), which is launched into it.
     */
    fun arrived(a: CardActivity, key: Int, appId: String?, params: org.json.JSONObject? = null) {
        activities += a
        // Headless pages left unattached by the last activity to go come to this one.
        for (w in hidden) if (w.parent == null) place(w, a.holder to a)
        val w = pending.remove(key)
        if (w != null) { show(a, w); return }
        if (appId == null || system.registry.get(appId) == null) { Log.w(AppServer.TAG, "spun out: nothing to show for $appId"); a.closedBySystem = true; a.finishAndRemoveTask(); return }
        // The app's splash while it starts (and the system, if it is booting): no black task.
        splashOn(a, appId)
        launchInto(a, appId, params)
    }

    /** [appId] launched for [a], whose card it takes; already running, its card comes forward instead. */
    fun launchInto(a: CardActivity, appId: String, params: org.json.JSONObject?) {
        if (cardOf.values.none { it === a }) waiting[appId] = a
        // The launch may wait for the boot-time apps; the wait for a card starts when it goes.
        system.lifecycle.launchFromOutside(system.bootAppsToCome()) {
            system.launchIn(this) { system.launch(appId, params) }
            // A relaunch the app handles itself opens nothing for this activity: it goes.
            main.postDelayed({
                if (waiting[appId] === a) {
                    waiting.remove(appId)
                    Log.i(AppServer.TAG, "spun out: $appId opened no card for its task; it goes")
                    a.closedBySystem = true; a.finishAndRemoveTask()
                }
            }, WAIT_FOR_CARD_MS)
        }
    }

    /** [w] in [a]: its page's context is the activity now, and the task takes the app's name and icon. */
    private fun show(a: CardActivity, w: AppWindow) {
        rebase(w, a)
        (w.parent as? ViewGroup)?.removeView(w)
        a.card?.let { old -> if (old !== w) { cardOf.remove(old); (old.parent as? ViewGroup)?.removeView(old) } }
        if (a.card !== w) { a.cardReady = w.stageReady; a.cardDrawn = w.drawnOnce }
        a.card = w
        cardOf[w] = a
        a.content.addView(w, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        a.showBar(w, info = system.registry.get(w.appId))
        if (w !in noSplash) splashOn(a, w.appId) else a.liftSplash(now = true)
        val info = system.registry.get(w.appId)
        // On Android 5 a further window's task keeps this name but shows Lunacy's icon, set in
        // onCreate or again on resume alike (the HP 10 G2, 2026-12-06): not yet understood.
        a.setTaskDescription(android.app.ActivityManager.TaskDescription(info?.title ?: w.appId, info?.let { luna.appIcon(it) }))
        w.requestFocus()
        w.setScreenOrientation(facts.screenOrientation())
        orientationRequested(w)
        system.lifecycle.shown(w)
        if (a.isResumedNow) w.setStageActive(true)
    }

    /** A page's context becomes [a]'s, so its dialogs, pickers and keyboard are that window's. */
    private fun rebase(w: AppWindow, a: Context) {
        (w.context as? MutableContextWrapper)?.baseContext = a
    }

    /**
     * A card's activity has gone. Thrown away in Recents (or Back out of a card the app keeps
     * no way out of), its card closes as a card thrown away in the card view did; its
     * headless pages move to the screen in front or another card's activity, or wait unattached for the next.
     */
    fun gone(a: CardActivity) {
        // Its dashboards and alerts out first, while its views are there to take them from.
        for ((w, at) in noteAt.entries.toList()) if (at === a) takeOut(w, a, notes[w] == true)
        if (notesScreen === a) notesScreen = null
        activities.remove(a)
        waiting.entries.removeAll { it.value === a }
        val orphans = (0 until a.holder.childCount).map { a.holder.getChildAt(it) as AppWindow }
        a.holder.removeAllViews()
        val home = headlessHome(except = a)
        for (w in orphans) place(w, home)
        val w = a.card
        a.card = null
        if (w != null && cardOf[w] === a) {
            cardOf.remove(w)
            (w.parent as? ViewGroup)?.removeView(w)
            rebase(w, app)
            if (!a.closedBySystem && !a.isChangingConfigurations) {
                Log.i(AppServer.TAG, "spun out: ${w.appId}'s task was thrown away; its card closes")
                system.lifecycle.windowClosed(w)
            }
        }
        moveNotes()
        system.spunOutEmpty()
    }

    // ---- the windows (WindowHost) ----

    override val server: AppServer get() = system.server
    override val bus get() = system.bus
    override fun onWindowOpened(parent: AppWindow, child: AppWindow) = system.windowOpened(parent, child)
    override fun onWindowClosed(window: AppWindow) = system.lifecycle.windowClosed(window)

    override fun onStageReady(window: AppWindow) {
        if (window in placeholders) withdrawPlaceholder(window) else cardReady(window)
    }
    override fun onPageLoaded(window: AppWindow) {
        main.postDelayed({
            if (window.stageReady) return@postDelayed
            if (window in placeholders) withdrawPlaceholder(window) else cardReady(window)
        }, CardHost.SHOW_WINDOW_TIMEOUT_MS)
    }
    override fun onPageDrawn(window: AppWindow) {
        val a = cardOf[window]?.takeIf { it.card === window && window !in placeholders } ?: return
        a.cardDrawn = true; a.liftSplash()
    }

    /**
     * The launching card's placeholder (CardSplash, as the shell's card has it): the app's
     * icon pulsing on the loading background over the task, from the moment the task is up
     * until the app counts as ready (stageReady, or 3 s after loading) *and* has drawn, when it
     * cross-fades away (CardHost.stageReady, CardLayer.lift). A headless app's placeholder root
     * keeps it until its first card window takes the root's place.
     */
    private fun splashOn(a: CardActivity, appId: String) {
        if (a.splash != null) { a.liftSplash(); return }
        val info = system.registry.get(appId) ?: return
        val splash = CardSplash(a, luna, luna.splashIcon(info))
        a.splash = splash
        a.content.addView(splash, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun cardReady(window: AppWindow) {
        val a = cardOf[window]?.takeIf { it.card === window } ?: return
        a.cardReady = true; a.liftSplash()
    }

    /** A headless app is up with no card of its own: its task goes, and its root goes on headless. */
    private fun withdrawPlaceholder(window: AppWindow) {
        main.postDelayed({
            if (window !in placeholders) return@postDelayed
            placeholders -= window
            val a = cardOf.remove(window) ?: return@postDelayed
            Log.i(AppServer.TAG, "launch ${window.appId}: no card opened; its task goes")
            a.card = null
            hide(window)
            a.closedBySystem = true; a.finishAndRemoveTask()
        }, CardHost.PLACEHOLDER_GRACE_MS)
    }

    override fun activate(window: AppWindow) { cardOf[window]?.toFront() }

    override fun keyboard(window: AppWindow, show: Boolean) {
        val imm = app.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        if (show) { window.requestFocus(); imm.showSoftInput(window, 0) } else imm.hideSoftInputFromWindow(window.windowToken, 0)
    }

    override fun blockScreenTimeout(window: AppWindow, block: Boolean) {
        val a = cardOf[window] ?: return
        if (block) a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Full screen takes the card's webOS status bar away, as webOS slid its own off the top. */
    override fun fullScreen(window: AppWindow) {
        cardOf[window]?.takeIf { it.card === window }?.barFor(window)
    }

    override fun orientationRequested(window: AppWindow) {
        val a = cardOf[window] ?: return
        a.requestedOrientation = ShellActivity.ORIENTATIONS[window.fixedOrientation] ?: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun activityId(window: AppWindow): Int = system.lifecycle.activityId(window)
    override fun stageFocused(window: AppWindow, focused: Boolean) = system.lifecycle.stageFocused(window, focused)
    override fun hybridPlugins(window: AppWindow): HybridPlugins? = system.hybridPlugins(window)

    /**
     * A banner goes where it can be seen: the status bar of the spun-out card in front, as
     * webOS's went to the one status bar whichever app was up; else the shell's. An app's
     * own banners were webOS's toasts, so in a card they would otherwise just be missing
     * (codepoet, 2026-12-07).
     */
    override fun addBanner(window: AppWindow, message: String, params: String, icon: String, soundClass: String, soundFile: String, duration: Int): Int {
        bannerInFrontCard(window, message, params, icon, soundClass, soundFile, duration)?.let { return it }
        system.shell?.let { return it.addBanner(window, message, params, icon, soundClass, soundFile, duration) }
        Log.i(AppServer.TAG, "spun out: no shell for ${window.appId}'s banner \"$message\"")
        return 0
    }

    /**
     * [window]'s banner in the spun-out card in front, its id; null with no card in front.
     * The shell's own windows' banners come here too while a card is in front (ShellActivity).
     */
    fun bannerInFrontCard(window: AppWindow, message: String, params: String, icon: String, soundClass: String, soundFile: String, duration: Int): Int? {
        val a = frontCard() ?: return null
        val id = bannerIds.getAndIncrement()
        a.notifications.addBanner(Banner(id, window, window.appId, message, bannerIcon(icon, window.appId), params, soundClass, soundFile, duration))
        return id
    }
    override fun removeBanner(window: AppWindow, id: Int) { removeCardBanner(window, id); system.shell?.removeBanner(window, id) }
    override fun clearBanners(window: AppWindow) { clearCardBanners(window); system.shell?.clearBanners(window) }
    /** [window]'s banner out of every card's queue. */
    fun removeCardBanner(window: AppWindow, id: Int) = cardOf.values.toSet().forEach { it.notifications.removeBanner(window, id) }
    fun clearCardBanners(window: AppWindow) = cardOf.values.toSet().forEach { it.notifications.clearBanners(window) }
    override fun copiedToClipboard(window: AppWindow) {
        val a = frontCard() ?: return run { system.shell?.copiedToClipboard(window) }
        a.copied?.let { (w, id) -> a.notifications.removeBanner(w, id) }
        val id = bannerIds.getAndIncrement()
        a.notifications.addBanner(Banner(id, window, window.appId, "Selection Copied", bannerIcon(null, window.appId), "{ }"))
        a.copied = window to id
    }

    /** A banner from the system itself, in the card in front; false when no card is in front. */
    fun systemBanner(appId: String, message: String, params: String): Boolean {
        val a = frontCard() ?: return false
        a.notifications.addBanner(Banner(bannerIds.getAndIncrement(), null, appId, message, bannerIcon(null, appId), params))
        return true
    }

    /** The spun-out card Android has in front, if it is one. */
    private fun frontCard(): CardActivity? = (system.foreground as? CardActivity)?.takeIf { !it.isFinishing }

    fun bannerIcon(url: String?, appId: String) = NotificationHost.icon(app, luna, system.server, system.registry, url, appId)

    /** Banner ids of the cards' own, apart from the shell's (NotificationHost counts from 1). */
    private val bannerIds = java.util.concurrent.atomic.AtomicInteger(1_000_000)

    override fun paste(window: AppWindow) {
        val clip = (app.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(app)?.toString() ?: return
        window.evaluateJavascript(PageHooks.call(PageHooks.PASTE, jsString(text)), null)
    }

    override fun playSound(window: AppWindow, soundClass: String, soundFile: String, duration: Int) =
        system.sounds.play(window.appId, soundClass, soundFile, duration)

    override fun mediaBase() = system.mediaBase()
    override fun deviceInfo(emulated: Boolean) = facts.deviceInfo(emulated)
    override fun screenOrientation() = facts.screenOrientation()
    override fun windowOrientation(emulated: Boolean) = facts.windowOrientation(emulated)
    override fun screenSize(emulated: Boolean) = facts.screenSize(emulated)
    override fun localeInfo() = facts.localeInfo()
    override val pixelScale get() = luna.density
    override fun fixedViewportWidth(appId: String) = facts.fixedViewportWidth(appId)

    /** The screen turned: every spun-out card's page hears it before its resize. */
    fun orientationChanged() {
        val o = facts.screenOrientation()
        for (w in cardOf.keys) w.setScreenOrientation(o)
    }

    companion object {
        /** How long a task started for an app waits for the app's card before it goes. */
        const val WAIT_FOR_CARD_MS = 10_000L
        /** A popup alert's height when its window gives none, in TouchPad px (NotificationHost's). */
        const val DEFAULT_ALERT_HEIGHT = 200
        /** Where a dashboard or alert is with no screen to show it: running in a headless holder. */
        private val PARKED = Any()
    }
}

/**
 * One spun-out card: an Android task of its own (a document), its window [card], and a 1 px
 * [holder] for headless pages ([SpunOut]). Started by Lunacy for a window ([EXTRA_WINDOW]), or
 * for an app by id ([HomeScreenPins.EXTRA_APP]) from outside.
 */
class CardActivity : Activity(), LunaSystem.ForegroundUi {
    private lateinit var system: LunaSystem
    lateinit var root: FrameLayout
        private set
    lateinit var holder: FrameLayout
        private set
    override val headlessHolder: ViewGroup get() = holder
    /** The system menu on [bar]'s right, as the shell's ([CardSystemMenu]). */
    private lateinit var systemMenu: CardSystemMenu
    /** The card's page and its splash, below [bar]. */
    lateinit var content: FrameLayout
        private set
    /**
     * webOS's status bar over the card, as over a maximized card in the shell: the app's title,
     * whose ▾ opens its app menu, and the clock, battery and radios. Android's own bars are
     * hidden as the shell hides them ([goImmersive]); a swipe from the top edge shows them for
     * a moment over it. Banners show in it, and, with Notifications in Cards on, the
     * dashboards and popup alerts ([SpunOut]'s).
     */
    lateinit var bar: StatusBar
        private set

    /** The dashboards' drop-down under [bar], as the shell's (DashboardMenu), and the tap catcher round it. */
    private lateinit var dropDown: DashboardMenu
    private lateinit var dropScrim: android.view.View
    /** Popup alerts under [bar], as the shell's (PopupLayer). */
    private lateinit var popups: PopupLayer

    /**
     * Where this card's notifications are, as the shell's (NotificationHost): in [bar] and its
     * drop-down, or on a phone held upright in the Pre3's area along the bottom, decided from
     * this card's own screen and moved on a turn.
     */
    private lateinit var placement: NotificationPlacement

    /**
     * Banners in [bar] or the area, the card's own queue (SpunOut.addBanner), and the dashboards
     * and alerts SpunOut gives this card while it is in front.
     */
    val notifications: Notifications get() = placement.notifications
    /** Whether the notifications are in the area along the bottom now. */
    val notificationsAtBottom: Boolean get() = placement.atBottom

    private fun newNotifications(bar: BannerSurface, menu: DashboardHost, popups: AlertHost) =
        Notifications(system.spunOut.luna, bar, menu, popups, onBannerTap = { b ->
            closeDropDown()
            system.launch(b.appId, try { org.json.JSONObject(b.params) } catch (e: Exception) { null })
        }, onNoDashboards = { closeDropDown() },
            onBannerShown = { b -> system.sounds.play(b.appId, b.soundClass, b.soundFile, b.soundDuration) })
    /** The last "Selection Copied" banner, which the next one replaces. */
    var copied: Pair<AppWindow, Int>? = null
    /** The window this card shows. */
    var card: AppWindow? = null
    /** The launching placeholder over [card] ([SpunOut.splashOn]), until the app is ready and has drawn. */
    var splash: CardSplash? = null
    var cardReady = false
    var cardDrawn = false

    /** The placeholder goes once [card] is ready and has drawn ([now]: at once, without its fade). */
    fun liftSplash(now: Boolean = false) {
        val s = splash ?: return
        if (now) { splash = null; (s.parent as? android.view.ViewGroup)?.removeView(s); return }
        if (card == null || !cardReady || !cardDrawn) return
        splash = null
        s.dismiss()
    }

    /** Whether Lunacy itself is ending this task (the card closed), rather than the person throwing it away. */
    var closedBySystem = false
    var isResumedNow = false
        private set
    override val activity: Activity get() = this

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        system = LunaSystem.get(this)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        // The screen: the card's [root], and on a phone the notification area along the bottom
        // that the root gives way to, as the shell's (ShellChrome's screen and root).
        screen = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        screen.addView(root, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        holder = FrameLayout(this)
        root.addView(holder, FrameLayout.LayoutParams(1, 1))
        val luna = system.spunOut.luna
        content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            .apply { topMargin = luna.px(StatusBar.HEIGHT) })
        buildChrome()
        setContentView(screen)
        goImmersive()
        root.viewTreeObserver.addOnGlobalLayoutListener(keyboardWatch)
        system.spunOut.arrived(this, intent.getIntExtra(EXTRA_WINDOW, -1), intent.getStringExtra(HomeScreenPins.EXTRA_APP), params(intent))
    }

    /** The card's screen: its [root], and on a phone the notification area along the bottom. */
    private lateinit var screen: FrameLayout

    /** The bar, its menus and the notifications' surfaces over [root], in the cards' layout (SpunOut.luna). */
    private fun buildChrome() {
        val luna = system.spunOut.luna
        bar = StatusBar(this, luna)
        bar.onTitleTap = { openAppMenu() }
        // The shell's order under the bar (ShellChrome): alerts, the tap catcher, the drop-down.
        popups = PopupLayer(this, luna)
        root.addView(popups, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            .apply { topMargin = luna.px(StatusBar.HEIGHT) })
        dropScrim = android.view.View(this).apply { visibility = android.view.View.GONE; setOnClickListener { closeDropDown() } }
        root.addView(dropScrim, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // A row swiped away closes its dashboard, as in the shell.
        dropDown = DashboardMenu(this, luna) { w -> notifications.removeDashboard(w); system.lifecycle.windowClosed(w) }
        root.addView(dropDown, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = luna.px(StatusBar.HEIGHT); gravity = android.view.Gravity.TOP or android.view.Gravity.START
        })
        val area = if (!luna.phone) null else NotificationPlacement.area(this, luna, screen, root) { w -> notifications.removeDashboard(w); system.lifecycle.windowClosed(w) }
            .also { a -> a.onNotificationTap = { if (!notifications.tapBanner()) toggleDropDown() } }
        placement = NotificationPlacement(this, bar, dropDown, popups, area,
            iconOf = { system.spunOut.bannerIcon(it.attributes.optString("icon"), it.appId) },
            alertHeight = { it.attributes.optInt("height", SpunOut.DEFAULT_ALERT_HEIGHT) }, make = ::newNotifications)
        bar.onNotificationTap = { if (!notifications.tapBanner()) toggleDropDown() }
        systemMenu = CardSystemMenu(this, luna, bar, system, ::askPermissions).also { it.build(root) }
        // Opening one of the bar's menus closes the other (StatusBar::slotMenuGroupActivated).
        val systemTap = bar.onSystemTap
        bar.onSystemTap = { closeDropDown(); systemTap() }
        root.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, luna.px(StatusBar.HEIGHT)))
    }

    /**
     * The shell went to the other layout (a Duo spanned or folded to one screen): the bar and
     * the notifications are built again in it, as the shell's are (ShellChrome.reshell), so a
     * phone's card has the Pre3's area along the bottom. The dashboards, alerts and banners on
     * show move to the new ones; the page is scaled and its layout's images fetched again.
     */
    fun layoutChanged() {
        closeDropDown()
        if (systemMenu.isOpen) systemMenu.close()
        val old = notifications
        val dashboards = old.dashboards
        val alerts = old.popups.windows
        val banners = old.handOverBanners()
        dashboards.forEach { old.removeDashboard(it) }
        alerts.forEach { old.popups.remove(it) }
        systemMenu.remove()
        listOf(bar, popups, dropScrim, dropDown).forEach { root.removeView(it) }
        placement.area?.let { screen.removeView(it) }
        (root.layoutParams as FrameLayout.LayoutParams).let { lp -> if (lp.bottomMargin != 0) { lp.bottomMargin = 0; root.layoutParams = lp } }
        buildChrome()
        placement.give(dashboards, alerts, banners)
        card?.let { w ->
            showBar(w, system.registry.get(w.appId))
            content.post { w.rescale() }
            w.evaluateJavascript(AppServer.REFETCH_LAYOUT_IMAGES, null)
        }
        goImmersive()
    }

    /** The bar for [w], as the shell's onMaximized sets its own: the app's title and colour, or none for a full-screen card. */
    fun showBar(w: AppWindow, info: org.webosarchive.lunacy.card.AppInfo?) {
        // An emulated card has its title on its own status bar; this one shows the carrier string.
        bar.title = if (w.emulated) StatusBar.CARRIER_TEXT else info?.title ?: w.appId
        bar.setMode(StatusBar.Mode.APP, w.statusBarColor)
        barFor(w)
    }

    /** The bar is there unless the card is full screen; the page takes the space it leaves. */
    fun barFor(w: AppWindow) {
        val top = if (w.fullScreen) 0 else system.spunOut.luna.px(StatusBar.HEIGHT)
        bar.visibility = if (w.fullScreen) android.view.View.GONE else android.view.View.VISIBLE
        // A full-screen card has the area take no space, as the shell's (StatusBar.onSlide).
        placement.area?.fullScreen = w.fullScreen
        val lp = content.layoutParams as FrameLayout.LayoutParams
        if (lp.topMargin != top) { lp.topMargin = top; content.layoutParams = lp }
    }

    /** The bar's notifications tapped with no banner on show: the dashboards' drop-down opens or closes. */
    private fun toggleDropDown() = if (notifications.menu.isOpen) closeDropDown() else openDropDown()

    /** As the shell's (ShellChrome.openMenu): its right edge 15 px past the notification group's; not over an alert. */
    private fun openDropDown() {
        if (!notifications.hasDashboards || notifications.popups.showing) return
        if (systemMenu.isOpen) systemMenu.close()
        // A phone's open over the bottom; a tap above them closes them (the soft dismiss).
        if (notificationsAtBottom) { dropScrim.visibility = android.view.View.VISIBLE; notifications.menu.open(); return }
        val luna = system.spunOut.luna
        dropDown.measure(0, 0)
        (dropDown.layoutParams as FrameLayout.LayoutParams).leftMargin =
            (bar.notificationRight + luna.px(15f) - dropDown.measuredWidth).toInt().coerceAtLeast(0)
        dropDown.requestLayout()
        dropScrim.visibility = android.view.View.VISIBLE
        bar.menuOpen = true
        dropDown.open()
    }

    fun closeDropDown() {
        if (!::placement.isInitialized) return
        dropScrim.visibility = android.view.View.GONE
        bar.menuOpen = false
        notifications.menu.close()
    }

    /**
     * The title's ▾, as in the shell (ShellChrome.toggleAppMenu): the app relaunched with
     * {"palm-command":"open-app-menu"}, which Enyo and Mojo open their app menu on.
     */
    private fun openAppMenu() {
        val w = card ?: return
        system.launch(w.appId, org.json.JSONObject().put("palm-command", "open-app-menu"))
    }

    /** Android's bars hidden, as the shell hides them (ShellChrome.goImmersive); a swipe from an edge shows them for a moment. */
    private fun goImmersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) goImmersive()
    }

    /**
     * Follows the keyboard, as the shell's ShellChrome.watchKeyboard does: in full screen Android
     * doesn't resize the window for it. Mojo.keyboardShown(true), then the page shrinks to the
     * space above it (or, for a window that asked not to be resized, Mojo.positiveSpaceChanged
     * says so); on hiding it grows back, Mojo.keyboardShown(false) follows and the page's input
     * focus goes with the keyboard.
     */
    private var keyboardHeight = 0
    private val keyboardWatch = android.view.ViewTreeObserver.OnGlobalLayoutListener {
        val r = android.graphics.Rect()
        root.getWindowVisibleDisplayFrame(r)
        val full = root.rootView.height
        val h = (full - r.bottom).let { if (it > full / 6) it else 0 }
        if (h == keyboardHeight) return@OnGlobalLayoutListener
        keyboardHeight = h
        // A phone's notification area steps aside for the keyboard and comes back after it.
        placement.area?.suspended = h > 0
        val w = card
        val lp = content.layoutParams as FrameLayout.LayoutParams
        if (h > 0) {
            w?.callMojo("keyboardShown", "true")
            if (w == null || w.keyboardResizes) { lp.bottomMargin = h; content.layoutParams = lp }
            else w.callMojo("positiveSpaceChanged", "${Math.round(content.width / w.pageScale)},${Math.round((content.height - h) / w.pageScale)}")
        } else {
            val resized = lp.bottomMargin != 0
            lp.bottomMargin = 0; content.layoutParams = lp
            if (w != null && !resized) w.callMojo("positiveSpaceChanged", "${Math.round(content.width / w.pageScale)},${Math.round(content.height / w.pageScale)}")
            w?.let { win -> content.post { win.callMojo("keyboardShown", "false") } }
            w?.removeInputFocus()
            goImmersive()  // Android shows its bars with the keyboard and leaves them up
        }
    }

    /** The app's icon again (documentLaunchMode intoExisting): a relaunch, which the app may answer itself. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val appId = intent.getStringExtra(HomeScreenPins.EXTRA_APP) ?: return
        // Another window's task, handed here instead of made: never sent on again (that looped on
        // Android 5, 2026-12-06), only said.
        if (intent.getIntExtra(EXTRA_WINDOW, -1) >= 0) { Log.w(AppServer.TAG, "spun out: a window's task was handed to $appId's card; dropped"); return }
        system.spunOut.launchInto(this, appId, params(intent))
    }

    /** The launch's params ([EXTRA_PARAMS], JSON), if it has any; a malformed one is logged and left out. */
    private fun params(intent: Intent): org.json.JSONObject? = intent.getStringExtra(EXTRA_PARAMS)?.let { raw ->
        runCatching { org.json.JSONObject(raw) }.onFailure { Log.w(AppServer.TAG, "spun out: params is not JSON (${raw.length} characters)") }.getOrNull()
    }

    override fun onResume() {
        super.onResume(); isResumedNow = true
        system.resumed(this)
        card?.setStageActive(true)
    }

    override fun onPause() {
        isResumedNow = false
        card?.setStageActive(false)
        system.paused(this)
        org.webosarchive.lunacy.card.CookieFlush.now()
        super.onPause()
    }

    override fun onDestroy() {
        root.viewTreeObserver.removeOnGlobalLayoutListener(keyboardWatch)
        if (::systemMenu.isInitialized) systemMenu.stop()
        system.spunOut.gone(this)
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        system.lifecycle.trimMemory(level)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        system.spunOut.orientationChanged()
        // This card's own shape decides where its notifications are, whatever the shell's.
        placement.place(before = ::closeDropDown)
        goImmersive()
    }

    /** This card's task to the front. */
    fun toFront() {
        (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).moveTaskToFront(taskId, 0)
    }

    /**
     * Android's Back, its button or its gesture, is webOS's back gesture here, as on a webOS
     * phone: the app goes back a step. One the app doesn't use, at its first scene, leaves the
     * card for Android, as an Android app's Back does (codepoet, 2026-12-07). A keyboard's
     * Escape is the back gesture too. With gesture navigation the back gesture is the edge
     * swipe, so [EdgeSwipe]'s rule holds: with Edge Swipe for Home on it is Home, and the card
     * goes behind (codepoet, 2026-12-10).
     */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (systemMenu.isOpen) { systemMenu.close(); return }
        if (notifications.menu.isOpen) { closeDropDown(); return }
        if (EdgeSwipe.gestureNavigation(this) && edgeSwipeHome()) return goBehind()
        back()
    }

    /** webOS's back gesture to the app; one it doesn't use sends the card behind. */
    private fun back() {
        val w = card ?: return goBehind()
        w.sendBack { used -> if (!used && !isFinishing) goBehind() }
    }

    private fun edgeSwipeHome(): Boolean =
        EdgeSwipe.isHome(runCatching { system.systemService.get("sysUiEnableNextPrevGestures") }.getOrNull())

    /** The card's task behind, to Android: Home from an edge swipe, or a back the app didn't use. */
    private fun goBehind() { moveTaskToBack(true) }

    /**
     * The side bands, as in the shell's maximized card (CardLayer's dead zone, luna-deltas.md
     * B15): a touch that starts in the 15 px band at the left or right edge never reaches the
     * app, and one that goes in past the trigger, more across than up or down, is [EdgeSwipe]'s:
     * Home with Edge Swipe for Home on, which sends the card behind, to Android; webOS's back
     * gesture with it off. Once per touch. Only with three-button navigation: with gesture
     * navigation the bands are left alone, and the swipe is Android's back gesture, [onBackPressed].
     */
    /** The touch began in a side band: +1 the left, -1 the right, 0 not; [inBand] holds for the whole touch. */
    private var side = 0
    private var inBand = false
    private var sideDownX = 0f
    private var sideDownY = 0f

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        val luna = system.spunOut.luna
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            val edge = luna.px(CardLayer.Params.EDGE)
            val w = root.width
            // Only with three-button navigation: with gesture navigation the swipe is Android's back
            // gesture, which decides later than our trigger, and comes as onBackPressed; watching
            // the bands too raced it, a back without Android's haptic (codepoet, 2026-12-10).
            side = if (EdgeSwipe.gestureNavigation(this)) 0
                else if (e.x <= edge) 1 else if (w > 0 && e.x >= w - 1 - edge) -1 else 0
            inBand = side != 0
            sideDownX = e.x; sideDownY = e.y
        }
        if (!inBand) return super.dispatchTouchEvent(e)
        if (e.actionMasked == android.view.MotionEvent.ACTION_MOVE && side != 0) {
            val dx = (e.x - sideDownX) * side
            if (dx >= luna.px(CardLayer.Params.TRIGGER) && dx > Math.abs(e.y - sideDownY)) {
                side = 0
                if (edgeSwipeHome()) goBehind() else back()
            }
        }
        if (e.actionMasked == android.view.MotionEvent.ACTION_UP || e.actionMasked == android.view.MotionEvent.ACTION_CANCEL) { side = 0; inBand = false }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) { card?.sendBack(); return true }
        return super.onKeyDown(keyCode, event)
    }

    private val permissionCallbacks = mutableMapOf<Int, (Boolean, Boolean) -> Unit>()
    private var nextPermissionCode = 1000

    override fun askPermissions(permissions: List<String>, done: (granted: Boolean, askAgain: Boolean) -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < 23) { done(true, false); return }
        val code = nextPermissionCode++
        permissionCallbacks[code] = done
        requestPermissions(permissions.toTypedArray(), code)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
        val askAgain = android.os.Build.VERSION.SDK_INT >= 23 && permissions.any { shouldShowRequestPermissionRationale(it) }
        permissionCallbacks.remove(requestCode)?.invoke(granted, askAgain)
    }

    companion object {
        /** The key of the window this activity was started for (SpunOut.pending). */
        const val EXTRA_WINDOW = "window"
        /** The app's launch params, as JSON, for a launch from outside. */
        const val EXTRA_PARAMS = "params"

        /**
         * A card's task for [appId]: a document whose data names the app (and, for a window
         * Lunacy opened, the window), so the app's icon brings back its root card's task
         * (documentLaunchMode intoExisting) and each further window gets a task of its own.
         * The app's own asks for single top: Android 5 brought an existing document forward
         * and never handed it the intent, so a relaunch's params were lost.
         */
        fun intent(context: Context, appId: String, key: Int = -1): Intent =
            Intent(context, CardActivity::class.java)
                .setData(android.net.Uri.parse("lunacy-card://$appId" + if (key >= 0) "/$key" else ""))
                .putExtra(HomeScreenPins.EXTRA_APP, appId)
                .putExtra(EXTRA_WINDOW, key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or (if (key >= 0) Intent.FLAG_ACTIVITY_MULTIPLE_TASK else Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }
}

