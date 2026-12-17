package org.webosarchive.lunacy.shell

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import org.webosarchive.lunacy.card.ActivityManager
import org.webosarchive.lunacy.card.AndroidAssets
import org.webosarchive.lunacy.card.AndroidCalendar
import org.webosarchive.lunacy.card.AndroidCards
import org.webosarchive.lunacy.card.AndroidContacts
import org.webosarchive.lunacy.card.AndroidNotifications
import org.webosarchive.lunacy.card.AndroidServerHooks
import org.webosarchive.lunacy.card.AndroidTaskWindow
import org.webosarchive.lunacy.card.AppFiles
import org.webosarchive.lunacy.card.AppInfo
import org.webosarchive.lunacy.card.AppRegistry
import org.webosarchive.lunacy.card.AppServer
import org.webosarchive.lunacy.card.AppWindow
import org.webosarchive.lunacy.card.ApplicationManager
import org.webosarchive.lunacy.card.AudioService
import org.webosarchive.lunacy.card.BuildVariant
import org.webosarchive.lunacy.card.Bus
import org.webosarchive.lunacy.card.Configurator
import org.webosarchive.lunacy.card.ConnectionManager
import org.webosarchive.lunacy.card.ContentHandlers
import org.webosarchive.lunacy.card.Db8
import org.webosarchive.lunacy.card.DeviceProfile
import org.webosarchive.lunacy.card.DeviceProfileService
import org.webosarchive.lunacy.card.DisplayService
import org.webosarchive.lunacy.card.DockMode
import org.webosarchive.lunacy.card.DownloadManager
import org.webosarchive.lunacy.card.FileIndex
import org.webosarchive.lunacy.card.FixedViewport
import org.webosarchive.lunacy.card.HiddenApps
import org.webosarchive.lunacy.card.HostNetwork
import org.webosarchive.lunacy.card.HostWallpaper
import org.webosarchive.lunacy.card.Http
import org.webosarchive.lunacy.card.HybridPlugins
import org.webosarchive.lunacy.card.ImageService
import org.webosarchive.lunacy.card.JsServices
import org.webosarchive.lunacy.card.KeyManager
import org.webosarchive.lunacy.card.Keys
import org.webosarchive.lunacy.card.LaunchPoint
import org.webosarchive.lunacy.card.LaunchPoints
import org.webosarchive.lunacy.card.LocationService
import org.webosarchive.lunacy.card.LunacyService
import org.webosarchive.lunacy.card.MediaBroadcast
import org.webosarchive.lunacy.card.MediaIndex
import org.webosarchive.lunacy.card.MediaServer
import org.webosarchive.lunacy.card.MusicLibrary
import org.webosarchive.lunacy.card.NativeServices
import org.webosarchive.lunacy.card.NetTools
import org.webosarchive.lunacy.card.Novacom
import org.webosarchive.lunacy.card.Packages
import org.webosarchive.lunacy.card.PdkRuntime
import org.webosarchive.lunacy.card.PdkWindow
import org.webosarchive.lunacy.card.PhotoCache
import org.webosarchive.lunacy.card.Placement
import org.webosarchive.lunacy.card.Power
import org.webosarchive.lunacy.card.PowerService
import org.webosarchive.lunacy.card.Ringtones
import org.webosarchive.lunacy.card.SecurityPolicy
import org.webosarchive.lunacy.card.SharedMedia
import org.webosarchive.lunacy.card.ShellHooks
import org.webosarchive.lunacy.card.SleepWake
import org.webosarchive.lunacy.card.SysLog
import org.webosarchive.lunacy.card.SystemProperties
import org.webosarchive.lunacy.card.SystemService
import org.webosarchive.lunacy.card.UniversalSearch
import org.webosarchive.lunacy.card.UpdateService
import org.webosarchive.lunacy.card.WebosRoot
import org.webosarchive.lunacy.card.WindowHost
import org.webosarchive.lunacy.card.forScreen
import org.webosarchive.lunacy.card.nduid
import org.webosarchive.lunacy.card.serial

/**
 * The webOS system under every screen Lunacy shows: the bus and its services, db8, the webOS
 * root, the installed apps and their lifecycle. One per process, as one LunaSysMgr per device.
 *
 * Until the spun-out cards spike (branch spike/spun-out-cards) all of this was ShellActivity's,
 * so nothing ran without the shell on screen. Now the shell is one [Front] and the spun-out
 * cards (SpunOut, a card per Android task) another: the system starts with whichever comes
 * first and stops when the last has gone ([detach]), as the shell's onDestroy stopped it before.
 * What the system needs of a screen goes to the shell if it is up ([shell]), and to the activity
 * in front for what any of them can do ([ForegroundUi]).
 */
class LunaSystem private constructor(private val app: Application) {
    /**
     * Where an app's windows are on the screen: the lifecycle's Screen, and the WindowHost each
     * of its windows talks to. The shell's card view is one; the spun-out cards are another.
     */
    interface Front : org.webosarchive.lunacy.card.AppLifecycle.Screen<AppWindow> {
        /** What every window this front holds talks to. */
        val windowHost: WindowHost
        /** The Context a new window of this front is made with. */
        fun windowContext(): Context
        /** Whether this front holds nothing at all: no card and no headless page. */
        val holdsNothing: Boolean
    }

    /** What the activity in front can do for the system, whichever front it is. */
    interface ForegroundUi {
        val activity: Activity
        /**
         * A 1 px holder on this screen for the spun-out cards' headless pages ([SpunOut.follow]):
         * a page whose window isn't on the screen runs nothing posted to it - no timer, no
         * message - so it can't answer a relaunch (Calendar's, 2026-12-07).
         */
        val headlessHolder: android.view.ViewGroup
        fun askPermissions(permissions: List<String>, done: (granted: Boolean, askAgain: Boolean) -> Unit)
    }

    private val main = Handler(Looper.getMainLooper())
    private fun runOnUiThread(r: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) r() else main.post(r) }

    /** The shell, when it is up. */
    var shell: ShellActivity? = null
        private set
    /** The spun-out cards' front: each card an Android task of its own (SpunOut). */
    val spunOut: SpunOut by lazy { SpunOut(app, this) }
    /** The activity of Lunacy's last resumed, while it is on screen. */
    var foreground: ForegroundUi? = null
        private set
    private var stopped = false
    private val devBuild = app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

    val bus = Bus()
    lateinit var server: AppServer
        private set
    lateinit var registry: AppRegistry
        private set
    lateinit var handlers: ContentHandlers
        private set
    /** Launch points apps have added (applicationManager/addLaunchPoint). */
    lateinit var addedLaunchPoints: LaunchPoints
        private set
    lateinit var packages: Packages
        private set
    lateinit var jsServices: JsServices
        private set
    /** The TouchPad's native system services (mail, the file cache), from the webOS root. */
    private lateinit var nativeServices: NativeServices
    /** powerd's part: timers that wake the device, and locks that keep it awake. */
    private val powerLazy = lazy { Power(app) }
    private val power by powerLazy
    /** Every sign of having been asleep or frozen, answered as a webOS resume. */
    private val sleepWakeLazy = lazy { SleepWake(app, power) }
    val sleepWake by sleepWakeLazy
    private val powerService by lazy { PowerService(org.webosarchive.lunacy.card.AndroidKeyedStore(app, "power-timeouts"), power) }
    private val activityManagerLazy = lazy { ActivityManager(org.webosarchive.lunacy.card.AndroidBattery(app), power) }
    private val activityManager by activityManagerLazy
    /** The system's db8s and connection manager, closed with it ([stop]). */
    private val closeOnStop = ArrayList<() -> Unit>()
    lateinit var webos: WebosRoot
        private set
    private lateinit var mediaServer: MediaServer
    private lateinit var configurator: Configurator
    lateinit var systemService: SystemService
        private set
    lateinit var securityPolicy: SecurityPolicy
        private set
    lateinit var audio: AudioService
        private set
    lateinit var displayService: DisplayService
        private set
    lateinit var dockMode: DockMode
        private set
    /** /media/cryptofs/apps: installed packages first, then the apps bundled in the APK. */
    lateinit var files: AppFiles
        private set
    var lunacyService: LunacyService? = null
        private set
    lateinit var applicationManager: ApplicationManager
        private set
    /** com.palm.universalsearch: what Just Type offers besides apps, and its settings. */
    var universalSearch: UniversalSearch? = null
        private set
    /** Keeps a stand-alone Lunacy with mail running in the background; made with db8. */
    var backgroundWork: BackgroundWork? = null
        private set
    /** webOS apps pinned to Android's own home screen, when Lunacy isn't it. */
    val homeScreenPins by lazy { HomeScreenPins(app) }
    /** The apps the user has hidden with Software Manager: out of the launcher, the dock and Just Type. */
    val hiddenApps by lazy { HiddenApps(app).also { h -> h.onChanged = { shell?.launcherAppsChanged() } } }

    /** The screen the system answers for: the activity in front's, so a foldable's fold follows. */
    private val screenContext: Context get() = foreground?.activity ?: app
    /**
     * The webOS device Lunacy answers as, for every app-visible surface: the layout's, so it
     * follows a foldable folded or opened (reshell). A window keeps the one it started with.
     */
    val profile get() = DeviceProfile.forScreen(screenContext)
    private var pdkRuntimeOf: Pair<DeviceProfile, PdkRuntime>? = null
    /**
     * The PDK runtime (Docs/pdk.md): present in the 32-bit build, absent in the 64-bit one.
     * One per profile: a native app started after the layout changed sees the new device's
     * screen, and one already running keeps its own.
     */
    val pdkRuntime: PdkRuntime get() {
        val d = profile
        pdkRuntimeOf?.takeIf { it.first == d }?.let { return it.second }
        // A PDK app saw its device's own screen, whatever way it was held: the TouchPad's
        // 1024 x 768 landscape panel, the Pre3's 480 x 800 portrait one. The card scales it.
        // On a Surface Duo a PDK app is the TouchPad's, whatever the shell's layout: Lunacy has
        // one of its screens, a TouchPad's 4:3 held as one plays (1800 x 1350), and the
        // TouchPad's own way of showing PDK apps - phone-only ones through portability, games
        // turning themselves by tilt - is what they draw right for there. As the Pre3's, GL
        // games drew for a portrait screen and came out sideways and cut off (Atlantis, Worms,
        // Where's My Water; codepoet, 2026-11-26).
        val pd = if (org.webosarchive.lunacy.card.isSurfaceDuo) DeviceProfile.TOUCHPAD else d
        val (w, h, dpi) = if (pd == DeviceProfile.PRE3) Triple(480, 800, 260) else Triple(1024, 768, 132)
        return PdkRuntime(app, java.io.File(app.filesDir, "cryptofs/apps/usr/palm/applications"),
            w, h, dpi, pd.platformVersion, pd.modelNameAscii, DeviceProfile.nduid(app), webos)
            .also { pdkRuntimeOf = d to it }
    }

    val sounds by lazy {
        Sounds(app, server) { id -> registry.get(id)?.dir ?: id }.apply {
            // Sounds & Alerts' switches, read as each sound plays.
            allMuted = { ::systemService.isInitialized && systemService.get("muteSound") == true }
            feedbackMuted = {
                (::systemService.isInitialized && systemService.get("systemSounds") == false) ||
                    (::audio.isInitialized && audio.muted)
            }
        }
    }

    // ---- fronts ----

    /** Which front each window is in, from its making: a child window is in its parent's. */
    private val owner = java.util.WeakHashMap<AppWindow, Front>()
    /**
     * The front the next window goes to ([launchIn]); otherwise the spun-out cards' while
     * Screen & Lock's Use Android Cards is on ([SpunOutCards]), else the shell's if it is up,
     * the spun-out cards' if not.
     */
    private var target: Front? = null
    private fun front(): Front = target ?: (if (SpunOutCards.isOn(app)) spunOut else null) ?: shell?.front ?: spunOut
    private fun frontOf(w: AppWindow): Front = owner[w] ?: front()
    /** The front holding [appId]'s first window, if it is running. */
    private fun frontOfApp(appId: String): Front = lifecycle.apps[appId]?.firstOrNull()?.let { frontOf(it) } ?: front()

    /** Runs [launch] with every window it makes going to [front]. */
    fun launchIn(front: Front, launch: () -> Unit) {
        val was = target
        target = front
        try { launch() } finally { target = was }
    }

    /**
     * Where a dashboard or popup alert shows: while Use Android Cards is on, the spun-out
     * cards' placement (SpunOut: the card in front with Notifications in Cards, else lent to
     * the shell), whichever front opened it. An app started before the setting was turned on
     * keeps the shell's front for its pages, and its dashboards stayed in the shell, out of
     * every card's sight (the Android Notifications app, the Kyocera, 2026-12-15).
     */
    private fun notesFront(w: AppWindow): Front = if (SpunOutCards.isOn(app)) spunOut else frontOf(w)

    /**
     * Use Android Cards or Notifications in Cards changed: the dashboards and alerts the
     * shell shows as its own go to the spun-out cards' placement when it is on ([notesFront]);
     * then all of theirs move to where they now belong (SpunOut.moveNotes).
     */
    fun notesSettingChanged() {
        val f = shell?.front
        var moved = 0
        if (f != null && SpunOutCards.isOn(app)) {
            for ((w, alert) in f.notesShown) {
                if (spunOut.holdsNote(w)) continue
                f.takeBack(w)
                if (alert) spunOut.showAlert(w) else spunOut.showDashboard(w)
                moved++
            }
        }
        spunOut.moveNotes()
        // What a device pass reads (Workbench/device-test.sh, 11dfdc4's case). With the shell in
        // front, what the spun-out cards hold is lent to it: held there, not the shell's own.
        Log.i(AppServer.TAG, "notes: Use Android Cards ${if (SpunOutCards.isOn(app)) "on" else "off"}, $moved moved from the shell; the spun-out cards hold ${spunOut.noteCount} (lent to the screen in front, the shell's too)")
    }

    /** A window [parent] opened, [child], is in its parent's front. */
    fun windowOpened(parent: AppWindow, child: AppWindow) {
        owner[child] = frontOf(parent)
        lifecycle.windowOpened(parent, child)
    }

    /** The shell has come up: it is the front for what is launched from now on. */
    fun attachShell(s: ShellActivity) { shell = s }

    /** An activity of Lunacy's is in front; it answers the system's questions for the screen. */
    fun resumed(ui: ForegroundUi) { foreground = ui; spunOut.follow(ui) }
    fun paused(ui: ForegroundUi) { if (foreground === ui) foreground = null }

    /**
     * The shell has gone. Its windows go with it, as they did when it was the whole system;
     * with no spun-out card left either, the system stops ([stop]) and the next screen starts
     * a new one.
     */
    fun detachShell(s: ShellActivity) {
        if (shell !== s) return
        val front = s.front
        shell = null
        spunOut.released(s)
        if (spunOut.holdsNothing) { stop(); return }
        for (w in lifecycle.windows.filter { owner[it] === front }) lifecycle.windowClosed(w)
    }

    /** The last spun-out card has gone: with no shell up, the system stops. */
    fun spunOutEmpty() {
        if (shell == null && spunOut.holdsNothing) stop()
    }

    // ---- the lifecycle, over whichever front holds each window ----

    /** What AppLifecycle asks of the screen, sent to the front that holds the window. */
    private val router = object : org.webosarchive.lunacy.card.AppLifecycle.Screen<AppWindow> {
        override fun launchedBy(appId: String, launchedBy: String?) = front().launchedBy(appId, launchedBy)
        override fun openDirect(appId: String) = front().openDirect(appId)
        override fun bringForward(appId: String) = frontOfApp(appId).bringForward(appId)
        override fun showAsCard(w: AppWindow, parent: AppWindow?, placeholder: Boolean, splash: Boolean) = frontOf(w).showAsCard(w, parent, placeholder, splash)
        override fun cardOpened(parent: AppWindow, child: AppWindow) = frontOf(parent).cardOpened(parent, child)
        override fun showChildCard(w: AppWindow) = frontOf(w).showChildCard(w)
        override fun hide(w: AppWindow) = frontOf(w).hide(w)
        override fun isHidden(w: AppWindow) = frontOf(w).isHidden(w)
        override fun showDashboard(w: AppWindow) = notesFront(w).showDashboard(w)
        override fun showAlert(w: AppWindow) = notesFront(w).showAlert(w)
        override fun showInDock(w: AppWindow) = frontOf(w).showInDock(w)
        override fun windowClosed(w: AppWindow) { if (!spunOut.dropNote(w)) frontOf(w).windowClosed(w) }
        override fun detach(w: AppWindow) { if (!spunOut.dropNote(w)) frontOf(w).detach(w) }
        override val empty get() = (shell?.front?.empty ?: true) && spunOut.empty
        override val slideMs get() = front().slideMs
    }

    /** What AppLifecycle asks of the platform: the same whichever front a window goes to. */
    private val platform = object : org.webosarchive.lunacy.card.AppLifecycle.Host<AppWindow> {
        override val registry get() = this@LunaSystem.registry
        override val profile get() = this@LunaSystem.profile
        override fun addedLaunchPoint(id: String): LaunchPoint? = shell?.addedLaunchPoint(id)

        /** An Android app or a pinned shortcut: Android opens it. */
        override fun openedOutside(id: String): Boolean = shell?.openAndroidTile(id) ?: false

        /** An Android app's tile opens in a card instead, where Android cards are on (AndroidCards.opensInCard). */
        override fun cardApp(id: String): AppInfo? = shell?.androidTile(id)?.takeIf(AndroidCards::opensInCard)

        /**
         * A shortcut to one of Android's settings screens: no window, no pretending that Lunacy
         * owns the setting. Only apps Lunacy ships declare this.
         */
        override fun openedInstead(app: AppInfo): Boolean {
            if (app.androidSettings.isEmpty()) return false
            bus.call(app.id, "palm://${LunacyService.SERVICE}/android/openSettings",
                JSONObject().put("panel", app.androidSettings).toString()) { reply ->
                val r = runCatching { JSONObject(reply) }.getOrNull()
                if (r?.optBoolean("returnValue") != true) {
                    systemBanner(app.id, r?.optString("errorText").orEmpty().ifEmpty { "Couldn't open ${app.title}" })
                }
            }
            return true
        }

        override fun newWindow(app: AppInfo, emulated: Boolean): AppWindow {
            val f = front()
            return AppWindow(f.windowContext(), app.id, f.windowHost, emulated).also { owner[it] = f }
        }

        /** A PDK app: its own process, in a card of its own kind (Docs/pdk.md). Or an Android app's card ([cardApp]). */
        override fun newNativeWindow(app: AppInfo): AppWindow? {
            if (app.type == "android") return newAndroidWindow(app)
            val pdk = pdkRuntime
            if (!pdk.available) {
                systemBanner(app.id, "${app.title} is a native app; it needs Lunacy's 32-bit build on a 32-bit ARM device")
                return null
            }
            val f = front()
            return PdkWindow(f.windowContext(), app.id, f.windowHost, app, pdk).also { owner[it] = f }
        }

        /** An Android app's card is the shell's: its app is shown under the shell's own window (AndroidTaskWindow). */
        private fun newAndroidWindow(app: AppInfo): AppWindow? {
            val s = shell ?: return null
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
            return AndroidTaskWindow(s, app.id, s.front.windowHost, app).also { owner[it] = s.front }
        }

        override fun startNative(window: AppWindow) = when (window) {
            is AndroidTaskWindow -> window.start()
            else -> (window as PdkWindow).start()
        }
        override fun systemBanner(appId: String, message: String) = this@LunaSystem.systemBanner(appId, message)
        override fun shellIsHome() = homeScreenPins.lunacyIsHome()
        override fun onCardView() { shell?.onCardView() }
        override fun windowGone(window: AppWindow) { shell?.windowGone(window); spunOut.windowGone(window) }

        override fun memoryLow(): Boolean {
            val mi = android.app.ActivityManager.MemoryInfo()
            (app.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mi)
            return mi.lowMemory
        }
    }

    /** The running apps and their windows (AppLifecycle). */
    val lifecycle: AppLifecycle = AppLifecycle(bus, router, platform, HandlerScheduler(main))

    fun launch(appId: String, params: JSONObject? = null, placement: Placement = Placement.CARD, launchedBy: String? = null) =
        lifecycle.launch(appId, params, placement, launchedBy)

    /** A banner from the system itself, e.g. the package manager: the shell's, if it is up. Tapping it launches appId. */
    fun systemBanner(appId: String, message: String, params: String = "") {
        if (spunOut.systemBanner(appId, message, params)) return
        val s = shell
        if (s != null) s.systemBanner(appId, message, params)
        else Log.i(AppServer.TAG, "spun out: no shell for the system banner \"$message\"")
    }

    /** Asks the activity in front for Android permissions; with none in front, they aren't granted. */
    fun askPermissions(permissions: List<String>, done: (granted: Boolean, askAgain: Boolean) -> Unit) {
        val ui = foreground
        if (ui == null) { done(false, true); return }
        ui.askPermissions(permissions, done)
    }

    // ---- starting and stopping ----

    private fun start() {
        // chrome://inspect is a debug build's only: a release one leaves its cards closed to it.
        android.webkit.WebView.setWebContentsDebuggingEnabled(devBuild)
        Bus.strict = devBuild
        val installed = java.io.File(app.filesDir, "cryptofs/apps")
        // The webOS root filesystem services and package scripts see as /. Its ROM is laid down
        // (again after an update) off the main thread, below; a service's first call and a
        // package script wait for it (WebosRoot.prepare is synchronized).
        webos = WebosRoot(app, bus, installed).apply { lunaSend.start() }
        // Its /etc/resolv.conf and CA bundle, from Android's network and trust store.
        HostNetwork(app, webos.root).start()
        // What webOS's syslogd kept, and novacomd's device side: the SDK's tools over adb.
        SysLog.start(webos.root)
        Novacom(webos) { DeviceProfile.nduid(app) }.start()
        files = AppFiles(AndroidAssets(app.assets), installed, webos.root, java.io.File(app.applicationInfo.sourceDir))
        jsServices = JsServices(bus, files.root, webos) { spec, open ->
            org.webosarchive.lunacy.card.Extractfs.read(spec, org.webosarchive.lunacy.card.Extractfs.Opener(open))?.bytes
        }
        nativeServices = NativeServices(bus, webos) { pdkRuntime }
        server = AppServer(AndroidAssets(app.assets), files, jsServices.root, java.io.File(app.filesDir, "framework-art"), AndroidServerHooks)
        mediaServer = MediaServer(jsServices.root)
        registry = AppRegistry(files)
        handlers = ContentHandlers(registry, webos.root)
        addedLaunchPoints = LaunchPoints(webos.root, files)
        Http.init(AndroidAssets(app.assets), org.webosarchive.lunacy.card.AndroidCookies)
        packages = Packages(files.root, java.io.File(app.cacheDir, "packages"), webos)
        // Native services already in the webOS root are on the bus from the start, before the
        // configurator sends the file cache its types, as ls-hubd knew every service file at
        // boot and started one on its first call; the root's update below registers what it adds.
        nativeServices.reload()
        registerServices()
        jsServices.reload()
        Thread({
            val t = System.currentTimeMillis()
            webos.prepare()
            files.warm()
            Log.i(AppServer.TAG, "webOS root ready in ${System.currentTimeMillis() - t} ms")
            removeOutdatedPackages()
            // What the ROM brought: its services and their db8 kinds, and any system apps.
            // Activities run once the root's services are on the bus, as webOS's waited for boot.
            // Not for a system that has stopped meanwhile: Android 17 relaunches an app it has
            // just updated beside the owner's own launch, finishing the first shell under it, and
            // that one's root was ready after it had stopped everything. It started the services
            // and activities again on its closed bus, and launched the boot apps.
            runOnUiThread {
                if (stopped || current !== this) { Log.i(AppServer.TAG, "webOS root ready for a system that has stopped"); return@runOnUiThread }
                jsServices.reload(); nativeServices.reload(); appsChanged(); activityManager.enable(); powerService.enable()
                lifecycle.bootSettled = { !activityManager.bootActivitiesPending() }
                lifecycle.bootPending = { activityManager.bootActivitiesDescribed() }
                afterFirstUse(); androidNotificationsChanged(); FontWarmer(app, server).warmWhenIdle()
            }
        }, "webos-root").start()
        sounds.preload()
        AndroidNotifications.onChanged = ::androidNotificationsChanged
        // Android cards as the owner left them, and Shizuku asked for their card shell if they're on.
        AndroidCards.restore(app)
        seedMediaInternal()
    }

    /** Everything the system runs, stopped: the last screen has gone. */
    private fun stop() {
        if (stopped) return
        stopped = true
        if (current === this) current = null
        Log.i(AppServer.TAG, "the system stops: no screen of Lunacy's is left")
        if (AndroidNotifications.onChanged == ::androidNotificationsChanged) AndroidNotifications.onChanged = null
        if (watchingSystem) { app.unregisterReceiver(systemReceiver); watchingSystem = false }
        // Everything that would outlive the screens: the apps' pages (each a renderer in this
        // process), the services' Node processes, the luna-send socket and the players. Android
        // re-creates the shell for a language change, and without this the old one's cards ran
        // on, unreachable, beside the new one's.
        lifecycle.destroyAll()
        if (::jsServices.isInitialized) jsServices.stopAll()
        if (::nativeServices.isInitialized) nativeServices.stopAll()
        if (::webos.isInitialized) webos.lunaSend.stop()
        // And the system under them: the bus, so nothing pending reaches a service again, then
        // the activity manager's schedules, powerd's timers, the sleep watcher and db8. Left
        // running, a re-created shell's predecessors each ran every activity again on their own
        // bus (four shells' webCal syncs added each event four times, Galaxy Z Fold3).
        bus.close()
        if (activityManagerLazy.isInitialized()) activityManager.stop()
        if (sleepWakeLazy.isInitialized()) sleepWake.stop()
        if (powerLazy.isInitialized()) power.stop()
        // A system that has stopped runs nothing it had pending.
        main.removeCallbacksAndMessages(null)
        closeOnStop.forEach { it() }
        if (::audio.isInitialized) audio.close()
        sounds.release()
    }

    // ---- what the system tells subscribers about ----

    /**
     * What the system tells subscribers about: the time, the zone or the date changing
     * (systemservice's time/getSystemTime), and the screen going on or off
     * (display/control/status). Registered once the services exist (registerServices).
     */
    private var watchingSystem = false
    private val systemReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: android.content.Intent) {
            when (intent.action) {
                android.content.Intent.ACTION_TIME_CHANGED, android.content.Intent.ACTION_TIMEZONE_CHANGED,
                android.content.Intent.ACTION_DATE_CHANGED -> systemService.timeChanged()
                android.content.Intent.ACTION_SCREEN_ON, android.content.Intent.ACTION_SCREEN_OFF -> {
                    displayService.screenChanged()
                    // The owner is looking: the light has done its job.
                    if (intent.action == android.content.Intent.ACTION_SCREEN_ON) shell?.clearLight()
                }
            }
        }
    }

    // ---- apps ----

    /**
     * Installs a package, as Preware did for the App Museum: banners report progress, and
     * tapping the "installed" banner launches the app.
     */
    fun install(source: String, requester: String = "", onProgress: (Int) -> Unit = {},
                banners: Boolean = true, onDone: (Packages.Result) -> Unit = {}) {
        val name = android.net.Uri.decode(source.substringAfterLast('/'))
        if (banners) systemBanner(requester, "Installing $name")
        // LunaSysMgr showed the package on the launcher while it installed, with its progress.
        val launcher = shell?.launcher
        launcher?.startInstall(source, name.removeSuffix(".ipk").substringBefore('_'))
        packages.install(source, progress = { p -> launcher?.installProgress(source, p); onProgress(p) },
            // Named after the file at first, as the package is all there is; its app's own
            // title once the package is on the device and its appinfo.json can be read.
            title = { t -> launcher?.installTitle(source, t) }) { r ->
            launcher?.endInstall(source)
            val before = registry.apps.map { it.id }.toSet()
            appsChanged()
            jsServices.reload()
            // A package's own apps, or else one its script put in /usr/palm/applications.
            val installedApp = r.appIds.firstNotNullOfOrNull { registry.inDir(it) }
                ?: registry.apps.firstOrNull { it.id !in before && it.visible }
            when {
                !banners -> {}
                r.error != null -> systemBanner(requester, "Couldn't install $name: ${r.error}")
                installedApp == null -> systemBanner(requester, "Installed ${r.packageId.ifEmpty { name }}")
                else -> systemBanner(installedApp.id, "${installedApp.title} installed")
            }
            onDone(r)
        }
    }

    /** Runs a command in the webOS root, for the debug build's `--es sh` extra. */
    fun shellCommand(cmd: String) = packages.shell(cmd)

    /**
     * Whether the boot-time apps are still to start: they do once First Use is done
     * ([afterFirstUse]). Before that the launch goes now, as First Use's own does.
     */
    fun bootAppsToCome() = LunacyService.firstUseDone(app)

    /**
     * What a webOS device did at each boot once First Use had run. First Use left
     * /var/luna/preferences/ran-first-use, which the configurator reads (Configurator's
     * activities), and the upstart job firstuse-createDefaultAccount, finding no
     * first-use-profile-created beside it, asked the palmprofile service for the profile
     * account sign-in would have made: a local one, "webOS User" in webOS CE's service, which
     * Calendar keeps its on-device calendar on. The service makes the flag, and makes no
     * account when one exists (a sign-in during First Use). Called once the webOS root's
     * services are up, and when First Use finishes, where the device would reboot.
     */
    private fun afterFirstUse() {
        if (!LunacyService.firstUseDone(app) || !::webos.isInitialized) return
        lifecycle.launchBootTimeApps()
        // An install whose First Use came before its Running in the Background page: that
        // page by itself, once (codepoet, 2026-11-06: always ask).
        if (!LunacyService.backgroundAsked(app) && !LunacyService.backgroundAllowed(app)) {
            LunacyService.setBackgroundAsked(app)
            launch(LunacyService.FIRST_USE_APP, JSONObject().put("only", "background"))
        } else if (android.os.Build.VERSION.SDK_INT >= 23 && !LunacyService.locationAsked(app) &&
            app.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            // Likewise its Wi-Fi Networks page, which explains the location question before the
            // System menu would put it up unexplained (codepoet, 2026-11-07). The page asks, and
            // that marks it asked; one page per start, so after the background page if both.
            launch(LunacyService.FIRST_USE_APP, JSONObject().put("only", "location"))
        }
        // Android apps in cards (AndroidCards) are never put to the owner unasked: they need an
        // app from outside Lunacy, and Screen & Lock is where they are chosen (codepoet, 2026-12-17).
        val prefs = java.io.File(webos.root, "var/luna/preferences")
        val ranFirstUse = java.io.File(prefs, "ran-first-use")
        val profileMade = java.io.File(prefs, "first-use-profile-created")
        // The configurator holds back every activity file not marked firstUseSafe until both
        // flags exist (Configurator.activities): the contacts linker's watch, db8's purge,
        // apps' own. A device rebooted here and its configurator sent them at that boot;
        // Lunacy sends them now, once the flags are down. Before 2026-11-15 nothing did until
        // Lunacy next started, so a fresh install's Android contacts reached db8 and never
        // the Contacts list (no linker), on the Kyocera.
        val configureAfter = !ranFirstUse.exists() || !profileMade.exists()
        runCatching { prefs.mkdirs(); ranFirstUse.createNewFile() }
        if (profileMade.exists()) {
            if (configureAfter) configurator.run()
            return
        }
        bus.call("", "palm://com.palm.accountservices/createNovaAccount", "{\"createDefaultAccount\":true}", privateBus = true) { r ->
            Log.i(AppServer.TAG, "firstuse-createDefaultAccount: $r")
        }
        // The service answers before the account is made, and writes the flag as it makes it
        // (1.1 s after the answer on the Kyocera): the configurator waits for the flag itself.
        configureOnceProfileMade(profileMade, PROFILE_FLAG_WAIT_MS)
    }

    private fun configureOnceProfileMade(flag: java.io.File, leftMs: Long) {
        if (stopped) return
        if (flag.exists()) {
            Log.i(AppServer.TAG, "first use: profile account made, configuring what waited for it")
            configurator.run()
            return
        }
        if (leftMs <= 0) { Log.w(AppServer.TAG, "first use: no profile account after ${PROFILE_FLAG_WAIT_MS / 1000} s; the rest is configured at the next start"); return }
        main.postDelayed({ configureOnceProfileMade(flag, leftMs - PROFILE_FLAG_STEP_MS) }, PROFILE_FLAG_STEP_MS)
    }

    /** The installed apps changed (an install, a removal, a script's rescan): the launcher hears it. */
    fun appsChanged() {
        val start = System.currentTimeMillis()
        val before = registry.launchPoints.associateBy { it.id }
        registry.reload()
        configurator.run()
        securityPolicy.load()
        Log.i(AppServer.TAG, "apps rescanned in ${System.currentTimeMillis() - start} ms")
        shell?.launcherAppsChanged()
        dockMode.launchPointsChanged()
        val after = registry.launchPoints.associateBy { it.id }
        for ((id, a) in after) if (id !in before) applicationManager.launchPointChanged(a, "added")
        for ((id, a) in before) if (id !in after) applicationManager.launchPointChanged(a, "removed")
        accountTemplatesChanged()
        universalSearch?.appsChanged()
    }

    /** The account templates installed packages carry, as last seen: see [accountTemplatesChanged]. */
    private var accountTemplates: String? = null

    /**
     * The accounts service reads the account templates (/usr/palm/public/accounts, and
     * /media/cryptofs/apps/usr/palm/accounts for installed packages) when it starts, and again
     * only when told an app was installed or removed (its appsChanged). webOS told it; without
     * that, a Synergy connector installed while it ran (webCal Sync, on the Pixel Tablet) wasn't
     * in Accounts' list until Lunacy restarted. It is told when the installed templates differ
     * from the last look, so a start that installs nothing doesn't wake it.
     */
    private fun accountTemplatesChanged() {
        val dir = java.io.File(app.filesDir, "cryptofs/apps/usr/palm/accounts")
        val now = dir.walkTopDown().filter { it.isFile }.map { "${it.path}:${it.length()}:${it.lastModified()}" }.sorted().joinToString("\n")
        val was = accountTemplates
        accountTemplates = now
        if (was == null || was == now) return
        bus.call("com.palm.appinstaller", "palm://com.palm.service.accounts/appsChanged", "{}", privateBus = true) { r ->
            Log.i(AppServer.TAG, "accounts: templates changed, appsChanged: $r")
        }
    }

    /**
     * Android's notifications changed (AndroidNotifications): the Android Notifications app
     * hears it, or, not running, is started to show them, headless, as a service starts an app
     * on webOS. It ends again once its last dashboard goes. Not before the webOS root is up and
     * First Use has run.
     */
    fun androidNotificationsChanged() {
        val service = lunacyService ?: return
        service.notificationsChanged()
        if (service.notificationsWatched || lifecycle.isRunning(ShellActivity.ANDROID_NOTIFICATIONS_APP)) return
        if (!AndroidNotifications.any()) return
        if (!::webos.isInitialized || !LunacyService.firstUseDone(app)) return
        if (registry.get(ShellActivity.ANDROID_NOTIFICATIONS_APP) == null) return
        launch(ShellActivity.ANDROID_NOTIFICATIONS_APP, null, Placement.NO_CARD)
    }

    /**
     * An account's sync state was written (com.palm.account.syncstate:1, by a transport or the
     * accounts service): if one would put up a dashboard (a first sync, a removal, a login
     * that failed) and Sync Status isn't running, it is started, headless, to show it, as
     * SystemUI did on webOS. It ends again once its last dashboard goes.
     */
    private fun syncStateChanged(tempdb: Db8) {
        if (lifecycle.isRunning(ShellActivity.SYNC_STATUS_APP)) return
        tempdb.count(ShellActivity.SYNC_STATE_KIND, { o ->
            o.isNull("collectionId") && when (o.optString("syncState")) {
                "INITIAL_SYNC", "DELETE" -> true
                "ERROR" -> o.optString("errorCode") == "401_UNAUTHORIZED"
                else -> false
            }
        }) { n ->
            if (n == 0 || lifecycle.isRunning(ShellActivity.SYNC_STATUS_APP)) return@count
            if (!::webos.isInitialized || !LunacyService.firstUseDone(app)) return@count
            if (registry.get(ShellActivity.SYNC_STATUS_APP) == null) return@count
            launch(ShellActivity.SYNC_STATUS_APP, null, Placement.NO_CARD)
        }
    }

    /** Called on the bridge's thread, the first time the page embeds a plugin. */
    fun hybridPlugins(window: AppWindow): HybridPlugins? {
        val a = registry.get(window.appId) ?: return null
        return HybridPlugins(window, a, pdkRuntime) { webos.prepare() }
    }

    fun mediaBase() = mediaServer.base()

    /**
     * systemservice's locale, region and timeFormat, from Android's settings, and the device's
     * x_palm_carrier (SystemService.hostPreference). The carrier code is the device's own, as
     * X-Palm-Carrier is: the reference TouchPad answers "c090-01" for both. Help builds its
     * content URL from it (help.webosarchive.org/en-us/c090-01/index.json).
     */
    private fun hostPreference(key: String): Any? = SystemService.devicePreference(key, app.resources.configuration.locale,
        android.text.format.DateFormat.is24HourFormat(app), profile.carrierCode, Luna.DEFAULT_WALLPAPER)

    /**
     * A stored preference the system owns. webOS worked the same way: the service keeps the
     * key, and whoever owns the thing it names acts on it. Keys nothing here owns are kept
     * and nothing more, as they were on a device.
     */
    private fun onPreferenceChanged(key: String, value: Any?) {
        when (key) {
            "wallpaper" -> shell?.wallpaperChanged()
            // webOS's Auto Dim: the display owner acts on it, and here that is Android's.
            "enableALS" -> displayService.setAutomaticBrightness(value == true)
        }
    }

    /**
     * What a device shipped with: the TouchPad's wallpapers, in Android's pictures where Android
     * and its apps find them as well as Screen & Lock's picker (SharedMedia). Off the main thread.
     */
    private fun seedMediaInternal() = Thread {
        try {
            SharedMedia.installWallpapers(app, jsServices.root)
        } catch (e: Exception) {
            Log.w(AppServer.TAG, "couldn't share the wallpapers", e)
        }
    }.start()

    /**
     * Exhibition on or off (display/control/setState "dock"/"undock"). It is the shell's: when
     * the shell isn't what's on screen - Exhibition's own card is in its own Android task
     * (Use Android Cards), or no shell is up - Exhibition brings the shell forward and starts
     * there, rather than starting out of sight behind the card (codepoet, 2026-12-07).
     */
    private fun dockMode(on: Boolean) {
        val s = shell
        if (!on || s?.inFront == true) { s?.setExhibition(on); return }
        app.startActivity(android.content.Intent(app, ShellActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(ShellActivity.EXTRA_DOCK_MODE, true))
    }

    private fun registerServices() {
        SystemProperties({ profile }, { DeviceProfile.nduid(app) },
            { p -> DeviceProfile.serial(app, p) }).register(bus)
        // webOS's preference and wallpaper store, and the two display settings Android lets
        // Lunacy really set. See Docs/architecture.md, "Settings".
        displayService = DisplayService(app)
        displayService.onDockMode = { on -> runOnUiThread { dockMode(on) } }
        displayService.inDockMode = { shell?.exhibitionOn ?: false }
        displayService.register(bus)
        dockMode = DockMode(app, registry).also { it.register(bus) }
        systemService = SystemService(jsServices.root, java.io.File(app.filesDir, "systemservice.json"))
        systemService.onPreferenceChanged = { key, value -> onPreferenceChanged(key, value) }
        systemService.hostPreference = { key -> hostPreference(key) }
        systemService.register(bus)
        // webOS's ringtones, in Android's notification sounds and webOS's pickers alike (Ringtones).
        Ringtones(app, jsServices.root).also { it.register(bus); it.install() }
        app.registerReceiver(systemReceiver, android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_TIME_CHANGED); addAction(android.content.Intent.ACTION_TIMEZONE_CHANGED)
            addAction(android.content.Intent.ACTION_DATE_CHANGED)
            addAction(android.content.Intent.ACTION_SCREEN_ON); addAction(android.content.Intent.ACTION_SCREEN_OFF)
        })
        watchingSystem = true
        audio = AudioService(app, startMuted = systemService.get("systemSounds") == false,
            playFeedback = { sounds.feedback(it) },
            // Music holds media/lockVolumeKeys while it is in front: the keys work its volume.
            lockVolumeKeys = { on -> foreground?.activity?.volumeControlStream = if (on) android.media.AudioManager.STREAM_MUSIC else android.media.AudioManager.USE_DEFAULT_STREAM_TYPE })
        audio.register(bus)
        // Android's Wi-Fi as webOS's wifi service: its state, and its switch (Night Moves).
        org.webosarchive.lunacy.card.WifiService(app).also { w -> w.register(bus); closeOnStop += { w.close() } }
        // And its Bluetooth as webOS's btmonitor: the radio and its switch (Night Moves).
        org.webosarchive.lunacy.card.BtMonitorService(app).also { b -> b.register(bus); closeOnStop += { b.close() } }
        // Lunacy's own service, on its own name: the environment it really runs in, and
        // Android's settings screens for the settings Android owns.
        lunacyService = LunacyService(app, registry, jsServices, jsServices.root, object : ShellHooks {
            override fun display() = shell?.displayInfo() ?: JSONObject()
            override fun requestPermissions(permissions: List<String>, answer: (granted: Boolean, askAgain: Boolean) -> Unit) =
                askPermissions(permissions, answer)
            override fun startForResult(intent: android.content.Intent) = shell?.startForResult(intent) ?: false
            override fun onLayoutChanged() { shell?.reshell() }
            override fun wallpaper() = shell?.wallpaperSource() ?: { java.io.ByteArrayInputStream(ByteArray(0)) }
            override fun onFirstUseDone() = afterFirstUse()
            override val hidden get() = hiddenApps
            override fun launcherApps() = shell?.allLaunchPoints() ?: registry.launchPoints
            override fun appIcon(app: AppInfo) = shell?.appIcon(app)
            override fun pinStatus() = homeScreenPins.status()
            override fun pinToHome(app: AppInfo, icon: android.graphics.Bitmap?) = homeScreenPins.pin(app, icon)
        }).also { it.register(bus) }
        val connections = ConnectionManager(org.webosarchive.lunacy.card.AndroidNetwork(app) { sleepWake.blocked }).also { it.register(bus) }
        closeOnStop += connections::stop
        sleepWake.onBlockedChanged = connections::changed
        sleepWake.onBlocked = activityManager::networkBlocked
        // Secrets, where the accounts service keeps each account's credentials.
        KeyManager(java.io.File(app.filesDir, "keymanager.json")).register(bus)
        // OAuth sign-in for mail accounts, and the tokens the mail services' logins use (Docs/oauth.md).
        val own = lunacyService!!
        org.webosarchive.lunacy.card.OAuth(app, java.io.File(app.filesDir, "oauth/accounts.json"), own::ownApp,
            { id -> registry.get(id)?.userInstalled == false }, devBuild).register(bus)
        DeviceProfileService(app) { profile }.register(bus)
        NetTools(app).register(bus)
        // webOS's location service, over Android's: each webOS app and site is asked first, as on
        // webOS, by SystemUI's own Location alert (LocationService, Lunacy's System Alerts app).
        val location = LocationService(app, { id -> registry.get(id)?.title }, { type, id, name ->
            if (registry.get(LocationService.ALERTS_APP) == null) false
            else { launch(LocationService.ALERTS_APP, JSONObject().put("alert", "LocationAlert").put("type", type).put("appId", id).put("appName", name), Placement.NO_CARD); true }
        }, ::askPermissions).also { it.register(bus); closeOnStop += it::close }
        lifecycle.onAppEnded = { id -> location.appEnded(id) }
        // webOS's downloader, which apps hand every file fetch to: drPodder's episodes and
        // album art, MeTube's "download first". It writes into the webOS tree.
        DownloadManager(jsServices.root).register(bus)
        ImageService(jsServices.root).register(bus)
        val db8 = Db8("com.palm.db", java.io.File(app.filesDir, "db8.sqlite"), devBuild).also { it.register(bus) }
        db8.registerPickerRelay(bus)
        val tempdb = Db8("com.palm.tempdb", null).also { it.register(bus) }
        closeOnStop += db8::close; closeOnStop += tempdb::close
        tempdb.onWrites(ShellActivity.SYNC_STATE_KIND) { syncStateChanged(tempdb) }
        // Not the home app, with mail: a foreground service keeps the system from being frozen (BackgroundWork).
        backgroundWork = BackgroundWork(app, db8) { homeScreenPins.lunacyIsHome() }.also { it.start(); closeOnStop += it::stop }
        // With mail: Email is offered in Android's Share and for mailto: links (EmailShare).
        EmailShare(app, db8).start()
        // Documents', photos' and videos' indexes, answered from the folders themselves (FileIndex, MediaIndex).
        FileIndex(jsServices.root).attach(db8)
        // The music library, from Android's media library (MusicLibrary): its songs go in with the ringtones.
        val musicLibrary = MusicLibrary(app, jsServices.root).also { it.attach(db8) }
        MediaIndex(jsServices.root).also { it.music = musicLibrary::songs; it.attach(db8, bus); it.registerState(bus) }
        // Photos' full-view copies at the screen's size (PhotoCache; LunaRuntimes/photos-service 0001).
        PhotoCache.measure(app)
        PhotoCache.refresh(app, bus, jsServices.root)
        // After db8: it reads its persisted activities back as it registers.
        power.register()
        activityManager.register(bus)
        // webOS's update daemon, for Lunacy's releases on GitHub: System Updates asks it, and a
        // daily check announces a new release once (UpdateService, System Alerts). After the
        // activity manager, which keeps its daily activity.
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()
        UpdateService(app, bus, version, BuildVariant.apkName(app)) { found ->
            if (registry.get(LocationService.ALERTS_APP) == null || !LunacyService.firstUseDone(app)) false
            else { launch(LocationService.ALERTS_APP, JSONObject().put("alert", "UpdateAvailable").put("version", found), Placement.NO_CARD); true }
        }.also { it.register(); closeOnStop += it::close }
        powerService.register(bus)
        sleepWake.start()
        configurator = Configurator(files, db8, tempdb, webos.root, bus)
        configurator.run()
        // Sync Status shows accounts syncing in SystemUI's place, and reads the accounts as it did.
        db8.configure(emptyList(), listOf(org.json.JSONArray().put(JSONObject().put("type", "db.kind").put("object", "com.palm.account:1")
            .put("caller", ShellActivity.SYNC_STATUS_APP).put("operations", JSONObject().put("read", "allow")))))
        // Android's contacts and calendars, once the owner adds that account (AndroidContacts, AndroidCalendar).
        val androidContacts = AndroidContacts(app, jsServices.root, db8).also { it.attach(bus); closeOnStop += it::close }
        AndroidCalendar(app, db8, androidContacts).also { it.attach(bus); closeOnStop += it::close }
        // Exchange's security policies and the device lock, once the kinds are there (SecurityPolicy).
        securityPolicy = SecurityPolicy(bus, lockHost, java.io.File(app.filesDir, "securitypolicy.json"))
        securityPolicy.register()
        securityPolicy.load()
        applicationManager = ApplicationManager(registry, handlers, addedLaunchPoints, files, packages, webos, appManagerShell)
            .also { it.register(bus) }
        val keys = Keys(app).also { it.register(bus) }
        // What Music plays is Android's media session too; its controls come back as webOS's media keys (NowPlaying).
        MediaBroadcast(app).register(bus)
        NowPlaying.onKey = { k -> runOnUiThread { keys.mediaKey(k) } }
        universalSearch = UniversalSearch(org.webosarchive.lunacy.card.UniversalSearchStore(app)) { registry.apps }.also {
            it.register(bus)
            it.onChange = { runOnUiThread { shell?.searchChanged() } }
        }
        // browserserver's own calls, which the Web app makes for its Preferences.
        bus.register("com.palm.browserServer", "clearCache") { _, _, reply ->
            android.webkit.WebView(app).apply { clearCache(true); destroy() }
            reply(Bus.ok())
        }
        bus.register("com.palm.browserServer", "clearCookies") { _, _, reply ->
            // webOS's browser kept its own cookies; Android's WebView has one jar for the whole
            // of Lunacy, so clearing the browser's would sign every app out as well.
            reply(Bus.error("Lunacy's browser shares its cookies with every app, so they can't be cleared on their own"))
        }
    }

    /** Android's side of webOS's device lock (SecurityPolicy): the shell's, which puts up Android's lock screens. */
    private val lockHost = object : SecurityPolicy.Host {
        private val keyguard get() = app.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        override fun isSecure() = keyguard.isKeyguardSecure
        override fun chooseLock(done: () -> Unit): Boolean = shell?.lockHost?.chooseLock(done) ?: false
        override fun confirmLock(done: (Boolean) -> Unit): Boolean = shell?.lockHost?.confirmLock(done) ?: false
    }

    /** What the application manager asks of the system. */
    private val appManagerShell = object : ApplicationManager.Shell {
        override fun launch(appId: String, params: JSONObject?, placement: Placement, launchedBy: String?) =
            lifecycle.launch(appId, params, placement, launchedBy)
        override fun install(source: String, requester: String, onProgress: (Int) -> Unit, banners: Boolean, onDone: (Packages.Result) -> Unit) =
            this@LunaSystem.install(source, requester, onProgress, banners, onDone)
        override val pdkAvailable get() = pdkRuntime.available
        override val running: Map<String, List<AppWindow>> get() = lifecycle.apps
        override fun closeWindow(window: org.webosarchive.lunacy.card.RunningWindow) { (window as? AppWindow)?.let { lifecycle.windowClosed(it) } }
        // An Android package goes to Android's installer, and a link, an email, a phone number or a
        // map to Android's own apps (WebosLinks).
        override fun openHostPackage(target: String): String? =
            org.webosarchive.lunacy.card.WebosLinks.androidPackage(target, jsServices.root)?.let { org.webosarchive.lunacy.card.WebosLinks.open(screenContext, it) }
        override fun openHostLink(appId: String, params: JSONObject?, target: String): String? =
            org.webosarchive.lunacy.card.WebosLinks.intentFor(appId, params, target)?.let { org.webosarchive.lunacy.card.WebosLinks.open(screenContext, it) }
        override val freeBytes get() = app.filesDir.usableSpace
        override fun appsChanged() = this@LunaSystem.appsChanged()
        override fun launchPointsChanged() { shell?.launcherAppsChanged() }
        override fun showDock() { shell?.showDock() }
        override fun forgetIcons(key: String) { shell?.forgetIcons(key) }
        override fun removeInstalled(app: AppInfo, done: (String?) -> Unit) = this@LunaSystem.removeInstalled(app, done)
    }

    /**
     * An upgrade of Lunacy can bring a newer copy of an app that was also installed as a
     * package. The older package goes and the bundled copy takes over ([AppFiles.outdatedInstalled]);
     * the app keeps its data. Waits for the removals, so the first app list is already right.
     */
    private fun removeOutdatedPackages() {
        val outdated = files.outdatedInstalled()
        if (outdated.isEmpty()) return
        val done = java.util.concurrent.CountDownLatch(outdated.size)
        for (id in outdated) {
            Log.i(AppServer.TAG, "bundled $id is newer than the installed package: removing it")
            packages.remove(id) { done.countDown() }
        }
        done.await(30, java.util.concurrent.TimeUnit.SECONDS)
    }

    /**
     * An installed app's package removed, by the launcher or an installer on the bus: its
     * windows close and its viewport setting goes first, then the package, and the launcher,
     * services, db8 kinds and dock are brought up to date before [done] hears how it went.
     */
    fun removeInstalled(a: AppInfo, done: (String?) -> Unit) {
        lifecycle.apps[a.id]?.toList()?.forEach { w -> lifecycle.windowClosed(w) }
        FixedViewport.forget(app, a.id)
        packages.remove(a.id, a.dir) { error ->
            appsChanged()
            jsServices.reload()
            shell?.showDock()
            done(error)
        }
    }

    companion object {
        /** How long [afterFirstUse] waits for the profile account's flag, and how often it looks. */
        private const val PROFILE_FLAG_WAIT_MS = 60_000L
        private const val PROFILE_FLAG_STEP_MS = 500L

        /** The system running in this process, if one is. */
        private var current: LunaSystem? = null

        /** The system, started by the first screen to ask for it. Main thread only. */
        fun get(context: Context): LunaSystem =
            current ?: LunaSystem(context.applicationContext as Application).also { current = it; it.start() }

        /** The system, if one is running. */
        fun running(): LunaSystem? = current
    }
}
