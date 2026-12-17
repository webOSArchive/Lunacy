# Development workflow

How Lunacy is built, run and checked against a real TouchPad. Everything here was worked
out on the reference devices. Changes made to the Android device are listed separately in
[android5-setup.md](android5-setup.md).

## Layout

| Path | What | Committed |
|---|---|---|
| `AndroidLuna/` | The Lunacy app (Kotlin, Android Views, `minSdk 21`) | yes |
| `AndroidLuna/src/main/assets/luna/` | LunaCE images (Apache 2.0), Prelude fonts and TouchPad wallpapers (abandonware), each with a NOTICE | yes |
| `AndroidLuna/src/main/assets/lunacy/` | Injected page scripts: the compat layer, `input.js`, `engine.js`, `media.js` and `layout.js`, in that order (input model and flicks; the 2011 engine's ways; URLs, media and WebSQL; the window and the card), `bridge.js` (PalmSystem, PalmServiceBridge), `net.js` (network shim), `websql.js` (WebSQL on WebViews that dropped it), `fonts.css` (generated) | yes |
| `AndroidLuna/src/main/assets/certs/` | Mozilla CA roots for Lunacy's own HTTP (MPL 2.0), with a NOTICE | yes |
| `CoreApps/` | The bundled apps, outside the shell so they can be compared and shared with LuneOS (the build copies them into the APK at `assets/apps/`; [README](../CoreApps/README.md)): Lunacy's own (Device Info, the shortcuts to Android's settings, Sounds & Alerts), Palm's own that ship as abandonware (Screen & Lock, Help, Exhibition, Clock, Calculator, Memos, and the Video Player, which has no icon and is launched by other apps), and App Catalog 6.2, webOS Archive's restoration of the TouchPad's own. Each carries a NOTICE | yes |
| `AndroidLuna/src/main/assets/luna-systemui/` | The system UI webOS served from the OS, at its own paths: Lunacy's file picker | yes |
| `LunaRuntimes/enyo-1.0/` | Lunacy's changes to Enyo, as patches against upstream, with CHANGES.md as the fork's change log | yes |
| `LunaRuntimes/calendar/` | Lunacy's changes to webOS CE's calendar framework, as patches, with CHANGES.md |
| `LunaRuntimes/mojo/` | Lunacy's changes to Palm's Mojo, likewise, with CHANGES.md explaining how Mojo is packaged | yes |
| `LunaKeyboard/` | The companion keyboard APK, built by the same Gradle root and depending on nothing in Lunacy ([its README](../LunaKeyboard/README.md)) | yes |
| `LunaRuntimes/pdk/` | The PDK runtime's sources: SDL 1.2's Lunacy video, event and audio drivers (`sdl-lunacy/`, LGPL like SDL) and Lunacy's libpdl (`libpdl/`); built by `AndroidLuna/tools/build-pdk.sh` into `local-assets/pdk/` and `local-jni/armeabi-v7a/libld-linux.so` ([pdk.md](pdk.md)) | yes |
| `AndroidLuna/local-assets/` | Stock Enyo 1.0 with those patches applied, Mojo and the other frameworks, the webOS root's ROM (`rootfs/`), and settings apps not yet shipped, populated by `AndroidLuna/fetch-assets.sh` | no |
| `AndroidLuna/local-test-apps/` | Glimpse and the Enyo samples (Sampler, HelloWorld), also from `fetch-assets.sh`; in the APK only with `./gradlew assembleDebug -PtestApps` | no |
| `AndroidLuna/test-apps/` | Lunacy's own test apps (`org.webosarchive.lunacy.notifytest`); in the APK only with `-PtestApps` | yes |
| `AndroidLuna/tools/gen-fonts-css.py` | Regenerates `fonts.css` from the shipped Prelude files | yes |
| `AndroidLuna/tools/node-launcher.cpp` | Node's `main()`, built by `fetch-assets.sh` into `liblunacynode.so` for JS services | yes |
| `AndroidLuna/tools/build-node.sh` | Rebuilds nodejs-mobile's `libnode.so` from source with 16 KB-aligned segments, into `Workbench/vendor/nodejs-mobile/v0.3.3-16k/` | yes |
| `AndroidLuna/local-jni/` | `libnode.so` (nodejs-mobile 0.3.3), `libc++_shared.so`, the launcher and busybox, for 32-bit and 64-bit ARM, from `fetch-assets.sh` | no |
| `Workbench/probe/` | TouchPad probe apps that record the contract: `…lunacy.probe` (PalmSystem, the input model, WebSQL, the text indexer), `…lunacy.netprobe` (the network, from a 2.2.4 phone), `…lunacy.htmlprobe` (how the device's parser reads a self-closed tag), `…lunacy.cssprobe` (window metrics and the layout webOS apps were written against, no framework) and `…lunacy.mojoprobe` (a Mojo app that builds a piece of another app's scene with real widgets and logs the geometry) and `…lunacy.emuprobe` (what an app that carries no `uiRevision` is told about the machine - deliberately the only one without it), `…lunacy.winprobe` (the app-facing window calls and properties, driven by launch parameters; its `card` and `dash` actions open more windows), `…lunacy.slowprobe` (an app slow to call `stageReady`) `…lunacy.headprobe` (a `noWindow` app that opens its first card late), `…lunacy.jsprobe` (what the engine does with `"use strict"`, and with a DOM collection called as a function), `…lunacy.enyoprobe` (an Enyo 1 toolbar's boxes, for [luna-deltas.md](luna-deltas.md) A12), `…lunacy.webviewprobe` (an `enyo.WebView` at `height: 100%` in a flexed pane with a header after it, as Email's message view has; logs the boxes and every `scrolledTo`, for Enyo patch 0006), `…lunacy.fontprobe` (which font file each Prelude name and weight draws, and when the default face is ready; built with its fonts by `fontprobe.sh`), `busprobe.sh` (one page packaged under several app ids, for which bus a page reaches), `…lunacy.scriptprobe` (what a package's install script sees), `installprobe.sh` (App Catalog 6.2's own direct-install files run under a `com.palm.*` id), the root-shell scripts `keymanager-probe.sh` and `appinstallservice-probe.sh`, `plugin-desk.py` (a hybrid app's plugin run on the desk under `qemu-arm-static`, its handlers called as its page would: pdk.md §6c), and `glstateprobe.c` (an Android device's GLES 1.1 driver under the GL server's conditions: one fogged, textured quad read back, with flags for each condition and for a context or surface switch before the draw; built with the NDK and run in Lunacy's sandbox over the novacom relay) | yes |
| `Workbench/*.sh`, `Workbench/cdp.mjs`, `Workbench/seams.py` | Device helper scripts, DevTools from the command line, and the border-image seam finder (both below) | yes |
| `Workbench/vendor/` | Local clones: enyo-1.0, LunaCE, luna-sysmgr, webos-catalog-service, and files pulled from the TouchPad (frameworks, `/etc/palm`, fonts, wallpapers, a WebView 64 APK) | no |
| `Workbench/vendor/palm-apps/` | Palm's own apps pulled off the reference TouchPad (Clock, Exhibition, Video Player), before they are bundled | no |
| `Workbench/vendor/touchpad/sysmgr-qml/` | The device's own `/usr/palm/sysmgr/uiComponents` QML, which is what the shell's Exhibition faces are drawn from | no |
| `Workbench/vendor/touchpad/email/` | The TouchPad's native mail stack as it is on the device: `mojomail-imap`, `mojomail-smtp` and `filecache`, the libraries they link (`sysroot/usr/lib`), webOS CE's `ssl11`/`ssl11mail` (links made relative), their D-Bus service files and ls2 roles, `/etc/palm/db_kinds`, `filecache_types`, the IMAP and othermail account templates, and Email (`com.palm.app.email`, from `/media/cryptofs/apps`); `fetch-assets.sh` lays the services into the ROM. Also `contacts` and `caja` beside the other frameworks, and `command-resource-handlers.json` | no |
| `Workbench/vendor/openwebos/` | Open webOS's sources, for reference only: `app-services` (mojomail, the accounts service), `luna-service2`, `db8`, `activitymanager`, `configurator`, `luna-sysservice` (github.com/openwebos, Apache 2.0) | no |
| `Workbench/vendor/touchpad/eas/` | The TouchPad's Exchange service as on the device: `mojomail-eas` (and its debug launcher), libxml2 (`sysroot/usr/lib`), its D-Bus service file and ls2 role, its `/etc/palm/db` kinds and the security-policy base kinds from `db_kinds`, the Exchange account template, and the package's control file and file list; `fetch-assets.sh` lays it into the ROM ([eas.md](eas.md)) | no |
| `Workbench/vendor/touchpad/messaging/` | webOS CE's messaging stack off the reference TouchPad: Messaging 3.0.6607, Herrie's transport, libpurple 2.14.13 and its helper plugins, the transport runtime (`usr/lib/synergy-runtime`), the chat threader, kinds, activities and frameworks; plus `usr/lib/purple-2/libaim.so` (the webOS Chat project's build) and `usr/bin/imaccountvalidator` (3.0.5's); `fetch-assets.sh` lays it into the ROM ([messaging.md](messaging.md)) | no |
| `Workbench/vendor/touchpad/messaging-305/` | webOS 3.0.5's messaging stack, from the TouchPad's 3.0.5 doctor image (each package's files by its `/usr/lib/ipkg/info` list), with Messaging 3.0.6606 in `ipk/`; the AIM account template comes from here | no |
| `Workbench/vendor/im/` | Clones of webOS-ports/imlibpurpleservice and webOS Archive's iMessage and BlueBubbles connectors, for reference | no |
| `Workbench/vendor/touchpad/tz/` | The TouchPad's `/usr/palm/ext-timezones.json`, the system service's zone list | no |
| `Workbench/vendor/herrie/` | A clone of Herrie's mojomail-legacy-eas, for reference ([eas.md](eas.md)) | no |
| `Workbench/vendor/touchpad/os-services/`, `etc-db/`, `etc-openal/`, `etc-activities/` | The TouchPad's OpenAL configuration, its palmprofile, accounts, calendar reminders and meeting update, contacts and contacts linker services, its account templates, its `/etc/palm/db` and `tempdb` kinds, and the contacts services' `/etc/palm/activities` files; `fetch-assets.sh` builds the webOS root's ROM from them. `contacts-tp/` is the raw pull they came from | no |
| `Workbench/vendor/touchpad/icu/` | The TouchPad's `libicuio`, `libicule` and `libiculx` (ICU 3.6), which Quick Office's plugin links besides the ICU the mail services brought; `fetch-assets.sh` lays them into the ROM's `/usr/lib` | no |
| `Workbench/vendor/oscar/` | A clone of the webOS Chat project (github.com/webOSArchive/Oscar-AIM-for-webOS); `fetch-assets.sh` clones it when missing and takes `client/webos-chat` from the commit it pins (`OSCAR_COMMIT`) with `git archive`, leaving the working tree alone | no |
| `Workbench/vendor/webos-ce/` | A copy of the webOS CE project's `system/` folder (CE's palmprofile account template, Enyo accounts library with the App Catalog icon (taken again at 3.2.0-CE-Release), `contacts` framework and Mojo's `palmcontactsVersion1_0` builtin) and of `apps/org.webosarchive.photos.service` (Photos' edit service), with the commits they were taken at in `COMMIT`; `fetch-assets.sh` lays them over the TouchPad's | no |
| `Workbench/vendor/settings-apps/` | Palm's settings apps not yet shipped; `fetch-assets.sh` copies the ones that aren't already in `CoreApps/` into `local-assets/apps/` for testing | no |
| `Workbench/results/` | Screenshots and logs | no |
| `Meta/` | codepoet's artwork, including the launcher icon the mipmaps are made from | yes |
| `out/` | Where both modules' APKs are copied when they build | no |

## Build and run

```sh
./build.sh debug --fetch        # fetch-assets.sh, then every APK into out/ (BUILDING.md); ./build.sh release for a release
AndroidLuna/fetch-assets.sh     # once, and whenever the vendor clones change (needs NDK r21e)
./gradlew assembleDebug         # both modules; :AndroidLuna:assembleDebug for the shell alone
./gradlew lintDebug             # NewApi is fatal: minSdk 21 must hold
adb install -r out/AndroidLuna-arm32-debug.apk   # every APK builds to out/; -arm64- for a 64-bit device
adb install -r out/LunaKeyboard-debug.apk
adb shell am start -n org.webosarchive.lunacy/.shell.ShellActivity \
    --es launch <appid> [--es params '<json>']
```

**Over Wi-Fi, not USB.** The development VM's USB passthrough drops during installs and
leaves the device `offline` (CLAUDE.md). Plug in once for `adb tcpip 5555` (needed again
after every reboot), then `adb connect <ip>:5555`, unplug, and pass `-s <ip>:5555` when
more than one device is attached. The test devices:

| Device | Address | Note |
|---|---|---|
| Nexus 5 (Android 6, the phone layout) | `192.168.10.193:5555` (it moves between .193 and .195; .193 on 2026-11-19) | `adb tcpip` over the cable after a reboot. Asleep, its Wi-Fi may not answer the first `adb connect` ("No route to host"): wake it, or ping this machine from it over the cable, and connect again |
| Nexus 7 2012 (Android 5.1.1) | `192.168.10.198:5555` | the same |
| Pixel Tablet (Android 17, arm64 only) | `192.168.10.153:5555` | `adb tcpip` as above (it answered on 5555 on 2026-10-03); wireless debugging's pairing port varies per reboot, so prefer tcpip |
| HP 10 G2 (Android 5.0.1, the reference) | `192.168.10.36:5555` (it moves between .36 and .38; .36 on 2026-11-14) | `adb tcpip` over the cable after a reboot (it answered there on 2026-10-04) |
| Galaxy Tab A7 Lite (Android 14) | `192.168.10.27:5555` | `adb tcpip` over the cable after a reboot (it moves between `.27` and `.29`; was `.27` until 2026-11-01) |
| Kyocera A101BM (Android 12, arm64) | `192.168.10.58:5555` | **Not to be touched** (codepoet, 2026-11-16): it is their F-Droid update test device, and holds a release installed through F-Droid. No installs, uninstalls or scripts |
| Galaxy Z Fold3 (Android 15, foldable) | `192.168.10.111:5555` (.175 until 2026-12-17) | No longer a daily driver (codepoet, 2026-12-17): reset, wireless debugging paired again and `adb tcpip 5555` from it (connect port 37869 that day). Its Lunacy data from 2026-12-05 survived the reset. Has Shizuku-Next, for Android cards (luna-deltas A31) |
| Chromecast with Google TV (Android 14, TV) | `192.168.10.195:<port>` (41925 on 2026-11-23) | No `adb tcpip`: port 5555 is refused, so it is wireless debugging only. Paired once on 2026-11-23 (pairing holds). The connect port changes after a reboot or when Wireless debugging is toggled: scan its open high ports and `adb connect` each until one answers. Never `adb connect` the pairing dialog's port, which spoils the pairing |
| Surface Duo (Android 15 since an update; arm64, two screens) | `192.168.10.24:5555` (.74 until 2026-11-26; .24 on 2026-12-06) | `adb tcpip` over the cable (2026-11-26, after allowing this machine's key on it). AT&T unit, 2784 x 1800 across both screens at density 400. Arrived with Lunacy 1.1.0 (792) installed. Two screens like the Fold3's two panels: don't `wm size` it |

- `--es install <url or path>` installs a package through the same path the App Museum
  uses. To install from a local copy of the package host, serve it and forward the port:
  `python3 -m http.server 8123` in the folder, `adb reverse tcp:8123 tcp:8123`, then
  `--es install http://localhost:8123/<file>.ipk`. Installed apps live in the app's data
  (`adb shell run-as org.webosarchive.lunacy ls files/cryptofs/apps/usr/palm/applications`),
  and `adb shell pm clear org.webosarchive.lunacy` removes them all.
- **JS services** need the Android NDK r28c (unpacked as `ndk/android-ndk-r28c` under the SDK,
  or set `ANDROID_NDK`) and nodejs-mobile 0.3.3's Android zip unpacked in
  `Workbench/vendor/nodejs-mobile/v0.3.3/`; `AndroidLuna/tools/build-node.sh` (NDK r21e and the
  nodejs-mobile source in `Workbench/vendor/nodejs-mobile/src`) rebuilds Node 16 KB-aligned
  into `v0.3.3-16k/`, which `fetch-assets.sh` prefers. Their logs appear as `svc [<name>] …`; their files are
  under `files/webos/` in the app's data (`/media/internal` is `files/webos/media/internal`).
- `--ei trimMemory <level>` hands the shell an Android memory warning (Android 5's `am` has
  no `send-trim-memory`): 10 is `RUNNING_LOW`, 15 `RUNNING_CRITICAL`. Apps hear it as
  `Mojo.lowMemoryNotification`, and "normal" follows once 30 s pass without another.
- `--es layout auto|phone|tablet` sets the FormFactor preference ([phone.md](phone.md)) and
  rebuilds the shell in that layout, its cards kept; `--ez launcher true` opens the launcher, for screenshots over adb.
- Android cards (Android 14 and later; [luna-deltas.md](luna-deltas.md) A31): `--es launch
  org.webosarchive.lunacy.firstuse --es params '{"only":"cards"}'` puts First Use's choice
  of cards up alone, and `"androidCards"` Shizuku-Next's set-up page. [Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next)'s server
  starts from its app, or over adb with its own starter (`adb shell <its lib
  dir>/arm64/libshizuku.so`, until the next reboot), and Lunacy picks it up by itself.
- `--es sh '<command>'` runs a command through the package-script runner, in the webOS root
  and under the app's own sandbox, with its output in the log; `--es rawsh '<command>'` the
  same through Android's shell with no environment of Lunacy's. For telling the sandbox's
  doing from the runner's ([pdk.md](pdk.md), 5a).
- The activity is `singleTask`. A second `am start` with `launch` arrives through
  `onNewIntent`, which launches or relaunches the app.
- **Lint matters.** A plain debug build does not stop calls to APIs newer than Android 5.
  `StaticLayout.Builder`, an Android 6 API, crashed the launcher before lint was set to make
  NewApi fatal.

## Android tablet (HP 10 G2, Android 5.0.1)

- **Screenshots:** `Workbench/lshot.sh <name> [portrait]`, saved upright to `Workbench/results/`.
- **Logs:** the MediaTek build floods the 256 KB log buffer, and `logcat -G` isn't
  supported. Stream the log while testing:
  `adb logcat -v brief Lunacy:V chromium:E AndroidRuntime:E '*:S'`.
- **The network shim logs every request** as `net [<appid>] <method> <url> <status> <size>`.
- **Every page load logs its viewport** (`[appid] loaded … viewport WxH dpr …`), which is
  useful for checking the scale.
- **Screen recording:** `adb shell screenrecord --time-limit 4 /sdcard/x.mp4`, then
  `ffmpeg -vf fps=8` to get frames. Use it for motion checks such as flick inertia. For
  "does it still pop in?", extract both runs at `fps=10`, `montage` the same frame numbers
  side by side, and - to put a number on it - measure each frame's difference from the last
  one over a region that holds only the chrome you care about; the frame where that settles
  is when the UI stopped assembling.
- **Rotation for tests:** set `settings put system accelerometer_rotation 0`, then
  `user_rotation 0` (portrait) or `3` (landscape, upright in screenshots; `1` is upside
  down). Put `accelerometer_rotation 1` back afterwards.
- **Fake battery states:** `dumpsys battery set level N`, `set usb 0` and `set ac 0`, then
  `reset`. Android 5 has no `unplug`.
- **Measuring smoothness.** SurfaceFlinger's own present times are the ground truth for what
  the screen showed, and they need no developer-options switch:
  `adb shell "dumpsys SurfaceFlinger --latency 'org.webosarchive.lunacy/…ShellActivity'"`
  gives 128 rows of `desired actual ready` in nanoseconds; the gaps between the *actual*
  column are the frames people see (17 ms is one vsync). Trigger the thing under test with
  `input keyevent 4` rather than `input swipe` where you can - `input` starts a whole JVM, and
  a 250 ms swipe overlaps what you are measuring.
  `dumpsys gfxinfo org.webosarchive.lunacy` (after `setprop debug.hwui.profile true`) breaks a
  frame into Draw/Prepare/Process/Execute, but on this device a blocked WebView shows up as
  "Process" and looks like drawing cost when it is really waiting. For that,
  `adb shell atrace -b 16384 -t 4 gfx view hwui webview` and pair the `B|`/`E|` marks: if the
  work inside a frame is small and the *gaps between frames* are large, something is blocking
  the pipeline rather than drawing slowly.
- **Measuring what a page waits for.** `./cdp.sh eval` with
  `performance.getEntriesByType("resource")` gives every request's `startTime` and
  `responseEnd` against `performance.timing`. That is how the framework art's arrival was
  timed, and it separates "the file is slow" from "the page asked late" - which turned out to
  be the whole story.
- **Inspecting pages:** `chrome://inspect` works, because a debug build of Lunacy turns on WebView
  debugging (a release build leaves it off).
- **Driving the tablet without hands:** `adb shell input tap <x> <y>`, `input swipe` (a long
  press is a swipe that ends where it started), and `input keyevent KEYCODE_BACK` for the home
  button. Coordinates are device pixels, which on the HP 10 G2 are TouchPad pixels. This is
  how the launcher's edit mode and the file picker were checked against the TouchPad.
  - **Wait until Lunacy is really up.** Just after `am start` the shell may not yet be the
    window in front, and a tap then lands on whatever app is underneath - it opened Google
    Camera, Photos and the Assistant on 2026-09-22 before that was understood. Allow 15-20 s
    after a cold start, and check `dumpsys window | grep mCurrentFocus` if in doubt.
  - **What `input` can't do** - press, hold, move, hold, let go, as dragging one launcher icon
    onto another needs - `Workbench/touch.py "x,y" hold:900 "x2,y2" hold:800` plays through
    `sendevent` on the touchscreen itself. Each `sendevent` is a process of its own, so a
    stepped move is much slower than a finger; `STEP=1000` makes a move one jump.
  - **Held or dragged a card?** A card-view drag longer than `TAP_RADIUS` in `input swipe` is
    a scroll or a throw; a hold is a swipe that stays still for 700 ms.
  - **The tablet's orientation** follows the sensor (`accelerometer_rotation` 1). For
    portrait shots, `settings put system user_rotation 0` with `accelerometer_rotation 0`, and
    put `accelerometer_rotation` back afterwards; `lshot.sh` is told `portrait` only when the
    screen really is.
- **DevTools from the command line:** `Workbench/cdp.sh` (Node 22+) forwards the running
  Lunacy's DevTools socket and talks to one page, chosen by a substring of its URL:
  - `./cdp.sh eval '<expr>' <appid>` prints the expression's value, for reading app state
    such as `enyo.$` components, computed styles or media elements. A promise is awaited, so
    a bus call can be made from a page: `new Promise(r => { var b = new PalmServiceBridge();
    b.onservicecallback = r; b.call(uri, params) })`;
  - `./cdp.sh send <Method> '<json>' <appid>` sends any DevTools method;
  - `./cdp.sh inject '<js>' <appid>` runs a script before the page's own and reloads it.
    Wrapping `setTimeout` and `clearTimeout` this way is what found the Enyo
    `webkitCancelRequestAnimationFrame` bug;
  - `./cdp.sh list` shows the open pages.
  Android 5's `adb shell` has no `pidof`, which is why the script reads `ps`.

## Reference TouchPad (webOS CE 3.1.0, LunaCE 5.0.0)

Reached over novacom (`novacom`, `novaterm` and the `palm-*` SDK tools).

A **bone-stock TouchPad (HP webOS 3.0.5)** is available too, and is the control for telling
HP's behaviour from LunaCE's. Its `/etc/palm` is byte-identical to the reference device's; see
the note in [luna-shell-reference.md](luna-shell-reference.md). `novacom -l` names them
`topaz-linux` either way, so connect one at a time.

- **`luna-send` needs a pty.** Its output is lost under `novacom run`. `Workbench/tp.sh
  '<command>' [wait]` runs a command through `novaterm`.
- **Screenshots:** `Workbench/tpshot.sh <name> [rotation]` (`-90` for portrait; `90`, then
  rotate `-90` again, for landscape; check the result). It uses
  `palm://com.palm.systemmanager/takeScreenShot`.
- **Closing an app** by id: `Workbench/tpclose.sh <appid>...` (the application manager closes
  by process id, which it looks up). A home press from the card view opens the launcher, and
  the launcher is how the reference launcher screenshots were taken without touching it.
- **When a screenshot can't be taken:** `takeScreenShot` takes a few seconds on the device, so
  a burst (`tpburst.sh`) is one frame every ~3 s. `/dev/fb0` is 1024 × 2304, three BGRA
  frames; `cat` it and slice it if the service is in doubt.
- **Home button:** `Workbench/tpkey.sh 350` injects key 232 (`KEY_CENTER`, octal 350) into
  `/dev/input/event0` (gpio-keys). There is no remote touch: the launcher and menus need
  codepoet to tap.
- **Wake and unlock:** `luna-send -n 1 palm://com.palm.display/control/setState
  '{"state":"unlock"}'`, and `setProperty '{"onWhenConnected":true,"timeout":1800}'` to keep
  it on.
- **Log reading:** `/var/log/messages` rotates fast. Use `palm-log -f <appid>` while
  launching.
- **Copying trees off the device:** `novacom run file:///bin/tar -- cf - -C <dir> <name> |
  tar xf -`. `novacom get` handles single files. The frameworks `fetch-assets.sh` copies into
  the APK come from there: `-C /usr/palm/frameworks` for `mojo`, `mojocommon`, `mojo2`,
  `prototype`, `mojoloader.js`, `mojo.core`, `underscore`, `foundations`, `globalization`,
  the `metascene.*` and the media ones, into `Workbench/vendor/touchpad/`. `media` there is a
  symlink to `/usr/lib/luna/luna-media-shim`, so copy that instead and name it `media`.
- **If the device's apps sit on a loading splash and `palm-install` says "file open failed",**
  it is in USB drive mode: `/media/internal` and `/media/cryptofs` are handed to the host, so
  nothing on the device can read them. `grep media/internal /proc/mounts` comes back empty.
  Nothing here can fix it - tap **Done** on the device. Don't mount the volume from this side
  while the device is sharing it.
- **If novacom hangs:** `novacom -l` times out when the daemon is stuck. Restart it with
  `sudo systemctl restart novacomd`, which works non-interactively here.
- **Driving the test app without touches:** `palm-launch -p '{"do":"push"}'
  org.webosarchive.lunacy.notifytest`. Actions are `banner`, `banners`, `push`, `pop` and
  `popup`. In Lunacy, pass the same JSON with `--es params`.
- **Package and install our apps:** `palm-package <dir>`, then `palm-install <ipk>`.
- **Putting the same markup on both machines.** When a layout comes out wrong here and right
  on the device, build it in `…lunacy.cssprobe` (plain CSS) or `…lunacy.mojoprobe` (a real
  Mojo scene) and read the two columns side by side before blaming the engine: on
  2026-09-22 the table-cell layout that looked like the cause of drPodder's stub of a
  playback bar turned out to lay out identically on the TouchPad. Both log to `palm-log` on a
  device and to the console in Lunacy (`adb logcat`, or `cdp.sh eval 'window.__cssprobe'`).
  A probe app needs `"uiRevision": 2` in its `appinfo.json`, or webOS runs it in a 320 x 480
  phone-emulation card and every measurement is of the wrong window.
- **The probe app** (`Workbench/probe`, 0.1.2 on the reference TouchPad) records the contract
  to `palm-log`. `net.js` in it measures cross-origin XHR against `httpbin.org`, which echoes
  what the server saw. Install the same `.ipk` in Lunacy (`adb push` it to
  `/data/local/tmp`, then `--es install`) and compare the two logs line by line. Run `palm-log -f org.webosarchive.lunacy.probe`, then `palm-launch` it, and
  add a check to `probe.js` when a question comes up.

## Reference Pre3 (HP webOS 2.2.4)

An AT&T Pre3, reached over novacom exactly as the TouchPad is — `Workbench/tp.sh` and
`novacom get` both work against it unchanged. It is the phone-shaped reference, and what it
reports is written up in [pre3.md](pre3.md).

- **It is patched, not upgraded** (community patches through Preware, no Luna or OS upgrade),
  so `/etc/palm` mixes stock and patched files. Modification time tells them apart: the build
  date is stock, and a patched file leaves a `.webosinternals.orig` beside it. Read the
  `.orig`.
- **`systemProperties/Get` takes one `key`** on 2.2.4, not the TouchPad's `keys` array.
- **Screenshots work** as on the TouchPad: `TP_DEVICE=mantaray-linux Workbench/tpshot.sh <name> 0`
  (480 x 800, upright with rotation 0). Checked 2026-10-16.
- **Installed for measuring:** `org.webosarchive.lunacy.notifprobe` (Workbench/probe), a Mojo
  app that opens banners, dashboards, a popup alert or a full-screen card from its launch
  parameters (2026-10-16, [phone.md](phone.md) §7).

## The SDK's tools against Lunacy

With [webos-sdk-redux](https://github.com/webOSArchive/webos-sdk-redux)'s novacomd and
`webos-tools.jar` on the host (its
[LUNACY.md](https://github.com/webOSArchive/webos-sdk-redux/blob/main/LUNACY.md)), every
device that adb can reach and that is running Lunacy appears in `novacom -l` as `adb lunacy`,
beside the TouchPad. The same probe then goes on both machines with the same commands:

```sh
palm-install -d lunacy <ipk>          # and -d usb for the TouchPad
palm-launch -d lunacy <appid>
palm-log -d lunacy -f <appid>         # console output, as /var/log/messages had it
novaterm -d lunacy                    # a shell in Lunacy's webOS root
```

This replaces `adb push` and `--es install` for probe apps, and works with a release build.
The architecture doc's "Developer tools" item has how it works.

## A dummy mail account

For checking Email's layout on a device that can't reach a real server (the Nexus 5's
certificate store is too old for Fastmail), `Workbench/dummy-mail.sh` runs a throwaway one:
[GreenMail](https://greenmail-mail-test.github.io/greenmail/) 2.0.1 in Docker, plain IMAP and
SMTP without TLS, bound to this machine's loopback. A device on USB reaches it through
`adb reverse`, so it sees the server at its own 127.0.0.1. Made 2026-10-08 for the phone layout
of Email.

```sh
Workbench/dummy-mail.sh start              # the container, seeded: nine messages, Sent/Drafts/Trash
Workbench/dummy-mail.sh connect <serial>   # the device's 127.0.0.1:3143 and :3025 reach it
Workbench/dummy-mail.sh stop <serial>      # remove the container and the device's forwards
```

The seed is a mix meant for layout: plain messages, a short HTML one, a two-message thread,
a long twelve-paragraph body, a subject too long for a phone's list, and a 600 px newsletter that
should be zoomed out to fit a phone's pane. `seed` adds them again.

On the device: Email > Email Account, `dummy@lunacy.test` and password `dummy`, Sign In. The
lookup fails and Manual Setup opens: IMAP, incoming server 127.0.0.1 port 3143, outgoing
127.0.0.1 port 3025, no encryption either way, the same user and password for both. Its fields
are hard to reach with taps on a phone; from DevTools they are in the wizard's frame inside
Email's page (`cRUDAccounts_manualConfig_inHost`, `_inPort`, `_outHost`, `_outPort`,
`_outPassword`, then `isFormComplete()` and `validateAccount()` on
`cRUDAccounts_manualConfig`). Over Wi-Fi adb, `adb reverse` works the same way. The account
stops syncing when the forwards or the container go, and comes back when they return.

## Reading a probe's output when palm-log won't

`palm-log -f <appid>` holds the novacom connection, and `palm-launch` then times out behind
it. The way round is to launch over the bus and read the log file afterwards, in one go:

```sh
Workbench/tp.sh 'luna-send -n 1 palm://com.palm.applicationManager/launch "{\"id\":\"<appid>\"}" >/dev/null
                 sleep 8; grep LUNACYPROBE /var/log/messages | grep user.notice |
                 sed "s/.*<appid>: //;s/, file:.*//"'
```

`user.notice` is `console.log`; the same line comes again as `user.crit` for `console.error`,
which is the only level webOS 2.2.4 carries (see [pre3.md](pre3.md)).

**If an app launches but no card appears**, `WebAppMgr` has died - `LunaSysMgr` stays up and
keeps logging, so the device looks healthy. Check for it, and reboot if it is gone:

```sh
Workbench/tp.sh 'for p in /proc/[0-9]*; do tr "\0" " " < $p/cmdline; echo; done | grep -c WebAppMgr'
```

`ps` under `novaterm` truncates its output, which makes this look like the device is empty.

- **Border-image seams:** `Workbench/seams.sh <appid-substring> <name>` screenshots the
  tablet, reads every border-imaged widget's geometry out of the running card, and reports
  the slice boundaries that show a one-pixel step. It *locates* candidates; the verdict is a
  reference comparison, because such a step can equally be the artwork's own highlight. See
  "border-image seams" in [fix-log.md](fix-log.md) for what that measurement settled.

## A tester's log

Testers mostly have no adb, and a release build is closed to `run-as` and DevTools. Ask
for a log instead: **Device Info, App Menu, Save a Log** writes
`lunacy-log-<date>-<time>.txt` into Android's Download folder (Lunacy's own
`/media/internal/downloads` if that can't be written), and its Share button hands the file
to Android's share sheet. Ask them to save it straight after the problem shows, since
Android's log buffer holds only the last while.

The file has four parts:
- Device Info's report, without the device's serial number and webOS device id.
- Android's permissions for Lunacy, and whether Lunacy is the home app.
- Lunacy's own lines from Android's log (`logcat -d`, which is only the app's own lines
  since Android 4.1).
- webOS's `/var/log/messages`.

The bus already blanks passwords and tokens, and logs Contacts' and Calendar's calls only
by length. An email address or a message subject can still appear, and the dialog says so.
Code: `card/LogExport.kt`, and `system/saveLog` and `system/shareLog` on Lunacy's own
service.

## How changes are checked

Before a commit that touches what they cover, `./test.sh` (the build machine's tests); before a
release or a test round, the whole of [test-plan.md](test-plan.md): `./test.sh`,
`Workbench/device-test.sh` on every device, then the checks by hand.

Every visual change is compared with the TouchPad at the same scale. On the HP 10 G2 one
TouchPad px is one device px, so screenshots compare 1:1. Crop and zoom the area (PIL,
nearest-neighbour), and put the two devices side by side. codepoet judges feel; the
screenshots settle geometry.
