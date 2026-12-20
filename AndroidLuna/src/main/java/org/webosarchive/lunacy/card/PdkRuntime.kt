package org.webosarchive.lunacy.card

import android.content.Context
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The PDK runtime shipped in the APK (tools/build-pdk.sh): the glibc dynamic loader (the
 * 32-bit build) or a static qemu for 32-bit ARM (the 64-bit build), either of which lives
 * with the native libraries because it has to be exec'd, and the libraries, extracted from
 * the assets to the app's files the first time they are needed. The libraries folder is
 * laid out as a sysroot's /lib, with the loader in it by its own name, which is how qemu
 * finds an executable's interpreter (`-L`).
 */
class PdkRuntime(private val context: Context, val appsRoot: File, val screenWidth: Int, val screenHeight: Int, val dpi: Int,
                 val osVersion: String, val deviceName: String, val nduid: String,
                 /** The webOS root a start script runs in: busybox's commands, webOS's paths. */
                 val webos: WebosRoot? = null) {
    /**
     * The 32-bit glibc loader, for the native path. Both builds carry it; the 64-bit one uses
     * it only where the device can still run 32-bit code (a Galaxy Z Fold3 can, a Pixel Tablet
     * can't), and otherwise runs the app under qemu. Native is the TouchPad's own way and much
     * the faster, and qemu fails some apps a device runs (Docs/pdk.md, "Native on 64-bit").
     */
    val loader: File? = File(context.applicationInfo.nativeLibraryDir, "libld-linux.so")
        .takeIf { it.canExecute() && android.os.Build.SUPPORTED_32_BIT_ABIS.isNotEmpty() && !forceEmulated(context) }
    val emulator: File? = File(context.applicationInfo.nativeLibraryDir, "libqemu-arm.so").takeIf { it.canExecute() }
    /** The native path's guard on Android 10 and later (LunaRuntimes/pdk/enosys). */
    val enosys: File? = File(context.applicationInfo.nativeLibraryDir, "libenosys.so").takeIf { it.canExecute() }
    /** A start script's shell, and the preload that runs the script's webOS binaries (LunaRuntimes/pdk/execpdk). */
    val busybox: File? = File(context.applicationInfo.nativeLibraryDir, "libbusybox.so").takeIf { it.canExecute() }
    val execPdk: File? = File(context.applicationInfo.nativeLibraryDir, "libexecpdk.so").takeIf { it.isFile }
    val libDir: File? by lazy { extract() }
    /** The emulator's own libraries, extracted beside the runtime (64-bit build). */
    val qemuLibDir: File? by lazy { libDir?.let { File(it.parentFile, "qemu-lib").takeIf { d -> d.isDirectory } } }
    val available get() = loader != null || emulator != null
    /** PDL_GetHardwareID: HARDWARE_TOUCHPAD (601) on the TouchPad profile, HARDWARE_PRE_3 (501) on the phone one. */
    val hardwareId get() = if (screenWidth >= screenHeight) 601 else 501
    /** How this build runs a PDK app, for Device Info and the log. */
    val how get() = when { loader != null -> "native"; emulator != null -> "emulated"; else -> "unavailable" }

    companion object {
        /**
         * A development switch: `files/pdk/emulate` present runs PDK apps under qemu even where
         * the device runs 32-bit code, so the emulated path can be worked on with a device that
         * runs both (and compared with native on the same machine).
         */
        fun forceEmulated(context: Context) = File(context.filesDir, "pdk/emulate").exists()
        private const val PT_GNU_STACK = 0x6474e551L
        private const val PT_INTERP = 3L
        private const val PF_X = 1
        /** The loader webOS's binaries name, which the runtime provides (pdk/lib/ld-linux.so.3). */
        private const val LOADER = "/lib/ld-linux.so.3"

        /** [f], an installed app's file under [appsRoot], by its webOS path; null for any other. */
        fun webosPath(f: File, appsRoot: File): String? {
            val rel = f.path.removePrefix(appsRoot.path)
            return if (rel != f.path && rel.startsWith("/")) "/" + AppServer.APPS.trimEnd('/') + rel else null
        }

        /** Whether a package's file is a script (`#!`), run by its interpreter. */
        fun isScript(f: File): Boolean = head(f, 2).contentEquals(byteArrayOf('#'.code.toByte(), '!'.code.toByte()))

        private fun isElf(f: File): Boolean = head(f, 4).contentEquals(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()))

        private fun head(f: File, n: Int): ByteArray =
            runCatching { f.inputStream().use { s -> ByteArray(n).also { if (s.read(it) != n) return ByteArray(0) } } }.getOrDefault(ByteArray(0))

        /** The other binaries in a main binary's folder, readied as main is. */
        fun readySiblings(main: File) {
            main.parentFile?.listFiles()?.filter { it.isFile && it != main && !it.name.startsWith(".lunacy.") && !it.name.contains(".so") && isElf(it) }
                ?.forEach { it.setExecutable(true, false); runnable(it) }
        }

        /**
         * A 2010 toolchain left many PDK binaries asking for an executable stack
         * (`PT_GNU_STACK` with its execute bit), usually from one assembly file without a
         * `.note.GNU-stack` section, and Android refuses an app's process that: "cannot
         * enable executable stack as shared object requires: Permission denied" (Transformers
         * G1, 2026-10-02). The one mechanical fix `execstack -c` makes, applied to every PDK
         * binary that asks: the flag cleared in a copy beside the original, named after it
         * with a `.lunacy.` prefix, so a game that finds its data from its own path still
         * does. The package's own file is never written to. Returns the original when it
         * doesn't ask, or isn't an ELF the shell can read.
         *
         * The copy also names webOS's loader, /lib/ld-linux.so.3, as its interpreter when the
         * binary names another: qemu (a 64-bit-only device) loads the interpreter the binary
         * names, and webOS CE's IM transport names CE's own, /media/cryptofs/synergy-glibc/lib/
         * ld-linux.so.3, which Lunacy doesn't have, so it exited at once on the Pixel Tablet
         * (2026-10-13). The native path runs the loader itself and never reads the name.
         *
         * With [direct], the path of the loader, the copy can also be run by the kernel itself
         * (the heap where webOS had it, [readied]).
         */
        fun runnable(original: File, direct: String? = null): File {
            try {
                val bytes = readied(original, direct) ?: return original
                val copy = File(original.parentFile, ".lunacy." + original.name)
                if (writeIfStale(copy, original, bytes))
                    Log.i(AppServer.TAG, "pdk: running a copy of ${original.name} without an executable stack and with webOS's loader")
                copy.setExecutable(true, false)
                return copy
            } catch (e: Exception) {
                Log.w(AppServer.TAG, "pdk: couldn't read ${original.name}'s headers: $e"); return original
            }
        }

        /**
         * [original]'s bytes with the executable-stack flag cleared and webOS's loader named as
         * its interpreter, or null when it needs neither (or isn't a 32-bit ELF).
         *
         * With [direct], the loader's own path is added at the end of the copy, and the
         * interpreter's header points the kernel at it, so the kernel can run the copy itself:
         * the kernel reads the interpreter's path from the file, and glibc's loader reads the
         * name above where the program is mapped. Run that way, the heap starts just after the
         * program, as on webOS; when the loader is run as the program, a kernel before about 4.19
         * puts the heap after the loader, above 2 GB, and Classic's Palm OS engine takes any
         * pointer there for an invalid handle (Docs/pdk.md, "6n"). The preload decides.
         */
        private fun readied(original: File, direct: String? = null): ByteArray? {
            val bytes = original.readBytes()
            if (bytes.size < 52 || bytes[0] != 0x7f.toByte() || bytes[1] != 'E'.code.toByte() || bytes[4] != 1.toByte()) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val phoff = bb.getInt(28); val phentsize = bb.getShort(42).toInt(); val phnum = bb.getShort(44).toInt()
            var changed = false
            var interp = -1
            for (i in 0 until phnum) {
                val ph = phoff + i * phentsize
                if (ph < 0 || ph + 32 > bytes.size) break
                val type = bb.getInt(ph).toLong() and 0xffffffffL
                if (type == PT_INTERP) {
                    val off = bb.getInt(ph + 4); val size = bb.getInt(ph + 16)
                    if (off < 0 || size <= LOADER.length || off + size > bytes.size) continue
                    interp = ph
                    val name = String(bytes, off, size, Charsets.ISO_8859_1).substringBefore('\u0000')
                    if (name != LOADER) {
                        java.util.Arrays.fill(bytes, off, off + size, 0)
                        LOADER.toByteArray(Charsets.ISO_8859_1).copyInto(bytes, off)
                        changed = true
                    }
                    continue
                }
                if (type != PT_GNU_STACK) continue
                val flags = bb.getInt(ph + 24)
                if (flags and PF_X != 0) { bb.putInt(ph + 24, flags and PF_X.inv()); changed = true }
            }
            if (direct != null && interp >= 0) {
                val tail = (direct + "\u0000").toByteArray(Charsets.ISO_8859_1)
                val out = bytes.copyOf(bytes.size + tail.size)
                tail.copyInto(out, bytes.size)
                ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).apply { putInt(interp + 4, bytes.size); putInt(interp + 16, tail.size) }
                return out
            }
            return if (changed) bytes else null
        }

        /** Writes [bytes] to [copy] unless it is already [original]'s up-to-date copy; whether it wrote. */
        private fun writeIfStale(copy: File, original: File, bytes: ByteArray): Boolean {
            if (copy.isFile && copy.length() == bytes.size.toLong() && copy.lastModified() >= original.lastModified() && tailMatches(copy, bytes)) return false
            copy.writeBytes(bytes)
            return true
        }

        /** Whether [copy] ends as [bytes] do: the loader's path, which moves when Lunacy is reinstalled. */
        private fun tailMatches(copy: File, bytes: ByteArray): Boolean = runCatching {
            val n = minOf(512, bytes.size)
            java.io.RandomAccessFile(copy, "r").use { f ->
                val t = ByteArray(n); f.seek(copy.length() - n); f.readFully(t)
                t.contentEquals(bytes.copyOfRange(bytes.size - n, bytes.size))
            }
        }.getOrDefault(false)

        /** Whether [f] is a 32-bit ELF that asks for an executable stack (reads only its headers). */
        private fun asksExecutableStack(f: File): Boolean = runCatching {
            java.io.RandomAccessFile(f, "r").use { r ->
                val h = ByteArray(52)
                if (r.length() < 52) return false
                r.readFully(h)
                if (h[0] != 0x7f.toByte() || h[1] != 'E'.code.toByte() || h[2] != 'L'.code.toByte() || h[3] != 'F'.code.toByte() || h[4] != 1.toByte()) return false
                val hb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
                val phoff = hb.getInt(28).toLong(); val phentsize = hb.getShort(42).toInt(); val phnum = hb.getShort(44).toInt()
                if (phoff <= 0 || phentsize < 32 || phnum <= 0 || phoff + phentsize.toLong() * phnum > r.length()) return false
                val ph = ByteArray(phentsize * phnum)
                r.seek(phoff); r.readFully(ph)
                val pb = ByteBuffer.wrap(ph).order(ByteOrder.LITTLE_ENDIAN)
                (0 until phnum).any { i ->
                    (pb.getInt(i * phentsize).toLong() and 0xffffffffL) == PT_GNU_STACK && pb.getInt(i * phentsize + 24) and PF_X != 0
                }
            }
        }.getOrDefault(false)

        /** The folder of [main]'s shadow ([shadowed]) in its app's folder. */
        private const val SHADOW = ".lunacy.shadow"

        /**
         * The same fix as [runnable] for an app's own libraries, which can't be given a
         * `.lunacy.` copy: the loader finds a library by its file name, through the binary's
         * `$ORIGIN`-relative RPATH, and the libraries of Classic (MotionApps' Palm OS engine,
         * 2026-12-20) have no SONAME, so a renamed copy would only bring the original in after
         * it. Instead, when any library in the app's folder asks for an executable stack, the
         * binary runs from a shadow of the folder, `.lunacy.shadow` in it: each library that
         * asks is there as a copy with the flag cleared, under its own name; the binary is there
         * as [runnable] would run it; and every other file and folder is a link to the
         * package's own. The loader takes `$ORIGIN` from the path it was given without
         * resolving links, so the binary's RPATH reaches the cleared copies. Returns the binary
         * in the shadow, or null when no library asks (the shadow, if any, is removed).
         *
         * A library that really ran code on its stack would fault with the flag cleared, as a
         * binary would; none seen does (Classic's two have no cache flush, which code written
         * to the stack needs on ARM).
         */
        fun shadowed(appDir: File, main: File, direct: String? = null): File? {
            val shadow = File(appDir, SHADOW)
            return try {
                val asking = appDir.walkTopDown().onEnter { it == appDir || !it.name.startsWith(".lunacy.") }
                    .filter { it.isFile && it.name.contains(".so") && !it.name.startsWith(".lunacy.") && asksExecutableStack(it) }
                    .map { it.relativeTo(appDir).path }.toSet()
                if (asking.isEmpty()) { remove(shadow); return null }
                val mainRel = main.relativeTo(appDir).path
                // The folders on the way to each file that differs are real; all else is a link.
                val realDirs = (asking + mainRel).flatMap { rel ->
                    generateSequence(File(rel).parent) { File(it).parent }.toList()
                }.toSet() + ""
                // Parents first: a folder that was a link is replaced before anything is made in it.
                for (dir in realDirs.sortedBy { it.length }) {
                    val from = if (dir.isEmpty()) appDir else File(appDir, dir)
                    val to = if (dir.isEmpty()) shadow else File(shadow, dir)
                    if (isLink(to) || to.exists() && !to.isDirectory) remove(to)
                    to.mkdirs()
                    val names = from.list().orEmpty().filter { !(dir.isEmpty() && it == SHADOW) }.toSet()
                    // Whatever the package no longer has goes.
                    to.list().orEmpty().filter { it !in names }.forEach { remove(File(to, it)) }
                    for (name in names) {
                        val rel = if (dir.isEmpty()) name else "$dir/$name"
                        val src = File(from, name); val dst = File(to, name)
                        when {
                            rel in realDirs -> {}
                            rel in asking || rel == mainRel -> {
                                val bytes = readied(src, direct.takeIf { rel == mainRel })
                                if (bytes == null) link(dst, src)
                                else {
                                    if (isLink(dst) || dst.isDirectory) remove(dst)
                                    if (writeIfStale(dst, src, bytes)) Log.i(AppServer.TAG, "pdk: ${src.name} in the shadow without an executable stack")
                                    if (rel == mainRel) dst.setExecutable(true, false)
                                }
                            }
                            else -> link(dst, src)
                        }
                    }
                }
                File(shadow, mainRel)
            } catch (e: Exception) {
                Log.w(AppServer.TAG, "pdk: couldn't shadow ${appDir.name}: $e"); null
            }
        }

        /** Removes [f], never following a link: the shadow's links lead into the package. */
        private fun remove(f: File) {
            if (!isLink(f) && f.isDirectory) f.listFiles()?.forEach { remove(it) }
            f.delete()
        }

        private fun isLink(f: File) = runCatching { android.system.Os.lstat(f.path).st_mode and 0xF000 == 0xA000 }.getOrDefault(false)

        /** [dst] as a link to [src], unless it already is one. */
        private fun link(dst: File, src: File) {
            if (isLink(dst) && runCatching { android.system.Os.readlink(dst.path) }.getOrNull() == src.path) return
            remove(dst)
            android.system.Os.symlink(src.path, dst.path)
        }
    }

    /**
     * A start script readied to run as LunaSysMgr ran it, or null when this build can't: a copy
     * beside it, `.lunacy.<name>` so its own folder is still `dirname $0`, with webOS's paths
     * pointed into the webOS root as a package script's are ([WebosRoot.mapPaths]); and every
     * webOS binary in the app's folder given its execute bit and, where it needs one, its
     * runnable copy ([runnable]), since the script may run any of them.
     */
    fun scriptCopy(original: File, appDir: File): File? {
        val root = webos ?: return null
        root.prepare()
        if (busybox == null || execPdk == null || !File(root.root, "bin/sh").exists()) {
            Log.w(AppServer.TAG, "pdk: no shell for ${original.name} in this build"); return null
        }
        appDir.walkTopDown().filter { it.isFile && !it.name.startsWith(".lunacy.") && !it.name.contains(".so") && isElf(it) }.forEach {
            it.setExecutable(true, false); runnable(it)
        }
        val copy = File(original.parentFile, ".lunacy." + original.name)
        copy.writeText(root.mapPaths(original.readText()))
        copy.setExecutable(true, false)
        return copy
    }

    /** The "alias target" lines of an asset, as symlinks in dir. */
    private fun links(dir: File, asset: String) {
        runCatching { context.assets.open(asset).bufferedReader().readLines() }.getOrNull()?.forEach { line ->
            val (alias, target) = line.trim().split(Regex("\\s+")).takeIf { it.size == 2 } ?: return@forEach
            val f = File(dir, alias)
            f.delete()
            runCatching { android.system.Os.symlink(target, f.path) }
                .onFailure { Log.w(AppServer.TAG, "pdk: no alias $alias -> $target: ${it.message}") }
        }
    }

    private fun extract(): File? {
        val dir = File(context.filesDir, "pdk/lib")
        val stamp = File(dir, ".version")
        // The build's own id, so a new runtime replaces an extracted one (the NOTICE alone
        // stayed the same across rebuilds and left stale libraries behind).
        val notice = (runCatching { context.assets.open("pdk/BUILD").bufferedReader().readText() }.getOrNull() ?: "") +
            (runCatching { context.assets.open("pdk/NOTICE").bufferedReader().readText() }.getOrNull() ?: return null)
        if (stamp.exists() && stamp.readText() == notice) return dir
        dir.mkdirs()
        val names = context.assets.list("pdk/lib").orEmpty()
        if (names.isEmpty()) return null
        for (n in names) context.assets.open("pdk/lib/$n").use { s -> File(dir, n).outputStream().use { s.copyTo(it) } }
        // Other names apps link the same libraries by (libSDL.so, libdl.so...): symlinks.
        links(dir, "pdk/aliases")
        // The system fonts, where webOS kept them: apps open them by path with SDL_ttf
        // (/usr/share/fonts/PreludeCondensed-Medium.ttf). Laid down once per runtime.
        val fonts = File(context.filesDir, "webos/usr/share/fonts").also { it.mkdirs() }
        for (n in context.assets.list("luna/fonts").orEmpty()) if (n.endsWith(".ttf"))
            context.assets.open("luna/fonts/$n").use { s -> File(fonts, n).outputStream().use { s.copyTo(it) } }
        // The TouchPad's other fonts, by its names (arial.ttf...): free stand-ins (pdk/fonts/NOTICE).
        for (n in context.assets.list("pdk/fonts").orEmpty()) {
            if (n == "aliases") continue
            context.assets.open("pdk/fonts/$n").use { s -> File(fonts, if (n == "NOTICE") "NOTICE.stand-ins" else n).outputStream().use { s.copyTo(it) } }
        }
        links(fonts, "pdk/fonts/aliases")
        val qemuLibs = context.assets.list("pdk/qemu-lib").orEmpty()
        if (qemuLibs.isNotEmpty()) {
            val q = File(dir.parentFile, "qemu-lib").also { it.mkdirs() }
            for (n in qemuLibs) context.assets.open("pdk/qemu-lib/$n").use { s -> File(q, n).outputStream().use { s.copyTo(it) } }
        }
        stamp.writeText(notice)
        Log.i(AppServer.TAG, "pdk: runtime extracted, ${names.size} libraries")
        return dir
    }
}
