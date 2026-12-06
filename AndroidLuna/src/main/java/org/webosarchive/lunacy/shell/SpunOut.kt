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
 * Headless pages live in a 1 px holder in whichever card's activity is newest; with none, they
 * are left unattached until one comes.
 *
 * Not in the spike's first step: dashboards, alerts and banners with no shell up (they are
 * logged and held headless), a Mojo cross-app scene over its card (it gets a card of its own),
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

    private val luna by lazy { Luna(app, FormFactor.isPhone(app)) }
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
        (w.parent as? ViewGroup)?.removeView(w)
        activities.lastOrNull()?.let { a -> rebase(w, a); a.holder.addView(w, FrameLayout.LayoutParams(1, 1)) }
    }

    override fun isHidden(w: AppWindow) = w in hidden

    override fun showDashboard(w: AppWindow) = lend(w, "dashboard") { it.showDashboard(w) }
    override fun showAlert(w: AppWindow) = lend(w, "alert") { it.showAlert(w) }
    override fun showInDock(w: AppWindow) = lend(w, "dock window") { it.showInDock(w) }

    /** A dashboard, an alert or a dock window goes to the shell, if it is up; headless otherwise. */
    private fun lend(w: AppWindow, what: String, show: (LunaSystem.Front) -> Unit) {
        val shellFront = system.shell?.front
        if (shellFront != null) { lent += w; show(shellFront); return }
        Log.i(AppServer.TAG, "spun out: no shell for ${w.appId}'s $what; it runs headless")
        hide(w)
    }

    override fun windowClosed(w: AppWindow) {
        if (lent.remove(w)) { system.shell?.front?.windowClosed(w); return }
        hidden -= w
        placeholders -= w
        pending.entries.removeAll { it.value == w }
        cardOf.remove(w)?.let { a -> if (!a.isFinishing) { a.closedBySystem = true; a.finishAndRemoveTask() } }
    }

    override fun detach(w: AppWindow) {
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
        for (w in hidden) if (w.parent == null) { rebase(w, a); a.holder.addView(w, FrameLayout.LayoutParams(1, 1)) }
        val w = pending.remove(key)
        if (w != null) { show(a, w); return }
        if (appId == null || system.registry.get(appId) == null) { Log.w(AppServer.TAG, "spun out: nothing to show for $appId"); a.closedBySystem = true; a.finishAndRemoveTask(); return }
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
        a.card = w
        cardOf[w] = a
        a.root.addView(w, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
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
     * headless pages move to another card's activity, or wait unattached for the next.
     */
    fun gone(a: CardActivity) {
        activities.remove(a)
        waiting.entries.removeAll { it.value === a }
        val orphans = (0 until a.holder.childCount).map { a.holder.getChildAt(it) as AppWindow }
        a.holder.removeAllViews()
        val next = activities.lastOrNull()
        for (w in orphans) { rebase(w, next ?: app); next?.holder?.addView(w, FrameLayout.LayoutParams(1, 1)) }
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
        system.spunOutEmpty()
    }

    // ---- the windows (WindowHost) ----

    override val server: AppServer get() = system.server
    override val bus get() = system.bus
    override fun onWindowOpened(parent: AppWindow, child: AppWindow) = system.windowOpened(parent, child)
    override fun onWindowClosed(window: AppWindow) = system.lifecycle.windowClosed(window)

    override fun onStageReady(window: AppWindow) { if (window in placeholders) withdrawPlaceholder(window) }
    override fun onPageLoaded(window: AppWindow) {
        main.postDelayed({ if (!window.stageReady && window in placeholders) withdrawPlaceholder(window) }, CardHost.SHOW_WINDOW_TIMEOUT_MS)
    }
    override fun onPageDrawn(window: AppWindow) {}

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

    /** Full screen hides Android's status bar over the card, as webOS's slid its own away. */
    override fun fullScreen(window: AppWindow) {
        val a = cardOf[window] ?: return
        if (window.fullScreen) a.window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN) else a.window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
    }

    override fun orientationRequested(window: AppWindow) {
        val a = cardOf[window] ?: return
        a.requestedOrientation = ShellActivity.ORIENTATIONS[window.fixedOrientation] ?: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun activityId(window: AppWindow): Int = system.lifecycle.activityId(window)
    override fun stageFocused(window: AppWindow, focused: Boolean) = system.lifecycle.stageFocused(window, focused)
    override fun hybridPlugins(window: AppWindow): HybridPlugins? = system.hybridPlugins(window)

    override fun addBanner(window: AppWindow, message: String, params: String, icon: String, soundClass: String, soundFile: String, duration: Int): Int {
        system.shell?.let { return it.addBanner(window, message, params, icon, soundClass, soundFile, duration) }
        Log.i(AppServer.TAG, "spun out: no shell for ${window.appId}'s banner \"$message\"")
        return 0
    }
    override fun removeBanner(window: AppWindow, id: Int) { system.shell?.removeBanner(window, id) }
    override fun clearBanners(window: AppWindow) { system.shell?.clearBanners(window) }
    override fun copiedToClipboard(window: AppWindow) { system.shell?.copiedToClipboard(window) }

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
    /** The window this card shows. */
    var card: AppWindow? = null
    /** Whether Lunacy itself is ending this task (the card closed), rather than the person throwing it away. */
    var closedBySystem = false
    var isResumedNow = false
        private set
    override val activity: Activity get() = this

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        system = LunaSystem.get(this)
        root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        holder = FrameLayout(this)
        root.addView(holder, FrameLayout.LayoutParams(1, 1))
        setContentView(root)
        system.spunOut.arrived(this, intent.getIntExtra(EXTRA_WINDOW, -1), intent.getStringExtra(HomeScreenPins.EXTRA_APP), params(intent))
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
    }

    /** This card's task to the front. */
    fun toFront() {
        (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).moveTaskToFront(taskId, 0)
    }

    /**
     * Back leaves the card for Android, as Back from an app opened from Android's home screen
     * does in the shell (HomeScreenPins); a keyboard's Escape is webOS's back gesture.
     */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { moveTaskToBack(true) }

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
