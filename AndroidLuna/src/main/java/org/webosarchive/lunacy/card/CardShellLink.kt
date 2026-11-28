package org.webosarchive.lunacy.card

import android.annotation.TargetApi
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceControl

/**
 * Lunacy's end of CardShell (AndroidTaskWindow): the one Shizuku is running for it
 * (ShizukuCards), and the calls to it.
 *
 * The calls name the binder they go to: a card keeps talking to the CardShell that made its
 * display, never to a newer one that doesn't know it.
 */
object CardShellLink {
    @Volatile private var server: IBinder? = null

    /** The CardShell to make a new card's display with, or null if there is none. */
    val current: IBinder? get() = server?.takeIf { it.isBinderAlive }

    /** Shizuku's user service is there ([binder]), or has gone (null). */
    fun use(binder: IBinder?) {
        if (binder === server) return
        if (binder != null) {
            server = binder
            Log.i(AndroidCards.TAG, "card shell attached")
            // What Android's tasks do that is Lunacy's to answer (AndroidCards.tasks).
            call(binder, CardShell.TASKS) { writeStrongBinder(AndroidCards.tasks) }
        }
        else if (server?.isBinderAlive != true) { server = null; Log.i(AndroidCards.TAG, "card shell gone") }
    }

    /** A public display drawn into [surface]; its id, or null. */
    fun create(b: IBinder, name: String, w: Int, h: Int, dpi: Int, surface: Surface): Int? = call(b, CardShell.CREATE, reply = true) {
        writeString(name); writeInt(w); writeInt(h); writeInt(dpi); surface.writeToParcel(this, 0)
    }?.takeIf { it >= 0 }

    fun surface(b: IBinder, display: Int, surface: Surface?) = call(b, CardShell.SURFACE) {
        writeInt(display)
        if (surface == null) writeInt(0) else { writeInt(1); surface.writeToParcel(this, 0) }
    }

    fun resize(b: IBinder, display: Int, w: Int, h: Int, dpi: Int) = call(b, CardShell.RESIZE) { writeInt(display); writeInt(w); writeInt(h); writeInt(dpi) }
    fun release(b: IBinder, display: Int) = call(b, CardShell.RELEASE) { writeInt(display) }
    /** Whether the app started on [display]; [card] is told when it has gone from there. Waits for `am`: not on the main thread. */
    fun launch(b: IBinder, display: Int, component: String, card: IBinder) =
        call(b, CardShell.LAUNCH, reply = true) { writeInt(display); writeString(component); writeStrongBinder(card) } == 1
    /** Whether [pkg]'s task [task], moved from Android's own display, is on [display]; [card] is told when it has gone. Waits: not on the main thread. */
    fun move(b: IBinder, display: Int, task: Int, pkg: String, card: IBinder) =
        call(b, CardShell.MOVE, reply = true) { writeInt(display); writeInt(task); writeString(pkg); writeStrongBinder(card) } == 1
    fun touch(b: IBinder, display: Int, e: MotionEvent) = call(b, CardShell.TOUCH) { writeInt(display); e.writeToParcel(this, 0) }
    fun back(b: IBinder, display: Int) = call(b, CardShell.BACK) { writeInt(display) }
    /**
     * [display]'s mirror cut to the card's [w] x [h] with [radius] corners, and turned by
     * [degrees], clockwise, about the card's centre: all in the display's pixels. With Lunacy's
     * [frame] (its vsync id, or 0 if not known), whose hole it goes with.
     */
    fun shape(b: IBinder, display: Int, degrees: Float, w: Int, h: Int, radius: Float, frame: Long) = call(b, CardShell.SHAPE) {
        writeInt(display); writeFloat(degrees); writeInt(w); writeInt(h); writeFloat(radius); writeLong(frame)
    }
    /** The focus back to Lunacy's display, if a card's display has it. */
    fun focusShell(b: IBinder) = call(b, CardShell.FOCUS_SHELL) {}

    /**
     * A mirror of [display]'s windows, for the card to show and release; null if CardShell
     * couldn't make one. Waits: not on the main thread. Android cards exist from Android 14
     * (AndroidCards.supported).
     */
    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun mirror(b: IBinder, display: Int): SurfaceControl? {
        if (!b.isBinderAlive) return null
        val data = Parcel.obtain()
        val answer = Parcel.obtain()
        return try {
            data.writeInterfaceToken(CardShell.DESCRIPTOR)
            data.writeInt(display)
            if (!b.transact(CardShell.MIRROR, data, answer, 0)) return null
            answer.readException()
            if (answer.readInt() == 0) null else SurfaceControl.CREATOR.createFromParcel(answer)
        } catch (e: Exception) {
            Log.w(AndroidCards.TAG, "card shell call ${CardShell.MIRROR}: $e")
            null
        } finally {
            data.recycle(); answer.recycle()
        }
    }

    /** One call; one-way unless it has a [reply], which is an int. */
    private fun call(b: IBinder, code: Int, reply: Boolean = false, write: Parcel.() -> Unit): Int? {
        if (!b.isBinderAlive) return null
        val data = Parcel.obtain()
        val answer = if (reply) Parcel.obtain() else null
        return try {
            data.writeInterfaceToken(CardShell.DESCRIPTOR)
            data.write()
            if (!b.transact(code, data, answer, if (reply) 0 else IBinder.FLAG_ONEWAY)) return null
            answer?.let { it.readException(); it.readInt() }
        } catch (e: Exception) {
            Log.w(AndroidCards.TAG, "card shell call $code: $e")
            null
        } finally {
            data.recycle(); answer?.recycle()
        }
    }
}
