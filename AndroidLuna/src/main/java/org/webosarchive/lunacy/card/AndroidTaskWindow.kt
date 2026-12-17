package org.webosarchive.lunacy.card

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Region
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AnimationUtils
import android.widget.AbsoluteLayout
import android.widget.FrameLayout
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * An Android app running live in a webOS card. The app is launched onto a display of its own,
 * and the card shows that display's windows themselves: a mirror of them (CardShell's MIRROR),
 * kept under the card wherever the shell puts it ([place]). So the card is a view inside
 * Lunacy's window, and every move it makes (the card view, maximize, minimize, swipe-off) is
 * the shell's own. Closing the card removes the display, and Android finishes what ran on it.
 *
 * Why a mirror rather than a picture of the display: Android applies its colour transform
 * (Night Light, colour correction, inversion) to every display it composes, a card's too, and
 * again to Lunacy's window on the screen, so a picture of the card's display reached the
 * screen with it applied twice (Night Light at 3000 K: green x0.58 and blue x0.29 where the rest
 * of the screen had x0.76 and x0.54; measured 2026-11-27). The mirrored windows are composed
 * once, on the screen, with everything else. The display still has to draw somewhere, or
 * Android turns it off and stops the app: into an ImageReader nothing looks at ([Sink]).
 *
 * How the mirror is seen: every card's mirror is in one layer under Lunacy's window
 * ([MirrorHost]), in the order the shell draws the cards in, and each card's [Screen] makes a
 * hole in the window for its own. Android makes that hole with the card's whole transform -
 * scale, the turn of a card in a group's fan, the round corners of the card view, the fade of
 * a card being reordered - and the mirror is given the same transform: its place and scale
 * with each frame of the window's, its turn by CardShell, as only the shell user may turn a
 * layer ([place]).
 *
 * The display, the mirror, the launch and the touches are CardShell's (the shell user's, in
 * Shizuku's user service: ShizukuCards), reached through CardShellLink: a display Lunacy made
 * itself would be private, which SystemUI can't see, and Motorola's crashed on it. Touches go
 * over as they come, so a drag follows the finger. If that CardShell goes, so does its
 * display and the app on it, and the card closes; so it does when the app goes from the
 * display (CardShell.watch); if the app won't start there, or the display can't be mirrored,
 * the card closes and Android opens the app as usual.
 *
 * The keyboard: Android gives it only to the top focused display, and the focus stays with
 * Lunacy's so that Android's Back key is still the shell's (ShellChrome.backPressed). A touch on the card
 * makes the card's display the top focused one for as long as the finger is down; if the app
 * puts up the keyboard then, the card keeps the focus until the keyboard goes, and the shell
 * shrinks the card above it as it does a webOS app's (ShellChrome.watchKeyboard). Otherwise,
 * or once the keyboard has gone, the focus goes back to Lunacy ([focusBack]). Leaving the card
 * gives it back at once. Lunacy's window takes the focus back without taking the keyboard,
 * which the app would then never have again (ShellKeyboard).
 *
 * An app that came up over Lunacy on Android's own display (a notification tapped in Android's
 * shade or in Lunacy, another app) is moved into its card ([adopt]), as CardShell finds it.
 *
 * Android cards exist from Android 14 (AndroidCards.supported), hence TargetApi.
 */
@SuppressLint("ViewConstructor")
@TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class AndroidTaskWindow(
    context: Context,
    appId: String,
    private val shell: WindowHost,
    /** The app's launcher tile: its name is the status bar's title, its icon the startup card's. */
    val app: AppInfo,
) : AppWindow(context, appId, shell) {

    /** An Android app's own tile has one (AndroidCards.opensInCard). */
    private val component = requireNotNull(app.androidComponent)
    private val main = Handler(Looper.getMainLooper())
    private val screen = Screen(context)
    /** The CardShell that made this card's display, which every call about it goes to. */
    private var helper: IBinder? = null
    private val helperGone = IBinder.DeathRecipient { main.post { if (!gone) { Log.i(AndroidCards.TAG, "card shell gone: $appId closes"); shell.onWindowClosed(this) } } }
    /** CardShell's word that the app has gone from the card's display ([AppGone]): the card goes too. */
    private val appGone = AppGone(this)

    private fun appHasGone() {
        main.post { if (!gone) { Log.i(AndroidCards.TAG, "$appId has gone from its card, which closes"); shell.onWindowClosed(this) } }
    }
    var displayId = -1
        private set
    /** The app's task from Android's own display, moved into the card in place of a launch ([adopt]). */
    private var task: Int? = null
    /** A finger is on the card ([Screen]): its display has the focus meanwhile. */
    private var touching = false
    /** The app's keyboard is up (ShellChrome.watchKeyboard): the card keeps the focus. */
    private var keyboardUp = false
    /** Until when (uptime) the card keeps the focus after a finger is lifted or the keyboard has gone. */
    private var holdUntil = 0L
    /** The focus back to Lunacy's display, unless a finger or the keyboard still needs it on the card's. */
    private val focusBack = Runnable { if (!wantsFocus) helper?.let { ShellKeyboard.leave(context); CardShellLink.focusShell(it) } }
    /** Lunacy's window is up: the display draws only while it is ([sized], [hidden]). */
    private var shown = false
    /** What the display draws into, at the card's size; null while it draws into nothing. */
    private var sink: Sink? = null
    /** The display is being made, off the main thread ([sized], [made]). */
    private var making = false
    /** The Sink handed to CardShell for it, which only [made] lets go of. */
    private var handing: Sink? = null
    /** The display's windows, mirrored: what the card shows ([place]). */
    private var mirror: SurfaceControl? = null
    /** The layer under Lunacy's window the mirror goes in, shared with the window's other cards. */
    private var host: MirrorHost? = null
    /** The host's layer the mirror was put in last; the host makes a new one each time Lunacy's window is shown. */
    private var mirrorParent: SurfaceControl? = null
    /**
     * Where the mirror was put last ([place]): its matrix's nine values, the card's width and
     * height, its place in the shell's drawing order, and 1 if it was shown.
     */
    private val placed = FloatArray(13)
    private val toWindow = Matrix()
    private val values = FloatArray(9)
    private val origin = IntArray(2)
    private val centre = FloatArray(2)
    /** What CardShell was last told of the mirror's shape ([place]): turn, width, height, corners. */
    private val shaped = floatArrayOf(Float.NaN, 0f, 0f, 0f)
    private val outline = Outline()
    private var started = false
    private var launched = false
    /** The app is on the card's display (CardShellLink.launch): its frames are the app's. */
    private var landed = false
    /** A frame came while the launch was under way: perhaps the app's, perhaps the empty display's. */
    private var framed = false
    /** The startup card has gone ([ready]). Read by the Sink's thread too. */
    @Volatile private var drawn = false
    /** Done with the display ([finish]); [destroyed] once the shell has closed the card too. */
    private var gone = false
    private var destroyed = false
    /**
     * An app that never draws mustn't leave the startup card up for ever; a card that never
     * got a surface to draw in can't show the app at all.
     */
    private val readyAnyway = Runnable {
        if (helper == null && !making) fallBack("no surface") else if (!drawn) ready()
    }
    private val readySoon = Runnable { ready() }
    private val placing = ViewTreeObserver.OnPreDrawListener { place(); true }

    init {
        settings.javaScriptEnabled = false
        // Nothing under the hole: a card faded as it is reordered makes only part of a hole,
        // and anything drawn under it would show through.
        setBackgroundColor(Color.TRANSPARENT)
        @Suppress("DEPRECATION")
        addView(screen, AbsoluteLayout.LayoutParams(AbsoluteLayout.LayoutParams.MATCH_PARENT, AbsoluteLayout.LayoutParams.MATCH_PARENT, 0, 0))
    }

    private fun densityDpi() = resources.displayMetrics.densityDpi

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(placing)
        // A host already in the window is taken now, so a card put back in it (the shell
        // rebuilt) shows its app with its first frame there. A new one is added to the
        // window's root after the window's views are attached.
        host = MirrorHost.find(rootView)?.also { it.cards.add(this) }
        if (host == null) main.post {
            if (gone || !isAttachedToWindow || host != null) return@post
            host = MirrorHost.of(rootView)?.also { it.cards.add(this) }
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(placing)
        unhost()
        super.onDetachedFromWindow()
    }

    /**
     * Out of the window (the shell rebuilt, the card closed): the mirror leaves its host, and
     * is hidden till another takes it; with the window's next frame, the first without the
     * card's hole, while the window is still there to draw one.
     */
    private fun unhost() {
        host?.cards?.remove(this)
        host = null
        mirrorParent = null
        val sc = mirror?.takeIf { it.isValid } ?: return
        runCatching {
            val t = SurfaceControl.Transaction().setVisibility(sc, false).reparent(sc, null)
            val root = rootSurfaceControl
            if (root != null) {
                t.addTransactionCommittedListener({ main.post(it) }) { unhosted() }
                unhosting = true
                if (root.applyTransactionOnDraw(t)) return@runCatching
                unhosting = false
            }
            t.apply()
        }
    }

    /** The mirror's hiding, sent with the window's next frame ([unhost]), isn't on the screen yet. */
    private var unhosting = false
    /** What waits for it: the display let go of ([finish]). */
    private var afterUnhost: Runnable? = null

    private fun unhosted() {
        unhosting = false
        afterUnhost?.let { main.removeCallbacks(it); afterUnhost = null; it.run() }
    }

    /** The host has a new layer (Lunacy's window shown again): the mirror goes into it with the frame being drawn. */
    internal fun rehosted() {
        mirrorParent = null
        place()
    }

    /**
     * Lunacy's window shown or hidden (Lunacy left, or the card taken out of it). Hidden, the
     * display has nothing to draw into and turns off, and the app on it is stopped, as Android
     * stops an app that isn't seen. A card the shell only hides (the card view behind a
     * maximized card, the launcher over the cards) keeps its app running, as webOS did.
     */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        shown = visibility == View.VISIBLE
        if (shown) sized() else hidden()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sized()
    }

    /** The display drawn at the card's size: into a new [Sink] when the size is new; the first one makes the display. */
    private fun sized() {
        val w = width; val h = height
        if (gone || !shown || w <= 0 || h <= 0) return
        val was = sink
        if (was != null && was.w == w && was.h == h) return
        val s = Sink(w, h)
        sink = s
        if (was !== handing) was?.closeSoon()
        helper?.let { b ->
            CardShellLink.resize(b, displayId, w, h, densityDpi())
            CardShellLink.surface(b, displayId, s.surface)
            return
        }
        // A display already being made takes this sink when it's there (made).
        if (making) return
        val b = CardShellLink.current ?: return fallBack("no card shell")
        making = true
        handing = s
        val dpi = densityDpi()
        // Making the display and its mirror waits on CardShell: off the main thread, as the launch is.
        Thread({
            val id = CardShellLink.create(b, "lunacy-card:$appId", w, h, dpi, s.surface)
            val mirrored = id?.let { CardShellLink.mirror(b, it) }
            main.post { made(b, id, mirrored, s) }
        }, "android-card").start()
    }

    /** Lunacy's window hidden, or the card out of it: the display draws into nothing, and turns off. */
    private fun hidden() {
        helper?.let { CardShellLink.surface(it, displayId, null) }
        letGo()
    }

    /** CardShell has made the display [id] (null if it couldn't) drawn into [sent], and its [mirrored] windows (null if it couldn't). */
    private fun made(b: IBinder, id: Int?, mirrored: SurfaceControl?, sent: Sink) {
        making = false
        handing = null
        // The size changed, or the window was hidden, while the display was made: the sink handed over is done with.
        val replaced = sink !== sent
        if (replaced) sent.closeSoon()
        val usable = mirrored?.takeIf { it.isValid }
        if (usable == null) mirrored?.release()
        if (id == null) { usable?.release(); return fallBack("no display") }
        if (gone || usable == null || runCatching { b.linkToDeath(helperGone, 0) }.isFailure) {
            usable?.release()
            CardShellLink.release(b, id)
            return fallBack(if (usable == null) "display $id can't be mirrored" else "card shell gone")
        }
        helper = b
        displayId = id
        mirror = usable
        Log.i(AndroidCards.TAG, "display $id for $appId at ${sent.w}x${sent.h}, ${densityDpi()} dpi, mirrored")
        if (replaced) CardShellLink.surface(b, id, sink?.surface)
        sink?.let { s -> if (s.w != sent.w || s.h != sent.h) CardShellLink.resize(b, id, s.w, s.h, densityDpi()) }
        invalidate()
        launch()
    }

    /**
     * The mirror where the shell has put the card for the frame about to be drawn: the card's
     * transform to the window (from the host's corner, where the mirrors are measured from),
     * its place in the order the shell draws the cards in, and shown only while the card is.
     * The [Screen]'s alpha is the card's, which is what its hole is made with. Sent with the
     * frame (applyTransactionOnDraw), so the mirror moves with the card and its hole. Called
     * before every frame of Lunacy's window; does nothing when nothing has moved.
     */
    private fun place() {
        val sc = mirror ?: return
        val parent: SurfaceControl? = host?.surfaceControl
        if (gone || parent == null || !sc.isValid || !parent.isValid) return
        val w = screen.width; val h = screen.height
        val visible = screen.isShown && w > 0 && h > 0
        var fade = 1f
        var up = screen.parent as? View
        while (up != null) { fade *= up.alpha; up = up.parent as? View }
        if (screen.alpha != fade) screen.alpha = fade
        // transformMatrixToGlobal concatenates onto what the matrix already holds, and goes on
        // to the screen; the host's own corner on the screen is taken off again.
        toWindow.reset()
        screen.transformMatrixToGlobal(toWindow)
        host?.getLocationOnScreen(origin)
        toWindow.postTranslate(-origin[0].toFloat(), -origin[1].toFloat())
        toWindow.getValues(values)
        val z = order()
        // The card's transform is a scale, the same both ways, and a turn. The scale and the
        // place go with the frame; the turn only CardShell may give a layer (CardShell.Mirror),
        // which turns the windows about the card's centre in the mirror, and rounds their
        // corners as the card's, which have to turn with them. Sent as they are worked out,
        // with this frame's vsync id when CardFrames knows it, which SurfaceFlinger holds
        // CardShell's part back for; without it, that part reaches the screen with this frame
        // or the one before.
        val a = values[Matrix.MSCALE_X]; val b = values[Matrix.MSKEW_X]
        val c = values[Matrix.MSKEW_Y]; val d = values[Matrix.MSCALE_Y]
        val turn = if (b == 0f && c == 0f) 0f else Math.toDegrees(atan2(c, a).toDouble()).toFloat()
        val radius = corners()
        if (w > 0 && h > 0 && (shaped[0] != turn || shaped[1] != w.toFloat() || shaped[2] != h.toFloat() || shaped[3] != radius)) {
            helper?.let { CardShellLink.shape(it, displayId, turn, w, h, radius, CardFrames.now()) }
            shaped[0] = turn; shaped[1] = w.toFloat(); shaped[2] = h.toFloat(); shaped[3] = radius
        }
        if (parent === mirrorParent && placed[9] == w.toFloat() && placed[10] == h.toFloat() && placed[11] == z.toFloat() &&
            (placed[12] == 1f) == visible && (0 until 9).all { placed[it] == values[it] }) return
        val t = SurfaceControl.Transaction()
        if (parent !== mirrorParent) {
            t.reparent(sc, parent)
            mirrorParent = parent
        }
        t.setLayer(sc, z).setVisibility(sc, visible)
        // Turned, the mirror goes where the card's corner would be were it upright.
        if (turn == 0f) t.setPosition(sc, values[Matrix.MTRANS_X], values[Matrix.MTRANS_Y]).setScale(sc, a, d)
        else {
            val scale = sqrt(abs(a * d - b * c))
            centre[0] = w / 2f; centre[1] = h / 2f
            toWindow.mapPoints(centre)
            t.setPosition(sc, centre[0] - scale * w / 2f, centre[1] - scale * h / 2f).setScale(sc, scale, scale)
        }
        values.copyInto(placed)
        placed[9] = w.toFloat(); placed[10] = h.toFloat(); placed[11] = z.toFloat(); placed[12] = if (visible) 1f else 0f
        if (screen.rootSurfaceControl?.applyTransactionOnDraw(t) != true) t.apply()
    }

    /**
     * The card's round corners (its outline, CardLayer's Card: round in the card view, none
     * maximized), in the card's own pixels, which are the display's; none where the app
     * doesn't fill the card, as the card's corners aren't the app's then.
     */
    private fun corners(): Float {
        val card = parent as? View ?: return 0f
        if (!card.clipToOutline || left != 0 || top != 0 || width != card.width || height != card.height) return 0f
        outline.setEmpty()
        card.outlineProvider?.getOutline(card, outline) ?: return 0f
        return outline.radius.coerceAtLeast(0f)
    }

    /**
     * The card's place in the order the shell draws its cards in (CardLayer.restack, through
     * ViewGroup.getChildDrawingOrder): its mirror's among the others in the host, so that where
     * two cards overlap, the app of the one drawn over shows.
     */
    private fun order(): Int {
        val card = parent as? ViewGroup ?: return 0
        val layer = card.parent as? ViewGroup ?: return 0
        val i = layer.indexOfChild(card)
        for (p in 0 until layer.childCount) if (layer.getChildDrawingOrder(p) == i) return p
        return i
    }

    /** The lifecycle has put the card up (startNative). */
    fun start(): Boolean {
        started = true
        launch()
        main.postDelayed(readyAnyway, READY_TIMEOUT_MS)
        return true
    }

    private fun launch() {
        val b = helper ?: return
        if (launched || !started || gone) return
        launched = true
        val id = displayId
        val t = task
        task = null
        // `am` takes a moment: off the main thread, and the card closes if the app won't start.
        Thread({
            val ok = if (t == null) CardShellLink.launch(b, id, component.flattenToShortString(), appGone)
                else CardShellLink.move(b, id, t, component.packageName, appGone)
            main.post { if (ok) landed() else fallBack("$component didn't start on display $id") }
        }, "android-card").start()
    }

    /**
     * The app's task [t], up on Android's own display, moved into this card: the card's first
     * launch, or, with the card already open, into it as it is. The lifecycle brings the card
     * forward. Main thread.
     */
    fun adopt(t: Int) {
        if (gone) return
        if (!launched) { task = t; return }
        val b = helper ?: return
        val id = displayId
        Thread({ CardShellLink.move(b, id, t, component.packageName, appGone) }, "android-card").start()
    }

    /**
     * The card's display took the focus (CardShell.lookAtTasks): its app came forward without a
     * touch, as from a notification. Unless a finger or the keyboard wants it there, the focus
     * goes back to Lunacy, and a card already showing its app comes forward ([bringForward]).
     */
    fun tookFocus(bringForward: () -> Unit) {
        if (wantsFocus) return
        giveFocusBack()
        if (drawn) bringForward()
    }

    /**
     * The app is on the card's display. A frame that came while it got there may have been its
     * only one, so a moment later the startup card goes even if no other comes; a newer frame
     * takes it down sooner.
     */
    private fun landed() {
        landed = true
        if (framed) main.postDelayed(readySoon, FRAME_GRACE_MS)
    }

    /**
     * A frame from the display ([Sink]). One from before the launch is the empty display's: the
     * startup card stays up over it.
     */
    private fun frameCame() {
        if (drawn) return
        if (landed) ready() else if (launched) framed = true
    }

    /**
     * The card can't show the app: its display goes, nothing more is asked of CardShell, the
     * card closes, and Android opens the app as it does without cards (a task that didn't move
     * comes forward again from behind the shell; CardShell leaves alone what Lunacy opens).
     */
    private fun fallBack(why: String) {
        if (gone) return
        Log.w(AndroidCards.TAG, "$appId: $why; Android opens it instead")
        finish()
        runCatching { context.startActivity(androidLaunch(component)) }
        main.post { if (!destroyed) shell.onWindowClosed(this) }
    }

    private fun ready() {
        if (drawn || gone) return
        drawn = true
        shell.onStageReady(this)
        shell.onPageDrawn(this)
    }

    /** The webOS back gesture: Android's Back key, to the app's display. */
    override fun sendBack() {
        helper?.let { CardShellLink.back(it, displayId) }
    }

    /** Android doesn't say whether the app used the key, so it is taken as used, as a PDK app's is (PdkWindow). */
    override fun sendBack(used: (Boolean) -> Unit) { sendBack(); used(true) }

    /** The app's keyboard has come up or gone (ShellChrome.watchKeyboard); gone, the focus goes back to Lunacy. */
    fun keyboardShown(up: Boolean) {
        keyboardUp = up
        if (!up) settle()
    }

    /** The focus back to Lunacy in a moment ([FOCUS_GRACE_MS]), if nothing on the card needs it by then. */
    private fun settle() {
        holdUntil = SystemClock.uptimeMillis() + FOCUS_GRACE_MS
        main.removeCallbacks(focusBack)
        main.postDelayed(focusBack, FOCUS_GRACE_MS)
    }

    /** Whether the card's display is to keep the focus: a finger on it, its keyboard up, or a touch just ended. */
    val wantsFocus: Boolean get() = touching || keyboardUp || SystemClock.uptimeMillis() < holdUntil

    /** The focus back to Lunacy's display if this card's display has it, as when the card is left. */
    fun giveFocusBack() {
        touching = false; keyboardUp = false; holdUntil = 0L
        main.removeCallbacks(focusBack)
        focusBack.run()
    }

    /** Left (the card view, another card): the focus, and with it the keyboard, back to Lunacy. */
    override fun setStageActive(active: Boolean) {
        super.setStageActive(active)
        if (!active) giveFocusBack()
    }

    override fun close() = destroy()

    override fun destroy() {
        destroyed = true
        finish()
        super.destroy()
    }

    /** Done with the display: released, and nothing more asked of CardShell. */
    private fun finish() {
        if (gone) return
        gone = true
        // Only these: a display still being made must reach made(), which releases it.
        main.removeCallbacks(readyAnyway)
        main.removeCallbacks(readySoon)
        main.removeCallbacks(focusBack)
        // Out of the window already (the card taken out first, as a closed card is), the mirror
        // is on its way out with the window's next frame; here, it would go before that frame.
        if (host != null || mirrorParent != null) unhost()
        helper?.let { b ->
            runCatching { b.unlinkToDeath(helperGone, 0) }
            val id = displayId
            val release = Runnable { CardShellLink.release(b, id) }
            // The display's app leaves the mirror once the frame without the card's hole is
            // on the screen, not before, which would show the card empty for a frame. Should
            // that frame not come (the window gone too), soon anyway.
            if (unhosting) { afterUnhost = release; main.postDelayed({ unhosted() }, UNHOST_GRACE_MS) } else release.run()
        }
        mirror?.release()
        mirror = null
        letGo()
    }

    /** The card's Sink is done with, unless it is still being handed to CardShell ([made] lets go of that one). */
    private fun letGo() {
        sink?.takeIf { it !== handing }?.closeSoon()
        sink = null
    }

    /**
     * What the card's display draws into: an ImageReader whose pictures are let go of as they
     * come, since the card shows the mirror and not them. Its first ones say the app has drawn
     * ([frameCame]).
     */
    private inner class Sink(val w: Int, val h: Int) {
        private val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE).apply {
            setOnImageAvailableListener({ r ->
                runCatching { r.acquireLatestImage()?.close() }
                if (!drawn) main.post { frameCame() }
            }, frames)
        }
        val surface: Surface = reader.surface

        /** A moment after the display was told of another, or of none, so it never draws into one that has gone. */
        fun closeSoon() { main.postDelayed({ reader.close() }, SINK_GRACE_MS) }
    }

    /**
     * What CardShell calls when the app has gone from the card's display. CardShell's process
     * holds it until it next collects, so it holds the card weakly.
     */
    private class AppGone(card: AndroidTaskWindow) : Binder() {
        private val card = java.lang.ref.WeakReference(card)

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != CardShell.APP_GONE) return super.onTransact(code, data, reply, flags)
            card.get()?.appHasGone()
            return true
        }
    }

    /**
     * Where the card shows the app, which also takes the fingers and sends them to its display.
     * A SurfaceView for the hole Android makes for it in Lunacy's window, with the card's whole
     * transform, through a card drawn in a layer too (a turned or faded one); its own layer
     * stays empty, and the mirror is the host's ([MirrorHost]). A finger down there makes the
     * card's display the top focused one (Android does, for a touch); after it is lifted the
     * focus goes back to Lunacy, unless the keyboard has come up ([focusBack]).
     */
    private inner class Screen(context: Context) : SurfaceView(context) {
        init { holder.setFormat(PixelFormat.TRANSLUCENT) }

        /**
         * Nothing of Lunacy's window is left out for the card: the hole drawn into the window's
         * pixels is all the card needs. A SurfaceView would tell Android its rectangle as the
         * window's to leave out, measured unscaled and only when the shell lays out; a card the
         * shell then scaled into the card view left the whole of its maximized rectangle out,
         * and the wallpaper, Just Type and the dock with it (measured 2026-11-27).
         */
        override fun gatherTransparentRegion(region: Region?): Boolean = true

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { touching = true; main.removeCallbacks(focusBack); ShellKeyboard.lend(context) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { touching = false; settle() }
            }
            helper?.let { CardShellLink.touch(it, displayId, e) }
            return true
        }
    }

    private companion object {
        const val READY_TIMEOUT_MS = 5000L
        const val FRAME_GRACE_MS = 300L
        /**
         * How long after a finger is lifted, or the keyboard has gone, the card keeps the focus:
         * time for a tapped field to put the keyboard up (Gboard's comes in about 200 ms).
         */
        const val FOCUS_GRACE_MS = 600L
        /** How long a closed card's display waits for the frame its mirror goes with ([finish]). */
        const val UNHOST_GRACE_MS = 500L
        /** How long a Sink outlives the display's last word of it ([Sink.closeSoon]). */
        const val SINK_GRACE_MS = 1000L

        /** Where every card's Sink lets its frames go. */
        val frames by lazy { Handler(HandlerThread("android-card-frames").apply { start() }.looper) }
    }
}

/**
 * Which frame Lunacy's window is drawing (its vsync id), for CardShell to send a card's shape
 * with, so SurfaceFlinger applies the two together ([AndroidTaskWindow.place]). Choreographer
 * says only to a VsyncCallback, run before the frame's views are drawn: one is kept coming
 * while the cards move ([moving]: CardLayer, when it moves them or starts them moving), and
 * only then. Posted between frames or while touches are handled, it runs in the coming frame;
 * posted while views are laid out (a rotation, the keyboard, the shell rebuilt), only in the
 * next, so that frame's shape goes without its id. A frame Choreographer finds late is
 * another id than the one Lunacy's frame carries, and the two may then be a frame apart.
 */
@TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal object CardFrames {
    private var vsync = 0L
    /** The frame [vsync] is of (its time, in ms, as AnimationUtils has it for the frame). */
    private var frameMs = -1L
    /** Callbacks are kept coming till then (uptime). */
    private var until = 0L
    private var waiting = false
    private val next = Choreographer.VsyncCallback { data ->
        waiting = false
        vsync = data.preferredFrameTimeline.vsyncId
        frameMs = data.frameTimeNanos / 1_000_000
        if (SystemClock.uptimeMillis() < until) ask()
    }

    private fun ask() { waiting = true; Choreographer.getInstance().postVsyncCallback(next) }

    /** The cards move for [ms] more (0: this frame only). Main thread. */
    fun moving(ms: Long = 0) {
        until = maxOf(until, SystemClock.uptimeMillis() + ms + FRAME_MARGIN_MS)
        if (!waiting) ask()
    }

    /** The vsync id of the frame being drawn, or 0 if it isn't known. Main thread, while drawing. */
    fun now(): Long = if (frameMs == AnimationUtils.currentAnimationTimeMillis()) vsync else 0L

    /** A frame or two beyond a move's end, for its last. */
    private const val FRAME_MARGIN_MS = 50L
}

/**
 * The layer every Android card's mirror goes in (AndroidTaskWindow.place): a SurfaceView the
 * size of Lunacy's window, at its back, that draws nothing and makes no hole. Android keeps its
 * layer under the window at the window's corner, and Lunacy orders the mirrors in it as the
 * shell orders the cards; each card's own SurfaceView makes the hole its mirror is seen
 * through. One per window, put in the window's root the first time a card there asks.
 */
@SuppressLint("ViewConstructor")
@TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private class MirrorHost(context: Context) : SurfaceView(context), SurfaceHolder.Callback {
    /** The cards whose mirrors are in it, told when its layer is new. */
    val cards: MutableSet<AndroidTaskWindow> = Collections.newSetFromMap(WeakHashMap())

    init {
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(this)
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** No hole: each card makes its own. */
    override fun dispatchDraw(canvas: Canvas) {}
    override fun gatherTransparentRegion(region: Region?): Boolean = true

    override fun surfaceCreated(holder: SurfaceHolder) { cards.toList().forEach { it.rehosted() } }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) {}

    companion object {
        /** The host already in the window whose root is [root], among the root's own views, so it goes with the window. */
        fun find(root: View): MirrorHost? {
            val frame = root as? FrameLayout ?: return null
            return (0 until frame.childCount).firstNotNullOfOrNull { frame.getChildAt(it) as? MirrorHost }
        }

        /** The host in the window whose root is [root] (a FrameLayout, as Android's DecorView is), added if there is none; null if there can't be one. */
        fun of(root: View): MirrorHost? {
            find(root)?.let { return it }
            val frame = root as? FrameLayout ?: return null
            return MirrorHost(root.context).also {
                frame.addView(it, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
    }
}
