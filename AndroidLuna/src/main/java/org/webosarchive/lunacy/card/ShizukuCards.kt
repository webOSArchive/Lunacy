package org.webosarchive.lunacy.card

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider

/**
 * CardShell (AndroidTaskWindow) through Shizuku-Next (github.com/rushiranpise/Shizuku-Next):
 * a fork of Shizuku (github.com/RikkaApps/Shizuku), the same package and API, that works on
 * Android 17 and starts by itself after a restart, rooted or not. Shizuku runs CardShell as
 * the shell user, or as root where it was started with root.
 *
 * With Android cards on, Lunacy binds the service whenever Shizuku is running and has allowed
 * it. Shizuku's own dialog asks the owner that, from First Use's page
 * (LunacyService.setUpAndroidCards); until then an Android app opens as it always has
 * (LifecyclePlatform.cardApp). Refusing Lunacy in Shizuku-Next later force-stops Lunacy.
 */
@SuppressLint("StaticFieldLeak") // [app] is the application's Context
object ShizukuCards {
    /** Shizuku's package, and Shizuku-Next's: its versionName ends "-next". */
    const val PACKAGE = "moe.shizuku.privileged.api"
    /** Where Shizuku-Next is had: its latest release's page, which has the APK. */
    const val RELEASES = "https://github.com/rushiranpise/Shizuku-Next/releases/latest"
    /** Shizuku-Next's own extra to its main screen: start now, as its Start button does. */
    private const val EXTRA_START = "start_service_via_wadb"
    /** How long after [start] Shizuku's binder may take to come ([starting]). */
    private const val SETTLE_MS = 5000L
    private const val REQUEST = 7301
    private const val REBIND_MS = 2000L
    /** As long as Shizuku gives a user service to start. */
    private const val CONNECT_MS = 30_000L
    /** Binds that never connect before Lunacy stops asking, until Shizuku starts again. */
    private const val TRIES = 3
    private val main = Handler(Looper.getMainLooper())
    /** What CardShell does with the server's uid: a public, trusted display, an app launched onto it, its touches. */
    private val NEEDS = listOf(
        "android.permission.CAPTURE_VIDEO_OUTPUT", "android.permission.ADD_TRUSTED_DISPLAY",
        "android.permission.INTERNAL_SYSTEM_WINDOW", "android.permission.INJECT_EVENTS",
    )
    private var listening = false
    private var bound = false
    private var tries = 0
    private var args: Shizuku.UserServiceArgs? = null
    /** The application's Context, which lives as long as the process, for Shizuku's callbacks. */
    private var app: Context? = null
    private var since = 0L

    /** Why the card shell isn't there though Shizuku allows Lunacy, for First Use's page; null if nothing is wrong. */
    @Volatile var trouble: String? = null
        private set

    /** The installed Shizuku's versionName, or null if there is none. */
    fun installed(context: Context): String? =
        runCatching { context.packageManager.getPackageInfo(PACKAGE, 0).versionName.orEmpty() }.getOrNull()

    /**
     * Shizuku-Next, asked to start, which is how the owner starts it: with root, or once paired,
     * that starts it; without root its own screen leads the way through wireless debugging and
     * pairing. Asked to start, it replaces a server already running, so not in the first moments
     * after [start], when Shizuku's binder may not have come yet and a running server looks
     * stopped from here.
     */
    fun starting(context: Context): Intent? = context.packageManager.getLaunchIntentForPackage(PACKAGE)?.apply {
        if (android.os.SystemClock.elapsedRealtime() - since > SETTLE_MS) putExtra(EXTRA_START, true)
    }

    /** Whether Shizuku's server is running: its binder has come (ShizukuCardsProvider). */
    fun running(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    /** Whether Shizuku has allowed Lunacy. */
    fun allowed(): Boolean = running() && runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Whether the owner refused Lunacy for good in Shizuku's dialog: only Shizuku's own app can allow it now. */
    fun refused(): Boolean = running() && runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)

    /** Shizuku's own dialog, asking the owner to allow Lunacy; the answer binds the card shell ([onResult]). */
    fun ask(): Boolean = runCatching { Shizuku.requestPermission(REQUEST) }.isSuccess

    /**
     * Android cards are on: reach CardShell through Shizuku whenever it runs and allows it.
     * Asked again (by the owner, through AndroidCards.set), it tries afresh. Main thread.
     */
    fun start(context: Context) {
        tries = 0
        val app = context.applicationContext
        this.app = app
        if (since == 0L) since = android.os.SystemClock.elapsedRealtime()
        if (args == null) {
            args = Shizuku.UserServiceArgs(ComponentName(app.packageName, CardShell::class.java.name))
                .daemon(false)
                .processNameSuffix("cardshell")
                // A new install gets a new service process: Shizuku keeps one with the same version.
                .version((app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime / 1000).toInt())
        }
        if (listening) { connect(); return }
        listening = true
        Shizuku.addRequestPermissionResultListener(onResult)
        Shizuku.addBinderDeadListener(onDead)
        // Sticky: called at once if Shizuku is already there, and again whenever it starts.
        Shizuku.addBinderReceivedListenerSticky(onBinder)
    }

    /** Android cards are off: Shizuku's service goes, and the cards' displays with it. */
    fun stop() {
        if (!listening) return
        listening = false
        main.removeCallbacks(notConnected)
        main.removeCallbacks(reconnect)
        Shizuku.removeBinderReceivedListener(onBinder)
        Shizuku.removeBinderDeadListener(onDead)
        Shizuku.removeRequestPermissionResultListener(onResult)
        val a = args
        if (bound && a != null) runCatching { Shizuku.unbindUserService(a, connection, true) }
        bound = false
    }

    private val onBinder = Shizuku.OnBinderReceivedListener { tries = 0; connect() }
    private val onDead = Shizuku.OnBinderDeadListener {
        bound = false
        main.removeCallbacks(notConnected)
        Log.i(AndroidCards.TAG, "Shizuku stopped")
    }
    private val onResult = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code != REQUEST) return@OnRequestPermissionResultListener
        if (result == PackageManager.PERMISSION_GRANTED) { tries = 0; connect(); return@OnRequestPermissionResultListener }
        // The owner said no in Shizuku's dialog: as wanting them no longer, so the choice on
        // First Use's page shows it. Not from within Shizuku's own call.
        Log.i(AndroidCards.TAG, "Shizuku: Lunacy wasn't allowed")
        main.post { app?.let { AndroidCards.set(it, false) } }
    }
    private val reconnect = Runnable { connect() }

    /** Shizuku's calls throw when its server dies under them; Lunacy carries on without cards. */
    private fun connect() {
        val a = args ?: return
        if (!listening || bound || !running()) return
        try {
            if (Shizuku.isPreV11()) { fail("This Shizuku is too old to run Lunacy's card helper."); return }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) { Log.i(AndroidCards.TAG, "Shizuku hasn't allowed Lunacy yet"); return }
            // What the server's uid may do varies (Shizuku's own advice): the shell user holds
            // all of these from Android 14, root everything; anything else can't.
            val missing = NEEDS.filter { Shizuku.checkRemotePermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) { fail("Shizuku-Next is running as a user that can't make the cards' displays (uid ${Shizuku.getUid()}).", "lacks $missing"); return }
            if (tries >= TRIES) { fail("Lunacy's card helper didn't start in Shizuku-Next."); return }
            trouble = null
            Log.i(AndroidCards.TAG, "Shizuku: starting the card shell (Shizuku as uid ${Shizuku.getUid()})")
            bound = true
            Shizuku.bindUserService(a, connection)
            main.removeCallbacks(notConnected)
            main.postDelayed(notConnected, CONNECT_MS)
        } catch (e: RuntimeException) {
            bound = false
            Log.w(AndroidCards.TAG, "Shizuku: $e")
        }
    }

    /** Said on First Use's page ([trouble]), and logged with [detail]. */
    private fun fail(why: String, detail: String = "") {
        trouble = why
        Log.w(AndroidCards.TAG, "Shizuku: $why $detail")
    }

    /** A service Shizuku never connected (one that died starting, say) is let go and asked for again, a few times. */
    private val notConnected: Runnable = Runnable {
        val a = args
        if (!bound || a == null) return@Runnable
        tries++
        Log.w(AndroidCards.TAG, "Shizuku: the card shell didn't start (try $tries of $TRIES)")
        runCatching { Shizuku.unbindUserService(a, connection, true) }
        bound = false
        connect()
    }

    private val connection: ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            main.removeCallbacks(notConnected)
            if (service != null && service.pingBinder()) {
                tries = 0; trouble = null
                CardShellLink.use(service)
                return
            }
            // Gone already: asked for again, as when it dies.
            bound = false
            main.removeCallbacks(reconnect)
            main.postDelayed(reconnect, REBIND_MS)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            main.removeCallbacks(notConnected)
            bound = false
            CardShellLink.use(null)
            // The service died with Shizuku still up: Shizuku starts it again. Not at once, so
            // one that dies on starting doesn't spin.
            main.removeCallbacks(reconnect)
            main.postDelayed(reconnect, REBIND_MS)
        }
    }
}

/**
 * Where Shizuku hands Lunacy its binder, as Shizuku's API asks (AndroidManifest.xml), and only
 * that, and only from Shizuku. ShizukuProvider also hands the binder to any process of
 * Lunacy's uid that asks (its getBinder, for apps of more than one process), and takes one
 * from any (its sendBinder, which a stand-in server could use while Shizuku is down); webOS
 * apps' package scripts and PDK binaries run as Lunacy's uid. Shizuku's server, as the shell
 * user, root or the system, never does, and Lunacy uses Shizuku in its own process alone.
 *
 * Enabled only while a Shizuku is installed or Android cards are on (AndroidCards.provide). Even then it doesn't look for
 * Sui, Shizuku's root module, as ShizukuProvider would on every start: Android cards are
 * Shizuku-Next's alone.
 */
class ShizukuCardsProvider : ShizukuProvider() {
    // Before onCreate, which is where ShizukuProvider would start Sui.
    companion object { init { disableAutomaticSuiInitialization() } }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? =
        if (method == ShizukuProvider.METHOD_GET_BINDER || Binder.getCallingUid() == Process.myUid()) null
        else super.call(method, arg, extras)
}
