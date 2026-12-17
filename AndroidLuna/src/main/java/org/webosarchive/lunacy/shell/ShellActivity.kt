package org.webosarchive.lunacy.shell

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import org.json.JSONObject
import org.webosarchive.lunacy.card.AndroidCards
import org.webosarchive.lunacy.card.AndroidNotifications
import org.webosarchive.lunacy.card.AndroidTaskWindow
import org.webosarchive.lunacy.card.AppInfo
import org.webosarchive.lunacy.card.AppServer
import org.webosarchive.lunacy.card.AppWindow
import org.webosarchive.lunacy.card.Bus
import org.webosarchive.lunacy.card.FormFactor
import org.webosarchive.lunacy.card.HostWallpaper
import org.webosarchive.lunacy.card.HybridPlugins
import org.webosarchive.lunacy.card.androidComponent
import org.webosarchive.lunacy.card.LaunchPoint
import org.webosarchive.lunacy.card.LunacyService
import org.webosarchive.lunacy.card.NotificationIcons
import org.webosarchive.lunacy.card.PageHooks
import org.webosarchive.lunacy.card.Placement
import org.webosarchive.lunacy.card.SecurityPolicy
import org.webosarchive.lunacy.card.ShareToEmail
import org.webosarchive.lunacy.card.WindowHost
import org.webosarchive.lunacy.card.jsString

/**
 * The simulated Luna shell: wallpaper, cards, status bar, "Just type", quick launch.
 * Starts as a normal full-screen activity; nothing here assumes it isn't the home launcher.
 * The webOS system under it (the bus, the services, the apps' lifecycle) is [LunaSystem]'s,
 * which the shell is one front of (spun-out cards spike).
 */
class ShellActivity : Activity(), WindowHost, LunaSystem.ForegroundUi {
    private lateinit var sys: LunaSystem
    override val server: AppServer get() = sys.server
    override val bus: Bus get() = sys.bus
    override val activity: Activity get() = this
    /** The shell's face: launcher, Just Type, dock, status bar and menus, wallpaper (ShellChrome). */
    private lateinit var chrome: ShellChrome
    private val luna: Luna get() = chrome.luna
    private val registry get() = sys.registry
    private val lifecycle get() = sys.lifecycle
    private val sounds get() = sys.sounds
    /** Android's screen-lock setup is open for a setDevicePasscode: what to do when the person is back. */
    private var lockReturn: (() -> Unit)? = null
    private var lockLeft = false
    /** Android's credential confirmation is open for a matchDevicePasscode. */
    private var confirmReturn: ((Boolean) -> Unit)? = null
    /** What a window is told about the device and the screen, at the shell's scale. */
    private val facts by lazy { WindowFacts(this) { luna.density } }
    private var androidAppsAt: AndroidApps? = null
    /** Proof of concept: Android's own apps in the launcher, for Lunacy as the home screen. Its icons are at the shell's scale. */
    private val androidApps: AndroidApps get() =
        androidAppsAt ?: AndroidApps(this, sys.files, luna.px(Launcher.Params.ICON.toInt())).also {
            androidAppsAt = it
            // Read off the main thread; the launcher, dock and Just Type follow when it is in.
            it.refresh { if (androidAppsAt === it) { setLauncherApps(); showDock() } }
        }
    private var androidById: Map<String, AppInfo> = emptyMap()
    /** Shortcuts other apps pinned to the home screen, among Android's tiles. */
    private val pinned by lazy { PinnedShortcuts(this, sys.files, luna.px(Launcher.Params.ICON.toInt())) }
    /** Whether the shell is on screen (between onStart and onStop). */
    private var started = false
    /**
     * Whether the shell has been out of sight since it was last in front (onStop to onResume).
     * Android brings it back from another app with onStart before onNewIntent, so [started]
     * can't tell that Home from a Home press with the shell up: this can.
     */
    private var covered = false
    override fun onStart() {
        super.onStart(); started = true; sys.sleepWake.check("shell")
        sys.backgroundWork?.check()
        coveredCard?.let { w -> cards.maximized?.takeIf { it.window == w }?.windows?.forEach { it.setStageActive(true) } }
        coveredCard = null
    }
    override fun onStop() {
        // Another Android app has come over the shell with the screen on (Android's own
        // settings, from Screen & Lock): the card on show has left the screen, as a card
        // minimized to the card view had on webOS, and hears so; it is activated again on the
        // way back, so a page that reads its state on activation finds what changed there.
        // The screen going off leaves it as it was.
        val interactive = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
        // An Android app opened over Exhibition (from a dashboard, say) is a card arriving, and
        // a card arriving ended dock mode (SystemUiController::cardWindowAdded). The shell is
        // already out of sight, so the screen saver's end doesn't send it there again.
        if (interactive) exhibitions.cardArrivedInExhibition()
        if (interactive && cardHost.built) cards.maximized?.let { c -> c.windows.forEach { it.setStageActive(false) }; coveredCard = c.window }
        if (::chrome.isInitialized) chrome.covered()
        started = false; covered = true; super.onStop()
    }
    /** The maximized card that another Android app covered, to be activated again ([onStop]). */
    private var coveredCard: AppWindow? = null

    /** Every app the launcher could show: webOS apps, the launch points they added, then Android's and the shortcuts pinned to it. */
    fun allLaunchPoints(): List<AppInfo> {
        val android = androidApps.list() + pinned.list()
        androidById = android.associateBy { it.id }
        return registry.launchPoints + addedTiles() + android
    }

    private val hiddenApps get() = sys.hiddenApps

    /** What the launcher shows: [allLaunchPoints] less the ones the user has hidden. */
    private fun launchPoints(): List<AppInfo> = allLaunchPoints().filter { it.id !in hiddenApps }

    /** The launcher's apps, again, and Software Manager hears it. */
    private fun setLauncherApps() = chrome.setLauncherApps()
    fun showDock() = chrome.showDock()
    /** The installed apps or the launch points changed: the launcher and the dock follow. */
    fun launcherAppsChanged() { setLauncherApps(); showDock() }
    /** What the notifications ask of the shell. */
    private val notificationShell = object : NotificationHost.Host {
        override val luna get() = this@ShellActivity.luna
        override val registry get() = this@ShellActivity.registry
        override val server get() = this@ShellActivity.server
        override val statusBar get() = chrome.statusBar
        override val sounds get() = this@ShellActivity.sounds
        override val blinkNotifications get() = sys.systemService.get("BlinkNotifications") == true
        override fun launch(appId: String, params: JSONObject?) = lifecycle.launch(appId, params)
        override fun closeWindow(window: AppWindow) = lifecycle.closeWindow(window)
        override fun closeMenu() = chrome.closeMenu()
        override fun toggleMenu() = chrome.toggleMenu()
    }
    /** What Exhibition asks of the shell: its chrome, read afresh, since a reshell rebuilds it. */
    private val exhibitionHost = object : ExhibitionController.Host {
        override val luna get() = this@ShellActivity.luna
        override val registry get() = this@ShellActivity.registry
        override val dockMode get() = sys.dockMode
        override val statusBar get() = chrome.statusBar
        override val cards get() = this@ShellActivity.cards
        override val menuScrim get() = chrome.menuScrim
        override val inFront get() = this@ShellActivity.inFront
        override val launcherOpen get() = chrome.launcherOpen
        override val notificationsMenuOpen get() = notifications.menu.isOpen
        override fun launchForDock(appId: String, params: JSONObject) = launch(appId, params, Placement.DOCK)
        override fun closeWindow(window: AppWindow) = lifecycle.windowClosed(window)
        override fun closeMenu() = chrome.closeMenu()
        override fun closeLauncher() = chrome.closeLauncher()
        override fun hideKeyboard() = chrome.hideKeyboard()
        override fun releaseOrientation() = chrome.applyOrientation(null)
        override fun holdScreen() = this@ShellActivity.holdScreen()
        override fun showCardsAgain() { if (cards.maximized != null) chrome.onMaximized(cards.maximized!!) else chrome.onCardView() }
        override fun showChrome(exhibiting: Boolean) = chrome.showChrome(exhibiting)
    }

    /** The tiles of the added launch points whose app is installed, by tile id. */
    private var addedById: Map<String, AppInfo> = emptyMap()

    private fun addedTiles(): List<AppInfo> {
        val tiles = sys.addedLaunchPoints.all.mapNotNull { lp ->
            registry.get(lp.appId)?.let { app -> AppInfo.forLaunchPoint(app, lp) { sys.addedLaunchPoints.open(lp.icon) } }
        }
        addedById = tiles.associateBy { it.id }
        return tiles
    }

    /** A launch point an app added (applicationManager/addLaunchPoint), by its tile's id. */
    fun addedLaunchPoint(id: String): LaunchPoint? = addedById[id]?.launchPoint

    /** An Android app's tile, or a pinned shortcut's, by its id. */
    fun androidTile(id: String): AppInfo? = androidById[id]

    /** An Android app or a shortcut pinned to Android's home screen, by its tile's id: Android opens it. */
    fun openAndroidTile(id: String): Boolean {
        launchAndroid(androidTile(id) ?: return false)
        return true
    }

    /** An app by id, webOS or Android, or an added launch point: what the dock and Just Type can hold. */
    private fun appById(id: String): AppInfo? = registry.get(id) ?: addedById[id] ?: androidById[id]

    /**
     * Android's packages coming, going or changing (an update, a component enabled or
     * disabled): the launcher, dock and Just Type follow, with the package's icons and
     * labels drawn again.
     */
    private var watchingPackages = false
    private val packageReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            // An update removes the old package and adds the new; wait for the second.
            if (intent.action == android.content.Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(android.content.Intent.EXTRA_REPLACING, false)) return
            if (pkg == packageName) return
            // Android cards' provider is there while a Shizuku is (AndroidCards.provide).
            if (pkg == org.webosarchive.lunacy.card.ShizukuCards.PACKAGE) AndroidCards.shizukuChanged(context)
            androidApps.forget(pkg)
            AndroidNotifications.forget(pkg)
            androidById.keys.filter { it.startsWith("${AndroidApps.PREFIX}$pkg/") }.forEach { luna.forgetIcons(it) }
            val apps = androidApps
            apps.refresh { if (androidAppsAt === apps) { setLauncherApps(); showDock() } }
        }
    }
    /** A shortcut was pinned or unpinned, or its app changed it: the tiles follow, with new icons. */
    private fun shortcutsChanged() {
        androidById.keys.filter { it.startsWith(PinnedShortcuts.PREFIX) }.forEach { luna.forgetIcons(it) }
        setLauncherApps()
        showDock()
    }

    /** From Android 8 an app can change or withdraw the shortcuts it pinned; LauncherApps says so. */
    private var shortcutWatch: Any? = null
    @android.annotation.TargetApi(26)
    private fun watchShortcuts() {
        val cb = object : android.content.pm.LauncherApps.Callback() {
            override fun onPackageRemoved(p: String, u: android.os.UserHandle) {}
            override fun onPackageAdded(p: String, u: android.os.UserHandle) {}
            override fun onPackageChanged(p: String, u: android.os.UserHandle) {}
            override fun onPackagesAvailable(p: Array<out String>, u: android.os.UserHandle, r: Boolean) {}
            override fun onPackagesUnavailable(p: Array<out String>, u: android.os.UserHandle, r: Boolean) {}
            override fun onShortcutsChanged(p: String, s: MutableList<android.content.pm.ShortcutInfo>, u: android.os.UserHandle) {
                pinned.forget(p); shortcutsChanged()
            }
        }
        runCatching { (getSystemService(LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps).registerCallback(cb) }.onSuccess { shortcutWatch = cb }
    }

    /** What the card layer's owner asks of the shell. */
    private val cardShell = object : CardHost.Host {
        override val luna get() = this@ShellActivity.luna
        override val registry get() = this@ShellActivity.registry
        override val sounds get() = this@ShellActivity.sounds
        override val listener get() = chrome
        override fun screenOrientation() = this@ShellActivity.screenOrientation()
        override fun cardArriving() { exhibitions.cardArrivedInExhibition() }
        override fun noCardUp() = chrome.noCardUp()
        override fun toggleAppMenu() = chrome.toggleAppMenu()
        override fun showKeyboard(window: AppWindow) = chrome.showKeyboardForced(window)
        override fun closeWindow(window: AppWindow) = lifecycle.windowClosed(window)
    }
    /** The cards and the headless windows (CardHost). After [shellHandler], which it posts to. */
    private val cardHost: CardHost by lazy { CardHost(this, cardShell, shellHandler) }
    private val cards: CardLayer get() = cardHost.cards

    /** Banners, dashboards and alerts (NotificationHost). */
    private val notificationHost: NotificationHost = NotificationHost(this, notificationShell)
    private val notifications: Notifications get() = notificationHost.notifications
    /** Exhibition and its dock (ExhibitionController). */
    private val exhibitions: ExhibitionController = ExhibitionController(this, exhibitionHost)
    /** Whether the shell is the activity in front, which decides where a screen saver's Exhibition goes back to. */
    var inFront = false
        private set

    /** A debuggable build (the debug build type), which keeps the adb development extras. */
    private val devBuild by lazy { applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 }

    /** What the shell's face asks of the rest of the shell. */
    private val chromeShell = object : ShellChrome.Host {
        override val registry get() = this@ShellActivity.registry
        override val sounds get() = this@ShellActivity.sounds
        override val systemService get() = sys.systemService
        override val displayService get() = sys.displayService
        override val universalSearch get() = sys.universalSearch
        override val hiddenApps get() = this@ShellActivity.hiddenApps
        override val androidAppsReady get() = androidApps.ready
        override fun launchPoints() = this@ShellActivity.launchPoints()
        override fun justTypeApps() = (registry.launchPoints + addedById.values + androidById.values).filter { it.id !in hiddenApps }
        override fun appById(id: String) = this@ShellActivity.appById(id)
        override fun remove(app: AppInfo) = this@ShellActivity.remove(app)
        override fun launcherAppsChanged() { sys.lunacyService?.launcherAppsChanged() }
        override fun askPermissions(permissions: List<String>, done: (granted: Boolean, askAgain: Boolean) -> Unit) =
            this@ShellActivity.askPermissions(permissions, done)
        override fun systemBanner(appId: String, message: String) = this@ShellActivity.systemBanner(appId, message)
        override fun screenOrientation() = this@ShellActivity.screenOrientation()
        // Android's apps' icons are drawn at the shell's scale; spun-out cards follow the shell's
        // layout, their bars and notifications built again in it.
        override fun scaleChanged() { androidAppsAt = null; sys.spunOut.layoutChanged() }
    }
    /** What the shell's front asks of the rest of the shell. */
    private val frontShell = object : LifecyclePlatform.Shell {
        override val exhibitions get() = this@ShellActivity.exhibitions
        override val notificationHost get() = this@ShellActivity.notificationHost
        override fun closeMenu() = chrome.closeMenu()
    }
    /** The shell as a front of the system: where the lifecycle puts the shell's windows. */
    val front: LifecyclePlatform by lazy { LifecyclePlatform(this, this, cardHost, frontShell) }
    private fun launch(appId: String, params: JSONObject? = null, placement: Placement = Placement.CARD, launchedBy: String? = null) =
        lifecycle.launch(appId, params, placement, launchedBy)

    /** The card view, with no card left to show. */
    fun onCardView() = chrome.onCardView()
    /** [window] has closed: whatever it held of the shell (the screen kept on) goes. */
    fun windowGone(window: AppWindow) { if (screenAwake.remove(window)) holdScreen() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A pin on Android's home screen with Use Android Cards on: the app's own task, and no shell.
        if (savedInstanceState == null && spinOutPin(intent)) {
            handedOff = true
            finish()
            return
        }
        // One shell per process, as one LunaSysMgr per device. Android makes a second one
        // beside the first when the shell is started outside its task: from another launcher's
        // icon while Lunacy is the home app, or a home intent from adb (a home task and a
        // standard one, which singleTask keeps apart). Two shells were two systems, each running
        // every activity on its own bus and db8, so syncs ran twice. The newcomer hands its
        // intent to the shell that is up, with its cards, and goes before building anything.
        live?.get()?.takeIf { it !== this && !it.isDestroyed && !it.isFinishing }?.let { up ->
            handedOff = true
            up.takeOver(intent)
            finish()
            return
        }
        live = java.lang.ref.WeakReference(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        // The system under the shell: started now, or already running for spun-out cards.
        sys = LunaSystem.get(this)
        FormFactor.shown = FormFactor.decide(this)
        chrome = ShellChrome(this, chromeShell, sys.bus, cardHost, sys.lifecycle, exhibitions, notificationHost, shellHandler)
        sys.attachShell(this)
        registerReceiver(packageReceiver, android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_PACKAGE_ADDED)
            addAction(android.content.Intent.ACTION_PACKAGE_REMOVED)
            addAction(android.content.Intent.ACTION_PACKAGE_CHANGED)
            addAction(android.content.Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        })
        watchingPackages = true
        PinnedShortcuts.onChanged = ::shortcutsChanged
        NotificationIcons.onChanged = ::notificationIconsChanged
        AndroidCards.shell = androidCardsShell
        if (android.os.Build.VERSION.SDK_INT >= 26) watchShortcuts()
        chrome.buildShell()
        sys.universalSearch?.let { chrome.searchReady(it) }
        // The splash was the window's background (Theme.Lunacy.Splash), which is what Android
        // painted while this was all being set up. The shell covers it now, so let the logo go
        // rather than hold the bitmap behind an opaque wallpaper for the rest of the session.
        // As the boot screen gave way to the shell, LunaSysMgr played the startup sound: once a
        // boot, so once a process here. A shell made again in the same process (a fold, a
        // handoff, Home) is the same boot, and Android's screen saver starting Lunacy for
        // Exhibition isn't someone starting it.
        val bootSound = !bootSounded && !intent.getBooleanExtra(EXTRA_EXHIBITION, false)
        bootSounded = true
        cards.post {
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
            if (bootSound) sounds.boot()
        }
        reportedOrientation = screenOrientation()
        (getSystemService(DISPLAY_SERVICE) as android.hardware.display.DisplayManager)
            .registerDisplayListener(displayListener, android.os.Handler(android.os.Looper.getMainLooper()))
        chrome.onCardView()
        chrome.goImmersive()

        // First Use, as a webOS device put it in front of a new owner: once, on the first
        // start, it asks for Android's permissions (LunacyService). After it has run, the
        // shell asks for storage itself if it is still missing, as it did before First Use.
        if (!LunacyService.firstUseDone(this)) {
            cards.post { launch(LunacyService.FIRST_USE_APP) }
        } else {
            askForStorage()
        }

        handleIntent(intent)
    }

    override fun onDestroy() {
        if (handedOff) { super.onDestroy(); return }
        if (::chrome.isInitialized) chrome.stop()
        if (live?.get() === this) live = null
        (getSystemService(DISPLAY_SERVICE) as android.hardware.display.DisplayManager)
            .unregisterDisplayListener(displayListener)
        exhibitions.stop()
        if (watchingPackages) { unregisterReceiver(packageReceiver); watchingPackages = false }
        if (PinnedShortcuts.onChanged == ::shortcutsChanged) PinnedShortcuts.onChanged = null
        if (NotificationIcons.onChanged == ::notificationIconsChanged) NotificationIcons.onChanged = null
        if (AndroidCards.shell === androidCardsShell) AndroidCards.shell = null
        shortcutWatch?.let { if (android.os.Build.VERSION.SDK_INT >= 26) (getSystemService(LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps).unregisterCallback(it as android.content.pm.LauncherApps.Callback) }
        // The shell's windows go with it, and with no spun-out card left the whole system
        // stops (LunaSystem.detachShell): Android re-creates the activity for a language
        // change, and without this the old one's cards ran on, unreachable, beside the new one's.
        if (::sys.isInitialized) sys.detachShell(this)
        // A shell that has gone runs nothing it had pending.
        shellHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** Set when this shell found another already up and handed it its intent ([onCreate]). */
    private var handedOff = false

    /** A second shell's intent: this shell comes to the front and takes it as its own. */
    private fun takeOver(intent: android.content.Intent) {
        (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).moveTaskToFront(taskId, 0)
        onNewIntent(intent)
    }

    /** Lunacy is single-task: later launch requests (e.g. from adb or, later, Android intents) arrive here. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // As the home screen: Home while the shell is up is Lunacy's own Home button. From
        // an Android app it only brings the shell back, as it was: the launcher still open if
        // the app was opened from it, a card still up if one was (webOS's Home came back to
        // what was there; codepoet, 2026-11-08). onResume, which clears [covered], comes after.
        if (intent.action == android.content.Intent.ACTION_MAIN && intent.hasCategory(android.content.Intent.CATEGORY_HOME) && started && !covered) chrome.homePressed()
        handleIntent(intent)
    }

    /**
     * Android's screen saver asking for Exhibition (ExhibitionDream), and extras for
     * development over adb: launch <appid> [params <json>], install <url or path>, layout
     * auto|phone|tablet (the FormFactor setting; the shell is rebuilt, reshell), launcher (opens it).
     * The shell is exported to every app on the device, so the ones that install a package
     * or run a command - install, sh, rawsh - are a debug build's only ([devBuild]).
     */
    /**
     * A webOS app's pin on Android's home screen ([HomeScreenPins.ACTION_OPEN_APP]) while
     * Screen & Lock's Use Android Cards is on ([SpunOutCards]): handed to the app's own task
     * ([CardActivity]) instead of opened in the shell. Taken once. Whether it was.
     */
    private fun spinOutPin(intent: android.content.Intent): Boolean {
        if (intent.action != HomeScreenPins.ACTION_OPEN_APP || !SpunOutCards.isOn(this)) return false
        val id = intent.getStringExtra(HomeScreenPins.EXTRA_APP) ?: return false
        startActivity(CardActivity.intent(this, id).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        intent.action = null
        return true
    }

    private fun handleIntent(intent: android.content.Intent) {
        // The shell was up, so Android brought it forward first; the app's task goes over it.
        if (spinOutPin(intent)) return
        if (devBuild) intent.takeString("install")?.let { sys.install(it) }
        intent.getStringExtra("layout")?.let { v ->
            if (FormFactor.setSetting(this, v)) { intent.removeExtra("layout"); if (cardHost.built) chrome.reshell() }
            else Log.w(AppServer.TAG, "layout: $v is not auto, phone or tablet")
        }
        if (intent.hasExtra("launcher")) { intent.removeExtra("launcher"); if (started && !chrome.launcherOpen) chrome.openLauncher() }
        // `--es sh '<command>'`: runs it in the webOS root from this process, with its output
        // in the log, for seeing what a package's script sees under the app's own sandbox.
        if (devBuild) intent.getStringExtra("sh")?.let { cmd -> intent.removeExtra("sh"); sys.shellCommand(cmd) }
        // `--es rawsh '<command>'`: the same through Android's own shell with no environment
        // of Lunacy's, to tell the sandbox's doing from the runner's.
        if (devBuild) intent.getStringExtra("rawsh")?.let { cmd ->
            intent.removeExtra("rawsh")
            Thread {
                try {
                    val p = ProcessBuilder("/system/bin/sh", "-c", cmd).redirectErrorStream(true).start()
                    p.inputStream.bufferedReader().forEachLine { Log.i(AppServer.TAG, "rawsh: $it") }
                    Log.i(AppServer.TAG, "rawsh: exit ${p.waitFor()}")
                } catch (e: Exception) { Log.w(AppServer.TAG, "rawsh: $e") }
            }.start()
        }
        // Say so and launch without them rather than throwing: the activity is singleTask, so
        // a bad `params` would otherwise be replayed on every restart and the shell could
        // never start again. Quoting one of these on a command line is easy to get wrong.
        // A webOS app's icon on Android's home screen. Taken once: the activity is singleTask
        // and a re-created one would otherwise open it again.
        if (intent.action == HomeScreenPins.ACTION_OPEN_APP) {
            intent.getStringExtra(HomeScreenPins.EXTRA_APP)?.let { id -> lifecycle.launchFromOutside(sys.bootAppsToCome()) { lifecycle.openDirect(id) } }
            intent.action = null
        }
        // Android's Share, or a mailto: link, from another app: Email's compose card, opened
        // as a pinned app is, so that sending or closing it goes back to that app. Taken once.
        // Shared files are copied into the webOS files first, off this thread, once the root is up.
        EmailShare.shared(intent)?.let { shared ->
            lifecycle.launchFromOutside(sys.bootAppsToCome()) {
                shared.params(this, sys.webos.root) { p -> shellHandler.post { if (!isDestroyed) lifecycle.openDirect(ShareToEmail.EMAIL, p) } }
            }
            intent.action = null; intent.data = null
        }
        intent.takeString("launch")?.let { id ->
            val raw = intent.takeString("params")
            val params = raw?.let {
                runCatching { JSONObject(it) }
                    .onFailure { e -> Log.w(AppServer.TAG, "launch $id: params is not JSON (${raw.length} characters)") }
                    .getOrNull()
            }
            lifecycle.launchFromOutside(sys.bootAppsToCome()) { launch(id, params) }
        }
        if (intent.getBooleanExtra(EXTRA_EXHIBITION, false)) { intent.removeExtra(EXTRA_EXHIBITION); exhibitions.startDreamExhibition() }
        // Exhibition asked for from a card in its own Android task (LunaSystem's onDockMode).
        if (intent.getBooleanExtra(EXTRA_DOCK_MODE, false)) { intent.removeExtra(EXTRA_DOCK_MODE); setExhibition(true) }
        // Android 5's am has no send-trim-memory; this stands in for it (Docs/dev-workflow.md).
        if (intent.hasExtra("trimMemory")) { val level = intent.getIntExtra("trimMemory", 0); intent.removeExtra("trimMemory"); onTrimMemory(level) }
    }

    /**
     * An extra read once: the activity is singleTask, and a re-created one is handed the same
     * intent, which would otherwise install, launch or open Exhibition again.
     */
    private fun android.content.Intent.takeString(key: String): String? = getStringExtra(key)?.also { removeExtra(key) }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        lifecycle.trimMemory(level)
    }

    /**
     * Delayed shell actions. Not a view's queue: reshell replaces the shell's views, and what
     * was posted to one that has gone never runs (memory stayed "low", brightness held).
     */
    private val shellHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** The spun-out cards' headless pages while the shell is in front, on the decor view: buildShell remakes the content. */
    override val headlessHolder: android.widget.FrameLayout by lazy {
        android.widget.FrameLayout(this).also { (window.decorView as android.view.ViewGroup).addView(it, android.widget.FrameLayout.LayoutParams(1, 1)) }
    }

    override fun onResume() {
        super.onResume(); inFront = true; covered = false
        sys.resumed(this)
        // Also here: Home pressed with the shell up comes back through onNewIntent and onResume,
        // and is how a shell just made the home app hears it is one.
        sys.backgroundWork?.check()
        if (lockLeft) { lockLeft = false; val back = lockReturn; lockReturn = null; back?.invoke() }
        sys.securityPolicy.recheck()
    }

    override fun onPause() {
        inFront = false; if (lockReturn != null) lockLeft = true
        sys.paused(this)
        org.webosarchive.lunacy.card.CookieFlush.now(); super.onPause()
    }

    @Deprecated("Lunacy's minSdk 21 has no ActivityResult API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CONFIRM_LOCK) { val back = confirmReturn; confirmReturn = null; back?.invoke(resultCode == RESULT_OK) }
    }

    /** Android's side of webOS's device lock (SecurityPolicy): Android's own lock screen is the lock. */
    val lockHost = object : SecurityPolicy.Host {
        private val keyguard get() = getSystemService(KEYGUARD_SERVICE) as android.app.KeyguardManager
        override fun isSecure() = keyguard.isKeyguardSecure
        override fun chooseLock(done: () -> Unit): Boolean {
            // The screen-lock chooser itself, or failing that the security settings it is in.
            val ok = listOf(android.app.admin.DevicePolicyManager.ACTION_SET_NEW_PASSWORD, android.provider.Settings.ACTION_SECURITY_SETTINGS)
                .any { action -> runCatching { startActivity(android.content.Intent(action)) }.isSuccess }
            if (ok) { lockReturn = done; lockLeft = false }
            return ok
        }
        override fun confirmLock(done: (Boolean) -> Unit): Boolean {
            val intent = keyguard.createConfirmDeviceCredentialIntent(null, null) ?: return false
            val ok = runCatching { startActivityForResult(intent, CONFIRM_LOCK) }.isSuccess
            if (ok) confirmReturn = done
            return ok
        }
    }

    /** Android's dialog for an intent that answers (the home role's), for LunacyService. */
    fun startForResult(intent: android.content.Intent) = runCatching { startActivityForResult(intent, HOME_ROLE_REQUEST) }.isSuccess

    // ---- apps ----

    /**
     * Android cards' answers to what Android's tasks do (AndroidCards.Shell). An app that came up
     * over the shell on Android's own display goes into its card, as webOS brought an app's card
     * forward from its dashboard: the shell comes forward over it, so the card has a screen to be
     * drawn on, and the card, opened or brought forward, takes the app's task. The app's own
     * launcher tile says which card; an app without one, or that doesn't open in a card, stays
     * where it is. A card whose display took the focus without a touch comes forward.
     */
    private val androidCardsShell = object : AndroidCards.Shell {
        override fun outside(pkg: String, task: Int) {
            val main = packageManager.getLaunchIntentForPackage(pkg)?.component
            val tile = main?.let { androidById[AndroidApps.PREFIX + it.flattenToShortString()] }
                ?: androidById.values.firstOrNull { it.androidComponent?.packageName == pkg && it.androidShortcut == null }
            // Over the lock screen (an alarm, a call) a card couldn't be seen.
            if (tile == null || !AndroidCards.opensInCard(tile) || (getSystemService(KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked) return
            (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).moveTaskToFront(taskId, 0)
            lifecycle.launch(tile.id)
            (lifecycle.apps[tile.id]?.firstOrNull() as? AndroidTaskWindow)?.adopt(task)
        }

        override fun focused(display: Int) {
            val card = lifecycle.windows.filterIsInstance<AndroidTaskWindow>().firstOrNull { it.displayId == display } ?: return
            card.tookFocus { lifecycle.launch(card.appId) }
        }
    }

    /** An Android app or a pinned shortcut, which Android opens. */
    private fun launchAndroid(a: AppInfo) {
        val opened = if (a.androidShortcut != null) pinned.launch(a) else androidApps.launch(a)
        if (!opened) systemBanner("", "Couldn't open ${a.title}")
    }

    override fun onWindowOpened(parent: AppWindow, child: AppWindow) = sys.windowOpened(parent, child)
    override fun onWindowClosed(window: AppWindow) = lifecycle.windowClosed(window)

    override fun paste(window: AppWindow) {
        val target = cards.maximized?.input ?: return
        val clip = (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() ?: return
        target.evaluateJavascript(PageHooks.call(PageHooks.PASTE, jsString(text)), null)
    }

    override fun playSound(window: AppWindow, soundClass: String, soundFile: String, duration: Int) =
        sounds.play(window.appId, soundClass, soundFile, duration)

    // A window of the shell's front, an app started before Use Android Cards was turned on,
    // has its banners where the spun-out cards' go: the card in front, if one is (SpunOut).
    override fun addBanner(window: AppWindow, message: String, params: String, icon: String, soundClass: String, soundFile: String, duration: Int) =
        sys.spunOut.bannerInFrontCard(window, message, params, icon, soundClass, soundFile, duration)
            ?: notificationHost.addBanner(window, message, params, icon, soundClass, soundFile, duration)
    override fun copiedToClipboard(window: AppWindow) = notificationHost.copiedToClipboard(window)
    override fun removeBanner(window: AppWindow, id: Int) { sys.spunOut.removeCardBanner(window, id); notificationHost.removeBanner(window, id) }
    override fun clearBanners(window: AppWindow) { sys.spunOut.clearCardBanners(window); notificationHost.clearBanners(window) }
    /** A banner from the system itself, e.g. the package manager. Tapping it launches appId. */
    fun systemBanner(appId: String, message: String, params: String = "") = notificationHost.systemBanner(appId, message, params)
    private fun notificationIconsChanged() = notificationHost.iconsChanged()
    /** The screen came on: the notification light has done its job. */
    fun clearLight() = notificationHost.clearLight()

    override fun activityId(window: AppWindow): Int = lifecycle.activityId(window)

    /** Called on the bridge's thread, the first time the page embeds a plugin. */
    override fun hybridPlugins(window: AppWindow): HybridPlugins? = sys.hybridPlugins(window)

    override fun stageFocused(window: AppWindow, focused: Boolean) = lifecycle.stageFocused(window, focused)
    override fun childCardEmulated(identifier: String): Boolean? = cardHost.childCardEmulated(identifier)
    override fun cancelCrossAppScene(window: AppWindow) {
        cards.cards.firstOrNull { it.window == window }?.child?.let { lifecycle.windowClosed(it) }
    }

    /**
     * /media/internal maps Android's shared folders (UserFiles), which Android 5 granted at
     * install. From Android 6 the user grants them while the app runs, so the shell asks once
     * at startup; refused, those folders are simply not there, as UserFiles already handles.
     */
    private fun askForStorage() {
        if (android.os.Build.VERSION.SDK_INT < 23) return
        val wanted = arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        val missing = wanted.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), STORAGE_REQUEST)
    }

    /** Runtime permission requests made on the bus (LunacyService), each answered to its caller when Android has. */
    private val permissionCallbacks = mutableMapOf<Int, (Boolean, Boolean) -> Unit>()
    private var nextPermissionCode = FIRST_PERMISSION_REQUEST

    /**
     * Asks Android for [permissions] and calls [done] with whether every one was granted and,
     * if not, whether Android would still show the question next time: from Android 11 a
     * refusal given twice is final, and a later ask is refused with no dialog. Before Android 6
     * they were granted at install.
     */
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

    override fun onPageLoaded(window: AppWindow) = cardHost.pageLoaded(window)
    override fun onStageReady(window: AppWindow) = cardHost.stageReady(window)
    override fun onPageDrawn(window: AppWindow) = cardHost.pageDrawn(window)

    override fun mediaBase() = sys.mediaBase()

    override fun orientationRequested(window: AppWindow) {
        if (cards.maximized?.window == window) chrome.applyOrientation(window)
    }

    override fun fullScreen(window: AppWindow) = cardHost.fullScreen(window, chrome.statusBar)

    override fun activate(window: AppWindow) = cardHost.activate(window)

    // ---- keyboard and screen ----

    override fun keyboard(window: AppWindow, show: Boolean) = chrome.keyboard(window, show)

    /**
     * Windows holding the screen awake. webOS let an app ask for this per window, and a video
     * player asks for it while it plays; Android's equivalent is a flag on the activity, so
     * the flag is on while any window still wants it.
     */
    private val screenAwake = java.util.Collections.newSetFromMap(java.util.WeakHashMap<AppWindow, Boolean>())

    override fun blockScreenTimeout(window: AppWindow, block: Boolean) {
        if (block) screenAwake.add(window) else screenAwake.remove(window)
        holdScreen()
    }

    /** The screen stays on while exhibiting (the point of a dock) or while a window asks. */
    private fun holdScreen() {
        if (exhibitions.exhibitionOn || screenAwake.isNotEmpty()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override val pixelScale get() = luna.density
    override fun fixedViewportWidth(appId: String) = facts.fixedViewportWidth(appId)
    override fun deviceInfo(emulated: Boolean): String = facts.deviceInfo(emulated)
    override fun localeInfo(): String = facts.localeInfo()
    override fun screenOrientation(): String = facts.screenOrientation()
    override fun windowOrientation(emulated: Boolean): String = facts.windowOrientation(emulated)
    override fun screenSize(emulated: Boolean): String = facts.screenSize(emulated)

    /** The orientation the windows have been told about. */
    private var reportedOrientation = ""

    /**
     * The screen turned. A configuration change isn't enough on its own: turning the tablet
     * end for end changes the rotation without changing the orientation or the size, so
     * Android doesn't report a configuration change at all. The display listener sees every
     * rotation, and both paths end here.
     */
    private val displayListener = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) = updateOrientation()
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
    }

    /**
     * Every window learns the new orientation before its own resize event arrives, which is
     * when Enyo reads PalmSystem.screenOrientation.
     */
    private fun updateOrientation() {
        val o = screenOrientation()
        if (o == reportedOrientation) return
        reportedOrientation = o
        lifecycle.windows.forEach { it.setScreenOrientation(o) }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        updateOrientation()
        chrome.goImmersive()
        // A foldable folded or opened: the screen may now call for the other layout. Once the
        // display has its new size (the configuration can arrive first).
        window.decorView.post { chrome.screenChanged() }
    }

    // ---- what the system asks of the shell's face ----

    /** The wallpaper preference changed: the shell shows it, and Android's own follows if the owner asked (Screen & Lock). */
    fun wallpaperChanged() {
        chrome.showWallpaper()
        if (HostWallpaper.isOn(this)) {
            val open = chrome.wallpaperSource()
            Thread { HostWallpaper.follow(applicationContext, open) }.start()
        }
    }
    fun wallpaperSource() = chrome.wallpaperSource()
    fun reshell() = chrome.reshell()
    fun searchChanged() = chrome.searchChanged()
    fun appIcon(app: AppInfo) = luna.appIcon(app)
    fun forgetIcons(key: String) = luna.forgetIcons(key)
    val launcher: Launcher get() = chrome.launcher
    val exhibitionOn get() = exhibitions.exhibitionOn
    fun setExhibition(on: Boolean) = exhibitions.setExhibition(on)

    /** What the shell knows about the screen: real pixels, and the TouchPad px apps lay out in. */
    fun displayInfo(): JSONObject {
        val dm = realMetrics()
        return JSONObject()
            .put("width", dm.widthPixels).put("height", dm.heightPixels)
            .put("dpi", dm.densityDpi).put("androidDensity", dm.density)
            .put("scale", luna.density).put("orientation", screenOrientation())
            .put("cardWidth", Math.round(cards.width / luna.density))
            .put("cardHeight", Math.round(cards.areaHeight / luna.density))
            .put("pixelGrid", pixelGrid(cards.width, cards.areaHeight))
    }

    /**
     * Whether a card's CSS pixels land on whole device pixels, and what they come out as
     * when they don't.
     *
     * Chromium lays a page out in density-independent pixels: it divides the view by the
     * display's density, rounds to whole dip, and multiplies back. Where that doesn't return
     * the number it started from, the page is drawn through a scale a hair off 1, and a
     * border-image's nine pieces stop landing on whole pixels - which is where the seams in
     * Mojo's and Enyo's frames come from ("border-image seams" in Docs/fix-log.md). It is a
     * rounding coincidence rather than a property of the screen: on the reference tablet
     * 1280 px comes back as 1281 while 800 px comes back as 800, so the same device is off
     * in landscape and exact in portrait.
     *
     * Reported so that a screen Lunacy has not run on before says which it is, in Device
     * Info, rather than leaving it to be noticed in the artwork. "1:1" when they land, and
     * the size the page comes out as when they don't.
     */
    private fun pixelGrid(w: Int, h: Int): String {
        val dm = realMetrics()
        fun css(px: Int) = if (px <= 0 || dm.density <= 0f) px else Math.round(Math.round(px / dm.density) * dm.density)
        val cw = css(w); val ch = css(h)
        return if (cw == w && ch == h) "1:1" else "$cw × $ch"
    }

    // ---- shell state ----

    /** The launcher's Remove: an Android app is uninstalled by Android, a shortcut unpinned, a webOS app's package removed. */
    private fun remove(app: AppInfo) {
        // A pinned shortcut is unpinned; the app that pinned it stays.
        if (app.androidShortcut != null) { pinned.remove(app); return }
        if (app.androidComponent != null) { androidApps.uninstall(app); return }
        app.launchPoint?.let { lp -> sys.applicationManager.removeLaunchPoint(lp.launchPointId); return }
        sys.removeInstalled(app) { error ->
            systemBanner("", if (error == null) "${app.title} removed" else "Couldn't remove ${app.title}: $error")
        }
    }

    /**
     * Android's back button is the TouchPad's home button (webOS tablets had no back button).
     * Same order as LunaCE's SystemUiController, Key_CoreNavi_Home: close what's open on top
     * (dashboard, alert, menu, launcher, search), else minimize a maximized card, else
     * toggle the launcher. With gesture navigation and Edge swipe for home off, a maximized
     * card's app may use it as the back gesture first ([ShellChrome.backPressed]).
     */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = chrome.backPressed()

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) chrome.goImmersive()
    }

    companion object {
        /** The shell that is up, if any: a second one hands off to it ([onCreate]). */
        private var live: java.lang.ref.WeakReference<ShellActivity>? = null
        /** This process has had its startup sound (webOS's boot.mp3): see [onCreate]. */
        private var bootSounded = false
        /** Request codes: the storage permissions asked at start, the system's home-role dialog, the lock screen's confirmation, and the bus's permission requests from FIRST_PERMISSION_REQUEST up. */
        private const val STORAGE_REQUEST = 1
        private const val HOME_ROLE_REQUEST = 200
        /** The orientations a card can be fixed at, and the Android orientation each holds the screen in. */
        internal val ORIENTATIONS = mapOf(
            "up" to android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            "down" to android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT,
            "right" to android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            "left" to android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
            "landscape" to android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            "portrait" to android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
        )
        /** onActivityResult code for Android's credential confirmation (matchDevicePasscode). */
        private const val CONFIRM_LOCK = 201
        private const val FIRST_PERMISSION_REQUEST = 1000
        /** Android's screen saver asking for Exhibition; see ExhibitionDream. */
        const val EXTRA_EXHIBITION = "exhibition"
        const val EXTRA_DOCK_MODE = "dockMode"
        /** Lunacy's app that shows Android's notifications as dashboards. */
        const val ANDROID_NOTIFICATIONS_APP = "org.webosarchive.lunacy.notifications"
        /** Lunacy's app that shows accounts syncing as dashboards, as SystemUI did (SyncUI.syncDashboard). */
        const val SYNC_STATUS_APP = "org.webosarchive.lunacy.syncstatus"
        const val SYNC_STATE_KIND = "com.palm.account.syncstate:1"
    }

    /** A keyboard's printable key may open Just Type (ShellChrome.typed); a remote's D-pad works the launcher. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // A TV remote in the launcher (experimental, branch android-tv); in a card, the card's own.
        if (::chrome.isInitialized && org.webosarchive.lunacy.card.RemoteKeys.fromRemote(event) && chrome.remoteKey(event)) return true
        if (::chrome.isInitialized && chrome.typed(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** A hardware keyboard's Escape is webOS's back gesture, delivered to the maximized card. */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) {
            cards.maximized?.input?.sendBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
