package org.webosarchive.lunacy.card

import android.content.Context
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import org.json.JSONObject
import org.webosarchive.lunacy.shell.SpunOutCards

/**
 * Android apps in webOS cards (AndroidTaskWindow), on Android 14 and later, through Shizuku-Next
 * (ShizukuCards). The owner sets them up on First Use's page and turns them on and off in
 * Screen & Lock, and they stay as left across restarts. Until Shizuku-Next is running and has
 * allowed Lunacy, an Android app opens as it always has. Never on together with webOS apps as
 * Android's cards (SpunOutCards), the opposite: turning either on turns the other off.
 */
object AndroidCards {
    const val TAG = "LunacyCard"
    /** Android 14: the first with every flag the card's display needs (CardShell.DISPLAY_FLAGS). */
    private const val MIN_SDK = 34
    private const val PREFS = "androidcards"

    /** Whether this Android can have them; below Android 14 nothing of them is offered. */
    val supported get() = Build.VERSION.SDK_INT >= MIN_SDK

    @Volatile var on = false
        private set

    /**
     * Whether [app], a launcher tile, opens in a card: an Android app's own tile (not a pinned
     * shortcut), with Android cards on and a CardShell there to make the card's display.
     * Otherwise Android opens it, as it always has.
     */
    fun opensInCard(app: AppInfo) = on && CardShellLink.current != null && app.androidComponent != null && app.androidShortcut == null

    /** What the shell does with what Android's tasks do (CardShell.lookAtTasks), on the main thread. */
    interface Shell {
        /** [pkg]'s task [task] came up over Lunacy on Android's own display: to its card, if it opens in one. */
        fun outside(pkg: String, task: Int)
        /** A card's [display] took the focus. */
        fun focused(display: Int)
    }

    /** The shell's, while it runs. */
    @Volatile var shell: Shell? = null

    /** Where CardShell tells Lunacy what Android's tasks did (CardShell.TASKS); only CardShell has it. Made when first asked for. */
    val tasks: Binder by lazy { object : Binder() {
        private val main = Handler(Looper.getMainLooper())
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = when (code) {
            CardShell.TASK_OUTSIDE -> { val task = data.readInt(); val pkg = data.readString().orEmpty(); main.post { if (on) shell?.outside(pkg, task) }; true }
            CardShell.CARD_FOCUSED -> { val display = data.readInt(); main.post { shell?.focused(display) }; true }
            else -> super.onTransact(code, data, reply, flags)
        }
    } }

    /** As the owner left them, at the system's start. */
    fun restore(context: Context) {
        if (supported && prefs(context).getBoolean("on", false)) set(context, true)
    }

    /** On or off, kept across restarts. Main thread. */
    fun set(context: Context, on: Boolean) {
        if (on) SpunOutCards.setOn(context, false)
        prefs(context).edit().putBoolean("on", on).apply()
        this.on = on
        if (on) ShizukuCards.start(context) else ShizukuCards.stop()
    }

    /** Whether First Use's page has been up, so the shell doesn't put it up again (ShellActivity.afterFirstUse). */
    fun asked(context: Context) = prefs(context).getBoolean("asked", false)
    fun setAsked(context: Context) = prefs(context).edit().putBoolean("asked", true).apply()

    /** How far setting them up has got: what First Use's page asks of the owner next (LunacyService). */
    enum class Stage { MISSING, OTHER, STOPPED, ALLOW, REFUSED, START, READY }

    /**
     * [shizuku] is the installed Shizuku's versionName, null if there is none (Shizuku-Next's
     * ends "-next"); [running], [allowed] and [refused] are what its server says; [attached],
     * whether the card shell is there, which it is only with Android cards on.
     */
    fun stage(shizuku: String?, running: Boolean, allowed: Boolean, refused: Boolean, attached: Boolean): Stage = when {
        shizuku == null -> Stage.MISSING
        !shizuku.endsWith("-next") -> Stage.OTHER
        !running -> Stage.STOPPED
        attached -> Stage.READY
        allowed -> Stage.START
        refused -> Stage.REFUSED
        else -> Stage.ALLOW
    }

    fun stage(context: Context): Stage = stage(ShizukuCards.installed(context), ShizukuCards.running(),
        ShizukuCards.allowed(), ShizukuCards.refused(), CardShellLink.current != null)

    /**
     * For permissions/status: `asked` where this Android can have them; `granted` once they
     * work; `on`; `spunOut`, the opposite choice, webOS apps as Android's cards; the [Stage]; and why the card shell isn't there though Shizuku-Next allows
     * Lunacy (`trouble`, ShizukuCards.trouble).
     */
    fun status(context: Context): JSONObject {
        if (!supported) return JSONObject().put("asked", false).put("granted", false)
        val stage = stage(context)
        return JSONObject().put("asked", true).put("granted", on && stage == Stage.READY).put("on", on)
            .put("spunOut", SpunOutCards.isOn(context)).put("stage", stage.name.lowercase())
            .put("trouble", ShizukuCards.trouble?.takeIf { stage == Stage.START } ?: JSONObject.NULL)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
