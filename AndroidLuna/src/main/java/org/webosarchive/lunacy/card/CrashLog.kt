package org.webosarchive.lunacy.card

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What a tester's log needs to say about Lunacy stopping, for Device Info's Save a Log
 * ([LogExport]). Android's log alone doesn't: it is a small ring that Lunacy fills quickly, so a
 * crash from a while ago has rolled off it by the time the log is saved, and a native crash's
 * report, or Android ending Lunacy for memory, is written by another process that an app may
 * not read (2026-12-07, a tester's "it crashes over and over").
 *
 * - [install]: an uncaught Java exception is written to a file of Lunacy's own before the
 *   process goes, on every Android version; the last [KEEP] are kept.
 * - [writeExitReasons]: Android's own record of why Lunacy's processes ended (Android 11 and
 *   later): a crash, a native crash, an ANR (with its thread dump), low memory, the user.
 */
object CrashLog {
    private const val KEEP = 5
    private const val TRACE_LIMIT = 64 * 1024

    private fun dir(context: Context) = File(context.filesDir, "crashes")
    private fun stamp(ms: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(ms))

    /** Wraps the default handler: the crash is written down, then Android handles it as before. */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try { record(app, thread, e) } catch (_: Throwable) {}
            previous?.uncaughtException(thread, e)
        }
    }

    private fun record(context: Context, thread: Thread, e: Throwable) {
        val d = dir(context)
        if (!d.isDirectory && !d.mkdirs()) return
        val now = System.currentTimeMillis()
        val name = "crash-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now)) + "-" + Process.myPid() + ".txt"
        PrintWriter(File(d, name)).use { w ->
            w.println("Crashed ${stamp(now)}")
            w.println("Process ${processName(context)} (pid ${Process.myPid()}), thread ${thread.name}")
            w.println("Lunacy ${version(context)}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            w.println()
            e.printStackTrace(w)
        }
        d.listFiles { f -> f.name.startsWith("crash-") }?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
    }

    /** The crashes [install] wrote down, newest first, or a line saying there are none. */
    fun writeRecorded(context: Context, w: Writer) {
        val files = dir(context).listFiles { f -> f.name.startsWith("crash-") }?.sortedByDescending { it.name }.orEmpty()
        if (files.isEmpty()) { w.write("None recorded.\n"); return }
        for (f in files) {
            w.write("--- ${f.name} ---\n")
            f.bufferedReader().use { it.copyTo(w) }
            w.write("\n")
        }
    }

    /** Android's record of why Lunacy's processes ended, newest first (Android 11 and later). */
    fun writeExitReasons(context: Context, w: Writer) {
        if (Build.VERSION.SDK_INT < 30) { w.write("Android keeps this only from Android 11 on.\n"); return }
        val am = context.getSystemService(ActivityManager::class.java)
        val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 10)
        if (exits.isEmpty()) { w.write("None recorded.\n"); return }
        for (x in exits) {
            w.write("${stamp(x.timestamp)}  ${reason(x.reason)}  ${x.processName} (pid ${x.pid})")
            w.write("  status ${x.status}, importance ${x.importance}, pss ${x.pss / 1024} MB, rss ${x.rss / 1024} MB\n")
            x.description?.takeIf { it.isNotBlank() }?.let { w.write("    $it\n") }
            // An ANR's trace is the thread dump, as text; a native crash's is a binary tombstone, left out.
            if (x.reason == ApplicationExitInfo.REASON_ANR) {
                runCatching { x.traceInputStream }.getOrNull()?.bufferedReader()?.use { r ->
                    val buf = CharArray(TRACE_LIMIT)
                    val n = r.read(buf)
                    if (n > 0) {
                        w.write("    ANR trace:\n"); w.write(buf, 0, n)
                        if (n == TRACE_LIMIT) w.write("\n    (cut at ${TRACE_LIMIT / 1024} KB)")
                        w.write("\n")
                    }
                }
            }
        }
    }

    private fun reason(r: Int) = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "CRASH (Java)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH (native)"
        ApplicationExitInfo.REASON_ANR -> "ANR (not responding)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW MEMORY (Android reclaimed it)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE RESOURCE USE"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXITED ITSELF"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER REQUESTED (force stop, update)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER STOPPED"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION CHANGED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY DIED"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION FAILURE"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        // Added after Android 11, so by number: they compile against any SDK.
        14 -> "FROZEN (Android's freezer)"
        15 -> "PACKAGE STATE CHANGED"
        16 -> "PACKAGE UPDATED (installed over)"
        else -> "reason $r"
    }

    private fun processName(context: Context): String =
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).runningAppProcesses
            ?.firstOrNull { it.pid == Process.myPid() }?.processName ?: context.packageName

    @Suppress("DEPRECATION")
    private fun version(context: Context): String = runCatching {
        val i = context.packageManager.getPackageInfo(context.packageName, 0)
        "${i.versionName} (build ${org.webosarchive.lunacy.BuildConfig.BUILD_NUMBER}, versionCode ${i.versionCode})"
    }.getOrDefault("?")
}
