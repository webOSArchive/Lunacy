# PDK apps

Started 2026-10-02 with Commander Keen (`com.cmdrkeen.game` 1.6.0, CloneKeen for the
TouchPad), which codepoet picked as a light first case. What was learnt, what was built, and
how the rest of the PDK could follow. Fidelity matters less here than on the shell
(codepoet): the goal is that the apps run.

## 1. What a PDK app is

A webOS PDK app is a Linux ELF executable: 32-bit ARMv7, Thumb-2, VFPv3 and NEON, the
**soft-float ABI** (`readelf`: "soft-float ABI", `Tag_ABI_HardFP_use: Deprecated`),
dynamically linked against **glibc** (`/lib/ld-linux.so.3`, the TouchPad's is glibc 2.8 from
CodeSourcery's 2010 toolchain; the PDK's device libs are 2.5), **SDL 1.2** (Palm's build,
`libSDL-1.2.so.0.11.2`, with `SDL_image`, `SDL_mixer`, `SDL_ttf`, `SDL_net`), **libpdl** (Palm's
PDL API: 84 functions, listed in `/opt/PalmPDK/include/PDL*.h`), and for 3D games `libGLESv2`
or `libGLES_CM`. Palm's SDL has no video driver of its own in the usual sense: it rendered
through `libnapp` and `libPiranha`, LunaSysMgr's native-window and 2D libraries, which is
the one part that cannot come across.

Keen's own surface, measured with `nm -D`: 85 undefined symbols in all. 22 are `SDL_`
(a 2D software renderer: `SDL_SetVideoMode`, `SDL_UpperBlit`, `SDL_Flip`, `SDL_SoftStretch`,
`SDL_OpenAudio`, `SDL_PollEvent`, …), 3 are `PDL_` (`PDL_Init`, `PDL_GesturesEnable`,
`PDL_SetTouchAggression`), none are `Mix_` although it links SDL_mixer, none are C++, and
the rest are glibc 2.4 and the compiler's `__aeabi_*` helpers. It asks for a 1024 × 768
full-screen mode and draws a 320 × 240 game surface into it.

## 1a. The corpus

Every package in the mirror of appcatalog.webosarchive.org (4,318 ipks, scanned 2026-10-02 for
`"type": "pdk"` or `"game"` and the main binary's `NEEDED` list):

| | apps |
|---|---|
| PDK and game apps | **729** (111 of them typed `game`) |
| 2D only, no GLES | **151**: EA's Worms and Game of Life, the explusalpha emulators (SNES9x, NES, GBA, Genesis, …), Grave Defense, Keen and more |
| OpenGL ES 1.x (`libGLES_CM`) | **473** |
| OpenGL ES 2 (`libGLESv2`) | **122** |
| link `SDL_mixer` / `SDL_image` / `SDL_ttf` / `SDL_cinema` / `SDL_net` | 461 / 306 / 141 / 143 / 113 |
| no SDL at all | 101 (plugins and odd ones) |
| C++ runtime | 574 |

So the 2D path reaches about a fifth of the catalogue, and the GLES 1.1 stream two thirds more
(SDL_image, SDL_ttf and SDL_net are built since, section 5b). GLES 2 is the last fifth.

## 2. What runs where

| | Nexus 5 (Snapdragon 800) | HP 10 G2, Nexus 7 2012 | Pixel Tablet, most phones since 2023 |
|---|---|---|---|
| CPU | ARMv7, NEON, VFPv3/4 | 32-bit ARMv7 | ARMv8, **64-bit only**: no 32-bit mode at all |
| The binary as shipped | runs | should run (not yet tried) | can't execute |

The Android 5 test devices are the same CPU class as webOS hardware and run the binaries
as they are; the 64-bit-only SoCs need the emulation path below.

**Proof, 2026-10-02.** Keen's binary, unchanged, ran on the Nexus 5's Android 6 kernel
through Debian's glibc 2.36 for armel with SDL 1.2.15 built with its dummy video and audio
drivers: the loader loaded it, every symbol resolved, it read its data files and ran its
game loop until killed. The same runs on this machine under `qemu-arm-static`, which is the
desk-side test bed.

The one Android rule that matters: the glibc **loader has to be exec'd**, and Android lets an
app exec files from its native-library directory on every version, and from its own data
directory only while it targets API 28 or lower. So `ld-linux.so.3` ships as
`libld-linux.so` in `jniLibs`, and everything else (the libraries, the app's binary) is only
mmap'd by it, which is allowed. The 32-bit flavour targets 24; this is a ratchet item for
later targets (architecture.md, "Platform target").

## 3. How Lunacy runs one

**The process.** `PdkHost` starts `libld-linux.so --library-path <runtime> <app>/<main>` in
the app's folder, with the SDL and PDL drivers pointed at it by environment variables.
The runtime is Debian bookworm's armel glibc, libgcc, libstdc++ and zlib (each with its
NOTICE), SDL 1.2.15 rebuilt with Lunacy's drivers, and Lunacy's own libpdl; all built by
`AndroidLuna/tools/build-pdk.sh` with the NDK's clang targeting `armv7-linux-gnueabi`
against the Debian sysroot, into `local-assets/pdk` and `local-jni/armeabi-v7a`. The
libraries are extracted from the assets to `files/pdk/lib` at first use.

**The screen.** SDL's video driver (`LunaRuntimes/pdk/sdl-lunacy`) makes the screen surface
a file both sides mmap (`files/pdk/fb/<id>`), 32-bit R G B X in memory, which is what an
Android `ARGB_8888` bitmap holds, so a frame is `copyPixelsFromBuffer` and a draw. `SDL_Flip`
and `SDL_UpdateRects` send one message; the host copies the file into the bitmap the view
isn't showing and swaps. The view keeps the app's aspect in the card, letterboxed.

**Input.** The host sends each finger down the socket in the app's screen px; the driver's
event pump posts them as SDL mouse events, the first finger as SDL's own mouse and every
finger's events carrying its index in `which`, as Palm's SDL did for multi-touch. The back
gesture is an Escape key, as Palm's SDL gave it. Keys arrive as SDL keysyms.

**Sound.** The audio driver sends each mixed buffer down a second connection; the host plays
it through an `AudioTrack`. The socket's buffering paces the app.

**PDL.** Lunacy's libpdl (`LunaRuntimes/pdk/libpdl/pdl.c`, built against Palm's headers)
answers from the environment the shell set (screen metrics, OS version, device name,
nduid, language, the app's paths) and sends the rest as JSON to the host: orientation
(`PDL_SetOrientation` turns the card), vibration, gestures, the screen timeout. Not yet
carried: `PDL_ServiceCall` (the bus), sensors, purchases. The JS side of a hybrid app is in
§6c.

**The card.** `PdkWindow` is an `AppWindow` that never loads a page, with the frame view as
its child, so the card layer sizes, scales, thumbnails and closes it as any card. The
loading card goes at the first frame. The process ending closes the card.

## 4. The wire protocol

In `LunaRuntimes/pdk/sdl-lunacy/lunacy_protocol.h`, mirrored in `PdkHost`. Every message is
three little-endian uint32s, type, a, length, then the payload. Connections on one
abstract Unix socket, told apart by a first byte: `V` for video, input and PDL, `A` for
audio, `P` for libpdl's own requests, `G` for the GL stream (blocking, with the shell's
answers coming back on it: swap acknowledgements, read pixels, GLES 2 query results), `J` for
a hybrid app's plugin's JS link (§6c). The shell writes to the app from a sender thread,
never the main thread.

## 5. Approaches for the rest, none ruled out

1. **Run the binary** (built): every 32-bit ARM device. The cheapest path and the exact
   original code. What it needs per library: an SDL 1.2 built against the shell (done),
   `SDL_image`/`SDL_mixer`/`SDL_ttf` built the same way (not yet; a Keen-era game links
   `SDL_mixer` without calling it, so a placeholder stands in), and for 3D games an
   `libGLESv2` that reaches the GPU. GLES across processes is the hard one: either render
   in the app's process into a buffer the shell reads (a software GLES, slow), or give the
   process a real EGL surface, which means the Android `Surface` crossing a process
   boundary, which binder can do but a plain process can't. Worth measuring how many PDK
   apps are 2D first.
2. **Emulate** on 64-bit-only and Intel devices: `qemu-user` for 32-bit ARM runs the same
   runtime and binary, as it does on this machine, at a cost in speed that a 2011 game may
   well afford. codepoet's thought of a **separate compatibility APK** fits here: the
   emulator and the runtime are big, most users on 32-bit devices won't need them, and a
   companion APK (like the keyboard) could carry them and be invoked by the shell over an
   intent and the same socket.
3. **Recompile** where source exists: CloneKeen is GPL and its source is on the net, as is
   much of what the PDK community ported (ScummVM, DOSBox, Quake). An NDK build of SDL 1.2
   against the Lunacy drivers would let those run natively on every ABI, without glibc.
4. **A loader in-process** (apkenv in reverse): resolve the binary's imports against bionic
   plus shims. Keen's 85 symbols say it's smaller than it sounds for simple apps, but glibc
   ABI details (FILE, pthread types, TLS) make it a long tail; the running-glibc route
   avoids all of it, so this is the fallback if exec is ever closed off.

**Android 10 and later: the native path under `libenosys.so`** (2026-10-05). Android's app
seccomp policy refuses a 32-bit process `set_robust_list` (338) and `rseq` (398), and kills it
for asking (SIGSYS, exit 159). Debian's glibc 2.36 makes both as its loader sets up the first
thread, before the program's first line, so every PDK app died at once on Android 12 and 14.
glibc goes on without either when the kernel says it hasn't the call; the trouble is only
that Android kills instead of saying so. A SIGSYS handler in the preload can't answer for it:
the loader's calls come before any preload is loaded, and glibc makes `set_robust_list` again
as each new thread starts, with every signal blocked, where a SIGSYS kills whatever the
handler (Fieldrunners died that way). Patching the two calls out of the loader got it through
startup and no further.

So from Android 10 the 32-bit build starts a native app through `libenosys.so`
(`LunaRuntimes/pdk/enosys/`), a small bionic program that runs it as its ptrace child and
answers each refused call with -ENOSYS, logging each number once. The kernel stops the app
only for a refused call, a signal, a new thread or the exec; its other calls run untraced, so
games keep the TouchPad's 60 frames/s. Measured natively, where qemu had been the only way:
Tiger Woods, Fieldrunners and Where's My Water at 60 frames/s on a Kyocera tablet (Android 12,
Adreno 620); Where's My Water on a Galaxy Tab A7 Lite (Android 14) at 60 frames/s, where under
qemu it played at about 6 and took 20 to 65 s to load each level. Older Android starts the
loader directly, as before. A debugger can't attach to an app the helper is tracing.

## 5a. 64-bit-only devices: the emulated path, measured on the Pixel Tablet

Three things were learnt the hard way, each with `qemu-user`'s `-strace` or by elimination:

- **Debian's static qemu (glibc) can't run inside an app.** It starts from `adb shell`, and
  runs Keen to the point of asking for the shell's socket, but started by Lunacy it dies with
  SIGSYS: glibc's startup makes calls Android's app seccomp policy doesn't list (`rseq`, and
  more that the nested trace couldn't show). Termux's qemu, built against bionic, runs under
  the app's sandbox, so that is the one shipped (`libqemu-arm.so` with its 24 libraries in
  `qemu-lib/`, from packages.termux.dev).
- **The same seccomp killed every package script on Android 10 and later.** The prebuilt
  busybox binaries (busybox.net's armv7, Alpine's arm64) call `setuid` and `setgid` as every
  applet starts, and both are on bionic's blocklist: exit 159, no output, before the first
  line. `tools/build-busybox.sh` builds busybox for both ABIs with `FEATURE_SUID` off, and
  `fetch-assets.sh` keeps that build. Keen's postinst then ran clean on the tablet - under
  Android's own `/system/bin/sh`, it turned out: the static glibc build still died of
  SIGSYS in glibc's own startup, so the tablet's root had no busybox commands and a postinst
  that used one (webOS Account's `mount`) failed. Since 2026-10-03 the script builds against
  bionic ([BUILDING.md](../BUILDING.md)), and every system call is one Android makes itself.
- **And then the prebuilts came back.** `fetch-assets.sh` empties `local-jni/` before it
  looked there for the marker saying busybox had been built, so every run after 0.5.0 quietly
  put the prebuilt busyboxes back - and emptied the PDK runtime with them. Found 2026-10-05
  on the Pixel Tablet, where every novacom `run` died with exit 159. The build now lives in
  `local-build/busybox/out/`, which `fetch-assets.sh` builds when it is missing and copies
  from on every run, and `fetch-assets.sh` runs `build-pdk.sh` at its end.
- **qemu checks the execute bit**, and the installer keeps a package's files as they came,
  with none; the binary was "Exec format error" until `PdkHost` sets it before launch.
- qemu needs the program run as the program (`qemu-arm -L <runtime> <binary>`), not the
  loader as the program: run that way its fixed mappings land on the loader's and it crashes.

The runtime folder doubles as qemu's sysroot: `files/pdk/lib` holds `ld-linux.so.3` by its
own name, so `-L files/pdk` finds `/lib/ld-linux.so.3` and the libraries beside it.

**Result, 2026-10-02:** Keen plays on the Pixel Tablet in a Lunacy card, the same binary
as on the Nexus 5, through Termux's qemu: the title screen, then its demo level running.
Speed not yet measured; the demo looked smooth in screenshots. Apps of this size are well
within what a Tensor G2 emulates; a GLES game under emulation would still have the GL path
to cross.

## 5b. Transformers G1: Awakening, the second app

codepoet's pick for generalising: `com.glu.app.transg1` 1.2.0, a Glu game typed `game`, PIE,
linking **OpenGL ES 1.1** (85 `gl*` calls, `libGLES_CM`), SDL (15 calls, among them
`SDL_SetVideoMode` with `SDL_OPENGL`, `SDL_GL_SwapBuffers`, timers and mutexes), SDL_mixer (8
`Mix_*` calls: music and channels), `libSDL_cinema` (Palm's video player, 6 `CIN_*` calls, for
its intro movie) and 5 PDL calls (`SetOrientation`, `ScreenTimeoutEnable`, `NotifyMusicPlaying`,
`LaunchBrowser`, `Quit`). SDL_mixer is built now. What it still needs is the GL path:

- Our SDL driver takes an `SDL_OPENGL` mode once it has `GL_LoadLibrary`, `GL_GetProcAddress`,
  `GL_MakeCurrent` and `GL_SwapBuffers`; SDL otherwise refuses with "OpenGL not available".
- A `libGLES_CM.so` in the app's process that **serialises** the 85 calls down the socket,
  copying the client-side arrays each draw references (the pointer semantics are known), and
  a GLES 1.1 context in the shell, on a `TextureView` in the card, that replays them. Indirect
  rendering, as GLX did it; 150-odd functions in the full API, 85 for this game. Readbacks
  (`glReadPixels`, `glGetError`, `glGetIntegerv`) are round trips.
- `libSDL_cinema`: Palm's API, the shell plays the movie with Android's player (§6j).

**Stage one, done 2026-10-02 (evening):** Transformers runs to its render loop on the Nexus 5
and under qemu on the desk, against a *logging* `libGLES_CM.so` generated from the PDK's
own GLES 1.1 headers (`LunaRuntimes/pdk/libgles/gen_gles1.py`, 283 functions, queries
answered plausibly). Getting there, in order, each found with `LD_DEBUG=bindings` or
gdb through qemu's stub:

1. `SDL_Init` refused a subsystem flag because the build had `--disable-joystick`; enabled,
   with no devices behind it (codepoet: joystick support came late to webOS and few games
   use it - this is only so the flag is accepted).
2. `SDL_GL_SetAttribute(17, 1)` was refused: Palm's SDL added `SDL_GL_RETAINED_BACKING`
   (16), `SDL_GL_CONTEXT_MAJOR_VERSION` (17), `_MINOR_VERSION` (18) and moved
   `SDL_GL_SWAP_CONTROL` to 19; and a `SDL_OPENGLES` mode flag (0x40). Accepted now, and
   `GetAttribute` answers a GLES 1.1 context.
3. The binary asked for an executable stack (`PT_GNU_STACK` RWE), which Android refuses an
   app outright: the host runs a copy beside it with the flag cleared (`.lunacy.<name>`),
   the one change `execstack -c` makes; the package's file is untouched.
4. `/proc/self/exe` named the loader, so the game built its data path from the wrong place
   and aborted: `liblunacy-preload.so` (LD_PRELOAD) answers that link with the binary.
5. SDL clears the screen surface it is handed whatever the mode, so the GL surface has
   pixels of its own, unused by GL.
6. A fresh runtime wasn't being extracted on the device: the stamp is now the build's id.

The game is a Pre-era 320 × 480 title; on a TouchPad it ran in the emulated card. What it
uses of GLES 1.1, from the log: fixed-point everything (`glOrthox`, `glRotatex`,
`glColor4x`, `glTexEnvx`), one texture unit, vertex and texcoord arrays, `glDrawArrays`,
`glBindFramebufferOES(0)`, no VBOs so far.

**Stage two, done 2026-10-02 (night): the GL stream.** Transformers plays, on the Nexus 5
natively and on the Pixel Tablet under qemu. Both halves are generated from the PDK's own
GLES 1.1 headers by `LunaRuntimes/pdk/libgles/gen_gles1.py`, so the opcodes agree by
construction:

- *The app's end*, `libGLES_CM.so` (`gen_gles1.py client` + `client_prelude.c`): every
  `glXxx` the headers declare writes its call into a batch - scalars as 4-byte units, a
  copied pointer argument as a length and its bytes, padded to 4 - sent on a connection of
  the library's own (greeting `G`) when it is full (512 KB), at `glFlush`/`glFinish`, and at
  the swap, which goes in the stream after the frame's commands. Client-side vertex arrays
  are copied when drawn, not when set: a draw is preceded by one `ARRAY` command per enabled
  array with exactly the elements it covers (from the index range, read from the app's
  indices or from the copy kept of an element VBO). Most queries are answered in the app's
  process from state the library keeps: `glGetString`, `glGetIntegerv`, `glGetError`,
  `glGen*` (a counter), `glIs*`, with a TouchPad's limits. `glReadPixels` (199 apps) is a
  round trip: the shell reads and sends the bytes back.
- *The shell's end*, `liblunacygl.so` (`gl_server.c` + `gen_gles1.py server`, NDK, both
  ABIs, driven by `PdkGl.kt` on a thread per app).

**Stage three, the same night: the app's own framebuffer.** The first replay scaled and
turned every viewport into the card, which is wrong for anything that addresses the
framebuffer in its own pixels: framebuffer objects (134 apps), `glCopyTexSubImage2D` (113),
`glReadPixels` (199), draw-texture (12). Now the app gets what it had on a device:

- A framebuffer of its own screen's size (320 x 480 for a Pre game), an offscreen
  framebuffer object in the app's GLES context, which is current on a 1 x 1 pbuffer and
  never on a window. Every call passes through untouched; binding framebuffer 0 binds this
  one. So viewports, scissors, copies, reads and draw-texture mean what they meant.
- At each swap the app's own context, current on the card's `TextureView` surface once it
  has one, draws the colour texture into it (framebuffer 0), scaled to fit with black bars
  and turned (below), as the TouchPad's compositor put an app's buffer on its screen; then
  the swap is acknowledged. The blit saves the state it touches and puts it back (viewport,
  matrices, texture units and environment, enables, client arrays, buffer binding, clear
  colour, colour mask; the program and attribute arrays on GLES 2). Until 2026-10-05 a
  second context sharing the texture did this, so the app's state was never touched, and
  that drew Tiger Woods PGA Tour's course white on the Nexus 5: its Adreno 330's GLES 1
  layer forgets GPU-side state once another context has been current while its own cache
  still says the state is set, so a texture bound before the switch samples black until it
  is bound again and what a game sets once per level is lost for good (the game re-binds
  its textures every frame, so only the course went; with fog disabled it drew).
  `Workbench/probe/glstateprobe.c` measured it: every state combination fogs right on that
  driver, a surface switch within one context loses nothing, a context switch loses the
  texture. Adreno 620 and Mali-450 keep their state either way, and drew the same before
  and after. The framebuffer the app has bound is put back too, by the name the replay
  last bound (a query can't be trusted: Tegra 3's GLES 1 refuses it): Where's My Water
  renders into a framebuffer of its own and leaves it bound across the swap, and build 181,
  which bound the app's screen back instead, drew it black (garbled on the HP 10 G2).
- Pacing: the app waits at a swap while two are unacknowledged, so it runs one frame ahead
  of the screen and no further. Without a window (the card not laid out, a dozing tablet)
  the app keeps drawing into its framebuffer and each swap is acknowledged after a frame's
  time, so a hidden game doesn't spin and nothing queues.
- Names: the client makes up framebuffer and renderbuffer names, and Adreno refuses to
  bind a name it didn't generate (the app's draws went into the pbuffer). The shell maps
  each app name to one it generated; textures may be bound by any name in GLES 1.1 and
  pass through.
- The shell checks that its framebuffer is complete and is the one bound: a bind that
  doesn't take leaves the pbuffer's, which reports complete too. Tegra 3's GLES 1.1 (the
  Nexus 7) answers `GL_FRAMEBUFFER_BINDING_OES` with `GL_INVALID_ENUM`, and every game
  went with no GL context (Tiger Woods PGA Tour); there the bound framebuffer's colour
  attachment, which the pbuffer's hasn't, says which it is.
- Adreno 620's GLES 1 (a Kyocera tablet on Android 12, both ABIs) loads its GLES 1 layer as
  the first GLES 1 context is made and asks its GLES 2 library for a string on the way; in
  Lunacy's process, with no context current on the GL thread, that went through a null
  pointer and took the shell down (a standalone program on the device didn't need the help).
  A throwaway GLES 2 context is current while the server's are made.
- Uploads are checked against the bytes that arrived before the driver reads them, and
  BGRA (`GL_EXT_texture_format_BGRA8888`, Mandelbrot) is swizzled to RGBA where the
  device's GLES 1.1 hasn't it.
- PVRTC (`GL_IMG_texture_compression_pvrtc`, the TouchPad's PowerVR format) is decoded to
  RGBA in the shell where the driver hasn't it (`pvrtc.h`, both GLES versions). Mali,
  Adreno and Tegra refuse the formats with `GL_INVALID_ENUM`, and the texture drew white:
  Tiger Woods PGA Tour's backgrounds and golfer (4 and 2 bpp) on the HP 10 G2's Mali-450.
  The decoded textures take 8 to 16 times the memory the compressed ones did.
- The GL card shows in the card view as any card does: a `TextureView` is part of the
  view tree, so it scales with the card; there is no separate thumbnail to make.

Two generator lessons: an extension function is called through a pointer fetched with
`eglGetProcAddress`, and the generator must keep the function's own name for its hooks
(it renamed it, and every extension hook silently never matched); a parameter named `w`
clashed with the writer, now `wr_`.

**How a PDK app is shown, measured on the TouchPad.** A probe built with the PDK's own
toolchain (`/opt/PalmPDK/arm-gcc`), run from `/tmp` over novacom, reported and held:

| | the TouchPad |
|---|---|
| `PDL_GetScreenMetrics` | 1024 x 768, 132 dpi |
| `SDL_GetVideoInfo` current mode | 1024 x 768 |
| `SDL_SetVideoMode(0, 0)` | 1024 x 768 |
| a 1024 x 768 buffer | shown as it is |
| a 768 x 1024 buffer | turned a quarter counter-clockwise, filling the screen |
| a 320 x 480 buffer | turned counter-clockwise, scaled to fit, black above and below |
| `PDL_SetOrientation(3)` (Mandelbrot) | turns the system's banners; the app's picture doesn't move |

**The same on a Pre3 (2026-10-03),** with `Workbench/probe/turnprobe` installed as a PDK app
(an app launched by the system, not run from a shell: on webOS 2.2.4 a PDK process started
over novacom gets no window and no accelerometer):

| | the Pre3 |
|---|---|
| `PDL_GetScreenMetrics` | 480 x 800, 260 dpi |
| `SDL_SetVideoMode(800, 480)` | an 800 x 480 surface |
| an 800 x 480 buffer | turned a quarter **clockwise**, filling the screen: its top edge on the screen's right (`results/pre3-turn.png`) |
| the accelerometer | SDL joystick 0 "webOS accelerometer", three axes; **axis 0 positive toward the right edge** (right edge down: `pre3-right.png`; left edge down: `pre3-left.png`), axis 1 positive toward the top, axis 2 about -32700 lying face up |

So the two devices turn an other-shape buffer opposite ways, and `PdkWindow.orient` turns
clockwise on a portrait device and counter-clockwise on a landscape one. The accelerometer's
x sign that was assumed is confirmed.

So the screen stays the device's way up and a buffer of the other shape is turned; a game
that wants to be held otherwise draws itself turned (codepoet: PDK games start from
landscape and turn themselves). Lunacy does the same: the app is told its device's screen
(1024 x 768 on the TouchPad profile; the Pre3's 480 x 800 on the phone one), the card holds
the screen the device's way up while it is maximized, and a buffer of the other shape is
turned counter-clockwise, in the card's blit (GL) or on the canvas (2D), with touches
mapped back. The Pre3's portrait screen is assumed to turn the same way; there is no Pre3
to measure. PDL orientation requests are noted and nothing more. A PDK card is full screen
from the start, no status bar, as on webOS (codepoet).

**The Surface Duo (and Duo 2), 2026-11-26.** Lunacy has one of the Duo's two screens, each the
other shape from the display as a whole, and the Duo's shell is in phone mode. Held as one plays
(the screens one above the other, a game on one and a guide on the other), Lunacy's screen is
landscape and a TouchPad's 4:3 (1800 x 1350). So on a Duo alone (`isSurfaceDuo`, codepoet's
call):
- a PDK app is the TouchPad's (`ShellActivity`'s PDK runtime): told 1024 x 768, phone-only apps
  through portability, whatever the shell's layout;
- the card holds no orientation (`PdkWindow.followsCard`), and the picture is turned by the
  card's own shape, again whenever it changes: a landscape card is the TouchPad as it is, a
  portrait card a TouchPad held portrait, turned clockwise (`quarter`), the way that leaves a game
  drawn upright for it upright (Where's My Water);
- tilt is told in the frame of that TouchPad (`deviceTurn() - turn`), so a game that turns
  itself by tilt doesn't turn twice. Off the Duo the two turns are always the same.

Found the hard way: as the Pre3's, GL games drew for the Pre3's portrait 480 x 800 surface
whatever mode they asked for, and turned to the card they came out sideways and cut off
(Atlantis, Worms); telling a Pre3 game a landscape screen crashed Worms. Checked on the Duo held
both ways with a fixed tilt (a temporary debug switch, since removed): Atlantis, Keen, ScummVM
and Worms upright on a landscape screen, Where's My Water upright on a portrait one.

**Open, on phones (Pre3 profile):** the same GL games draw for the Pre3's portrait surface there
too. On the Nexus 5, Atlantis comes up upside down and cut off and Where's My Water shrunk and
cut off at the right, in 1.1.0 and 1.2.0 alike (roadmap, the 1.2.0 round). The Duo's answer
doesn't carry over: a phone's screen isn't a TouchPad's shape. And Radiant Defense
(`net.hexage.defense`) crashes on the Duo every time (its own null pointer), and runs on the
A7 Lite and the Fold3: the Duo's (Adreno 640, Android 12).

**The libraries apps link by name.** A scan of every ARM binary in the mirror (871 apps
carry one) for libraries the runtime didn't provide: `libSDL_image-1.2.so.0` 310,
`libGLESv2.so` 160, `libSDL_ttf-2.0.so.0` 137, `libSDL_net-1.2.so.0` 115, unversioned names
(`libSDL.so` 65, `libSDL_mixer.so` 41, `libdl.so` 12, ...), `libcrypto.so.0.9.8` 50,
`libcurl.so.4` 39, `libjpeg.so.62` 33, `libpng12.so.0` 27, `libfreetype.so.6` 26. Built now:
SDL_image 1.2.12 (PNG and JPEG linked in), SDL_ttf 2.0.11, SDL_net 1.2.8, libpng 1.2.59
(`libpng12.so.0`, `libpng.so.3`), FreeType 2.13.2 (`libfreetype.so.6`), libjpeg62-turbo from
Debian armel; the unversioned names are symlinks made at extraction from `pdk/aliases`.
Checked on the Nexus 5 with Drum Machine (2D, SDL_ttf), Mandelbrot (GLES 1.1, SDL_ttf) and
Falling Sand (GLES 1.1, SDL_image, SDL_ttf, SDL_net).

**webOS's paths.** Apps open the system fonts by path
(`/usr/share/fonts/PreludeCondensed-Medium.ttf`) and save into `/media/internal`. The
preload library (`LunaRuntimes/pdk/libpreload`, now loaded under qemu too) looks up any
path under `/usr`, `/media`, `/var`, `/etc/palm` or `/home/root`, none of which Android has,
in Lunacy's webOS root, for open, stat (and the `__xstat` forms 2010 binaries call),
access, opendir, mkdir, unlink, rename and the rest. The runtime extraction lays the Prelude
fonts into the root's `usr/share/fonts`. Stock SDL's software pointer is hidden from the
start, as webOS's SDL drew none.

**The preload, for system services too** (2026-10-07, [architecture.md](architecture.md)
"Native services"). The same preload carries what the TouchPad's 2011 system binaries assume of
glibc and the kernel: nothrow `operator new` as GCC 4.3's libstdc++ had it (`malloc`; Palm's
libmojocore defines the throwing one by calling it, and today's calls back); `pthread_atfork`,
which glibc no longer exports; `send`, `recv` and `accept` as `sendto`, `recvfrom` and
`accept4`, and the path calls (`mkdir`, `rmdir`, `unlink`, `chmod`, `chown`, `link`,
`symlink`, `rename`, `access`, `readlink`) through their `*at` forms, since glibc makes ARM's
legacy system calls for them and Android's app seccomp policy refuses those; `syslog` to
stderr; and the webOS root for extended attributes, `statvfs`/`statfs`, `utime(s)`, `nftw`,
`/etc/ssl`, `/etc/resolv.conf` and `/etc/hosts`.

Dev tools: `LUNACY_GL_TRACE=1` in `files/pdk/env` logs every call's name from the app's
side; `touch files/pdk/gldump` (as the app, `run-as`) logs one frame's commands with
their first arguments from the shell's side; the first 20 GL errors are logged with the
command that made them. `gen_gles1_log.py` is the stage-one logging library.

**GLES 2, the same night.** `gen_gles2.py` does for the PDK's GLES 2 headers what
`gen_gles1.py` does for GLES 1.1: `libGLESv2.so` for the app (`client2_prelude.c`), and a second
build of `gl_server.c` (`-DGLES_VERSION=2`, `liblunacygl2.so`) for the shell, with the same
offscreen framebuffer and a shader blit to the card. Both client libraries share
`client_transport.h`; each batch carries its GLES version, and the card starts the stream
when it has both the mode and the first batch. What GLES 2 adds:

- *Queries are round trips.* Any call with an output (shader and program status, info
  logs, uniform and attribute locations, `glGet*v`) is sent and answered: the shell calls the
  real function and replies with the return value and each output, sized by the spec's
  tables. A failed compile or link is logged with the driver's message and the source.
- *Shaders and programs* are named by the client and mapped to the driver's, as framebuffers
  and renderbuffers are; creating one needs no round trip.
- *Vertex attribute arrays* in the app's memory travel with each draw, like GLES 1.1's.
- Extensions answer in the app's process: only Android ports linking the whole header
  (apkenv) import them.

Of the 160 apps that link `libGLESv2.so`, about 90 use shaders; the rest are 2D apps whose
template linked it (Plasma Clock, Fireworks). Dice (Karge Software) and ThermalPad (TouchPad
edition) render on the Nexus 5, and Dice under qemu on the Pixel Tablet at 57 frames/s.

Two bugs found on the way, both general: the client sent no flag for an output buffer, so
every query answered zeros (a compile status of 0 made apps delete good shaders); and the
array, index and attribute commands declared their blobs unpadded while writing them padded
to 4, so an odd index count shifted the rest of the batch two bytes and the draws after it
were lost (Dice drew nothing). Both fixed; the shell logs a batch that doesn't parse.

**The accelerometer**, as webOS gave it to PDK apps: SDL joystick 0. Measured on the
TouchPad with a probe: one joystick named "webOS accelerometer", three axes, no buttons; at
rest a magnitude of about 32768 (1 g); axis 1 positive toward the top of the screen, axis 2
negative with the screen tilted back. Axis 0's sign wasn't measurable in the pose the
TouchPad was in; a tilt test on the Pre3 (above, 2026-10-03) found it positive to the right.
The card reads Android's accelerometer while it is the active card, turns it into the
device's frame and those units, and sends it (`LPDK_ACCEL`); `SDL_lunacyjoystick.c` replaces
SDL's Linux joystick driver. Readings are coalesced, latest wins.

**Correction, 2026-10-16: the frame is the hardware's, not the screen's.** That measurement
was taken with the TouchPad standing in portrait (codepoet), so "toward the top" was the
portrait top. `Workbench/probe/accelprobe`, an installed PDK app, read PDL's accelerometer
and joystick 0 together with the TouchPad held landscape, home button on the right:

| | PDL (g) | joystick 0 |
|---|---|---|
| upright | (-0.806, 0.044, -0.690) | (-26413, -1435, -22605) |
| right edge lowered | (-0.809, -0.505, -0.306) | (-26510, 16554, -10015) |
| left edge lowered | (-0.893, 0.361, -0.442) | (-29247, -11841, -14471) |
| standing in portrait | (0.024, -0.772, -0.689) | (794, 25352, -22573) |

So both are in the TouchPad's own portrait frame, which its landscape PDK screen doesn't
turn. Writing g for gravity's pull against the screen (x right, y up, z out of it), the
TouchPad's joystick is (gy, gx, gz) x 32768 and PDL's accelerometer (gy, -gx, gz) in g: the
joystick's reading with y the other way. The Pre3 (portrait screen, portrait hardware) gave
axis 0 positive with the right edge down, so its joystick is (gx, -gy, gz). The card had
sent Android's axes in the screen's frame, which steered tilt games backwards on phones and
sideways on tablets (Temple Run 2, codepoet, every device); `PdkWindow` now sends each
profile's frame.

**PDL's sensors** (`PDL_Sensors.h`), as the TouchPad answered: the accelerometer exists
and enables; each reading is one event, about 40 a second; a poll with nothing new answers
`PDL_NOERROR` with the event's type `PDL_SENSOR_NONE`. Lunacy's libpdl answers from the
joystick's readings, the accelerometer only. apkenv's ports read tilt through PDL (it found
no joystick on webOS 3.0.5), and without it fell back to the joystick with apkenv's own
axis swap.

Everything the shell sends the app now goes from a thread of its own: Android's
`LocalSocket.flush()` waits until the other end has read every byte, and a game reads its
events only when it polls, so the accelerometer's 50 writes a second from the main thread
made Android call the shell unresponsive. Touches had the same latent risk.

**The TouchPad's other fonts.** Besides Prelude, its `/usr/share/fonts` holds Microsoft's
core web fonts, which apps open by name (Plasma Clock quits without `arial.ttf`). They can't
be shipped; the runtime lays down metric-compatible free stand-ins under the TouchPad's file
names: Liberation Sans, Serif and Mono (for Arial, Times New Roman and Georgia, Courier New
and Lucida Console) and DejaVu Sans (for Verdana), with a NOTICE (`pdk/fonts`). The CJK fonts
aren't stood in for.

Measured against the TouchPad, running the app's unpacked folder from `/tmp` over novacom
(no install): Mandelbrot shows a black screen there too; Fireworks shows its title only as a
splash between about 3 and 8 seconds, then waits for taps on a black sky. Neither is a
Lunacy fault. On the phone profile, a TouchPad-only app sees a Pre3's screen, as it would have
on a Pre3.

Open (since done: hybrid apps, §6c; the accelerometer's frame, above; OpenSSL 0.9.8, §6g): curl (about 40 apps); PDL_ServiceCall to the bus.

## 6. Seen on the Nexus 5, 2026-10-02

Keen installed from its package (its postinst, a game-controller jailbreak for the TouchPad,
runs clean in the webOS root once `/etc/udev/rules.d` exists there, as it does on a device)
and launched from the shell: the process started through `libld-linux.so`, the runtime
extracted from the assets, the video mode 1024 × 768 at 32 bpp, the audio device 44100 Hz
mono. The loading card gave way to the title screen with the game's own touch controls,
the shell turned landscape for it, two taps on its ENTER button started a one-player game,
and the card view showed the live game in its card. Not yet checked by ear: the sound.

## 6a. Fieldrunners: OpenAL, 2026-10-05

codepoet's Fieldrunners port (`com.subatomicstudios.fieldrunners` 1.1.0, an engine of his
own over the iOS game's data) links `libopenal.so.1`, which every webOS device carried and
the runtime didn't: the loader stopped at it, exit 127.

**What the device had.** The PDK's copy of the TouchPad's library
(`/opt/PalmPDK/device/lib/libopenal.so.1`) is **OpenAL Soft 1.11.753** ("1.1 ALSOFT
1.11.753"), built by Palm with two backends: the wave writer and an `Alc/sdl.c` of Palm's
own that loads `libSDL.so` with `dlopen` and plays through `SDL_OpenAudio` (its symbols:
`sdl_load`, `sdl_open_playback`, `sdl_reset_playback`, `sdl_callback`, `sdl_stop_playback`,
`sdl_close_playback`, no capture; its device "Simple Directmedia Layer"). The TouchPad's
`/etc/openal/alsoft.conf` (read over novacom) chooses it - `drivers = sdl` - with
`format = AL_FORMAT_STEREO16`, 44100 Hz, `period_size = 1024`, `periods = 4`, 256 sources.

**What Lunacy does.** The same: OpenAL Soft 1.11.753 from its tag, built by `build-pdk.sh`
with an SDL backend written again from those symbols and messages
(`LunaRuntimes/pdk/openal/sdl.c`), so OpenAL's mix goes out through SDL's audio, which is
Lunacy's SDL driver; the exported API is the device library's, function for function. The
TouchPad's `alsoft.conf` is in the webOS root at `/etc/openal`, and the preload maps that
path there, so OpenAL reads its settings where it did on a device. An app that opens SDL's
audio itself as well meets the one SDL device it met on webOS.

**Result.** Fieldrunners plays, with its sound, on the HP 10 G2 (61 frames/s, natively),
the Nexus 5 (62, natively) and the Pixel Tablet (58-60 under qemu): title screen, the map
picker and a game, audio at 44100 Hz stereo in 1024-sample buffers.

**The native mode is landscape.** Fieldrunners sizes itself with `SDL_SetVideoMode(0, 0)`.
On the phone profile that was the Pre3's portrait 480 x 800, so the game laid itself out
portrait and its controls were out of reach (codepoet, on the Nexus 5). PDK games start
from landscape (codepoet), and the TouchPad's own native mode was 1024 x 768, so the SDL
driver's current mode is now the screen held landscape: 800 x 480 on the phone profile,
which the card turns as it turns any landscape buffer on a portrait phone (Keen sized itself
1024 x 768 and was already turned). `PDL_GetScreenMetrics` still reports the screen as
measured on the Pre3.

## 6b. EGL and the Android ports: Where's My Water, 2026-10-05

The Android games codepoet ported to webOS with apkenv
([Android-to-webOS-Ports](https://github.com/webOSArchive/Android-to-webOS-Ports); eleven `com.apkenv.*` packages
in the catalog) are PDK apps: an ordinary glibc binary, `apkenv`, which loads the game's
own Android libraries with a bionic linker of its own and drives them through faked JNI.
Lunacy runs them as it runs any PDK app, so nothing is undone on the webOS side. Three things
stood in the way, each general.

**No libEGL.** The binary links `libEGL.so`, Qualcomm's library, which the TouchPad had
beside the PDK's but the PDK never published headers for (exit 127 at the loader). apkenv
looks GL extensions up through `eglGetProcAddress`. What the device's EGL answers a PDK app
whose context SDL made was measured with `Workbench/probe/eglprobe`, built with the PDK's
toolchain and run from `/tmp`, in GLES 1 and GLES 2:

| | the TouchPad |
|---|---|
| current display, context, surfaces before `SDL_SetVideoMode` | none |
| after it | display 0x2, context 0x1, draw and read 0x1; `eglGetDisplay(EGL_DEFAULT_DISPLAY)` 0x1 |
| `eglInitialize` | 1.4 |
| `eglQueryString` | vendor "Qualcomm, Inc", 1.4, seven extensions (`EGL_KHR_image`, `EGL_KHR_lock_surface`, ...), client APIs the string "NULL"; no display: NULL and `EGL_BAD_DISPLAY`; an unknown name: NULL and `EGL_BAD_PARAMETER` |
| `eglQuerySurface`, `eglQueryContext` | 1024 x 768; client version as SDL was asked; config 5 |
| `eglGetProcAddress` | NULL for core GL (`glClear`; `glCreateShader` in GLES 1); the extension functions of the context's GLES only (`glGenFramebuffersOES`, `glDrawTexiOES` in GLES 1; nothing of GLES 1's in GLES 2); GLES 1's before any context; NULL for unknown names |
| `eglSwapBuffers` | the current surface: true; `EGL_NO_SURFACE`: false, `EGL_BAD_SURFACE` |
| `eglSwapInterval(1)` | ended the probe's process |

Lunacy's `libEGL.so` (`LunaRuntimes/pdk/libegl`) answers the same over SDL's one context and
surface, with Lunacy's own vendor and only the EGL extensions it has (none), as its
`glGetString` does. It makes no other context or surface (`EGL_BAD_ALLOC`); the interval is
accepted, the shell paces the stream. The survey of the catalog found every EGL import of
the apkenv ports among these (Kindle and Movie Store's player link the library too).

apkenv links both `libGLES_CM.so` and `libGLESv2.so`. The SDL driver now keeps the GLES
version asked for with Palm's `SDL_GL_CONTEXT_MAJOR_VERSION` (`SDL_video.c` patched by
`build-pdk.sh`), takes the mode, swap and `SDL_GL_GetProcAddress` from that version's client
library, and answers `SDL_GL_GetAttribute` with it; each client library is linked
`-Bsymbolic`, so its own `lunacy_gl_*` calls never reach the other's.

**Android's own libraries.** The bionic linker searches `/vendor/lib` and `/system/lib`
before its own bundled bionic. A TouchPad had neither folder; Android has its own current
bionic there, which apkenv loaded and quit on (`Unimplemented but required:
pthread_gettid_np`, exit 4). The preload now looks `/system` and `/vendor` up in the webOS
root, where, as on a device, they don't exist.

**State an app reads back.** The GLES 1 client sends calls and gets nothing back, and
answered `glIsEnabled`, `glGetIntegerv` and `glGetTexEnviv` with 0 for anything it didn't
keep. apkenv saves that state around its own blit of the game's portrait framebuffer and
puts it back, so after the first frame texturing was off and every quad drew in its vertex
colour: white, with blocks for text (on the Nexus 5 also `GL_INVALID_ENUM`, for the active
texture put back as 0). The client now keeps what an app can read back, starting from
GLES 1.1's initial values: the enables (`GL_TEXTURE_2D` and the point sprite per texture
unit), the active and client-active unit, the bound texture per unit and the bound
framebuffer and renderbuffer, the texture environment per unit, and the matrix mode, blend,
depth, cull, alpha test, clear values, current colour and masks. GLES 2's queries are round
trips already. Found with the dev tools above: the shell's `gldump` showed draws with
textures bound and nothing wrong, `LUNACY_GL_TRACE` counted 48 uploads and 16,000 `glIsEnabled`.

**The TouchPad's pace.** The game ran at 200 frames/s on both tablets: a TextureView's
`eglSwapBuffers` doesn't wait for the display, so the shell acknowledged each swap as soon as
it had replayed it. On the TouchPad a PDK app's swaps went at 60 a second, each waiting up to
20 ms (`Workbench/probe/swapprobe`, a clear and a swap in a loop: 60.3 swaps/s). The shell
now acknowledges at most 60 a second, shown or not; a late frame restarts the count rather
than letting the next ones hurry.

**How far ahead the sound is mixed.** The sound stuttered on every device, natively too:
recorded in the shell, it came as bursts of exactly 16 buffers (apkenv's 32 KB ring) with
300 to 700 ms of digital silence between, while Android's track never ran short. On the
TouchPad SDL's audio thread ran at most 6 buffers (128 ms) ahead of real time, refilled two or
three at a time (`Workbench/probe/audioprobe`, 24000 Hz and 512 samples as the game asks);
under Lunacy the socket to the shell, some 200 KB, let it run seconds ahead, and apkenv's
pump and FMOD fell into those bursts. The SDL driver now gives its audio socket a send buffer
of one mixed buffer, which with the shell's track of four keeps it near the TouchPad's. The
same menu went from 80 silent buffers in 236 to none, on the Nexus 5 and the Pixel Tablet.

**Result.** Where's My Water 1.0.2 is playable on the HP 10 G2 and on the Pixel Tablet
under qemu (codepoet), at 60 frames/s with its sound. The game draws portrait into the
TouchPad's landscape buffer, so on a tablet held landscape it is sideways, as on a TouchPad
held so. On the Nexus 5 1.0.2 drew into a corner: its apkenv
shows the whole 768 x 1024 portrait canvas it made for the TouchPad, and the game, given the
phone profile's 800 x 480, drew 480 x 800 of it. codepoet's 1.0.3, built with the current
apkenv (which shows only the region drawn), fills the screen; it plays on the HP 10 G2,
the Nexus 5 and the Pixel Tablet (codepoet). It also asks
`eglGetProcAddress` before `SDL_Init`, as the TouchPad allowed; Lunacy's libEGL had asked SDL
for the GLES version there, and stock SDL dereferences its video device before one exists
(the game quit at once, exit 1). libEGL now reads the version the SDL driver keeps. Open: `eglSwapInterval` is not measured beyond killing the probe; the other ten ports are
untried.

## 6c. Hybrid apps: Adobe Reader and Quick Office, 2026-10-07

A hybrid app is a web app that embeds a PDK binary in its page as
`<object type="application/x-palm-remote" exe="<path in the app>">` and declares
`"plug-ins": true` in appinfo.json (Enyo 1 wraps the object as `enyo.Hybrid`). The path can
also be a `<param name="exe" value="…">` inside the object, as in Bubbles 1.0.2. Quick Office
2.2.247 and Adobe Reader 10.3.492 are hybrid apps whose document engines are plugins:
`import/qoservice/qoservice` (ICU 3.6, SDL, GLES 2) and `import/arx/arxservice` (SDL alone).
Both are 1 px or 0 px objects that draw nothing on the page: they render documents into
files (Adobe Reader's pages, Quick Office's slides as PNGs) or send them as JSON (Quick
Office's word-processing and spreadsheet model, which its QOWT library lays out in HTML).

**What a device did, measured on the reference TouchPad.** The browser's RemoteAdapter plugin
started the binary when the object went into the page: by its absolute path, no arguments, in
the app's folder (which was also `HOME`), with one socket back to the browser, and its data in
`/media/internal/appdata/<app id>` (`PDL_GetDataFilePath`), where the page then reads what it
rendered. The object's `__PDL_PluginStatusChange__` heard `connected` and then, after the
plugin's own first `PDL_CallJS`, `ready` (Adobe Reader's log: CONNECTED, VERSION, READY). The
handlers the plugin registered became the object's methods, synchronous: the page's script
waited for the handler's `PDL_JSReply`, and `PDL_JSException` threw. An argument left
`undefined` reached the plugin as nothing (Adobe Reader names its pages `page-0000-152`, no
suffix).

**How Lunacy does it.**

- The page side is the bridge (`assets/lunacy/bridge.js`, "Plugins"): a MutationObserver
  finds the objects as they go in and out of the page, asks the shell to start or end each
  one, and turns the plugin's handlers into methods once it is ready. A call is
  `LunacyNative.pluginCall`, synchronous like the device's; the plugin's `PDL_CallJS` and the
  status changes come back through `evaluateJavascript`, in order.
- The shell side is `HybridPlugins.kt`, one per window: each object's binary runs through
  `PdkHost` in its plugin mode, which is the PDK app's process as above with the TouchPad's
  plugin environment (`LUNACY_PDK_PLUGIN`, `HOME` the app's folder, the data folder under
  `/media/internal/appdata`). Only an app that declares `"plug-ins": true` gets one, as Palm's
  hybrid documentation required. A binary the package hasn't got never connects (Adobe
  Reader's page also embeds Quick Office's plugin, from code the two share). The plugin ends
  when its object leaves the page or the page goes; a call in progress then throws.
- libpdl's JS calls (`LunaRuntimes/pdk/libpdl/pdl.c`) open the `J` connection at `PDL_Init`:
  `PDL_JSRegistrationComplete` sends the handlers' names (`LPDK_JS_READY`); a call arrives as
  `LPDK_JS_CALL` (the name, then each argument, NUL-terminated) and runs on libpdl's own
  thread, or for a polling handler waits for `PDL_HandleJSCalls`, announced by an
  `SDL_USEREVENT` with `PDL_PENDING_JS`, as PDL_JS.h describes; the answer goes back as
  `LPDK_JS_REPLY`. `PDL_CallJS` is `LPDK_CALL_JS`.
- A plugin's OpenGL ES is replayed offscreen as a PDK card's is (`PdkGl`, no view): Quick
  Office draws a presentation's slides with GLES 2 and reads them back, so it waits on the
  replay's answers. What a visible plugin draws isn't shown yet.

**What the plugins needed from the machine.** All general, for every PDK binary:

- **/etc/mtab.** Adobe Reader's engine opens a document only while `/media/internal` is
  mounted (a device in USB drive mode turned it away: "no document"). The webOS root has the
  TouchPad's mounts, less each app's jail (`fetch-assets.sh`), and the preload maps
  `/etc/mtab` there.
- **/tmp.** Quick Office's engine works in a folder it makes under `/tmp` ("uex" from its
  open request without one). The preload maps `/tmp` into the root, which has one.
- **Shell commands.** Adobe Reader names a document's page cache by
  `ls -l "<document>" | awk … | md5sum`, checks the cache with `ls`, and moves each page into
  place with `mv`, all through `popen` and `system`. glibc runs those through `/bin/sh` from
  inside itself, where a preload can't reach, and Android's own `sh` was then handed the glibc
  preload and refused to start. The preload replaces `popen`, `pclose` and `system`: the
  command runs in the webOS root's busybox, started with `posix_spawn` (whose child makes no
  call Android's seccomp policy refuses before the exec), with its webOS paths pointed into
  the root by the rule package scripts get (`WebosRoot.mapPaths`), and an environment without
  the glibc loader's variables. `LUNACY_PDK_TRACE_COMMANDS=1` in `files/pdk/env` logs each one.
- **Android's folders.** A document in Android's Documents is `/media/internal/documents/…`
  to the app (`UserFiles`). The shell names those folders to the preload
  (`LUNACY_PDK_MEDIA`), which resolves them as UserFiles does, Lunacy's own tree first.
- **ICU 3.6.** Quick Office's plugin links `libicuio`, `libicule` and `libiculx` besides the
  four the mail services brought; they are the TouchPad's, in the root's `/usr/lib`, which is
  now on every PDK process's library path after the runtime's own.
- **truncate.** Not the plugins' need but found checking for regressions: glibc's
  `ftruncate` is ARM's legacy call, which Android 10's seccomp policy refuses, so a 2D game
  (Commander Keen) couldn't size its framebuffer under libenosys. The preload makes it
  `ftruncate64`, and `truncate` `truncate64`.
- **qemu.** Under Termux's qemu, glibc's loader marked the sysroot's `/lib` as missing once
  a library wasn't in it, and Quick Office's plugin, whose first libraries are ICU's, then
  couldn't find `libpdl.so`. The runtime's folder goes by its real path instead, as it already
  did for native services.

The page needed one thing of the engine too: Quick Office's spreadsheet grid calls
`table.children(i)` and `row.cells(i)`, which the TouchPad's WebKit allowed (engine.js,
"Collections are callable"; Docs/luna-deltas.md A17).

**Seen on the A7 Lite (2026-10-07), natively and under qemu:** Adobe Reader opens PDFs from
its list and from `applicationManager/open`, Android's Documents and Download included, and
pages through them; Quick Office opens .doc, .docx, .xls, .xlsx, .ppt, .pptx and .txt. The
desk harness `Workbench/probe/plugin-desk.py` runs a plugin under `qemu-arm-static` and calls
its handlers as a page would, which is how the plugins' needs above were found.

## 6d. Start scripts: ScummVM, 2026-10-15

An app's `main` can be a shell script rather than its binary. ScummVM 2.6.1's `start` makes
`/media/internal/ScummVM/{Games,Saves,Screenshots}`, copies a default `scummvmrc` there, and
`exec`s `bin/scummvm`. LunaSysMgr exec'd `main` and the kernel ran the script with `/bin/sh`;
Lunacy handed it to qemu as a binary and it ended at once ("Exec format error", on the Galaxy
Z Fold3). The native path would have failed the same way in the loader.

`PdkHost` now treats a `main` starting with `#!` as LunaSysMgr's kernel did:

- The script runs as a `.lunacy.` copy beside it (so `dirname $0` is still the app's folder),
  with webOS's paths pointed into the webOS root by the rule package scripts get
  (`WebosRoot.mapPaths`), in the root's `/bin/sh` (busybox's ash) with the root's `PATH`.
- Every webOS binary in the app's folder gets its execute bit and its runnable copy first
  (`PdkRuntime.runnable`), since the script may run any of them.
- `libexecpdk.so` (LunaRuntimes/pdk/execpdk) is the shell's `LD_PRELOAD`: an `execve` of a
  32-bit ARM binary whose interpreter isn't Android's goes through the command a PDK binary is
  started with (the loader, or qemu), given in `LUNACY_PDK_EXEC`, with the glibc preload and
  qemu's libraries handed to the binary rather than the shell. Every other exec is untouched.

A hybrid app's plugin is still always a binary.

**The keyboard (same day).** ScummVM asks for it with `PDL_SetKeyboardState` when a text field
is tapped; the shell had only logged the call. `PdkWindow` now shows Android's keyboard through
the shell's own `keyboard()` (active card only, as for a web card) and sends what it types to
the app as SDL key presses with their unicode: committed and composing text, backspace and
delete, Enter, and a hardware keyboard's keys (the back key stays the shell's). The keyboard
covers the bottom of the card rather than shrinking it, as on the TouchPad (codepoet,
2026-10-15).

**`/media/internal`'s listing (same day).** The preload already sent `/media/internal/downloads/…`
to Android's Download folder (and documents, music, photos, video, camera to theirs), but a
listing of `/media/internal` showed only Lunacy's own tree, so ScummVM's Add Game browser never
offered them. `opendir`/`readdir` of `/media/internal` now add each mapped folder Lunacy's own
tree hasn't got, as directories after the real entries, as a TouchPad listed them. JS services
(host.js) still list only Lunacy's own tree.

**More fingers, and the screen (same day).** ScummVM's two- and three-finger swipes (menu,
mouse mode) sum each finger's `xrel`/`yrel`; the driver gave fingers after the first none, so
no swipe added up. Each finger's motion now carries its own. And a PDK app holds the screen on
while its card has focus, as on the TouchPad (codepoet: "if the game is in focus, wake-lock is
on"), unless it calls `PDL_ScreenTimeoutEnable(true)`; ScummVM never calls it.

## 6e. Native on 64-bit, and Fruit Ninja and Temple Run 2, 2026-10-16

On a Galaxy Z Fold3 (Android 15, Adreno 660) the two apkenv ports codepoet installed didn't start;
Fruit Ninja and Temple Run 2 now play. The changes, each general.

**Native on 64-bit.** The 64-bit build ran every PDK app under qemu, though most 64-bit phones
still run 32-bit code (the Fold does; the Pixel Tablet doesn't). It now carries the glibc
loader and libenosys too (`build-pdk.sh` copies both into `local-jni/arm64-v8a`; they are 32-bit
programs, exec'd as the 32-bit build execs them), and `PdkRuntime.loader` is used wherever
`Build.SUPPORTED_32_BIT_ABIS` isn't empty; elsewhere qemu, as before. The native webOS services
(mail, the IM transport) follow the same rule. `files/pdk/emulate`, present, forces qemu, so the
emulated path can be worked on with a device that runs both.

**One driver, two libraries.** On the TouchPad `libGLES_CM.so` and `libGLESv2.so` were faces of
Qualcomm's one driver, so a function both have acted on the current context: `glGetString` in
`libGLES_CM.so` answered "OpenGL ES 2.0" with a GLES 2 context. apkenv reaches some of a GLES 2
game's calls through `libGLES_CM.so`, and Temple Run 2 was told "OpenGL ES-CM 1.1". Lunacy's
`libGLES_CM.so` now hands each of the 58 functions in `GLES2/gl2.h` to `libGLESv2.so` while the
SDL driver's context is GLES 2 (`LUNACY_gl_major`; `gen_gles1.py`, `client_prelude.c`).

**System V semaphores.** Temple Run 2's Mono (Unity's 2.6.5) sets up its shared handles with
`semget`. webOS's kernel had System V IPC; Android's seccomp policy kills an app that asks
(SIGSYS: exit 159, "seccomp prevented call to disallowed arm64 system call 190" under qemu),
and a kernel without it answers `ENOSYS`, on which Mono retries for ever. The preload keeps
semaphores in the process with System V's semantics (`semget`, `semop`, `semtimedop`, `semctl`):
a set per key, an operation list applied whole or not at all, waiting, `IPC_NOWAIT`, the timeout.
No other PDK app shared them on webOS, so private to the process loses nothing.

**stdio buffers on a page.** Fruit Ninja quit with `std::bad_alloc` natively and under qemu. Its
libzip (in `libmortargame.so`) was built against bionic's `stdio.h`, which tests `ferror()` and
`feof()` inline: bits 0x40 and 0x20 of a 16-bit field at offset 12 of the `FILE`. apkenv hands it
glibc's `FILE`, where offset 12 is the low half of the buffer's address. The TouchPad's glibc 2.8
mmap'd each stream's buffer, so it began on a page and the bits were 0; Debian's mallocs it. The
zip reader saw an error after every good read of its APK, opened nothing, and asked for -1
entries. The preload now gives every stream a page-aligned buffer of its own (`setvbuf` on
`fopen`, `fopen64`, `fdopen`, `freopen`; unmapped at `fclose`), as the device did; a terminal
keeps glibc's line buffering.

**The blit's program per context.** The GL server kept its GLES 2 blit program in `static`s, made
in the first PDK app's context. The next app in Lunacy's process has a context of its own,
without that program: `glUseProgram` failed (0x501, then 0x502) and its frames never reached the
card. Whichever of the two games ran second was black. It now lives in the context.

**Dev tools.** `files/pdk/gldump` also logs each app framebuffer's real name, completeness and
attachments, five pixels of each, and writes each whole as `files/pdk/fb<real name>.raw` (RGBA,
bottom row first); the error log names the op after which an error was seen, which for the
blit's failures was the first op of the next frame.

**Temple Run 2, still open.** On the Fold its engine runs at 60 frames/s, plays its sound and
takes touches, and its frames reach the card, but the 3D is flat grey: each surface about one
colour, with faint shading, after a pale first frame. Ruled out: shader compile and link
(none failed), the portrait framebuffer, its 16-bit depth renderbuffer and the name maps,
apkenv's present, uniform array sizes, `glBindAttribLocation`, the texture upload path (232
`glTexImage2D`, no compressed uploads, none skipped). Two errors are logged, `glBindBuffer` and
`glUseProgram` 0x502 at frames 448 and 512. Next: the same game on the HP 10 G2 (native, an older
Mali) and the Pixel Tablet (emulated), to tell the Fold's driver from the stream.

**Names read back.** Those errors were sampled: after frame 200 the server looks for an error only
every 64th frame and names the command it was seen after. With every command checked
(`files/pdk/glerrors`, which also logs each failing command's first arguments and each program's
and shader's creation, link and deletion), one remained, every frame from 281: `glUseProgram` of
an app name that was a shader. A query answered with the driver's name for an object the app knows
by another: `GL_CURRENT_PROGRAM`, which apkenv saves around its present and puts back, so the
game was put back on whatever its own numbering called the driver's number, another program and
then a shader. `glGetIntegerv`, `glGetFloatv` and `glGetFramebufferAttachmentParameteriv` now
answer with the app's names for programs, framebuffers and renderbuffers (`app_name`). The error
is gone on the Fold (Adreno 660) and was the same on the Nexus 5 (Adreno 330); the picture is
still grey there, its intro a run of what look like extreme close-ups (a pale frame, a brown
gradient, blue-grey, then grey), so more of the state apkenv saves and puts back is still read
back wrong or not at all.

**Names handed out.** It wasn't state. Read back through a scratch framebuffer (the dump now does
this for a few textures, with their size and format where the driver can say, and reads the middle
of the bound framebuffer after every draw), apkenv's portrait framebuffer texture was 4 x 4.
Unity 3.5 never calls `glGenTextures`: it numbers its textures itself from 1 and binds them, as
GLES allows. The client handed out generated names from one counter starting at 1, so apkenv's
framebuffer texture, generated as 5, became Unity's 4 x 4 texture 5, and the game drew into 16
pixels that apkenv stretched over the screen. On the TouchPad the driver's names didn't meet
Unity's. Generated names now start at 0x30000000 (`libGLES_CM.so`) and 0x40000000
(`libGLESv2.so`), far above what an app counts to and apart from each other
(`client_transport.h`). Temple Run 2's menu draws on the Fold (codepoet, 2026-10-16).

## 6f. Portability: ExZeus, 2026-10-17

ExZeus (com.hyperdevbox.exzeus) is a Pre game: 1.0.3, a community build, is the stock binary
with `requiredMemory` raised and a `metadata.json` of `{"version":1,"devices":[101]}`. On the
reference TouchPad it plays landscape, the whole picture with black bars (codepoet, by eye; a
screenshot of a PDK card is black), in a 768 x 1024 window buffer (LunaSysMgr's log). On
Lunacy it drew its 320 x 480 viewport into a corner of the 1024 x 768 surface it was given.

**What the TouchPad does.** webOS 3's "portability", in `libnapp.so` (its strings): with a
`metadata.json` whose `devices` leave out the device it runs on, it picks a listed device to
emulate and sets `final_spoofing`, `final_ogl`, `final_scale` and `final_rotation`; the
TouchPad's `libSDL` forces the OpenGL surface to that size (`forceOGLResolutionX/Y`). No
metadata, a hybrid app, or the device in the list: off.

The list's numbers are libnapp's own, not PDL's hardware ids (corrected 2026-10-19, after
Worms). libnapp's data holds a table, read from the reference TouchPad's `libnapp.so`: each
device's number, machine name, screen held its own way up, and the devices it can stand in
for, most alike first.

| libnapp | machine | device | screen | stands in for |
|---|---|---|---|---|
| 101 | castle | Pre | 320 x 480 | 401, 202, 201 |
| 102 | castle+ | Pre Plus | 320 x 480 | 101, 401, 202, 201 |
| 103 | roadrunner | Pre 2 | 320 x 480 | 102, 101, 401, 202, 201 |
| 201 | pixie | Pixi | 320 x 400 | |
| 202 | pixie+ | Pixi Plus | 320 x 400 | 201 |
| 401 | broadway | Veer | 320 x 400 | 202, 201 |
| 601 | mantaray | Pre3 | 480 x 800 | 103, 102, 101, 401, 202, 201 |
| 701 | topaz | TouchPad | 1024 x 768 | 601, 103, 102, 101, 401, 202, 201 |
| 702 | opal | TouchPad Go | 1024 x 768 | 701, 601, 103, 102, 101, 401, 202, 201 |

So `[601]` is the Pre3, not the TouchPad, and `[101]` happens to be the Pre in both numberings.

**What Lunacy does.** `Portability` in `card/PdkHost.kt`: the same test, in libnapp's numbers,
against the profile's device (701 TouchPad, 601 Pre3 on the phone profile); the first device
in its stand-in list that the app lists is emulated. `PDL_GetHardwareID` answers it in PDL's
numbers, the SDL driver's current mode and every OpenGL mode are its screen
(`LUNACY_PDK_FORCE_OGL_W/H`), and the card turns and fits that buffer as any other. ExZeus
fills the Fold3's inner screen, landscape with bars, as on the TouchPad.
`PDL_GetHardwareID` was 101 (the Pre) for every app, with a comment saying TouchPad; it is
now the profile's own.

**Not measured:** whether `final_scale` and `final_rotation` differ from the card's
turn-and-fit; what `PDL_GetHardware`/`GetScreenMetrics` answer under it (the hardware string
is left as it was); 2D apps under it; the Pre3's own behaviour with a Pre-only app.

## 6g. Worms and Atlantis Sky Patrol HD: OpenSSL, Palm's SDL calls, /proc/meminfo, 2026-10-19

Both broken on the Galaxy Z Fold3 (64-bit, native), each for its own reason; both now play.

- **OpenSSL 0.9.8.** Worms (EA, Marmalade) links `libcrypto.so.0.9.8`, which no current
  system has (about 50 apps in the mirror do). The runtime now carries the device's own
  build as Palm's PDK ships it (`device/lib`: OpenSSL 0.9.8k, soft-float glibc, needing only
  libc, libdl and libgcc_s), `libssl.so.0.9.8` with it, the unversioned names as aliases,
  and OpenSSL's licence (`LICENSE.openssl`, fetched from OpenSSL's repository at its 0.9.8k
  tag), which a binary distribution must reproduce.
- **`/proc/meminfo` at a TouchPad's size.** Marmalade then refused to start: "Insufficient
  memory to start application. Not enough memory to begin loading s3e file." It reads
  `/proc/meminfo` and turns MemFree's kB into bytes in a signed 32-bit int; the Fold3's
  2,170,416 kB free comes out negative. The preload now answers `open`/`fopen` of
  `/proc/meminfo` with a copy in which every figure is scaled by one factor so that MemTotal
  is the reference TouchPad's 940,368 kB (measured): the device's proportions, and no sum an
  app makes can pass a TouchPad's. A device with no more memory than that sees its own.
- **Palm's own SDL calls.** Atlantis started, then quit at the first tap: `undefined symbol:
  SDL_GetMultiMouseState`. Palm's SDL 1.2 added four public calls (its headers mark them
  PALM): `SDL_GetMultiMouseState(which, x, y)` and `SDL_GetRelativeMultiMouseState`, a
  finger's state, finger 0 being SDL's own mouse, and `SDL_GLES_LoadLibrary` and
  `SDL_GLES_GetProcAddress`, SDL's GL loader under other names. Lunacy's SDL has all four now
  (`sdl-lunacy`). Palm's library also exported SDL 1.3's haptic API with no header in the
  PDK; FIFA and Raging Thunder 2 declare and call it themselves (a scan of every ARM binary
  in the mirror for SDL calls the runtime lacked found these and nothing else of Palm's).
  A TouchPad has no vibration motor, so Lunacy's has no haptic devices: nothing opens, and
  every call on one fails with SDL's error. Lunacy's SDL now exports everything Palm's did.

**Worms was drawn a quarter turn off: portability's numbers.** On the reference TouchPad Worms
is upright; on Lunacy its picture was turned, text reading bottom to top, on the Fold3 and the
HP 10 G2 alike. Its `metadata.json` is `{"version":1,"devices":[601]}`, which Lunacy read as
PDL's 601, the TouchPad, and so gave it the 1024 x 768 surface. A logging preload
(`Workbench/probe/wlog`: every SDL and PDL call Worms makes, with arguments and results) run
under Worms on both machines showed the difference: on the TouchPad `SDL_GetVideoInfo` and
`SDL_SetVideoMode` are 480 x 800, a Pre3's screen, and Marmalade draws a portrait game
upright in it. 601 is libnapp's number for the Pre3 (§6f's table). With libnapp's numbering
Lunacy emulates the Pre3 for Worms, the card turns its 480 x 800 buffer, and it is upright
on both devices. On the way, ruled out (each measured on the TouchPad or tried on the
Fold3): the SDL driver's name ("fbcon" on the TouchPad, "lunacy" here), SDL's version
(1.2.13 there), `PDL_GetHardware`, the device name, the GL strings, the OS version's string,
an early accelerometer reading, `/proc/meminfo`.
Its music is MP3 (`Audio/Music/Title.mp3`), which Lunacy's SDL_mixer couldn't play; the
TouchPad's (1.2.10) decoded MP3 through Palm's ffmpeg. SDL_mixer is now built with MP3 through
SMPEG 0.4.5 (LGPL 2, Debian armel), its own MP3 path in 1.2, rather than libmad, which would
have made it GPL; Worms loads its title music. Atlantis posts a "start.game" ping to a Big Fish server that is gone;
it doesn't wait for it.

## 6h. Emulators: launchers, what `uname` says, file modes, 2026-11-01

Six emulators on the Galaxy Tab A7 Lite (arm32, native through libenosys): 2600.emu, MD.emu and
Snes9x EX (explusalpha 1.5.2), NesEm HD 1.2.0, EMU7800 1.8.8 and SuperNES 1.0.4. Each played a
game with touch and sound at 55 to 60 frames/s: Frogger, Sonic, Super Mario World (in both
SNES emulators), Dr. Mario and Super Mario Bros, Asteroids. Nothing in Lunacy names any of them.

**A launcher that execs.** The explusalpha `main` is a stub: it reads `uname`, and if the
machine has `v7` in it, runs `3-armv7` when `PDL_GetPDKVersion()` is above 300, else `armv7`; with
no `v7`, `armv6`. Three things stopped it. An `execv` of a glibc binary fails, the kernel having no
`/lib/ld-linux.so.3`, so it exited 1; `aarch64` has no `v7`; and Lunacy answered 300. Measured on
the reference TouchPad: `armv7l`, PDK version **303**. The preload now answers `armv7l`, libpdl 303,
and the exec family (`execv`, `execve`, `execvp`) goes through `execpdk/webos_exec.h`, the same rule
as a start script's (§6d), with the command in `LUNACY_PDK_REEXEC`: the loader or qemu, not
libenosys, which goes on watching across the exec. The binaries beside `main` are readied as `main` is
(`PdkRuntime.readySiblings`).

**A first frame before the surface.** These menus draw once and wait for input. That swap came
before the TextureView had a surface, and `attach` then cleared the card black until the first
touch. `attach` now shows the frame it already has.

**`scandir`** opens its folder inside glibc, past the preload's `opendir`, so NesEm and SuperNES
saw no ROMs in `/media/internal`. **`getcwd`** named Android's path in explusalpha's file picker;
it now answers `/media/internal/...`, and a relative exec is made absolute before it is mapped.

**File modes.** NesEm saves `data/.prefs.dat` with `open(O_CREAT|O_TRUNC|O_WRONLY, S_IWUSR)`. On a
TouchPad every file in `/media/cryptofs` and `/media/internal` reads `rwxrwxrwx` (measured), so this
never showed; Android honoured it, the file was `--w-------`, and NesEm never read its settings
back: its on-screen pad sat at 0,0 and wasn't drawn in a game. What an app creates, its owner can
now read and write. `open` also repairs such a file on EACCES (tested with a small binary under the
preload), but NesEm's existing `--w-------` file did not get repaired that way in use: the fix
reached it when NesEm next saved and recreated the file.

**Measured on the reference TouchPad, the same as Lunacy.** Same app, ROM and taps, driven by
`Workbench/probe/tapshot.c` (scripted taps, frames saved from the swap): Super Mario Bros has no
title logo there either, and NesEm draws no gamepad in a game until its positions are saved
(Settings, Configure Controls, Default Positions, OK, Accept Changes); the picture has the same size
and place. Neither is Lunacy's. What Lunacy had to fix is that saving them stuck.

**Under qemu, the Pixel Tablet (2026-11-01).** An arm64 release of this work, with no 32-bit mode
to fall back on: all six play at 59 to 60 frames/s on the Tensor G2, the emulating process at about
60% of a core (SuperNES 100%). The launcher's exec, the first frame, `/media/internal` in the picker
and NesEm's readable `.prefs.dat` all behave as on the A7 Lite.

**Found on the way: the bus socket gone from a running Lunacy.** On the Pixel, right after the
update, `var/run/luna-send.sock` wasn't there: `palm-install` said "no response" and `luna-send` got
ENOENT until Lunacy restarted. The ROM has nothing to do with it (it never touches `var/run`, and an
update on the A7 Lite and the Fold3 left the socket alone). Android can create a new shell before it
destroys the one going, and the old shell's `LunaSendServer.stop()` then deleted the new shell's
socket by its path. Forced on the Fold3 with Lunacy behind Home (`am start -f 0x10008000`, new
shell's `onCreate` 0.45 s before the old one's `onDestroy`) it left the same picture: same process,
no socket. The Pixel's own trigger wasn't caught, its log having wrapped. `stop()` now leaves the
file, which `start()` clears anyway. The same overlap left the relay's `Novacom` on the old shell,
with that shell's `WebosRoot` and luna-send tokens and the new one failing to bind ("Address already
in use"); there is now one listener a process, serving the newest shell. In the bad order after
both changes, the socket stays and `palm-install -l` answers.

**Found after: start scripts.** Setting `LUNACY_PDK_GUEST_PRELOAD` on every launch, for the
preload's own exec, also reached libexecpdk, which made it the LD_PRELOAD of libenosys, a bionic
program: `library "libc.so.6" not found`, and every app whose main is a script failed on
Android 10 and later (ScummVM, Worms). libenosys hands the preload on itself, so the variable now
waits for it. All the PDK apps were launched on the Fold3 after the fix.

**Open.** Dead Space starts and plays with a horrible noise, the same on the build before this work (Fold3, codepoet); left for later. NesEm HD quits (exit 0) half a second after its video mode on the Fold3's cover screen (800 x 480), on 0.8.4 as on 0.9.0, and runs unfolded (2026-11-03). NesEm's strings say the gamepad is "Portrait only", yet it draws and works in landscape;
it reads the accelerometer's joystick events in its games list. Turning a device there isn't
tested. SMB's Start didn't take on some early presses and did later on the same file, not
explained; on the TouchPad a press at 21 s with no gamepad saved did nothing, as expected.

## 6i. Glu's and Gameloft's phone games: touches, two GL apps, movies, the app's own path, 2026-11-03

Four of codepoet's "Broken" folder on the Galaxy Z Fold3 (arm64, native through libenosys), all
phone games run under Portability (§6f) at 320 x 480: Guitar Hero 5 Mobile and Family Guy (Glu),
The Oregon Trail and H.A.W.X. (Gameloft). Each now reaches its menus and play. Four general fixes,
none naming an app.

**Every tap on (1, 1).** Glu's engine sets its mode with `SDL_SetVideoMode(2, 2, 16, SDL_OPENGL)`
and draws through GLES. Portability forces the surface to the phone's 320 x 480, as libnapp's
forced OGL resolution did, but SDL 1.2 sets the mouse's range to the size *asked for* before the
driver runs (`SDL_SetMouseRange(width, height)` in `SDL_video.c`), so every touch was clamped to
(1, 1). Guitar Hero read each tap as "next option" and its first menu never went away. The driver
now sets the range to the forced size.

**Two PDK apps at once crashed the shell.** With Guitar Hero left in its card, Family Guy's first
tap ended Lunacy: `ArrayIndexOutOfBoundsException` in `PdkGl.replay`, a reply of 24 bytes into an
array of 12. The GL server kept the replay's state in statics (the reply buffer, client arrays,
bound buffers, the app's framebuffer and name maps), and each app replays on its own thread. That
state is now per thread (`__thread`); the device-capability caches stay shared.

**Movies.** Lunacy's `libSDL_cinema` answered failure everywhere. Palm's API (the PDK's
`SDL_cinema.h`, and the TouchPad's `/usr/lib/libSDL_cinema.so`, pulled and read): `CIN_Init` and
`CIN_LoadCIN(url)` answer 1 for success, `CIN_Play` is void, and the end of a movie is an event:
`SDL_USEREVENT`, `user.code` `SDL_CINEMAEVENT` (0xE000), `user.data1` `SDL_CINEMA_EOS` (0), or
`SDL_CINEMA_ERR` (1) on an error. H.A.W.X. said "can't int" (init) and waited for a movie that never
ended; Oregon Trail went on with the movie it was refused. The stand-in now keeps the contract:
init and load succeed, and play ends the movie at once with the EOS event. There is still no
player; a game shows no intro.

**The app's own path.** Oregon Trail then crashed jumping to `0x2e6f676e`, the text "ngo." of a
path: it builds its movie's URL from its folder in a buffer sized for the TouchPad's
`/media/cryptofs/apps/usr/palm/applications/...`, and Lunacy's folder,
`/data/user/0/org.webosarchive.lunacy/files/cryptofs/apps/...`, is 36 characters longer. Oregon
Trail takes it from `argv[0]`, which the loader now sets to the binary's webOS path (`--argv0`;
qemu's `-0`); the preload maps that path back through the root's `/media/cryptofs/apps` link. A start
script keeps its own. `/proc/self/exe` and `getcwd` still name Android's folder. Giving them the
webOS path too broke Fruit Ninja: apkenv finds its APK through `/proc/self/exe`, and its libc
wrappers `stat` with raw system calls (`__NR_stat64`, `__NR_fstatat64`) that never reach the
preload, so a `/media/...` path doesn't exist for them and Mortar's file manager died
(`std::bad_alloc`). On a TouchPad that path was real; here it can only be presented where every
reader goes through glibc.

**How it was found.** `Workbench/pdk-evtrace.c`, preloaded after Lunacy's own through
`files/pdk/env`, logs the game's `SDL_SetVideoMode`, `PDL_SetOrientation`, mouse events as
`SDL_WaitEvent` and `SDL_PollEvent` return them, and on SIGSEGV the faulting PC and LR with the
library each is in. A hang showed as the main thread running (`/proc/<pid>/task/*/stat`) while
another sat in `sock_wait_for_wmem`, which here was only audio being paced.

**Open.** N.O.V.A. 2 and Asphalt 5, from the same folder, were not tried; Dead Space's noise
(§6h) is as it was. No movie plays; a player is a later piece of work.

## 7. Still to do on the first path

- A visible hybrid plugin's picture, drawn over its object in the page (no app needing it
  has turned up yet).

- The bus for `PDL_ServiceCall` through the host, as JS services have it.
- The launcher's icon for a `pdk` app shows it as runnable only where the runtime is
  present; the banner says so where it isn't.
- More of the TouchPad's SDL behaviours a game may depend on (which events `which`
  carried), with the probe approach above (`/tmp`, no install).

## 6j. Movies play: libSDL_cinema over Android's player, 2026-11-07

Until now `libSDL_cinema` was a stand-in that kept Palm's contract and played nothing: a game's
intro ended at once (§6i). codepoet: not acceptable for 1.0. Lunacy's library (`libcinema/cinema.c`)
now asks the shell to play the movie, and the shell plays it with Android's `MediaPlayer`.

**Palm's library, read again.** The TouchPad's `/usr/lib/libSDL_cinema.so`, disassembled: a client
of webOS's media player (`libmedia-api`, `media::MediaPlayer`), sized to the display
(`SDL_WebOsHookGetDisplayRect`), paused while the app is in the background
(`SDL_WebOsHookRegisterPausedCallback`). Only the player's end-of-stream and error callbacks push
the SDL event (`PlaybackControlLogic::eosChanged`, `::errorChanged`), so `CIN_Stop` ends a movie
with no event. `CIN_LoadCIN` checks its URL for `file://`.

**How it goes here.** Each `CIN_*` call is a PDL request on the app's connection
(`{"call":"cinema","op":"load"|"play"|"pause"|"stop","url":…}`). `PdkWindow` finds the file
(a `file://` URL or a path: in the webOS root, `/media/internal` through `UserFiles`, or relative
to the app's folder) and plays it on a `TextureView` over the card, on black, letterboxed, turned
when its shape is the other one from the device's as a game's screen is (`orient`), from a file
descriptor (the media server can't open a path in Lunacy's own storage). Touches go through to
the game. It pauses while the card is behind (`setStageActive`). The end or an error comes back as
`LPDK_CINEMA` (26), which the SDL event reader pushes as Palm's `SDL_USEREVENT`, code
`SDL_CINEMAEVENT` (0xE000), data1 `SDL_CINEMA_EOS` (0) or `SDL_CINEMA_ERR` (1). A load before the
app has a video mode, or a file that isn't there, fails as the real one would.

The movies on the Fold3 are ordinary MP4 and MOV (H.264 or MPEG-4 video, AAC or PCM audio): H.A.W.X.'s
480 x 320 intro, Oregon Trail's logo, Asphalt 5's clips, Nova 2's 1024 x 768. Checked: H.A.W.X.'s
intro plays with its sound on the Fold3's cover screen (codepoet: "looks and sounds great").


## 6k. VFP short vectors, PVRTC for Asphalt 5, a draw's own vertices, 2026-11-07

Dead Space (apkenv) played with a screech on the Fold3, and Asphalt 5 drew a white screen; both
are clean on the TouchPad, and Dead Space was clean on the HP 10 G2 and the Pixel Tablet.

**VFP short vectors.** VFP before ARMv8 could run one data-processing instruction over a short
vector: with FPSCR.LEN at n-1, `vadd.f32 s24, s8, s16` adds eight registers when n is 8. EA's audio
core uses it (Dead Space's `MixWithGain`, `CopyWithGain`, `LinearInterpolate` and three more, LEN
8 and 4), and so does Gameloft's 4x4 matrix multiply (Asphalt 5, ten copies, LEN 4). An ARMv8 CPU
running 32-bit code under a 64-bit kernel ignores LEN, and each instruction computes its first
element only: Dead Space mixed one sample in eight (one stereo frame, then seven of zeros, at the
right rate), and Asphalt's matrices came out wrong. A 32-bit kernel emulates short vectors where
the CPU lacks them, at a trap per instruction, and qemu honours them. Measured with
`Workbench/probe/vfpvec` (a LEN-8 add of 1..8 and 10..80):

| | runs | result |
|---|---|---|
| Galaxy Z Fold3, Kyocera A101BM, Galaxy Tab A7 Lite (64-bit kernels) | natively | 11 0 0 0 0 0 0 0 |
| HP 10 G2 (32-bit kernel) | natively | 11 22 .. 88 |
| Pixel Tablet (Lunacy's qemu 11), and qemu 8.2 on the desk | emulated | 11 22 .. 88 (`-cpu cortex-a15` refuses LEN) |

The preload rewrites such code as it is loaded (`libpreload/vfpvec.h`), one rule for every
program: each run from a `vmsr fpscr` whose register was just `orr`ed with LEN or STRIDE bits, up
to the next `vmsr fpscr`, is copied into a trampoline within branch reach. Each vector
instruction is spelt out as its n scalar ones in the architecture's order (bank 0 scalar, a
bank-0 second operand scalar, wrap within the bank). FPSCR is written with LEN clear, so the copy
is right on any CPU. Branches out and PC-relative loads (`ldr`, `vldr`, `add rX, pc, rY`) are made
absolute, and the run's entry points, its start and any branch into it from outside, branch to
the copy. The pages are patched through an anonymous copy mapped over them, so no file-backed
page is written (anonymous executable memory, which ART's JIT and the shell's qemu need too, and
no page is writable and executable at once). Code is scanned at start (`dl_iterate_phdr`), after
`dlopen`, and when apkenv's linker makes a library read-execute (`mprotect`). It runs on every
CPU, the 10 G2's too, where it saves the kernel's trap. A run it can't take is left as it was and
logged. The log says `vector VFP runs rewritten as scalar` with the count, and whether the CPU
ignores LEN. Dead Space's mixer plays clean on the Fold3.

**PVRTC for GLES 1.** Asphalt 5, a Pre game made to run on the TouchPad, checks
`GL_IMG_texture_compression_pvrtc` and decodes its PVRTC textures itself
(`PVRTDecompress.cpp`) when it isn't there. On Lunacy every mipmapped texture it uploaded, its
whole 3D world, was zeros (the single-level ones, menus and HUD, were right), black with texturing
on, on the Fold3 and the 10 G2. Lunacy's GLES 1 now offers the extension, which is true: the
server decodes PVRTC where the driver hasn't it (above, `pvrtc.h`). The game uploads compressed
textures and the world draws (codepoet: "full graphics"). The TouchPad doesn't offer PVRTC
(measured with `Workbench/probe/modeprobe/glprobe.c`: ATC, 3DC, ETC1 and paletted), so there the
game's own decoder ran and worked. Why it gives zeros here is still open.

**A draw's own vertices.** A GLES 1.1 draw from arrays in the app's memory sent elements 0 up to
the highest it touched. Asphalt draws its track piece by piece from one array of some 32,000
vertices, so each draw sent about 1 MB per attribute, three per draw and 80 draws a frame. The
client now sends from the lowest element to the highest, with the lowest in the ARRAY command's
fifth word, and the server points GL that many elements before its copy. The frame rate went from
unplayable to smooth on the Fold3 (25 frames/s, the game's own pace). GLES 2 sent from element
0 until §6l.

**Still open.** N.O.V.A. 2 plays its intro movie, then opens `PostEffect_gl2.bdae`, which none of
its archives hold (wrong: it falls back to one that does, §6l), and crashes on the missing object (SIGSEGV at 0x50, after "File not found"),
on the Fold3 and on a fresh install on the 10 G2. Advertising the TouchPad's GLES 2 extensions
that the stream passes through (depth textures, 32-bit indices, float textures, anisotropy)
changed nothing. What the TouchPad does at that point is next to measure: its GLES 2 strings
(`glprobe2.c`) are Adreno 220's, with 35 extensions to Lunacy's 7.

## 6l. Asphalt 6 and N.O.V.A.: strict GLSL, a program's own attributes, where a crash is, 2026-11-12

codepoet asked for Asphalt 6 (1.0.2, a TouchPad game, GLES 2) and N.O.V.A. (1.1.0, a Pre game,
the first of the series) on the Galaxy Z Fold3. Both start, play their movies and reach their
menus; Asphalt 6 closed as a race started (exit 139), and N.O.V.A. plays as it is: menus, the
first level's cutscene and play, at about 24 frames/s.

**Strict GLSL.** Every race shader failed: "unexpected tokens following #endif". Gameloft's
Glitch engine writes `#endif]` in its shader prelude. GLSL ES allows only a comment after
`#else` or `#endif`; Adreno 220's preprocessor ignored the rest, as C preprocessors do, and the
Fold3's driver refuses the shader. The GLES 2 server now blanks such tokens, up to a comment or
the line's end, before `glShaderSource` (`gl_server.c`, `shader_source`); a valid shader comes
through unchanged, and the log says once that it happened. Not measured on the TouchPad: it
wasn't on its cable. That the game ships the line is the evidence its driver took it.

**A draw's own elements, for GLES 2 too.** With the shaders compiling, the crash stayed. Read
from outside the process (below), it was `memcpy` in the GLES 2 client's `send_attribs`, with
0x126c4 bytes still to copy at an address the process may not read (SEGV_ACCERR): partway through
an array, not at its start. GLES 2 sent each array from element 0 up to the draw's highest index;
a driver copies from the draw's lowest index, and the GLES 1 stream has done the same since §6k.
Asphalt 6 points an array into memory whose elements below a draw's lowest aren't all mapped. The
ATTRIB command now carries the lowest element after the stride, the client sends from it, and the
server points GL that many elements before its copy (`array_base`, shared with GLES 1).

A first attempt was wrong, and was pushed: it sent only the attributes the current program reads
(learnt at link: `GL_ACTIVE_ATTRIBUTES`, `glGetActiveAttrib`, `glGetAttribLocation`), on the
theory that the array belonged to an attribute the program didn't read. The race then ran on the
folded Fold3, but codepoet's races on the unfolded screen crashed in the same `memcpy` with the
same counts: the layout of memory had moved, as it did with the preloaded handler below. That
filter is kept, since a driver fetches only the program's active attributes too, but it is not
what fixed the game. With both, Asphalt 6 races at 60 frames/s on the unfolded Fold3, codepoet
racing several times and skipping the pre-race movie, and no crash. **Lesson:** a crash that
depends on memory layout isn't fixed by one passing run; race in more than one posture and
condition before calling it done.

**Where a crash is.** A signal handler preloaded into the game to find the fault moved it away:
with one more library loaded the race ran clean every time, and without it the crash came back
every time. libenosys already runs the app as its ptrace child and sees every signal first, so
it now logs the first few fault signals (SIGSEGV, SIGBUS, SIGILL, SIGFPE) with the fault
address, `pc` and `lr` as file and offset from the process's maps, and the registers, as
`lunacy: crash ...` lines in the app's log, before passing the signal on. Nothing in the app's
process changes. Only on Android 10 and later, where libenosys runs; an offset is the file's,
so `llvm-readelf -l` gives the address to look up.

**N.O.V.A. 2, looked at again.** The 6k note had it wrong: `PostEffect_gl2.bdae` isn't what
fails. The game asks for `<name>_gl2.bdae` because its GLES 2 flag (0x630240) is set and its
quality level (0x630244) is 0, the default without a `device.txt`, as it would be on the
TouchPad. It then falls back to the plain name, and `effects.gla/posteffect.bdae` opens: the
archive's names are encrypted on disk, so they were read decrypted from the game's heap, held
at the fault by a temporary preload. The "Error - File not found" it prints names an **empty**
file (`427ac4` prints the header, the name, the footer). The crash follows in its first
main-loop update (`9e33c`, `25e2b0`): a lookup (`c0f70`) returns NULL and `cc4d8` reads 0x50
from it. The strict-GLSL and attribute fixes above don't change it. Next: where the empty name
comes from, or the same moment on the TouchPad.

## 6m. ALSA, and an SDL 2 inside the app: VVVVVV, 2026-12-12

VVVVVV 2.4.5 (`com.binkynomics.vvvvvvebos`, an unofficial TouchPad port) links SDL 2 statically
and asks the device for little: `libGLES_CM.so`, `libasound.so.2`, glibc, and `libpdl.so`, which
it opens with `dlopen`. From libpdl's handle it takes `PDL_Init`, `PDL_SetTouchAggression`,
`PDL_GesturesEnable` and SDL 1.2's `SDL_Init`, `SDL_GL_SetAttribute`, `SDL_SetVideoMode`,
`SDL_PollEvent`, `SDL_GL_SwapBuffers` (Palm's libpdl brought SDL 1.2 in; Lunacy's needs it too).
SDL 1.2 gives it the GLES 1 screen and the touches; its own SDL 2 runs the offscreen video
driver, takes the events the glue pushes, and plays sound through ALSA.

It stopped twice on Lunacy:

- **127, `libasound.so.2` not found.** The TouchPad had alsa-lib in `/usr/lib`, its "default"
  PCM going to the sound server; Palm's PDK never listed it, but a binary can link it by name.
  Lunacy now has its own `libasound.so.2` (`LunaRuntimes/pdk/libasound`): the playback half of
  ALSA's PCM API, exported with alsa-lib's symbol versions (`ALSA_0.9`, `ALSA_0.9.0rc4`). Its one
  PCM, "default", sends interleaved S16_LE frames to the shell on an `'A'` connection, exactly as
  the SDL 1.2 audio driver does, so the shell plays it through an AudioTrack; the socket's
  buffer is the pacing (one period's send buffer, as there). `snd_pcm_avail` always offers a
  whole buffer and `snd_pcm_writei` blocks. Capture isn't there: a capture PCM fails to open
  with `-ENODEV`. With no shell (a desk test) it plays silence at the stream's pace.
- **"Could not create window: lunacy not available".** PdkHost set `SDL_VIDEODRIVER=lunacy` and
  `SDL_AUDIODRIVER=lunacy` so that SDL 1.2 chose Lunacy's drivers, which waited for those
  names as the dummy drivers they were written from wait for "dummy". The variables are every
  SDL's in the process, and the port's SDL 2 has no "lunacy". They are SDL 1.2's only drivers,
  so they are now always available, and PdkHost no longer sets the variables: each SDL picks
  its own, as on a device. `Workbench/probe/plugin-desk.py` still sets them; that is harmless.

Seen on the Pixel Tablet (qemu, debug 907): the language screen, then the title, then play;
SDL 2 opens ALSA at 44100 Hz stereo with 441-frame periods and the track runs. The port's
own touch scheme, not a Lunacy one: in menus, slide on the left to choose and tap the right
side to select (taps on the left half alone do nothing).

## 6n. Classic Revamped: a Palm OS engine, 2026-12-20

Classic Revamped 1.0.0 (`org.webosports.app.classicrevamped`, webOS Ports) is MotionApps'
Classic, the Palm OS emulator webOS shipped for the Pre, around a new launcher. The launcher,
`classic` (Linaro GCC 7.5, glibc 2.25), draws the Palm screen with SDL 1.2 and takes the touches;
it forks the engine, `engine/lib/libMA_*.so` with the ROM in `engine/palmos/rom0`, and
interposes much of libc for it (files, FIFOs, shared memory, semaphores, `posix_spawn`, the
bus through `/usr/bin/luna-send`, PulseAudio's write callback). It ran on the TouchPad and
stopped on Lunacy at five things, one after another. Each is now general:

- **`mkfifo`** (`/tmp/palmclassic/mafb: No such file or directory`). The preload mapped the
  webOS root for most file calls but not `mkfifo`, `mknod` or glibc 2.25's `__xmknod`; it does
  now.
- **Libraries that ask for an executable stack.** `libMA_PartsLib.so` and
  `libMA_PalmosLinuxDal.so` carry a `PT_GNU_STACK` with `PF_X` (an old toolchain's default; they
  make no trampolines). Loading one makes glibc turn the whole process's stack executable,
  which Android's policy refuses: `cannot enable executable stack`. The main binary was already
  copied with the flag cleared (`PdkRuntime.runnable`); a library can't be copied beside itself
  under another name, as these have no SONAME and are found by name. So when a package has such
  a library, `PdkRuntime.shadowed` builds `<app>/.lunacy.shadow`: the package's tree again,
  symlinks for everything but the main binary (a readied copy) and the libraries that asked (a
  copy with `PF_X` cleared, under the same name), with real folders only on the way to them. The
  app runs from there, so `$ORIGIN` (taken from the path the loader is given, links not
  resolved) finds the cleared copies. The shadow is checked on each launch, follows a package
  that changes, and is removed when nothing needs it; packages that need nothing (most) get no
  shadow. The package itself is never touched (rule 5).
- **`libpulse.so.0`.** The engine plays through PulseAudio's threaded main loop. Lunacy now
  has its own libpulse (`LunaRuntimes/pdk/libpulse`), as for ALSA (6m): contexts and playback
  streams (U8, S16 LE/BE, float, S32, to S16 on at most two channels, with the stream's volume),
  each stream sending to the shell on its own `'A'` connection, which the shell plays through an
  AudioTrack of its own (PdkHost now keeps one per connection). The write callback asks for
  data as the buffer drains: by default a 250 ms target and a quarter of that before a
  request, PulseAudio's own defaults. The TouchPad's sound server's values were not measured.
  Recording fails as with no source (`PA_ERR_NOTSUPPORTED`). With no shell it plays silence at
  the stream's pace (`tests/pulse_test.c`).
- **Shared memory and named semaphores.** The engine uses System V `shmget`/`shmat`, POSIX
  `shm_open` and `sem_open`. Android's kernel leaves System V IPC out and its seccomp policy
  refuses the calls, and there is no `/dev/shm`. The preload (`libpreload/ipc.h`) keeps them as
  files in the webOS root, mapped shared so a process and its children see one segment:
  System V segments in `/tmp/.lunacy-shm` (`id-<n>`, with `key-<key>` a link to it), POSIX objects
  and semaphores in `/dev/shm` under glibc's names. A semaphore is made in place with
  `O_EXCL` (Android refuses the hard link glibc uses to publish one whole); an opener waits for
  it to be written. `ftok` stats the mapped path. One difference: a segment removed with
  `IPC_RMID` can't be attached again by its id, which Linux allowed until the last detach.
  `tests/ipc_test.c` checks them on the build machine, a forked child included.
- **`/proc/bus/input/devices`.** The engine reads it to find a "QEMU USB Tablet" and asserts
  the file opened; Android refuses the read (`EACCES`). The preload answers that refusal, for
  that file only, with an empty file, as a device with no such input.

Then two more for the bus: the launcher starts `/usr/bin/luna-send` with `posix_spawn`, which
the preload didn't map (it now runs it as it does `execve`, through the loader), and the PDK
process had no bus address, so luna-send got `ECONNREFUSED`. PdkHost now gives a PDK app
`LUNACY_BUS` and a token of its own, which LunaSendServer serves on the public bus only, under
the app's id: a native app gets no more than a web app (rule 10).

Seen on the Galaxy Tab A7 Lite (debug 9502): Palm OS boots to its launcher; Calculator, Memos
and Prefs open and take taps; the strip's Home returns to the launcher; the keyboard button
brings up Android's keyboard and what it types reaches the Palm field; a memo stays after the
card is thrown and the app launched again; throwing the card ends both processes. The audio
stream opens (44100 Hz stereo) and AudioFlinger shows the track playing; the sound itself was
not heard. Brothers In Arms 1.0.9 still runs as before, with no shadow.

Its alarm doesn't use the stream: the engine asks the bus for LunaSysMgr's
`tones_3beeps_otasp_done` (`systemsounds/playFeedback`), an on-demand sample Lunacy lacked, so
the alarm was silent. The shell now has all of the TouchPad's system samples (fix log,
2026-12-20).

**The heap where webOS had it (same day, the Nexus 5).** On Android 6 Classic stopped at once:
`KALTimer.c:197: KALTimerTaskMain: Assertion '!err' failed`. A trace preload over the engine's
own `KALMutexReserve` showed it returning `0xf009` for a mutex at `0xb8fa0618`: the engine keeps
its objects as handles and checks one with a signed comparison (`cmp r0, #255; ble`), so a
pointer above 2 GB is "invalid". On webOS the kernel ran the binary, and its heap began just
after the program, low. Lunacy runs the glibc loader as the program, and the heap begins where
the kernel puts it for that: just after the program on the A7 Lite's 4.19 (`0x00de9000`), but
after the loader, above 2 GB, on the Nexus 5's 3.4. Every PDK app on an older kernel had its heap
up there; Classic is the first seen to care.

So on the loader path without libenosys (Android 5 to 9), the main binary's readied copy
(`PdkRuntime.readied`) also carries the loader's own path, appended to the file, with
`PT_INTERP`'s file offset and size pointing at it; its address still points at webOS's name in
the mapped program, which is what glibc's loader reads, while the kernel reads the path from
the file. PdkHost gives the preload that copy (`LUNACY_PDK_DIRECT`) and the folders the loader
was given (`LUNACY_PDK_LIBRARY_PATH`). The preload, as it loads, checks where the heap began; if
above 2 GB, it runs the copy again with the kernel itself, the same arguments (webOS's
`argv[0]` included) and `LD_LIBRARY_PATH` for the folders, which it clears again in the new
process; nothing the app starts sees any of them. The copy is checked on each launch by its
length, time and last bytes, since the loader's path moves when Lunacy is reinstalled. Start
scripts' binaries and the binaries a program execs still go through the loader.

Seen on the Nexus 5 (Android 6.0.1, debug from 2026-12-20): Classic's heap at `0x008dd000`,
Palm OS's launcher drawn; the PDK sweep's 15 scenarios all start and show what they should,
each from its readied copy (the heap checked in Classic's only). The A7 Lite (Android 14, libenosys) is unchanged: 15 of 15.
