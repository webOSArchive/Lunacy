package org.webosarchive.lunacy.card

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

/** A window's life in the shell: opened, ready, drawn, focused, closed, and what it asks of its card. */
interface WindowLifecycle {
    val server: AppServer
    val bus: Bus
    /** An app opened a window with window.open; child.attributes says which kind. */
    fun onWindowOpened(parent: AppWindow, child: AppWindow)
    fun onWindowClosed(window: AppWindow)
    fun onStageReady(window: AppWindow)
    /** The page has finished loading; see [ShellActivity.onPageLoaded]. */
    fun onPageLoaded(window: AppWindow)
    /**
     * The page has put a frame on the screen. webOS took its loading card away when the app
     * had actually drawn, not when the framework said it was ready: Mojo calls `stageReady`
     * while the scene is still being built, and taking it away then shows a blank card.
     */
    fun onPageDrawn(window: AppWindow)
    /** PalmSystem.activate: bring the window's card forward. */
    fun activate(window: AppWindow)
    /** The page wants the virtual keyboard shown or hidden. */
    fun keyboard(window: AppWindow, show: Boolean)
    /**
     * PalmSystem.setWindowProperties({"blockScreenTimeout": true}): hold the screen on while
     * this window wants it. A video player asks for it for as long as it is playing.
     */
    fun blockScreenTimeout(window: AppWindow, block: Boolean)
    /**
     * PalmSystem.enableFullScreenMode: the card grows over the status bar's space, and the bar
     * goes while it is maximized. The request is on [AppWindow.fullScreen] already.
     */
    fun fullScreen(window: AppWindow)
    /** The app asked for a fixed orientation, or "free" again; it is on [AppWindow.fixedOrientation]. */
    fun orientationRequested(window: AppWindow)
    /** The app's own activity (PalmSystem.activityId), shared by its windows; -1 until there is one. */
    fun activityId(window: AppWindow): Int = -1
    /** The window's stage gained or lost the focus, which its app's activity follows. */
    fun stageFocused(window: AppWindow, focused: Boolean) {}
    /** A hybrid app's plugins for this window (Docs/pdk.md, "Hybrid apps"); null where there is no PDK runtime. */
    fun hybridPlugins(window: AppWindow): HybridPlugins? = null
    /**
     * Whether the window [identifier] names (PalmSystem.identifier: its app id and process
     * id) is in an emulated card; null if no card holds it. A Mojo child card is laid out at
     * its parent's size (LunaCE's CardWebApp::attach), whatever its own app is.
     */
    fun childCardEmulated(identifier: String): Boolean? = null
    /**
     * PalmSystem.cancelCrossAppScene: [window]'s cross-app scene ended before its target
     * answered (Mojo's CrossAppSourceAssistant.cleanup), so the child card over it closes, as
     * LunaCE's CardWebApp closed its child.
     */
    fun cancelCrossAppScene(window: AppWindow) {}
}

/** What a page shows through the shell rather than in its card: banners, their sounds, the clipboard. */
interface WindowBanners {
    /** PalmSystem banners. addBanner returns the banner's id. */
    fun addBanner(window: AppWindow, message: String, params: String, icon: String, soundClass: String, soundFile: String, duration: Int): Int
    /** PalmSystem.paste: the system clipboard into the focused field of the card that is up. */
    fun paste(window: AppWindow)
    /** PalmSystem.copiedToClipboard: the "Selection Copied" banner. */
    fun copiedToClipboard(window: AppWindow)
    /** PalmSystem.playSoundNotification: a banner's sound without the banner. */
    fun playSound(window: AppWindow, soundClass: String, soundFile: String, duration: Int)
    fun removeBanner(window: AppWindow, id: Int)
    fun clearBanners(window: AppWindow)
}

/** What a page is told about the device: its info, the screen and its way up, the locale, the sizes it lays out at, and where its media is served. */
interface DeviceFacts {
    /** Where media players fetch /media/internal files: MediaServer's loopback base URL. */
    fun mediaBase(): String
    fun deviceInfo(emulated: Boolean): String
    /** webOS's screen orientation: "up", "down", "left" or "right". */
    fun screenOrientation(): String
    /**
     * webOS's *window* orientation: the screen's, turned by where this device's home button
     * is. Also one of the four names - see [DeviceProfile.windowOrientationFor].
     */
    fun windowOrientation(emulated: Boolean): String
    /**
     * The display's size in webOS pixels, the way round it is now: what `screen.width` and
     * `screen.height` report to a page. Follows the screen round, as a device's did.
     */
    fun screenSize(emulated: Boolean): String
    /** PalmSystem's locale, localeRegion, phoneRegion and timeFormat, as JSON. */
    fun localeInfo(): String
    /** Android pixels per CSS pixel: apps get TouchPad-sized pixels (Docs/architecture.md, Screen size). */
    val pixelScale: Float
    /**
     * The width in px this app's page is laid out at, scaled down to fit a narrower card
     * ([AppWindow.fit]): the fixed-viewport fallback's width for an app with it on
     * ([FixedViewport]), 0 for the card's own width.
     */
    fun fixedViewportWidth(appId: String): Int
}

/** What a window needs from the shell. */
interface WindowHost : WindowLifecycle, WindowBanners, DeviceFacts

/**
 * One webOS window: a WebView on its app's origin, with PalmSystem and PalmServiceBridge.
 * A card shows one window; an app can own several. See Docs/architecture.md, "App lifecycle".
 */
@SuppressLint("ViewConstructor", "SetJavaScriptEnabled", "AddJavascriptInterface")
open class AppWindow(
    context: Context,
    override val appId: String,
    private val host: WindowHost,
    /**
     * Whether this window is one of webOS's *emulated* cards: the phone-sized card a TouchPad
     * gave an app whose appinfo.json never said `"uiRevision": 2`. Such an app was laid out
     * for a Pre-sized screen, and the device ran it at that size rather than stretching it
     * across the tablet. Everything the window tells the page about the machine follows from
     * it - see [Native.deviceInfo] and [Native.screenSize].
     */
    val emulated: Boolean = false,
) : WebView(context), LifecycleWindow {
    /** A native web view is drawn without the parts the page draws over it (BrowserViews.Browser.holesInCard). */
    override fun drawChild(canvas: android.graphics.Canvas, child: android.view.View, drawingTime: Long): Boolean {
        val holes = (child as? BrowserViews.Browser)?.holesInCard()
        if (holes.isNullOrEmpty()) return super.drawChild(canvas, child, drawingTime)
        canvas.save()
        for (h in holes) {
            if (android.os.Build.VERSION.SDK_INT >= 26) canvas.clipOutRect(h)
            else @Suppress("DEPRECATION") canvas.clipRect(h, android.graphics.Region.Op.DIFFERENCE)
        }
        val drawn = super.drawChild(canvas, child, drawingTime)
        canvas.restore()
        return drawn
    }

    /**
     * Chromium is always told this window's window is on the screen. A webOS card went on
     * running in the background, minimized or behind another (it heard stageDeactivate, nothing
     * more); a page Chromium thinks hidden has its task queues stopped a few minutes on unless
     * it is playing sound. drPodder, paused while Exhibition was up as the screen saver, took
     * Play from its dashboard 20 minutes later and stayed silent: play() ran, but nothing after
     * it - no fetch, no events, no timers (Pixel Tablet, 2026-12-08). A spun-out card's activity
     * in the background, and the whole shell when Lunacy is, put a page's window off the
     * screen. What is drawn doesn't change: Android draws nothing for a window it isn't showing.
     */
    override fun onWindowVisibilityChanged(visibility: Int) = super.onWindowVisibilityChanged(VISIBLE)

    private val main = Handler(Looper.getMainLooper())
    /** Counts the pages this window has loaded; see [Native.call]. Main thread. */
    /** Which page is loaded: a new page counts on, and the network and WebSQL shims drop an earlier one's answers. */
    @Volatile private var page = 0
    var stageReady = false
        private set
    /** The page has put a frame on the screen at least once (pageDrawn). */
    var drawnOnce = false
        private set
    /** webOS window attributes from window.open: "window" is card, dashboard, popupalert or dockMode. */
    var attributes = JSONObject()
    /** The window's type ([WindowType.named]), or null for a name the shell doesn't know. */
    override val type: WindowType? get() = WindowType.named(attributes.optString("window", WindowType.CARD.wire))
    /**
     * The orientation the app has fixed its card at - "up", "down", "left", "right",
     * "landscape" or "portrait" - or null while it lets the card turn with the screen
     * ("free"). Starts as appinfo.json's requestedWindowOrientation, as LunaSysMgr's
     * CardWebApp did; the frameworks then ask for "free" on the app's behalf unless the app
     * says otherwise. An emulated card ignores it (the shell doesn't turn for one).
     */
    @Volatile override var fixedOrientation: String? = null
    /** What the app last asked for through PalmSystem.enableFullScreenMode; a PDK app's card is full screen from the start. */
    var fullScreen = false
        protected set
    /**
     * setWindowProperties' statusBarColor, as 0xRRGGBB, or null if the app never set one. The
     * shell reads it when the card is maximized, which is when LunaSysMgr did.
     */
    @Volatile var statusBarColor: Int? = null
        private set
    /**
     * Attributes the page announced for the windows it is about to open, in order. A queue,
     * because each window.open announces on the bridge's thread and the window is created
     * later on this one: a page that opens several at once (an app putting up two dashboards)
     * would otherwise hand the last one's attributes to the first.
     */
    private val pendingAttributes = java.util.concurrent.ConcurrentLinkedQueue<JSONObject>()
    /** When the page's last window.open began, while its window isn't bound yet; 0 when none is pending. */
    private val popupLock = Object()
    private var popupSince = 0L
    @Volatile private var destroyed = false
    /**
     * Whether this window, a dashboard or an alert, is in a phone's notification area along
     * the bottom (the Pre3's), so Mojo's dashboard boxes are served to it as the Pre3's
     * (AppServer.serve); false in the TouchPad's drop-down. Set by the surface that shows it
     * (DashboardHost.add, AlertHost.show), which is per screen: the shell's, or a spun-out card's.
     */
    @Volatile var pre3Dashboards = false
        private set

    /**
     * Moves the window to [pre3]'s boxes; a page already loaded under the other fetches its
     * layout's images again, as after a fold (AppServer.REFETCH_LAYOUT_IMAGES).
     */
    fun placeDashboard(pre3: Boolean) {
        if (pre3 == pre3Dashboards) return
        pre3Dashboards = pre3
        if (!destroyed && url != null) evaluateJavascript(AppServer.REFETCH_LAYOUT_IMAGES, null)
    }

    /** [close] has begun: the page is going, and opens no window of its own any more (onCreateWindow). */
    @Volatile private var closing = false
    /** This page's open bus calls, by bridge token: subscriptions until they're cancelled. Main thread. */
    private val calls = HashMap<Int, Bus.Call>()
    /**
     * Whether the keyboard resizes this window (webOS's default) or covers it, with
     * Mojo.positiveSpaceChanged reporting the space left (allowResizeOnPositiveSpaceChange).
     */
    @Volatile var keyboardResizes = true
        protected set
    private lateinit var net: NetShim
    /** The WebSQL polyfill's store (assets/lunacy/websql.js), on a WebView without WebSQL. */
    private lateinit var sql: WebSql
    /** The webOS device this window reports itself as. */
    private val profile = DeviceProfile.forScreen(context)
    /** This window's "process id": webOS gave one per window, and apps print it. */
    override val pid = nextPid.getAndIncrement()
    /** enyo.WebView's native views in this window, made when a page first asks for one. */
    private val browserViews by lazy { BrowserViews(this, host.server.webosRoot, host.server) }
    @Volatile private var hasBrowserViews = false
    /** The page's hybrid plugins, made when it first embeds one. */
    @Volatile private var plugins: HybridPlugins? = null
    private val pluginsLock = Any()
    private fun plugins(): HybridPlugins? = plugins ?: synchronized(pluginsLock) { plugins ?: host.hybridPlugins(this).also { plugins = it } }

    init {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            @Suppress("DEPRECATION")
            setDatabasePath(context.getDir("websql", Context.MODE_PRIVATE).path)
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            mediaPlaybackRequiresUserGesture = false
            // Android's font size never reaches a webOS page (codepoet, 2026-11-26). WebView
            // starts its text zoom at the system's font scale, and webOS laid every app out at
            // its own sizes, with nothing that larger text would fit: at 1.3 Device Info's rows
            // overran and cut off (Galaxy Tab A7 Lite). Display size, the density, is the
            // shell's to follow, and it does.
            textZoom = 100
            // The page's viewport is declared rather than inferred: the compat layer gives
            // every page a viewport meta carrying the card's own width and a scale pinned at
            // 1, merged into whatever the app declared (see "The viewport" in compat.js).
            // With this false the meta is ignored altogether, and the engine works the scale
            // out for itself - which is what left a card drawn at 0.78 after a rotation.
            useWideViewPort = true
            loadWithOverviewMode = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
        }
        // The user agent of the webOS device Lunacy answers as (DeviceProfile): a TouchPad's on
        // a tablet, a Pre3's on a phone. It is set for navigator.userAgent, the page's own
        // loads and the network shim alike, so a server can't tell them apart.
        settings.userAgentString = profile.userAgent
        LocalNet.init(context)
        net = NetShim(appId, settings.userAgentString, profile.carrierCode, { page }) { id ->
            main.post { if (!destroyed) evaluateJavascript(PageHooks.call(PageHooks.NET_DONE, "$id"), null) }
        }
        sql = WebSql(java.io.File(context.filesDir, "websql"), appId, { page }, { id ->
            main.post { if (!destroyed) evaluateJavascript(PageHooks.call(PageHooks.SQL_DONE, "$id"), null) }
        }, AndroidWebSqlMigration(context)::migrate)
        // 1 CSS px = 1 TouchPad px, as the shell uses; the layout width follows from it. On a
        // phone that may be scaled down ([fit]); the display's own size stands in for the
        // card's until it is laid out, and the viewport meta sets the scale for real.
        setInitialScale(Math.round(host.pixelScale * fit(context.resources.displayMetrics.widthPixels, context.resources.displayMetrics.heightPixels) * 100))
        settings.setSupportZoom(false)
        // webOS drew no scrollbars on a window: apps scroll in their frameworks' own scrollers.
        // Android's flashed on a page taller than its window - every Mojo dashboard, whose
        // body Mojo gives a 480 px minimum height in a 52 px window - on load and at a touch.
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (Bus.handlesPeople(appId)) {
                    Log.i(AppServer.TAG, "[$appId] ${m.messageLevel()} ${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()}")
                    return true
                }
                Log.i(AppServer.TAG, "[$appId] ${m.messageLevel()} ${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()} ${m.message()}")
                SysLog.console(appId, when (m.messageLevel()) {
                    android.webkit.ConsoleMessage.MessageLevel.WARNING -> "warning"
                    android.webkit.ConsoleMessage.MessageLevel.ERROR -> "crit"
                    else -> "notice"
                }, m.message(), m.sourceId(), m.lineNumber())
                return true
            }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val attrs = pendingAttributes.poll() ?: JSONObject()
                // A page that is closing opens nothing. Its window.open ran in the moment
                // between the page asking to close and Lunacy taking it down, and the window
                // would arrive after the page and its unload handlers had gone: never
                // navigated (its opener had gone), closed by nobody, and keeping its app
                // "running" so the shell never started it again. Android Notifications did
                // this when an app took its notification away and posted again at once
                // (BlueBubbles, 2026-12-13): a blank dashboard stuck in the bar, and no Android
                // notification shown after it.
                if (closing || destroyed) {
                    Log.i(AppServer.TAG, "[$appId] a window opened while the page closes: refused")
                    main.post { synchronized(popupLock) { popupSince = 0L; popupLock.notifyAll() } }
                    return false
                }
                val parentEmulated = if (WindowType.named(attrs.optString("window")) != WindowType.CHILD_CARD) null
                    else host.childCardEmulated(attrs.optString("parentidentifier"))
                // A window made on a MutableContextWrapper (a spun-out card's, shell/SpunOut.kt)
                // gets a wrapper of its own, so its own activity can become its base.
                val ctx = (context as? android.content.MutableContextWrapper)?.let { android.content.MutableContextWrapper(it.baseContext) } ?: context
                val child = AppWindow(ctx, appId, host, parentEmulated ?: emulated)
                child.attributes = attrs
                // Dashboards and popup alerts draw over Luna's dark frames: transparent pages.
                if (child.type == WindowType.DASHBOARD || child.type == WindowType.POPUP_ALERT) child.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                (resultMsg.obj as WebViewTransport).webView = child
                resultMsg.sendToTarget()
                // The transport is handled on this thread, in order: after it, the window is bound.
                main.post { synchronized(popupLock) { popupSince = 0L; popupLock.notifyAll() } }
                host.onWindowOpened(this@AppWindow, child)
                return true
            }
            override fun onCloseWindow(window: WebView) { host.onWindowClosed(this@AppWindow) }
            // navigator.geolocation in an app's own page: asked as the app, as its service calls are (LocationService).
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: android.webkit.GeolocationPermissions.Callback) {
                LocationService.current?.pageRequest("app", appId, origin, callback) ?: callback.invoke(origin, false, false)
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? =
                LocalNet.serve(req, profile.userAgent) ?: host.server.serve(req.url, ExifOrientation.isImageLoad(req), pre3Dashboards)
            // A window's page goes nowhere but its own: Palm's WebKit handled only file: URLs in
            // an app's page (WebPage::shouldHandleScheme) and handed every other navigation to
            // applicationManager/open as the app (WebAppManager::mimeHandoffUrl), so a link to
            // the web opened in the browser and the app stayed as it was. Lunacy's file: is the
            // app origins. SimpleChat's image links took over its card, which then closed.
            @Suppress("OverridingDeprecatedMember")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = handOff(url)
            @android.annotation.TargetApi(24)
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean =
                req.isForMainFrame && handOff(req.url.toString())
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                page++; net.reset(); sql.reset(); endCalls()
                // A new page: the old one's native web views go with it.
                if (hasBrowserViews) browserViews.destroyAll()
                plugins?.stopAll()
                pageReady = false; told = null; pageLoaded = false
            }
            override fun onPageFinished(view: WebView, url: String) {
                main.post { if (!destroyed) exactScale() }
                host.onPageLoaded(this@AppWindow)
                pageUp()
                // The window.open transport resets the background; apply transparency again.
                if (type == WindowType.DASHBOARD || type == WindowType.POPUP_ALERT) view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                // Guarded: a window.open transport finishes with no body, and an unguarded
                // read throws into the app's own console, where it looks like the app's fault.
                view.evaluateJavascript("(function(){var b=document.body;if(!b){return 'no body';}" +
                    "return window.innerWidth+'x'+window.innerHeight+' dpr '+window.devicePixelRatio" +
                    "+' bg html '+getComputedStyle(document.documentElement).backgroundColor" +
                    "+' body '+getComputedStyle(b).backgroundColor" +
                    "+' first '+(b.firstElementChild?b.firstElementChild.className+' '+getComputedStyle(b.firstElementChild).backgroundColor:'');})()") {
                    Log.i(AppServer.TAG, "[$appId] loaded $url viewport $it")
                }
            }
            // The page's renderer has gone: crashed, or ended by Android for memory. From
            // Android 8 every window shares the one renderer, and WebView takes Lunacy down
            // with it unless each window answers. A window answers by closing, as it would if
            // the app had closed it: the view can't draw or run script again. So the shell
            // stays up and the cards whose pages died go, as webOS took away the card of an
            // app that had died, rather than everything going at once.
            @android.annotation.TargetApi(26)
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Log.w(AppServer.TAG, "[$appId] renderer ${if (detail.didCrash()) "crashed" else "ended by Android"}; closing the window")
                main.post { if (!destroyed) host.onWindowClosed(this@AppWindow) }
                return true
            }
        }
        addJavascriptInterface(Native(), "LunacyNative")
    }

    /**
     * Whether [url] is not this window's to load, and so goes to applicationManager/open:
     * anything but the app origins and a page's own about:, data:, javascript: and blob: URLs.
     */
    private fun handOff(url: String): Boolean {
        val u = android.net.Uri.parse(url)
        val scheme = u.scheme?.lowercase() ?: return false
        if (scheme in IN_PAGE_SCHEMES) return false
        if ((scheme == "https" || scheme == "http") && u.host?.endsWith(AppServer.HOST_SUFFIX) == true) return false
        Log.i(AppServer.TAG, "[$appId] navigation to $url handed to applicationManager/open")
        openElsewhere(url)
        return true
    }

    /** [url] opened by the system as this app asked: applicationManager/open, in the app's name. */
    fun openElsewhere(url: String) {
        host.bus.call(appId, "palm://com.palm.applicationManager/open", JSONObject().put("target", url).toString()) {}
    }

    /** The browser views over the page see every touch, after it is dispatched (BrowserViews.touched). */
    /**
     * A WebView keeps key events for its page, so the views over it that have the focus get them
     * here: a page's dialog (Backspace), and a native browser view (a hardware keyboard, or adb,
     * typing into the page it shows - an account's sign-in page, the Web app's pages). The
     * on-screen keyboard reached a browser view all along, through its own input connection.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean = when (val f = focusedChild) {
        is PageDialog, is BrowserViews.Browser -> f.dispatchKeyEvent(event)
        else -> remote.handle(event) || super.dispatchKeyEvent(event)
    }

    /** A TV remote's D-pad and OK over the page's controls (RemoteKeys, assets/lunacy/remote.js). */
    private val remote by lazy { RemoteKeys(this) }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        // A touch on a webOS app's window: Lunacy's window may use the keyboard again, and
        // claims it before a field the touch focuses asks for it (ShellKeyboard). An Android
        // card's touches are its app's.
        if (e.actionMasked == MotionEvent.ACTION_DOWN && this !is AndroidTaskWindow) ShellKeyboard.take(context)
        val handled = super.dispatchTouchEvent(e)
        if (hasBrowserViews) browserViews.touched(e)
        return handled
    }

    /**
     * Closes the window as webOS did: the page's unload handlers run first (layout.js keeps
     * them, since newer engines won't run them as a WebView is destroyed), then it goes. A
     * dashboard tells its app it was swiped away from there (Enyo's onUserClose). A page that
     * doesn't answer within [UNLOAD_MS] is destroyed anyway.
     */
    override fun close() {
        if (destroyed) return
        closing = true
        var done = false
        val finish = { if (!done) { done = true; destroy() } }
        evaluateJavascript("try{${PageHooks.call(PageHooks.UNLOAD)}}catch(e){}") { finish() }
        main.postDelayed(finish, UNLOAD_MS)
    }

    override fun destroy() {
        // Once: a window closing (close) may be destroyed by another path meanwhile (its app
        // ending), and its SQL thread is gone after the first.
        if (destroyed) return
        destroyed = true
        if (hasBrowserViews) browserViews.destroyAll()
        plugins?.stopAll()
        net.reset()
        sql.close()
        endCalls()
        super.destroy()
    }

    /** Ends every open call, when the page goes away. */
    private fun endCalls() {
        val open = calls.values.toList()
        calls.clear()
        open.forEach { it.cancel() }
    }

    /** Starts the window's page (LifecycleWindow). */
    override fun load(url: String) = loadUrl(url)

    /** Calls a lifecycle hook the way LunaSysMgr did: a function on the page's Mojo object. */
    override fun callMojo(fn: String, argsJson: String) =
        evaluateJavascript(jsSafe("(function(){try{if(window.Mojo&&Mojo.$fn){Mojo.$fn($argsJson);}}catch(e){console.error('Mojo.$fn: '+e);}})()"), null)

    /**
     * Drops the page's input focus, the way webOS put its keyboard away. Dismissing the
     * virtual keyboard there didn't hide a view: IMEController::hideIME asked the web app to
     * removeInputFocus, WebKit blurred the focused node and the keyboard went with it. So an
     * app that watches its field's focus - and that is all Mojo gives it - hears about the
     * keyboard going down. Android's IME just hides, leaving the field focused, so the shell
     * has to do this part itself.
     */
    fun removeInputFocus() = evaluateJavascript(
        "(function(){try{${PageHooks.call(PageHooks.REMOVE_INPUT_FOCUS)};}catch(e){console.error('removeInputFocus: '+e);}})()", null)

    /**
     * Relaunches the app as LunaSysMgr did: launchParams become params (JSON, or "" for none),
     * then Mojo.relaunch() runs. done gets whether the app handled it; if not, the shell
     * brings the app's first card forward.
     */
    /**
     * A relaunch goes to the app's page once it has loaded. One that comes while the page is
     * still loading waits for it: run then, it found no framework to take it, and wrote its
     * params over the ones the page was started with. That lost the launch of an app that was
     * still starting headless at boot (Calendar, Clock, Email, launched from Android as Lunacy
     * started: no card, 0.9.0's sweep). The page then hears it as a running app does.
     */
    override fun relaunch(params: String, done: (Boolean) -> Unit) {
        if (!pageLoaded) {
            Log.i(AppServer.TAG, "[$appId] relaunch waits for the page to load")
            waitingRelaunches += params to done
            return
        }
        evaluateJavascript(
            "(function(){try{return window.${PageHooks.RELAUNCH}?${PageHooks.RELAUNCH}(${jsString(params)}):false}catch(e){console.error('relaunch: '+e);return false}})()"
        ) { done(it == "true") }
    }

    /** The page has loaded (or said it is ready, or drawn), so a relaunch can reach it. */
    private var pageLoaded = false
    private val waitingRelaunches = ArrayList<Pair<String, (Boolean) -> Unit>>()

    private fun pageUp() {
        if (pageLoaded) return
        pageLoaded = true
        val waiting = waitingRelaunches.toList()
        waitingRelaunches.clear()
        waiting.forEach { (params, done) -> relaunch(params, done) }
    }

    /**
     * Focus, as LunaSysMgr gave it: PalmSystem.isActivated, which Enyo reads to find the active
     * window (for the app menu, among others), then Mojo.stageActivated or stageDeactivated.
     */
    open fun setStageActive(active: Boolean) {
        this.active = active
        if (pageReady) deliverActive()
    }

    /**
     * A dashboard's focus, as LunaSysMgr sent it (DashboardWindowContainer): told when it is
     * added - activated if the drop-down is open, deactivated if not - and again each time the
     * drop-down opens or closes, whether or not that changes anything. Apps fill a dashboard in
     * from those events: Apollo's showed only its placeholder until one came. Measured on the
     * reference TouchPad with the window probe (2026-10-09): a new dashboard hears
     * windowDeactivated as soon as it is sized.
     */
    fun sendFocus(active: Boolean) {
        this.active = active
        told = null
        if (pageReady) deliverActive() else focusPending = true
    }
    private var focusPending = false

    /** Whether the shell has this window's card focused. */
    private var active = false
    /** What the page was last told, so that it hears each change once, as it did on webOS. */
    private var told: Boolean? = null
    /**
     * Whether the page can be told: it has called stageReady or drawn a frame. A card is
     * maximized before its page exists, and on a TouchPad the activation comes after
     * stageReady ("APP READY", then "Sending stage activation" in LunaSysMgr's log) - so an
     * app launched straight into a maximized card still hears windowActivated.
     */
    private var pageReady = false

    private fun deliverActive() {
        if (told == active) return
        told = active
        evaluateJavascript("if(window.PalmSystem){PalmSystem.isActivated=$active}", null)
        callMojo(if (active) "stageActivated" else "stageDeactivated")
        // A dashboard's focus is the drop-down's, not the app's card's.
        if (type != WindowType.DASHBOARD) host.stageFocused(this, active)
    }

    private fun onPageReady() {
        pageUp()
        if (pageReady) return
        pageReady = true
        // Until now it believed itself inactive, which is how a page starts.
        if (active || focusPending) deliverActive() else told = false
        focusPending = false
    }

    /**
     * The screen turned. LunaSysMgr kept PalmSystem.screenOrientation current and called
     * Mojo.screenOrientationChanged; Enyo 1 reads the property when the page's own resize
     * event arrives (enyo.sendOrientationChange), so it is set first.
     */
    fun setScreenOrientation(orientation: String) {
        evaluateJavascript("if(window.PalmSystem){PalmSystem.screenOrientation=${JSONObject.quote(orientation)}}", null)
        callMojo("screenOrientationChanged", JSONObject.quote(orientation))
    }

    /** The webOS back gesture: an ESC key event, which Enyo and Mojo turn into "back". */
    open fun sendBack() = sendBack {}

    /**
     * The back gesture, and then whether the app used it: Mojo stops the key when it pops a
     * scene or closes a dialog (StageController.handleCommand), and Enyo's "back" carries the
     * key's preventDefault, which a Pane with somewhere to go back to calls. Neither stops it
     * at an app's first scene with nothing open.
     */
    open fun sendBack(used: (Boolean) -> Unit) = evaluateJavascript(
        "(function(){var u=false;function k(t){var e=document.createEvent('Events');e.initEvent(t,true,true);e.keyCode=27;e.which=27;(document.activeElement||document).dispatchEvent(e);if(e.defaultPrevented)u=true;}k('keydown');k('keyup');return u;})()") { used(it == "true") }

    /**
     * The shell's scale has changed under the page (a foldable folded or opened, and the shell
     * rebuilt for the other layout; ShellActivity.reshell): the compat layer writes the
     * viewport again from [Native.cardSize], as it does on a resize - a card whose size in
     * device px didn't change gets no resize of its own to do it. A page that names its own
     * scale (Palm's Clock: initial-scale=1.0) is shown at the scale the engine was given when
     * it loaded (setInitialScale above), which a loaded page doesn't take again, so it is
     * zoomed there.
     */
    fun rescale() {
        val target = pageScale
        setInitialScale(Math.round(target * 100))
        evaluateJavascript("try{${PageHooks.call(PageHooks.VIEWPORT)}}catch(e){}") {
            if (destroyed) return@evaluateJavascript
            @Suppress("DEPRECATION") val now = scale
            if (now > 0f && Math.abs(target / now - 1f) > 0.005f) zoomBy((target / now).coerceIn(0.02f, 50f))
            else exactScale()
        }
    }

    /**
     * The page exactly over its window. The engine takes its starting scale as a whole
     * percent (setInitialScale), and a page that names its own scale is shown at that: 131 %
     * for the 131.25 % a 640 px page needs on an 840 px card, which left the page 2 px short
     * of the card's right edge and 4 px short of its bottom, the view's white showing there
     * (Clock on the Fold3's cover screen, codepoet 2026-11-19). So once a page has loaded it
     * is zoomed the rest of the way. A page whose viewport Lunacy wrote is there already.
     */
    private fun exactScale() {
        if (width <= 0) return
        fun zoomTo(target: Float) {
            @Suppress("DEPRECATION") val now = scale
            if (now <= 0f || target <= 0f || Math.abs(target / now - 1f) <= 0.0005f) return
            // The engine zooms about the middle of the view, which leaves the page a px or two
            // off its corner: it is put back where it was.
            val x = scrollX; val y = scrollY
            zoomBy((target / now).coerceIn(0.02f, 50f))
            for (ms in longArrayOf(0, 60, 300)) main.postDelayed({ if (!destroyed && (scrollX != x || scrollY != y)) scrollTo(x, y) }, ms)
        }
        // A window held at a size of its own may be fitted by its height.
        if (designSize != null) { zoomTo(pageScale); return }
        evaluateJavascript("window.innerWidth+'x'+window.innerHeight") { v ->
            val laidOut = v?.trim('"')?.split('x')?.map { it.toFloatOrNull() ?: 0f } ?: return@evaluateJavascript
            if (destroyed || laidOut.size != 2) return@evaluateJavascript
            // The page's size is in whole px and the card's needn't be a whole number of them
            // (1688 px laid out for a card of 1688.38): the scale that covers the card both
            // ways, and a hair more so that no edge is left to rounding. Only the last few
            // parts in a thousand: anything more is the page's own layout.
            val near = { x: Float -> Math.abs(x / pageScale - 1f) < 0.01f }
            val across = if (laidOut[0] > 0f) width / laidOut[0] else 0f
            val down = if (laidOut[1] > 0f) height / laidOut[1] else 0f
            if (near(across)) zoomTo(maxOf(across, if (near(down)) down else 0f) * 1.00002f)
        }
    }

    /**
     * The page size this window is held at, in TouchPad px, or null for its own size. Set for
     * Exhibition's windows, which the shell lays out at this shape and scales to fit
     * (ShellActivity.layDockWindow).
     */
    var designSize: android.util.Size? = null

    /** Device px per CSS px in this window's page: the shell's scale, less the phone's app scale. */
    val pageScale: Float get() = host.pixelScale * fit(width, height)

    /**
     * The fixed-viewport fallback (Docs/phone.md, "Fixed viewport"): an app with it on has
     * its page laid out so that the card's shorter side is [WindowHost.fixedViewportWidth]
     * px, and shown scaled down to the card, so a TouchPad app has the room it was written
     * for whichever way the phone is held. 1 where the card is at least that size already (a
     * tablet), or for an app without it. The factor the CSS px are shown at, relative to a
     * TouchPad px: a 360 x 616 card, 640 px layout -> 0.5625; the same phone in landscape, a
     * 640 x 332 card -> 0.519, a 1233 x 640 page.
     */
    private fun fit(widthPx: Int, heightPx: Int): Float {
        // A window held at a size of its own (Exhibition's): its page is that size, whatever
        // the shell's scale, shown at the size the window is laid out at.
        designSize?.let { d -> if (widthPx > 0 && heightPx > 0) return minOf(widthPx / host.pixelScale / d.width, heightPx / host.pixelScale / d.height) }
        val layoutWidth = host.fixedViewportWidth(appId)
        val side = if (heightPx > 0) minOf(widthPx, heightPx) else widthPx
        if (layoutWidth <= 0 || side <= 0) return 1f
        return minOf(1f, side / host.pixelScale / layoutWidth)
    }

    private companion object {
        /** How long a closing page has to run its unload handlers (close). */
        const val UNLOAD_MS = 1000L
        /** URLs a page loads in itself, which never leave it. */
        val IN_PAGE_SCHEMES = setOf("about", "data", "javascript", "blob")
        /** How long an open holds the next one when no window comes of it. */
        const val POPUP_WAIT_MS = 1000L
        /** Plausible process ids, in the range webOS apps started at. */
        val nextPid = java.util.concurrent.atomic.AtomicInteger(1183)
        val FOUR = setOf("up", "down", "left", "right")
    }

    inner class Native {
        @JavascriptInterface fun deviceInfo(): String = host.deviceInfo(emulated)

        /** Async bus call: queue it, answer later through evaluateJavascript. */
        @JavascriptInterface
        /** Whether the call stays open, so the page's bridge keeps its token ([Bus.staysOpen]). */
        fun call(token: Int, url: String, params: String): Boolean {
            main.post {
                // The page numbers its calls from 1, and a new page starts over: a reply that
                // arrives after the page changed is the old page's, and stays with it.
                val from = page
                val call = host.bus.call(appId, url, params) { reply ->
                    main.post { if (!destroyed && from == page) evaluateJavascript("${PageHooks.REPLY}($token, ${jsString(reply)})", null) }
                }
                if (call.subscribe && !call.cancelled) calls[token] = call
            }
            return Bus.staysOpen(url, params)
        }

        /** PalmServiceBridge.cancel: ends a subscription. */
        @JavascriptInterface
        fun cancel(token: Int) {
            main.post { calls.remove(token)?.cancel() }
        }

        @JavascriptInterface
        fun stageReady() { main.post { stageReady = true; host.onStageReady(this@AppWindow); onPageReady() } }

        /** The compat layer, once the page has actually produced a frame. */
        @JavascriptInterface fun pageDrawn() { main.post { drawnOnce = true; host.onPageDrawn(this@AppWindow); onPageReady() } }

        /** The network shim (assets/lunacy/net.js): cross-origin XHRs, sent natively. */
        @JavascriptInterface fun netSend(id: Int, request: String) = net.send(id, request)
        @JavascriptInterface fun netResult(id: Int): String = net.result(id)
        /** A synchronous XHR: blocks this page's script until the answer is in, as on webOS. */
        @JavascriptInterface fun netSendSync(request: String): String = net.sendSync(request)
        @JavascriptInterface fun netAbort(id: Int) = net.abort(id)

        /**
         * The WebSQL polyfill (assets/lunacy/websql.js): openDatabase, then its transactions.
         * [host] is the page's own word for its origin, and isn't used: the app's id says it.
         */
        @JavascriptInterface fun sqlOpen(name: String, version: String, host: String, creationCallback: Boolean): String = sql.open(name, version, creationCallback)
        @JavascriptInterface fun sqlRequest(id: Int, request: String) = sql.request(id, request)
        @JavascriptInterface fun sqlResult(id: Int): String = sql.result(id)

        @JavascriptInterface fun screenOrientation(): String = host.screenOrientation()
        /**
         * This card's own size in TouchPad px, which is the number the page's viewport has to
         * be told so that one CSS pixel is one TouchPad pixel, and `scale`, the device pixels
         * in each (setInitialScale above). The window's own size once it has been laid out;
         * the display's until then, which screenSize already gives in TouchPad px.
         */
        @JavascriptInterface
        fun cardSize(): String {
            val w = this@AppWindow.width
            val h = this@AppWindow.height
            val laid = w > 0 && h > 0
            val dm = context.resources.displayMetrics
            val f = if (laid) fit(w, h) else fit(dm.widthPixels, dm.heightPixels)
            val s = host.pixelScale * f
            // `cover`: how much more than `scale` it takes for a page of that many whole px to
            // reach the card's edges, where the card isn't a whole number of them.
            val size = if (laid) JSONObject().put("width", Math.round(w / s)).put("height", Math.round(h / s))
                .put("cover", maxOf(1f, w / (Math.round(w / s) * s), h / (Math.round(h / s) * s)).toDouble())
                else JSONObject(host.screenSize(emulated)).let { JSONObject().put("width", Math.round(it.getInt("width") / f)).put("height", Math.round(it.getInt("height") / f)) }
            return size.put("scale", s.toDouble()).toString()
        }
        /**
         * A card fixed at one of the four reports that one, as the reference TouchPad did: asked
         * for "up", its card turned to portrait and read "up" where a free card held the same
         * way reads "right".
         */
        @JavascriptInterface fun windowOrientation(): String =
            fixedOrientation?.takeIf { !emulated && it in FOUR } ?: host.windowOrientation(emulated)
        /** PalmSystem.windowOrientation = o, or setWindowOrientation(o). */
        @JavascriptInterface
        fun requestOrientation(o: String) {
            val v = o.lowercase().takeIf { it in FOUR || it == "landscape" || it == "portrait" }
            main.post { if (fixedOrientation != v) { fixedOrientation = v; host.orientationRequested(this@AppWindow) } }
        }
        @JavascriptInterface fun screenSize(): String = host.screenSize(emulated)
        /** PalmSystem's locale fields and clock format, from Android's own settings. */
        @JavascriptInterface fun localeInfo(): String = host.localeInfo()
        /** The process id in PalmSystem.identifier: one per window, as a device gave. */
        @JavascriptInterface fun processId(): Int = pid
        @JavascriptInterface fun activityId(): Int = host.activityId(this@AppWindow)
        @JavascriptInterface fun mediaBase(): String = host.mediaBase()
        /** Whether http:// images and media go through LocalNet (compat.js, "Local network"). */
        @JavascriptInterface fun localNetworkBlocked(): Boolean = LocalNet.blocked
        /** The WebView's Chromium major version, for the compat layer's engine-bound fixes; -1 if unknown. */
        @JavascriptInterface fun engineMajor(): Int = Engine.major
        @JavascriptInterface fun activate() { main.post { host.activate(this@AppWindow) } }
        @JavascriptInterface fun keyboard(show: Boolean) { main.post { host.keyboard(this@AppWindow, show) } }
        @JavascriptInterface fun keyboardResizes(resize: Boolean) { keyboardResizes = resize }
        @JavascriptInterface
        fun blockScreenTimeout(block: Boolean) { main.post { host.blockScreenTimeout(this@AppWindow, block) } }
        @JavascriptInterface fun cancelCrossAppScene() { main.post { host.cancelCrossAppScene(this@AppWindow) } }
        @JavascriptInterface
        fun fullScreen(on: Boolean) { main.post { if (fullScreen != on) { fullScreen = on; host.fullScreen(this@AppWindow) } } }
        @JavascriptInterface fun statusBarColor(rgb: Int) { statusBarColor = rgb and 0xFFFFFF }

        /** The page set a cookie (layout.js): it goes to disk shortly, as a device's did at once. */
        @JavascriptInterface fun cookieWritten() { main.post { CookieFlush.soon() } }

        // enyo.WebView's native views (BrowserViews).
        @JavascriptInterface fun webViewCreate(identifier: String): Int { hasBrowserViews = true; return browserViews.create(identifier) }
        @JavascriptInterface fun webViewCall(id: Int, method: String, args: String) = browserViews.call(id, method, args)
        @JavascriptInterface fun webViewPlace(id: Int, place: String) = browserViews.place(id, place)
        @JavascriptInterface fun webViewCovered(id: Int, generation: Int) = browserViews.covered(id, generation)
        @JavascriptInterface fun webViewDestroy(id: Int) = browserViews.destroy(id)

        // Hybrid plugins (HybridPlugins, and "Plugins" in bridge.js).
        @JavascriptInterface fun pluginStart(exe: String): Int = plugins()?.start(exe) ?: -1
        /** Synchronous, as a plugin's methods were: the page's script waits for the answer. */
        @JavascriptInterface fun pluginCall(id: Int, method: String, args: String): String =
            plugins()?.call(id, method, args) ?: "{\"exception\":\"plugin not connected\"}"
        @JavascriptInterface fun pluginStop(id: Int) { plugins?.stop(id) }

        @JavascriptInterface fun log(msg: String) { Log.i(AppServer.TAG, "[$appId] palm $msg") }

        /**
         * Called by the page's window.open wrapper just before the native open. The page waits
         * here (a bridge call blocks its script) until the last window it opened is bound to its
         * view: WebView holds one new window at a time and drops another that reaches it first
         * ("Blocking popup window creation as an outstanding popup window is still pending").
         * Email lost its mail card that way, opened while its login-error dashboard was being
         * bound. An open that never makes a window (a name already open) stops holding the next
         * one after [POPUP_WAIT_MS].
         */
        @JavascriptInterface
        fun nextWindow(attributesJson: String) {
            synchronized(popupLock) {
                val until = popupSince + POPUP_WAIT_MS
                while (popupSince != 0L) {
                    val left = until - android.os.SystemClock.uptimeMillis()
                    if (left <= 0) break
                    popupLock.wait(left)
                }
                popupSince = android.os.SystemClock.uptimeMillis()
            }
            pendingAttributes.add(try { JSONObject(attributesJson) } catch (e: Exception) { JSONObject() })
        }

        @JavascriptInterface
        fun addBanner(message: String, params: String, icon: String, soundClass: String, soundFile: String, duration: Int): Int =
            host.addBanner(this@AppWindow, message, params, icon, soundClass, soundFile, duration)
        @JavascriptInterface fun paste() { main.post { host.paste(this@AppWindow) } }
        /** Whether Android's clipboard has text: the hold popup offers Paste only then. */
        @JavascriptInterface
        fun clipboardHasText(): Boolean = runCatching {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).let {
                it.hasPrimaryClip() && (it.primaryClipDescription?.let { d -> d.hasMimeType("text/*") } ?: false)
            }
        }.getOrDefault(false)
        /** A page's copy or cut, which this engine won't put on the clipboard itself. */
        @JavascriptInterface
        fun setClipboard(text: String) {
            main.post {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText(appId, text))
            }
        }
        @JavascriptInterface fun copiedToClipboard() { main.post { host.copiedToClipboard(this@AppWindow) } }
        @JavascriptInterface
        fun playSound(soundClass: String, soundFile: String, duration: Int) {
            main.post { host.playSound(this@AppWindow, soundClass, soundFile, duration) }
        }
        @JavascriptInterface fun removeBanner(id: Int) { main.post { host.removeBanner(this@AppWindow, id) } }
        @JavascriptInterface fun clearBanners() { main.post { host.clearBanners(this@AppWindow) } }
    }
}
