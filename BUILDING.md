# Building Lunacy

Two APKs come out of one Gradle build: **AndroidLuna**, the shell, and **LunaKeyboard**, the
optional companion keyboard. Neither depends on the other.

## What you need

- **JDK 17** and the **Android SDK** (`compileSdk 35`). Point Gradle at the SDK with a
  `local.properties` at the top of the repo: `sdk.dir=/path/to/Android/Sdk`.
- **Android NDK r28c** (`android-ndk-r28c` under the SDK's `ndk/`, or `ANDROID_NDK`), only for
  `fetch-assets.sh`: it compiles the small launcher that lets Node run as a library for JS
  services and supplies a 16 KB-aligned libc++. Skip it and everything but JS services still
  builds. **NDK r21e** as well (`21.4.7075529` under the SDK's `ndk/`, or `ANDROID_NDK_R21`),
  only to rebuild Node itself with 16 KB alignment (`AndroidLuna/tools/build-node.sh`); without that, `fetch-assets.sh` falls back to
  nodejs-mobile's 4 KB prebuilt and says so.
- **Python 3 with Pillow**, for the tools that generate assets and compare screenshots.
- A device or emulator running **Android 5.0 (API 21)** or later.

## Layout

| | |
|---|---|
| `AndroidLuna/` | The shell: Kotlin and Android Views, `minSdk 21`. Its `src/main/assets/` carries the Luna artwork and the injected page scripts. |
| `CoreApps/` | The bundled webOS apps, one folder per app id with its NOTICE ([its README](CoreApps/README.md)). The build copies them into the APK at `assets/apps/`. |
| `LunaKeyboard/` | The keyboard, an `InputMethodService`. Self-contained; see [its README](LunaKeyboard/README.md). |
| `LunaRuntimes/` | Lunacy's changes to the frameworks apps load from the OS - `enyo-1.0/`, `mojo/` and `calendar/` - as patch series with a CHANGES.md against upstream. Not compiled: `fetch-assets.sh` applies them to a stock tree. |
| `AndroidLuna/tools/build-busybox.sh` | Builds busybox for both ABIs against Android's own libc (bionic), as position-independent executables, without `FEATURE_SUID`. Android's seccomp policy for apps kills a process on any system call bionic doesn't make: the prebuilt busyboxes call `setuid()` as every applet starts, and a static glibc build died in its own startup on Android 17 (package scripts died with exit 159 either way, and the 64-bit root had no commands at all). Needs only the NDK. `fetch-assets.sh` runs it when `local-build/busybox/out/` has no build and copies that build into `local-jni/` on every run; delete `out/` to rebuild. The applets bionic can't build (mount, hush, ifconfig, su and a few more) are listed in the script; none is anything a package script uses. |
| `LunaRuntimes/pdk/` | The PDK runtime's sources (Docs/pdk.md). `AndroidLuna/tools/build-pdk.sh` builds it with the NDK's clang against a Debian armel sysroot it downloads, into `local-assets/pdk/` and `local-jni/armeabi-v7a/`; `fetch-assets.sh` runs it at its end, since it empties both folders (about 15 s once its downloads are cached). |
| `Docs/` | Architecture, roadmap, the shell reference, and the device notes. |
| `Workbench/` | Probes, device helper scripts and local clones. Not part of either APK. |
| `Meta/` | Artwork, including the launcher icon the mipmaps are made from. |
| `out/` | Where the built APKs land. Not committed. |

## Build

`build.sh` at the top of the repo is the one way to build, and the same commit builds the same
bytes each time:

```sh
./build.sh debug                 # the shell for both ABIs and the keyboard, debug-signed
./build.sh debug --fetch         # the same, after running fetch-assets.sh (it runs by itself when
                                 # LunaRuntimes/ or the script is newer than local-assets/)
./build.sh debug --test-apps     # a development build, with the test apps
./build.sh release               # signed with codepoet's key: fresh assets, clean build, lint
./build.sh publish               # a significant release: release, debug and the GPL source
```

It checks the toolchain first (JDK 17, the SDK in `local.properties`, `local-assets/`
populated), and then:

- runs Gradle without the daemon or the build cache;
- removes the old APKs of the same type from `out/`;
- checks that every APK it expects is there;
- writes `out/SHA256SUMS`;
- prints the version, the build number and the commit.

A release has more rules. It refuses:

- a tree with uncommitted changes, because the build number is the last commit's;
  `--allow-dirty` overrides this;
- a missing `keystore.properties`;
- `--test-apps`;
- a failure in `./test.sh`, the build machine's tests, which it runs first
  ([Docs/test-plan.md](Docs/test-plan.md)); `./build.sh debug --test` runs them too.

A release also runs `fetch-assets.sh` (`--no-fetch` skips that), builds from clean, runs lint,
and checks every signature with `apksigner`.

A release ships the source of the GPL programs in its APKs beside them (QEMU and the
libraries it loads, libpurple and its plugins, the AIM plugin, BusyBox; see [NOTICE](NOTICE)).
`./build.sh publish` builds a significant release ready to upload: the release build, the
debug build, and then `AndroidLuna/tools/gather-gpl-sources.py`, which gathers that source
into `out/Lunacy-<version>-gpl-sources.tar` and adds it to `out/SHA256SUMS`; it is attached to
the GitHub release with the APKs. The release APKs then go into Lunacy's own F-Droid repository with
`Meta/fdroid/update-repo.sh` ([Meta/fdroid/README.md](Meta/fdroid/README.md)). Its options go to the release build. It checks every download against its SHA-256, and stops if
a Termux package Lunacy ships no longer matches the termux-packages recipe it bundles. The APKs are reproducible because AGP's encrypted
dependency block is left out of them (it was new bytes on every build); app bundles keep it for
Google Play. The Gradle tasks underneath still work alone:

```sh
AndroidLuna/fetch-assets.sh      # once, and again whenever the vendor clones change
./gradlew assembleDebug          # both APKs
./gradlew lintDebug              # NewApi is fatal here: minSdk 21 has to hold
```

The APKs land in **`out/`** at the top of the repo, named after their module, ABI and variant:
`out/AndroidLuna-arm32-debug.apk`, `out/AndroidLuna-arm64-debug.apk` and
`out/LunaKeyboard-debug.apk`. (Gradle also leaves its own
copies under each module's `build/outputs/apk/`; `out/` is the one to reach for.) Build one
alone with `./gradlew :AndroidLuna:assembleDebug` or `./gradlew :LunaKeyboard:assembleDebug`,
and `./gradlew clean` empties `out/` along with the modules' build folders.

### Without `Workbench/vendor`: Luna DE only

A checkout that hasn't Lunacy's `Workbench/vendor` can still make Luna DE's assets, from a
TouchPad running webOS CE 3.1.0 or 3.2.0: `AndroidLuna/get-assets-from-touchpad.sh`, then
`AndroidLuna/fetch-assets.sh --desktop` ([DesktopLuna/README.md](DesktopLuna/README.md),
"Packaging"). The Android build's native parts need the rest of `Workbench/vendor`.

### What `fetch-assets.sh` does

It fills `AndroidLuna/local-assets/`, which is **not committed**: the TouchPad's own Enyo 1.0 tree
(from `Workbench/vendor/touchpad/enyo-0.10`) with `LunaRuntimes/enyo-1.0/patches/` applied, Palm's Mojo from a reference TouchPad with its own
patches, third-party test apps, and Node for JS services. Glimpse is the exception: it goes to
`AndroidLuna/local-test-apps/`, also not committed, and is in the APK only when the build asks
for it:

```sh
./gradlew assembleDebug              # what users get: no Glimpse
./gradlew assembleDebug -PtestApps   # a development build, with it
```

A release is always built without `-PtestApps`. A patch that no longer applies is a
build failure, not a silent skip. The script also keeps the APK small: Enyo's `support/` (the
SDK's examples and enyo-compress) is left out, Node and its libc++ are stripped, and the
frameworks' symlinks - which the device is full of, and which Gradle's asset merger refuses -
are recorded in a manifest (`fw.links`, `rootfs.links`) and followed at run time rather than
copied as files, which had shipped every framework twice. The Gradle build deflates every
asset but the sounds and runs R8 on the debug build too (shrinking only, no renaming:
`proguard-rules.pro`). The shell builds one APK per ABI, each about 47 MB:
`AndroidLuna-arm32-debug.apk` for 32-bit devices (every Android 5 one), targeting API 24, and
`AndroidLuna-arm64-debug.apk` for 64-bit ones, targeting API 28 (two product flavours, `arm32`
and `arm64`). It needs the local clones under
`Workbench/vendor/`, so a fresh checkout builds the shell but starts without Enyo until those
are in place.

### Unit tests

```sh
./gradlew :AndroidLuna:testArm32DebugUnitTest
```

Plain-JVM tests of the pure functions (`AndroidLuna/src/test`), and db8's queries on a real
SQLite through Robolectric (`Db8Test`), a test-only dependency: nothing of it ships in the APK.
Robolectric fetches its Android runtime from Maven the first time, so the first run needs the
network.

### The PDK runtime's host tests

```sh
LunaRuntimes/pdk/tests/run.sh
```

C tests of the PDK runtime, built with the build machine's own `cc` (or `HOST_CC`) and run there.
`AndroidLuna/tools/build-pdk.sh` runs them before it builds anything, so a release can't carry
a runtime they fail. `send_test.c` checks `LUNACY_Send` (`sdl-lunacy/lunacy_send.h`, the code the
SDL driver compiles): a send on one socket isn't held up by another socket that is full - one
lock for every socket halved games' frame rates in 0.9.2's test round - and threads sending on
one socket each get their messages out whole. `mailauth_test.c` checks the translation of the
mail services' logins into XOAUTH2 (`libpreload/mailauth.h`, [Docs/oauth.md](Docs/oauth.md)): the
IMAP and SMTP logins, the hidden error challenges, and everything else passing unchanged.

## Install and run

```sh
adb install -r out/AndroidLuna-arm32-debug.apk   # or -arm64- for a 64-bit device
adb install -r out/LunaKeyboard-debug.apk
adb shell am start -n org.webosarchive.lunacy/.shell.ShellActivity \
    --es launch <appid> [--es params '<json>']
```

Cards are inspectable from a desktop Chromium at `chrome://inspect` while the device is on
USB; development builds turn WebView debugging on. `Workbench/cdp.sh` drives the same protocol
from the command line.

## The icon

The launcher icon, the splash logo and the notification icon are made from codepoet's artwork in
`Meta/` (needs Pillow):

```sh
python3 AndroidLuna/tools/make-icons.py
```

The launcher icon is `Meta/LunacyRobot.png` in front of a patch of `Meta/LunaOnly.png`'s starry
sky: an adaptive icon on Android 8 and later (with a one-colour layer for Android 13's themed
icons), and the same picture in a rounded rectangle on Android 5 to 7. The notification icon is
the crescent from `Meta/LunaRound.png`. LunaKeyboard keeps its own icon.

## Before changing anything

Read [CLAUDE.md](CLAUDE.md) for the rules the project holds itself to - chiefly that no app is
ever patched, that unimplemented services return real errors rather than fake success, and that
every compatibility fix is logged in [Docs/fix-log.md](Docs/fix-log.md) with the layer it landed
in. [Docs/dev-workflow.md](Docs/dev-workflow.md) covers the devices, the reference TouchPad and
how visual changes are checked.

## Signed releases

A release is `./build.sh release` (or `./gradlew assembleRelease`): `out/AndroidLuna-arm32-release.apk`,
`out/AndroidLuna-arm64-release.apk` and `out/LunaKeyboard-release.apk`, signed with
codepoet's key from 0.5.5 on. The key is named in `keystore.properties` at the top of the
repo, which is git-ignored and stays on the machine that builds releases (its format is in
`build.gradle.kts`); the passwords are read from files it points at. Without it a release build
is unsigned. A release build isn't debuggable, so the adb development extras that install a
package or run a command (`install`, `sh`, `rawsh`) aren't in it; `launch`, `layout` and
`launcher` are. Debug builds are still signed with the SDK's debug key, and Android won't
update one with the other: moving between them means uninstalling first, which takes Lunacy's
data with it.

## Version and build number

The version name (`versionName` in `gradle.properties`, which both APKs read) is changed by hand, when
codepoet decides. The build number counts itself: it is the number of commits behind the
build, so every commit is a new build. Device Info shows both. A build from a tree with
uncommitted changes carries the last commit's number.

Android's `versionCode` is made from the build number, one per APK, since build 931: the
build number times ten, plus 1 for arm32 and 2 for arm64; the keyboard's is plus 0. Build 931's
are 9311, 9312 and 9310. The two Lunacy APKs of one build differ, so an installer that has
both, F-Droid above all, picks arm64 wherever the device can run it (with one shared code,
F-Droid gave the 64-bit Surface Duo arm32 in 1.3.2; codepoet, 2026-12-15). Every new code is
above every old one (930 and below), so updates go on. The build number is still what people
see: Device Info, `build.sh`, the crash log and `/etc/palm-build-info`. A debug build still
installs over the same ABI's release only after an uninstall; an arm32 build installed over an
arm64 one of the same build is now a downgrade (`adb install -r -d`, debug only).
