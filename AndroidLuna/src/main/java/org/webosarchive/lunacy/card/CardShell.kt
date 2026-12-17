package org.webosarchive.lunacy.card

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.AttributionSource
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Matrix
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceControl
import org.webosarchive.lunacy.shell.CardActivity
import rikka.shizuku.ShizukuApiConstants

/**
 * The part of the Android cards (AndroidTaskWindow) that runs as the shell user (or root):
 * Shizuku's user service (ShizukuCards), which Shizuku starts in a process of its own from
 * Lunacy's APK, with a Context for Lunacy's package, and whose binder it hands to Lunacy. Only
 * Lunacy's uid, which that Context names, is answered. Shizuku ends it when Lunacy's process
 * goes, and the cards' displays go with it.
 *
 * It does for each card what Lunacy may not: makes the card's display a *public* one (which
 * needs CAPTURE_VIDEO_OUTPUT), drawn into the Surface Lunacy hands it; mirrors the display's
 * windows for the card to show (MIRROR, READ_FRAME_BUFFER), and cuts and turns them as the
 * card is cut and turned (SHAPE); launches the app onto it; and
 * injects the card's touches into it (INJECT_EVENTS). A display Lunacy made itself
 * would be private, and SystemUI can't see a private display: Motorola's crashed on the first
 * task opened there (FluidResizeTaskPositioner, Android 15).
 *
 * The focus stays with Lunacy's display, so Android's Back key is still the shell's
 * (ShellChrome.backPressed), except while the app has the keyboard: Android gives the keyboard only to the top
 * focused display. A touch on the card makes its display the top focused one, as a touch on
 * any display does; Lunacy takes the focus back when the keyboard isn't wanted (FOCUS_SHELL).
 *
 * An app that comes up over Lunacy on Android's own display - from Android's notification
 * shade, a notification's intent, another app - and that Lunacy didn't send there itself is
 * Lunacy's to put in a card (TASKS): it makes the card, and the app's task moves there (MOVE).
 *
 * Its hidden calls, and the shell user's permissions they need, are the same in AOSP's
 * android-14.0.0_r1, 15.0.0_r1, 16.0.0_r1 and 17.0.0_r1; it ran on 15. The mirror's
 * (MIRROR, SHAPE: mirrorDisplay, Builder.setContainerLayer and setEffectLayer,
 * Transaction.setMatrix, setCornerRadius, setColor, and setFrameTimeline from 15 or the hidden
 * setFrameTimelineVsync before) ran on 15; without the first four the card isn't mirrored, and
 * Android opens the app.
 */
@TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "WrongConstant")
class CardShell(context: Context) : Binder() {
    private val lunacyUid = context.applicationInfo.uid
    private val lunacyPackage = context.packageName
    private val dm = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
        .apply { isAccessible = true }.newInstance(asShell(context))
    private val input = context.getSystemService(Context.INPUT_SERVICE) as InputManager
    /** Each card's display and the Surface it draws into (this process's copy, ours to release). */
    private val displays = HashMap<Int, Pair<VirtualDisplay, Surface?>>()
    /** Each card's display's mirror (MIRROR): this process's copies, released with the display. */
    private val mirrors = HashMap<Int, Mirror>()
    /**
     * Held while a mirror is made, so a display has one. Not while one is let go of: a mirror
     * is published, and written into its reply, under [displays], which RELEASE takes it out
     * under, so a one-way RELEASE (and every call queued behind it) doesn't wait on Android
     * making another display's mirror. Taken before [displays].
     */
    private val mirroring = Any()

    /**
     * A display's mirror: [inner], the display's windows, which this process cuts and turns
     * (SHAPE), in [outer], which Lunacy is handed and puts where the card is, at the card's
     * scale. Only a caller with ACCESS_SURFACE_FLINGER (or ROTATE_SURFACE_FLINGER), as the
     * shell user has, may turn a layer by other than a quarter turn: SurfaceFlinger drops
     * Lunacy's own (layer_state_t::sanitize). And the round corners must turn with the windows.
     * Under [inner], [backdrop]: black, shaped as it is, so what the app leaves see-through is
     * black, as the card's picture of the display was (null where this Android can't make one).
     */
    private class Mirror(val display: Int, val outer: SurfaceControl, val inner: SurfaceControl, val backdrop: SurfaceControl?) {
        /** The card's size in the display's pixels, as Lunacy has it: what is shown, and the centre it turns about. 0 until Lunacy says. */
        var w = 0
        var h = 0
        /** Degrees, clockwise, about the centre. */
        var turn = 0f
        /** The card's round corners, in the display's pixels. */
        var radius = 0f
        fun release() { outer.release(); inner.release(); backdrop?.release() }
    }
    /** Each card's display with its app started, and the card to tell when the app has gone from it ([watch]). */
    private val started = HashMap<Int, IBinder>()
    private val watcher = Handler(HandlerThread("card-watch").apply { start() }.looper)
    /** Displays found empty once ([look]): one more look, as an app handing over to its next screen can leave a moment between. */
    private val emptyOnce = HashSet<Int>()
    /** Lunacy's, told what Android's tasks did that is Lunacy's to answer ([lookAtTasks]). */
    @Volatile private var lunacy: IBinder? = null
    /** The task last on top of Android's own display, and the display last focused, each looked at once ([lookAtTasks]); the watcher's thread. */
    private var lastOutside = -1
    private var lastFocused = -1

    init {
        log("serving as uid ${Process.myUid()}, for uid $lunacyUid")
    }

    /**
     * Every card's display gone, and its app's tasks with it. A display released as a card
     * closes takes its tasks (DESTROY_CONTENT_ON_REMOVAL), but released as this service ends,
     * the window manager kept the display and the task in it, with no way back to either
     * (Fold3, Android 15, 2026-12-17: one for each card open as Android cards were turned off);
     * so the tasks go first, as RELEASE would have taken them.
     */
    private fun releaseAll() {
        val (all, mirrored) = synchronized(displays) {
            started.clear()
            (displays.toMap() to mirrors.values.toList()).also { displays.clear(); mirrors.clear() }
        }
        for (id in all.keys) removeTasks(id)
        all.values.forEach { (vd, s) -> runCatching { vd.release() }; s?.release() }
        mirrored.forEach { it.release() }
    }

    /** The root tasks on [display] removed (removeTask), as `am stack remove` does. */
    private fun removeTasks(display: Int) {
        val taskId = runCatching { Class.forName("android.app.TaskInfo").getField("taskId") }.getOrNull() ?: return
        for (t in tasks(display).orEmpty()) runCatching {
            val id = taskId.getInt(t)
            atm().let { it.javaClass.getMethod("removeTask", Int::class.javaPrimitiveType).invoke(it, id) }
        }.onFailure { log("can't remove a task on display $display: ${it.cause ?: it}") }
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        // Shizuku's unbindUserService(..., remove = true), and Lunacy's process gone: the
        // cards' displays go with the service.
        if (code == ShizukuApiConstants.USER_SERVICE_TRANSACTION_destroy) {
            releaseAll()
            // A moment for the window manager to take the displays down before the process goes.
            SystemClock.sleep(EXIT_GRACE_MS)
            System.exit(0)
        }
        if (code !in CREATE..SHAPE) return super.onTransact(code, data, reply, flags)
        if (getCallingUid() != lunacyUid) return false
        data.enforceInterface(DESCRIPTOR)
        try {
            when (code) {
                CREATE -> {
                    val name = data.readString() ?: "lunacy-card"
                    val w = data.readInt(); val h = data.readInt(); val dpi = data.readInt()
                    val surface = Surface.CREATOR.createFromParcel(data)
                    // Null when DisplayManagerService made none (DisplayManagerGlobal, "Could not create virtual display").
                    val vd = try { dm.createVirtualDisplay(name, w, h, dpi, surface, DISPLAY_FLAGS) } catch (e: Throwable) { surface.release(); throw e }
                        ?: run { surface.release(); error("no display made") }
                    val id = vd.display.displayId
                    synchronized(displays) { displays[id] = vd to surface }
                    // Left to itself a secondary display may default to freeform (with it on
                    // in developer options), and its tasks get freeform captions.
                    runCatching { setWindowingMode(id, WINDOWING_MODE_FULLSCREEN) }
                    log("display $id for $name, ${w}x$h at $dpi dpi")
                    reply?.writeNoException(); reply?.writeInt(id)
                }
                SURFACE -> {
                    val id = data.readInt()
                    val surface = if (data.readInt() != 0) Surface.CREATOR.createFromParcel(data) else null
                    val old = synchronized(displays) {
                        val (vd, was) = displays[id] ?: return@synchronized surface
                        runCatching { vd.surface = surface }.onFailure { return@synchronized surface }
                        displays[id] = vd to surface
                        was
                    }
                    old?.release()
                }
                RESIZE -> {
                    val vd = display(data.readInt())
                    val w = data.readInt(); val h = data.readInt(); val dpi = data.readInt()
                    vd?.resize(w, h, dpi)
                }
                RELEASE -> {
                    // A launch onto it still under way can't land elsewhere: Android refuses a
                    // start onto a display that has gone (SafeActivityOptions.checkPermissions),
                    // and one that landed first goes with it (DESTROY_CONTENT_ON_REMOVAL).
                    val id = data.readInt()
                    val (gone, mirrored) = synchronized(displays) { started.remove(id); displays.remove(id) to mirrors.remove(id) }
                    gone?.let { (vd, s) -> runCatching { vd.release() }; s?.release() }
                    mirrored?.release()
                    log("display $id released")
                }
                LAUNCH -> {
                    val id = data.readInt()
                    val component = data.readString().orEmpty()
                    val card = data.readStrongBinder()
                    var started = false
                    if (display(id) != null && COMPONENT.matches(component)) {
                        val p = ProcessBuilder("/system/bin/am", "start", "--display", "$id", "--windowingMode", "$WINDOWING_MODE_FULLSCREEN", "-n", component)
                            .redirectErrorStream(true).start()
                        val out = p.inputStream.bufferedReader().readText().trim()
                        // An `am start` that went well may still have put the app elsewhere
                        // (its task already open on Android's own display, say): only a
                        // task on the card's display counts.
                        started = p.waitFor() == 0 && !AM_ERROR.containsMatchIn(out) && runsOn(id, component.substringBefore('/'))
                        log("$component on display $id: ${if (started) "started" else "not there"}: $out")
                        if (started && card != null) watch(id, card)
                    }
                    reply?.writeNoException(); reply?.writeInt(if (started) 1 else 0)
                }
                TOUCH -> {
                    val id = data.readInt()
                    val e = MotionEvent.CREATOR.createFromParcel(data)
                    try { if (display(id) != null) inject(e, id) } finally { e.recycle() }
                }
                BACK -> {
                    val id = data.readInt()
                    if (display(id) != null) {
                        val now = SystemClock.uptimeMillis()
                        inject(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0), id)
                        inject(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0), id)
                    }
                }
                FOCUS_SHELL -> {
                    // Only away from a card's display: whatever else has the focus (Android's
                    // shade, an app open on Android's own display) keeps it.
                    val focused = focusedDisplay()
                    if (focused != null && synchronized(displays) { focused in displays }) focusTopTask(Display.DEFAULT_DISPLAY)
                }
                MOVE -> {
                    val id = data.readInt()
                    val task = data.readInt()
                    val pkg = data.readString().orEmpty()
                    val card = data.readStrongBinder()
                    // The app's task [task], from Android's own display, moved onto the card's
                    // (moveRootTaskToDisplay). Only a task of the app's on the display counts,
                    // as for LAUNCH.
                    if (display(id) != null) runCatching {
                        atm().let { it.javaClass.getMethod("moveRootTaskToDisplay", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).invoke(it, task, id) }
                    }.onFailure { log("can't move task $task to display $id: ${it.cause ?: it}") }
                    val there = display(id) != null && PACKAGE.matches(pkg) && runsOn(id, pkg)
                    log("$pkg's task $task on display $id: ${if (there) "moved" else "not there"}")
                    if (there && card != null) watch(id, card)
                    reply?.writeNoException(); reply?.writeInt(if (there) 1 else 0)
                }
                TASKS -> {
                    lunacy = data.readStrongBinder()
                    watcher.post { watchTasks() }
                }
                MIRROR -> {
                    // Only a display of a card's: the mirror shows whatever is on it.
                    val id = data.readInt()
                    synchronized(mirroring) {
                        val made = if (display(id) == null || synchronized(displays) { id in mirrors }) null else mirror(id)
                        synchronized(displays) {
                            // The display may have gone meanwhile (RELEASE): what was made for it goes too.
                            if (made != null) { if (id in displays) mirrors[id] = made else made.release() }
                            val m = mirrors[id]
                            reply?.writeNoException()
                            if (m == null) reply?.writeInt(0) else { reply?.writeInt(1); reply?.let { m.outer.writeToParcel(it, 0) } }
                        }
                    }
                }
                SHAPE -> {
                    val id = data.readInt()
                    val degrees = data.readFloat()
                    val w = data.readInt(); val h = data.readInt()
                    val radius = data.readFloat()
                    val frame = data.readLong()
                    val m = synchronized(displays) { mirrors[id] }
                    // One-way, as RELEASE is: the two come in the order sent, one at a time.
                    if (m != null && degrees.isFinite() && w > 0 && h > 0 && radius.isFinite() && radius >= 0f) {
                        m.turn = degrees; m.w = w; m.h = h; m.radius = radius
                        place(m, frame)
                    }
                }
            }
        } catch (e: Throwable) {
            log("call $code: ${e.cause ?: e}")
            if (reply != null) { reply.writeNoException(); reply.writeInt(if (code == CREATE) -1 else 0) }
        }
        return true
    }

    private fun display(id: Int) = synchronized(displays) { displays[id]?.first }

    /**
     * A mirror of [display]'s windows (IWindowManager.mirrorDisplay, which needs READ_FRAME_BUFFER,
     * the shell user's): a layer that shows them as they are, for Lunacy to put in the card. It
     * is composed with the screen it is put on, so Android's colour transform (Night Light,
     * colour correction, inversion) is applied to it once, as to everything else there; a
     * picture of the display has already had it applied once when it reaches the screen, which
     * applies it again. Null if this Android won't mirror it.
     */
    private fun mirror(display: Int): Mirror? {
        // What [place] needs, or no mirror: the card then closes and Android opens the app.
        if (setMatrix == null || setCornerRadius == null) return null
        val made = ArrayList<SurfaceControl>()
        return try {
            val out = SurfaceControl::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance().also { made += it }
            val ok = wm().let { it.javaClass.getMethod("mirrorDisplay", Int::class.javaPrimitiveType, SurfaceControl::class.java).invoke(it, display, out) }
            if (ok != true || !out.isValid) error("not mirrored")
            // A layer that draws nothing itself, to hold it (Builder.setContainerLayer); hidden
            // till Lunacy has put it in its window, as a parentless layer of the shell user's
            // would otherwise be on the screen, over everything, at its corner.
            val outer = SurfaceControl.Builder().setName("lunacy-card:$display").setHidden(true)
                .also { b -> b.javaClass.getMethod("setContainerLayer").invoke(b) }.build().also { made += it }
            val backdrop = runCatching {
                SurfaceControl.Builder().setName("lunacy-card:$display backdrop").setParent(outer)
                    .also { b -> b.javaClass.getMethod("setEffectLayer").invoke(b) }.build().also { made += it }
            }.onFailure { log("no backdrop for display $display's mirror: ${it.cause ?: it}") }.getOrNull()
            val t = SurfaceControl.Transaction().reparent(out, outer).setLayer(out, 1).setVisibility(out, true)
            if (backdrop != null) {
                runCatching { setColor!!.invoke(t, backdrop, floatArrayOf(0f, 0f, 0f)) }
                // Shown once it has its shape ([place]): till then it would have the outer's
                // bounds, the whole window's, and cover the cards under this one.
                t.setLayer(backdrop, 0).setVisibility(backdrop, false)
            }
            t.apply()
            log("display $display mirrored")
            Mirror(display, outer, out, backdrop)
        } catch (e: Throwable) {
            made.forEach { it.release() }
            log("can't mirror display $display: ${e.cause ?: e}")
            null
        }
    }

    /**
     * [m]'s windows cut to the card, its corners rounded as the card's are, and turned about
     * the card's centre as Lunacy turns the card, all in the display's pixels: the card's own,
     * before Lunacy scales the [Mirror.outer] and puts it where the card is. Lunacy says what
     * the card is (SHAPE), from the same frame it places the outer by, so the two agree while
     * the display is being resized too.
     */
    private fun place(m: Mirror, frame: Long) {
        try {
            val t = SurfaceControl.Transaction()
            // Lunacy's frame this is for (its vsync id), which SurfaceFlinger holds this back
            // for if it comes early (SurfaceFlinger::frameIsEarly), so the card's turn and the
            // card's hole in Lunacy's frame reach the screen together, unless Lunacy's frame is
            // late. Held, it holds this process's later transactions too (they share an apply
            // token), for a frame or two. A shape that can't say its frame goes at once.
            if (frame > 0) runCatching { tagFrame(t, frame) }
            val turn = Matrix().apply { setRotate(m.turn, m.w / 2f, m.h / 2f) }
            for (sc in listOfNotNull(m.inner, m.backdrop)) {
                t.setCrop(sc, Rect(0, 0, m.w, m.h))
                setCornerRadius!!.invoke(t, sc, m.radius)
                setMatrix!!.invoke(t, sc, turn, FloatArray(9))
            }
            m.backdrop?.let { t.setVisibility(it, true) }
            t.apply()
        } catch (e: Throwable) {
            log("can't shape display ${m.display}'s mirror: ${e.cause ?: e}")
        }
    }

    /**
     * Watches [display], which its app has started on, until the app has gone from it: its
     * last activity finished, or the app stopped. Then [card] is told (APP_GONE), and the card
     * closes, as a webOS app's did with its last window. Going back from an app's first screen
     * doesn't do it: with nothing behind it on the display, Android leaves the app where it is.
     */
    private fun watch(display: Int, card: IBinder) {
        synchronized(displays) { started[display] = card }
        watcher.removeCallbacks(look)
        watcher.postDelayed(look, WATCH_MS)
    }

    private val look: Runnable = object : Runnable {
        override fun run() {
            val all = synchronized(displays) { started.toMap() }
            emptyOnce.retainAll(all.keys)
            for ((id, card) in all) {
                if (tasks(id)?.isEmpty() != true) { emptyOnce.remove(id); continue }
                if (emptyOnce.add(id)) continue
                emptyOnce.remove(id)
                synchronized(displays) { started.remove(id) }
                log("display $id: its app has gone")
                val data = Parcel.obtain()
                try { card.transact(APP_GONE, data, null, FLAG_ONEWAY) } catch (_: Exception) {} finally { data.recycle() }
            }
            if (synchronized(displays) { started.isNotEmpty() }) watcher.postDelayed(this, WATCH_MS)
        }
    }

    /** IActivityTaskManager, whose calls here need MANAGE_ACTIVITY_TASKS, the shell user's (the same from Android 14 to 17). */
    private fun atm(): Any = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)!!

    /** The root tasks on [display] (getAllRootTaskInfosOnDisplay), or null if this Android won't say. */
    private fun tasks(display: Int): List<*>? = try {
        val atm = atm()
        atm.javaClass.getMethod("getAllRootTaskInfosOnDisplay", Int::class.javaPrimitiveType).invoke(atm, display) as List<*>
    } catch (e: Throwable) {
        // Said once: [look] asks every second.
        if (!blind) log("can't see displays' tasks: ${e.cause ?: e}")
        blind = true
        null
    }
    @Volatile private var blind = false

    /** The top focused display: its focused root task's (getFocusedRootTaskInfo); null if this Android won't say. */
    private fun focusedDisplay(): Int? = try {
        val atm = atm()
        val info = atm.javaClass.getMethod("getFocusedRootTaskInfo").invoke(atm)
        info?.let { Class.forName("android.app.TaskInfo").getField("displayId").getInt(it) }
    } catch (e: Throwable) {
        log("can't see the focused display: ${e.cause ?: e}")
        null
    }

    /**
     * Android's tasks watched (registerTaskStackListener), so that what they do is looked at
     * as it happens ([lookAtTasks]). Every change Android
     * reports is only a reason to look: none of its arguments are read, so nothing depends on
     * the listener's transaction numbers, which change between versions.
     */
    private fun watchTasks() {
        if (watchingTasks) return
        val type = Class.forName("android.app.ITaskStackListener")
        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code !in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
                watcher.removeCallbacks(lookAtTasks)
                watcher.post(lookAtTasks)
                return true
            }
        }
        val listener = java.lang.reflect.Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, m, args ->
            when (m.name) {
                "asBinder" -> binder
                "hashCode" -> binder.hashCode()
                "equals" -> proxy === args?.getOrNull(0)
                "toString" -> "CardShell's task watch"
                else -> null
            }
        }
        runCatching { atm().let { it.javaClass.getMethod("registerTaskStackListener", type).invoke(it, listener) } }
            .onSuccess { watchingTasks = true; log("watching Android's tasks") }
            .onFailure { log("can't watch Android's tasks: ${it.cause ?: it}") }
    }
    private var watchingTasks = false

    /**
     * What Android's tasks did that Lunacy answers ([lunacy]): a card's display that took the
     * focus (CARD_FOCUSED), which Lunacy takes back unless a finger or the keyboard wants it
     * there; and the task on top of Android's own display (TASK_OUTSIDE), if it is an app's
     * ordinary full-screen task opened over the shell (its task right behind it), and not by
     * Lunacy itself.
     */
    private val lookAtTasks = Runnable {
        val to = lunacy ?: return@Runnable
        val focused = focusedDisplay() ?: -1
        if (focused != lastFocused) {
            lastFocused = focused
            if (synchronized(displays) { focused in displays }) tell(to, CARD_FOCUSED) { writeInt(focused) }
        }
        val roots = tasks(Display.DEFAULT_DISPLAY) ?: return@Runnable
        val top = roots.firstOrNull() ?: return@Runnable
        val info = Class.forName("android.app.TaskInfo")
        val id = info.getField("taskId").getInt(top)
        if (id == lastOutside) return@Runnable
        lastOutside = id
        fun activity(t: Any?) = t?.let { info.getField("topActivity").get(it) as? ComponentName }
        val pkg = activity(top)?.packageName ?: return@Runnable
        val behind = activity(roots.getOrNull(1)) ?: return@Runnable
        // A webOS app's card in a task of its own (CardActivity) is Lunacy's too, but has no card
        // view: what opens over it is Android's.
        if (pkg == lunacyPackage || behind.packageName != lunacyPackage || behind.className == CardActivity::class.java.name) return@Runnable
        val ordinary = runCatching {
            info.getMethod("getActivityType").invoke(top) == ACTIVITY_TYPE_STANDARD &&
                info.getMethod("getWindowingMode").invoke(top) == WINDOWING_MODE_FULLSCREEN
        }.getOrDefault(false)
        if (!ordinary || launchedByLunacy(pkg, id) != false) return@Runnable
        log("task $id of $pkg came up over Lunacy")
        tell(to, TASK_OUTSIDE) { writeInt(id); writeString(pkg) }
    }

    /** One call to Lunacy ([lunacy]), one-way. */
    private fun tell(to: IBinder, code: Int, write: Parcel.() -> Unit) {
        val data = Parcel.obtain()
        try { data.write(); to.transact(code, data, null, FLAG_ONEWAY) } catch (_: Exception) {} finally { data.recycle() }
    }

    /**
     * Whether Lunacy started task [task] of [pkg], or null if Android won't say: its first
     * activity's launchedFromUid in the activity manager's dump. A notification's intent gives
     * its own app's uid there, so only what Lunacy handed Android itself (its settings, its
     * setup, an app it couldn't put in a card) is Lunacy's.
     */
    private fun launchedByLunacy(pkg: String, task: Int): Boolean? = runCatching {
        val dump = ProcessBuilder("/system/bin/dumpsys", "activity", "-p", pkg, "activities").redirectErrorStream(true).start()
            .inputStream.bufferedReader().readText()
        // An activity on its way out is marked after its task ("t120 f}}"): one is, as a
        // notification's tap replaces the app's activity and moves its task out of its card.
        val first = Regex("""\* Hist\s+#0: ActivityRecord\{\S+ u\d+ \S+ t$task\b[^}]*\}""").find(dump) ?: return@runCatching null
        Regex("""launchedFromUid=(\d+)""").find(dump, first.range.last)?.groupValues?.get(1)?.toInt()?.let { it == lunacyUid }
    }.getOrNull()

    /** [display]'s top task focused, which makes [display] the top focused one (focusTopTask). */
    private fun focusTopTask(display: Int) {
        runCatching { atm().let { it.javaClass.getMethod("focusTopTask", Int::class.javaPrimitiveType).invoke(it, display) } }
            .onFailure { log("can't move the focus to display $display: ${it.cause ?: it}") }
    }

    /**
     * Whether [pkg] has a task on [display]. `am start` has returned by then, and the task it
     * made or moved is in place. If this Android won't say, `am`'s word is taken: refusing
     * would close a card whose app is in it.
     */
    private fun runsOn(display: Int, pkg: String): Boolean {
        val roots = tasks(display) ?: return true
        val task = Class.forName("android.app.TaskInfo")
        val activities = listOf(task.getField("baseActivity"), task.getField("topActivity"))
        return roots.any { root -> activities.any { (it.get(root) as? ComponentName)?.packageName == pkg } }
    }

    private fun inject(e: InputEvent, displayId: Int) {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType).invoke(e, displayId)
        InputManager::class.java.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType).invoke(input, e, 0)
    }

    companion object {
        const val DESCRIPTOR = "org.webosarchive.lunacy.CardShell"
        const val CREATE = 1
        const val SURFACE = 2
        const val RESIZE = 3
        const val RELEASE = 4
        const val LAUNCH = 5
        const val TOUCH = 6
        const val BACK = 7
        const val FOCUS_SHELL = 8
        const val MOVE = 9
        const val TASKS = 10
        const val MIRROR = 11
        const val SHAPE = 12

        /** How long the service waits, its displays released, before it ends ([releaseAll]). */
        private const val EXIT_GRACE_MS = 300L
        /** To a card, from [watch]: its app has gone from its display. */
        const val APP_GONE = 1
        /** To Lunacy, from [lookAtTasks]: a task (its id, then its package) came up over it on Android's own display. */
        const val TASK_OUTSIDE = 1
        /** To Lunacy, from [lookAtTasks]: a card's display (its id) took the focus. */
        const val CARD_FOCUSED = 2
        /** WindowConfiguration.ACTIVITY_TYPE_STANDARD: an app's own activity, not home, recents or an assistant. */
        private const val ACTIVITY_TYPE_STANDARD = 1

        /** How often an app's display is looked at ([watch]). */
        private const val WATCH_MS = 1000L
        private const val SHELL_PACKAGE = "com.android.shell"
        private const val WINDOWING_MODE_FULLSCREEN = 1

        /** A component name as `pkg/.Activity` or `pkg/full.Activity`, nothing else. */
        private val COMPONENT = Regex("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+")
        /** A package name, nothing else. */
        private val PACKAGE = Regex("[A-Za-z0-9_.]+")
        /** `am start`'s own failure lines, not an "Error" in the component name it echoes. */
        private val AM_ERROR = Regex("(?m)^Error")

        /**
         * DisplayManager's VIRTUAL_DISPLAY_FLAG_s (the same values from Android 14 to 17): public,
         * its own content only (which on 17 also lets it host tasks), touch, content destroyed on
         * removal, trusted, no touch feedback; and OWN_FOCUS, so the app keeps its own focused
         * window while Lunacy's display has the top focus. Not STEAL_TOP_FOCUS_DISABLED: with it
         * the display never becomes the top focused one (focusTopTask included, Android 15), and
         * Android gives the keyboard to no other.
         */
        private const val DISPLAY_FLAGS =
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                (1 shl 6) /* SUPPORTS_TOUCH */ or (1 shl 8) /* DESTROY_CONTENT_ON_REMOVAL */ or
                (1 shl 10) /* TRUSTED */ or (1 shl 13) /* TOUCH_FEEDBACK_DISABLED */ or
                (1 shl 14) /* OWN_FOCUS */

        /** Transaction.setMatrix(SurfaceControl, Matrix, float[]): a layer's turn and place. Null if this Android has none. */
        private val setMatrix by lazy {
            runCatching { SurfaceControl.Transaction::class.java.getMethod("setMatrix", SurfaceControl::class.java, Matrix::class.java, FloatArray::class.java) }
                .onFailure { log("no Transaction.setMatrix: $it") }.getOrNull()
        }

        /** Transaction.setCornerRadius(SurfaceControl, float). Null if this Android has none. */
        private val setCornerRadius by lazy {
            runCatching { SurfaceControl.Transaction::class.java.getMethod("setCornerRadius", SurfaceControl::class.java, Float::class.javaPrimitiveType) }
                .onFailure { log("no Transaction.setCornerRadius: $it") }.getOrNull()
        }

        /**
         * [t] tagged with the frame (vsync id) it goes with: Transaction.setFrameTimeline, from
         * Android 15; before, the hidden setFrameTimelineVsync, the same thing.
         */
        private fun tagFrame(t: SurfaceControl.Transaction, vsyncId: Long) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) t.setFrameTimeline(vsyncId)
            else frameTimelineVsync?.invoke(t, vsyncId)
        }

        /** Transaction.setFrameTimelineVsync(long), hidden, before Android 15's setFrameTimeline. Null if this Android has none. */
        private val frameTimelineVsync by lazy {
            runCatching { SurfaceControl.Transaction::class.java.getMethod("setFrameTimelineVsync", Long::class.javaPrimitiveType) }
                .onFailure { log("no Transaction.setFrameTimelineVsync: $it") }.getOrNull()
        }

        /** Transaction.setColor(SurfaceControl, float[]): an effect layer's colour. Null if this Android has none. */
        private val setColor by lazy {
            runCatching { SurfaceControl.Transaction::class.java.getMethod("setColor", SurfaceControl::class.java, FloatArray::class.java) }
                .onFailure { log("no Transaction.setColor: $it") }.getOrNull()
        }

        /** IWindowManager. */
        private fun wm(): Any {
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "window") as IBinder
            return Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
        }

        /** IWindowManager.setWindowingMode (INTERNAL_SYSTEM_WINDOW): a display's own default mode. */
        private fun setWindowingMode(display: Int, mode: Int) {
            val wm = wm()
            wm.javaClass.getMethod("setWindowingMode", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).invoke(wm, display, mode)
        }

        /**
         * [base] calling itself com.android.shell, which DisplayManagerService checks against the
         * caller's uid (validatePackageName): the shell user's own package, and from Android 14 any
         * name will do for root. Shizuku's Context is Lunacy's package's, so it needs this.
         */
        private fun asShell(base: Context): Context = object : ContextWrapper(base) {
            override fun getPackageName() = SHELL_PACKAGE
            override fun getOpPackageName() = SHELL_PACKAGE
            override fun getAttributionSource(): AttributionSource =
                AttributionSource.Builder(Process.myUid()).setPackageName(SHELL_PACKAGE).build()
            override fun getApplicationContext(): Context = this
        }

        /** To the log: Shizuku's process has no terminal. */
        private fun log(message: String) = Log.i(AndroidCards.TAG, "CardShell: $message")
    }
}
