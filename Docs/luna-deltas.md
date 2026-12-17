# LunaCE against AndroidLuna: the deltas

A work list, written 2026-09-22 from a read of the LunaCE source (the tree vendored at
[Workbench/vendor/LunaCE](../Workbench/vendor/LunaCE), which is what the reference TouchPad
runs) against `AndroidLuna/`. Each entry says what LunaSysMgr does, what Lunacy does today,
what to change, and how to know it is right. It is written so that it can be worked through
one entry at a time without re-reading either tree.

**Status, 2026-09-23 (0.2.5, unchanged since 0.2.0):** A and B have been worked through; each entry starts with what
it came to, measured on the reference TouchPad. Open: A9 and A10, B1.5 (left as it is by
design), the system menu's VPN drawer (B3, left out) and the rest of Just Type (B6), and C.

**Read first:** [luna-shell-reference.md](luna-shell-reference.md) is the measured spec of
the shell (the `§` numbers below are its sections), and [lessons.md](lessons.md) says why
every entry ends with a check on the device. The rules in [CLAUDE.md](../CLAUDE.md) apply to
all of this: no per-app fixes, the bus never fakes a success, every new asset copied from a
device gets a NOTICE, and nothing here is done until it has been compared with the reference
TouchPad at the same scale.

**How the pointers work.** LunaCE links are to `https://github.com/webOSArchive/LunaCE/blob/master/…`
with the line numbers of the vendored tree; if a line has drifted, search the file for the
symbol named next to it. Lunacy pointers are relative links into this repo, with the class or
function to look in. The three places Lunacy's side lives:

| Layer | Where |
|---|---|
| Shell (what LunaSysMgr drew) | [AndroidLuna/…/shell/](../AndroidLuna/src/main/java/org/webosarchive/lunacy/shell/): `ShellActivity.kt`, `ShellChrome.kt`, `CardHost.kt`, `LifecyclePlatform.kt` (the apps' lifecycle itself is LunaCore's `card/AppLifecycle.kt`, shared with Luna DE), `CardLayer.kt`, `StatusBar.kt`, `Notifications.kt`, `Launcher.kt`, `QuickLaunch.kt`, `JustType.kt` |
| App-facing contract (`PalmSystem`, window properties, lifecycle) | [bridge.js](../AndroidLuna/src/main/assets/lunacy/bridge.js) (page side), [AppWindow.kt](../AndroidLuna/src/main/java/org/webosarchive/lunacy/card/AppWindow.kt) (`WindowHost` interface and `Native`), `ShellActivity.kt` (implements `WindowHost`) |
| Bus services LunaSysMgr itself provided (`com.palm.applicationManager`, `com.palm.systemmanager`) | `ShellActivity.registerServices()`, [Bus.kt](../AndroidLuna/src/main/java/org/webosarchive/lunacy/card/Bus.kt), [DockMode.kt](../AndroidLuna/src/main/java/org/webosarchive/lunacy/card/DockMode.kt) |

Priority follows the project's: what an app can notice comes before what only the eye can,
and within the shell the things the reference screenshots show come first. **A** is the
app-facing contract, **B** the shell, **C** the bus services LunaSysMgr owned, **D** the
things that look like deltas and aren't, so nobody spends a day on them.

---

## A. The app-facing contract

### A1. Full-screen cards (`PalmSystem.enableFullScreenMode`)

**Done 2026-09-22.** Measured with `Workbench/probe/org.webosarchive.lunacy.winprobe` on both machines, both orientations; the "Up orientation only" branch below is the phone-era path and does not apply to the tablet (full screen works in portrait too). Not yet checked with Palm's Video Player itself. See [fix-log.md](fix-log.md).

- **LunaCE:** the card's window grows by the status bar's 28 px and the status bar slides off
  the top, 400 ms OutCubic. Only in the Up orientation; in any other the card is always full
  screen. [CardWebApp.cpp#L1651](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWebApp.cpp#L1651)
  (`CardWebApp::enableFullScreenMode`),
  [SystemUiController.cpp#L1733](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/SystemUiController.cpp#L1733),
  [MenuWindowManager.cpp#L382](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/MenuWindowManager.cpp#L382);
  spec §1.2.
- **Who asks:** Enyo's `enyo.setFullScreen` ([system.js#L72](../Workbench/vendor/enyo-1.0/framework/source/palm/system/system.js)),
  Palm's Video Player, every Mojo video/game app; nine call sites in the tested apps.
- **Lunacy:** `bridge.js` line ~107 logs it and does nothing, so a video plays under a status
  bar. Listed in [fix-log.md](fix-log.md) "shell, full-screen cards".
- **Do:**
  1. `AppWindow.Native`: add `fullScreen(on: Boolean)`; `WindowHost`: add
     `fun fullScreen(window: AppWindow, on: Boolean)`. In `bridge.js` make
     `enableFullScreenMode` call it and remember the value on the window (webOS reports it
     back through `setWindowProperties`' `fullScreen` key, [WindowedWebApp.cpp#L1236](https://github.com/webOSArchive/LunaCE/blob/master/Src/webbase/WindowedWebApp.cpp#L1236)).
  2. `ShellActivity.fullScreen`: only acts when that window is the maximized card. Animate
     `cards`' `topMargin` from `luna.px(StatusBar.HEIGHT)` to 0 and `statusBar.translationY`
     to `-height`, 400 ms `Easing.OutCubic`, and back. The window's own resize event tells the
     page (Enyo re-reads `innerHeight`); nothing else needs sending.
  3. When a full-screen card minimizes or another card maximizes, put the bar back
     (LunaSysMgr does this from the card's window properties on focus change,
     [SystemUiController.cpp#L2161](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/SystemUiController.cpp#L2161)).
  4. Remember it per window so a card that comes back maximized comes back full screen.
- **Check:** Palm's Video Player on both machines: the bar goes, the video fills 768 px, and
  the home gesture still works from the bottom edge.

### A2. A card that asks for one orientation (`setWindowOrientation`, `windowOrientation =`)

**Done 2026-09-22, and the "easy" path is the faithful one:** held in landscape, the reference TouchPad turned the whole screen - status bar included - for a card that asked for "up", and the card then read `windowOrientation` "up". Left different: Android follows the sensor again as soon as the lock is released, where the TouchPad waited to be turned; an emulated card's request is ignored. "left"/"right" are mapped to Android's two landscapes by reasoning, not measurement.

- **LunaCE:** `"free"` lets the card turn with the screen. `"up"`, `"down"`, `"left"`,
  `"right"`, `"landscape"` or `"portrait"` fix it: the card is laid out at that
  orientation's size (`getFixedOrientationDimensions`: width and height swapped when the
  request disagrees with the screen, and the 28 px comes off the other axis) and *drawn
  rotated inside the screen* while the status bar stays where it is. An emulated card is
  always `"up"`. [CardWebApp.cpp#L95](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWebApp.cpp#L95)
  (constructor), [#L1329](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWebApp.cpp#L1329)
  (`getFixedOrientationDimensions`), [#L1399](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWebApp.cpp#L1399)
  (`setFixedOrientation`), [#L616](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWebApp.cpp#L616)
  (the rotated blit). The request also arrives from `appinfo.json`'s
  `requestedWindowOrientation`, read at line 97.
- **Who asks:** Mojo's `StageController.setWindowOrientation` (games, video), Enyo's
  `enyo.setWindowOrientation`; the bridge already records the request in
  `PalmSystem.specifiedWindowOrientation`.
- **Lunacy:** `bridge.js` `windowOrientation` setter (line ~196) records it and logs
  "rotation lock not implemented". Cards always follow the screen.
- **Do** (the easy path first, then the faithful one if it is not enough):
  1. *Easy:* `WindowHost.windowOrientationRequested(window, o)`. While that window is the
     maximized card and `o` is not `"free"`, set the activity's `requestedOrientation` to
     the matching Android value (map through `DeviceProfile.windowOrientationFor`'s inverse:
     the TouchPad's `"up"` is portrait, `"right"` is landscape); restore
     `SCREEN_ORIENTATION_UNSPECIFIED` on minimize or when another card maximizes. Also honour
     `rotationLockMaximized` from `setWindowProperties` the same way
     ([CardWindow.cpp#L1189](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindow.cpp#L1189)).
     The difference from the device: the *shell* turns with the card, where webOS turned
     only the card. Card view still works because the lock is released on minimize.
  2. *Faithful:* keep the screen free, give the `Card` a rotation of ±90/180 and lay the
     `AppWindow` out at the swapped size, as `getFixedOrientationDimensions` does; the
     status bar stays put. Only do this if a screenshot shows an app where the difference
     matters.
  3. Read `requestedWindowOrientation` from `appinfo.json` in `AppRegistry.AppInfo` and apply
     it at launch, before the page can ask.
- **Check:** a Mojo game that fixes landscape, held in portrait, on both machines.

### A3. Window properties beyond `blockScreenTimeout`

**Done 2026-09-22 for `statusBarColor` and `fullScreen`.** Measured: the colour is taken up at the *next* maximize, not while the card is already up, and `0` is black, not "default". `suppressBannerMessages`, `suppressGestures` and `rotationLockMaximized` turned out to be no-ops on the device - see D.

`PalmSystem.setWindowProperties` takes these keys
([JsSysObject.cpp#L2018](https://github.com/webOSArchive/LunaCE/blob/master/Src/js/JsSysObject.cpp#L2018)
to L2098); Lunacy's `bridge.js` `setWindowProperties` (line ~113) acts on one and logs the
rest. Do them in this order:

| Key | What LunaSysMgr does | Pointer | Lunacy step |
|---|---|---|---|
| `statusBarColor` (int RGB) | while that card is maximized the status bar's fill is the app's colour instead of `#515558`, cross-faded 300 ms | [SystemUiController.cpp#L1131](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/SystemUiController.cpp#L1131), [StatusBar.cpp#L1009](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBar.cpp#L1009), §4.1 | `StatusBar.setMode(Mode.APP, color)`; store the colour on `AppWindow`; `ShellActivity.onMaximized` passes it |
| `suppressGestures` (bool) | the bottom-edge gesture is off while that card is maximized (games) | [SystemUiController.cpp#L666](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/SystemUiController.cpp#L666), [#L2110](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/SystemUiController.cpp#L2110) | `CardLayer.onInterceptTouchEvent`: skip the edge test when `maximized.window.suppressGestures` |
| `rotationLockMaximized` (bool) | the screen stops rotating while the card is maximized | [CardWindow.cpp#L1189](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindow.cpp#L1189) | same lever as A2 step 1 |
| `suppressBannerMessages` (bool) | banners are held while that card is up | [WindowedWebApp.cpp#L1264](https://github.com/webOSArchive/LunaCE/blob/master/Src/webbase/WindowedWebApp.cpp#L1264); consumer: grep `suppressBannerMessages` in `Src/base/SystemUiController.cpp` and `Src/lunaui/notifications` | `Notifications.addBanner` queues without showing while the maximized window has it set; shows on minimize |
| `fullScreen` | see A1 | | |
| `dashHeight` | see B4 | | |
| `subtleLightbar`, `activeTouchpanel`, `alsDisabled`, `enableCompass`, `enableGyro`, `fastAccelerometer`, `webosDragMode`, `hasAlphaHole` | hardware the tablet has no equivalent for, or PDK | | keep logged |

- **Check:** an app that sets `statusBarColor` (Enyo's `enyo.windows.setWindowParams` path,
  [agent.js#L29](../Workbench/vendor/enyo-1.0/framework/source/palm/system/windows/agent.js));
  the bar's colour in a screenshot beside the device's.

### A4. `PalmSystem.deactivate`

**Not a delta - moved to D.** Measured: `enyo.windows.deactivateWindow(window)` on a maximized card does nothing on the reference TouchPad (no minimize, no `windowDeactivated`). `MethodDeactivate` only sends `ViewHost_UnfocusWindow`.

- **LunaCE:** the page asks to lose focus; the card is deactivated (the maximized card is
  minimized to card view). [JsSysObject.cpp](https://github.com/webOSArchive/LunaCE/blob/master/Src/js/JsSysObject.cpp)
  `MethodDeactivate`, and the `PalmSystem.deactivate` string in `Src/webbase`.
- **Who asks:** Enyo's `enyo.windows.deactivate(window)`
  ([agent.js#L20](../Workbench/vendor/enyo-1.0/framework/source/palm/system/windows/agent.js)).
- **Lunacy:** logged no-op (`bridge.js` line ~332).
- **Do:** `Native.deactivate()` → `WindowHost.deactivate(window)` → if it is the maximized
  card, `cards.showCardView()`. Mirror of the existing `activate`.
- **Check:** an Enyo app with two windows that hands focus back (Email's compose does on a
  device).

### A5. Banner sounds and the rest of `addBannerMessage`'s arguments

**Done 2026-09-22.** The device's `notification.wav`, `alert.wav` and `ringtone.mp3` are byte-identical to LunaCE's Apache-2.0 `sounds/`, so those are what ship. With no file named, "notifications" and "alerts" play webOS's sounds. **Decided 2026-11-04 (codepoet):** the system ringtone stays Android's setting, so "ringtones" with no file plays Android's notification sound (silent if that is set to none, webOS's `ringtone.mp3` only if it can't be read); webOS's short ringtones are in Android's list to choose from (architecture.md, "Ringtones"). Measured on the reference TouchPad, it played the `ringtone` preference, there Lights. Step 5 is moot: `suppressBannerMessages` does nothing on the device.

- **LunaCE:** `addBannerMessage(message, launchParams, icon, soundClass, soundFile, duration,
  doNotSuppress)`. A sound class of `notifications` plays `soundFile`, or
  `/usr/palm/sounds/notification.wav` when none is given; `alerts` plays `alert.wav`;
  `duration` caps it at `notificationSoundDuration` 5000 ms. [BannerMessageHandler.cpp#L743](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/notifications/BannerMessageHandler.cpp#L743)
  to L772; §5.2.
- **Lunacy:** `bridge.js` `addBannerMessage` (line ~124) takes the first three and drops the
  rest; `playSoundNotification` is a no-op.
- **Do:**
  1. Pass `soundClass`, `soundFile`, `duration`, `doNotSuppress` through `Native.addBanner`
     to `Banner`.
  2. `Notifications.showNext`: play the file (an app's own file resolves on its origin, like
     the icon does; a bare name resolves in the sounds folder) through `SoundPool` or
     `MediaPlayer` on `STREAM_NOTIFICATION`.
  3. Copy `notification.wav` and `alert.wav` from the reference device's `/usr/palm/sounds`
     into `assets/luna/sounds/` with a NOTICE (rule 7). LunaCE's repo has them in
     [sounds/](https://github.com/webOSArchive/LunaCE/tree/master/sounds) but the device's
     copies are the reference.
  4. `playSoundNotification(soundClass)` plays the class's default.
  5. `doNotSuppress` is what A3's `suppressBannerMessages` must respect.
- **Check:** the notifytest app's `{"do":"banner"}` on both machines, with the volume up.

### A6. Low memory

**Done 2026-09-22.** Android 5 has no `am send-trim-memory`; use `--ei trimMemory 10` (or 15) on the shell ([dev-workflow.md](dev-workflow.md)). Not measured on the device, which can't be pushed into low memory remotely.

- **LunaCE:** `MemoryWatcher` tells every page (`Palm::WebGlobal::notifyLowMemory`,
  [MemoryWatcher.cpp#L187](https://github.com/webOSArchive/LunaCE/blob/master/Src/webbase/MemoryWatcher.cpp#L187))
  and the frameworks call the app's `Mojo.lowMemoryNotification` / Enyo's
  `lowMemoryNotification` handler; `WebAppManager::performLowMemoryActions`
  ([#L698](https://github.com/webOSArchive/LunaCE/blob/master/Src/webbase/WebAppManager.cpp#L698))
  closes background cards when it gets bad.
- **Lunacy:** the shell snapshots older cards on its own (architecture doc, "Card memory and
  crashes") but never tells an app.
- **Do:** `ShellActivity.onTrimMemory(level)`: at `TRIM_MEMORY_RUNNING_LOW` call
  `callMojo("lowMemoryNotification", "{\"state\":\"low\"}")` on every running window, at
  `TRIM_MEMORY_RUNNING_CRITICAL` with `"critical"`, and `"normal"` once it eases - those are
  the three states LunaSysMgr names
  ([WebAppManager.cpp#L1570](https://github.com/webOSArchive/LunaCE/blob/master/Src/webbase/WebAppManager.cpp#L1570)).
  Enyo 1 defines `Mojo.lowMemoryNotification(params)` and dispatches `params.state` as its
  `lowMemory` event ([system.js#L191](../Workbench/vendor/enyo-1.0/framework/source/palm/system/system.js)),
  so the same call reaches both frameworks.
- **Check:** `adb shell am send-trim-memory org.webosarchive.lunacy RUNNING_LOW` and watch
  the card's console.

### A7. Launch timing and the "preparing" card

**Done 2026-09-22; Q7 answered.** A screenshot burst on the reference TouchPad with `…lunacy.slowprobe` (paints at once, calls `stageReady` after 4 s) showed the card waiting in the card view with its pulsing icon and no dock or pill, then maximizing already showing "stageReady". The signal is `stageReady`, or 3 s after load for a page that never calls it (`WindowedWebApp::kShowWindowTimeoutMs`) - not the first paint.

- **LunaCE:** a new card waits up to 150 ms off-screen for the app's first frame; if it is not
  there, the card is added with the loading splash and given 750 ms more; if that runs out,
  it slides to its *card-view* slot and pulses there until the app paints, then maximizes.
  §2.5, [CardWindow.cpp#L1331](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindow.cpp#L1331),
  [#L1419](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindow.cpp#L1419),
  [#L1432](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindow.cpp#L1432);
  `stagePreparing` marks the start ([JsSysObject.cpp](https://github.com/webOSArchive/LunaCE/blob/master/Src/js/JsSysObject.cpp) `MethodStagePreparing`).
- **Lunacy:** `ShellActivity.showAsCard` maximizes at once with the `CardSplash` over the
  page; `stagePreparing` is a logged no-op; `onStageReady` is empty.
- **Do:** only after recording a launch on the device (Q7 in the reference): if a slow app's
  card really does drop back to card view there, add the 750 ms timer to `CardLayer.maximize`
  and a "waiting" state that `appIsReady()` releases. Otherwise leave it.
- **Check:** `screenrecord` on both, an app that takes more than a second to draw (Kindle).

### A8. Clipboard: `paste`, `copiedToClipboard`, `pastedFromClipboard`

**Done 2026-09-22**, and not as low priority as it looked: Chromium 37 refuses `execCommand("copy"/"cut")` to web content, so Enyo's own Copy and Cut did nothing either. The bridge now falls back to Android's clipboard. Measured on the device: copy, then `paste()` into the focused field, and the "Selection Copied" banner.

- **LunaCE:** `paste` pastes the system clipboard into the focused editor; the other two are
  notifications from WebKit. [JsSysObject.cpp](https://github.com/webOSArchive/LunaCE/blob/master/Src/js/JsSysObject.cpp)
  `MethodPaste`.
- **Who asks:** Enyo, six places (`grep -rn "PalmSystem.paste" Workbench/vendor/enyo-1.0/framework/source`).
- **Lunacy:** logged no-ops.
- **Do:** `Native.paste()` → read `ClipboardManager` on the main thread and
  `evaluateJavascript(document.execCommand('insertText', false, <text>))` into the focused
  element. Low priority: Enyo's own copy/paste menu works without it on Chromium.

### A9. Open: what a *free* card reports as its orientation

Found while measuring A2 and not yet settled. On the reference TouchPad, a free card read
`screenOrientation` "up" and `windowOrientation` "right" when launched in landscape **and**
when launched in portrait. Lunacy's getters follow the screen (landscape: "right" and "up";
portrait: "up" and "right"), as the 2026-09-22 drPodder fix assumed from a portrait-only
measurement. If the device's values really are constant for a free card, every Mojo app's
orientation branch behaves differently here in landscape. **Do:** with codepoet turning the
device, run the window probe and read both values in each of the four positions, launched
fresh and turned while open; then decide.

---

### A10. Open: a page's first script sees a 980-px-wide layout

Found 2026-09-22 with `emuprobe`: its inline script, run while the page is parsed, reads `innerWidth` 980 in Lunacy (Chromium's default layout width) where the reference TouchPad reads 320; by the time the page has loaded it is 320. The compat layer's viewport meta arrives after the first script runs. Any app that measures the window in a script in its `<head>` or body, rather than on load, is told the wrong size. Worth a look in `compat.js`'s viewport code; not touched yet.

### A11. A border-image with zero border widths

**Done 2026-10-03 (compat).** The reference TouchPad's WebKit (534.6) painted a border-image from `paintBorder()`, and called that only when `RenderStyle::hasBorder()` held: some border width above zero. Chromium paints a border-image whenever one is set, including its `fill`. So an element that turns its border off with `border-width: 0` while a stylesheet still gives it a border-image shows the image's middle as a box the TouchPad never drew: First Use's and webOS Account's Start Over button (Enyo's `.enyo-button` art under the app's `.restart { border-width: 0; background: none }`), seen by codepoet on the Pixel Tablet and confirmed live over DevTools (`border-image-source: none` on the button leaves the icon and label alone, as a device shows). compat.js now does that for every page: elements matching a rule that declares a border-image are checked, and one with all four border widths at zero gets `border-image-source: none` inline until a width changes. Fix log, 2026-10-03.

### A12. A margin inside a zero-padding `-webkit-box` child

**Fixed 2026-10-09 (compat), when it put the Web app's load progress 6 px below its action bar.** Measured 2026-10-04 and first left as it was (codepoet: "something I can live with"). The Web app's action bar draws its buttons, URL field and icons 3 px lower than the TouchPad does; the bar's own edges, its art and the icons match. Comparison: `Workbench/results/web-actionbar-compare.png` (TouchPad above Lunacy on the HP 10 G2, 1:1 and 3x).

The cause is the engine, not the app. An Enyo `ToolButton` is a block holding `.enyo-tool-button-client`, which has 3 px top and bottom margins. The Web app gives its action bar's buttons `padding: 0` (`.actionbar-tool-button`). With no padding or border between them, the client's margins collapse through the button, and the TouchPad's `-webkit-box` (WebKit 534.6) then ignored them: the button is as tall as the client. Chromium makes a flex item an independent formatting context, so the margins stay inside it and the button grows by 6 px; the row it is centred in grows with it.

`Workbench/probe/org.webosarchive.lunacy.enyoprobe` builds that toolbar from stock Enyo with the app's four CSS rules and logs the boxes (`ENYOPROBE` lines; palm-log on the TouchPad, logcat in Lunacy):

| | TouchPad | Lunacy (HP 10 G2, Chromium 37) |
|---|---|---|
| row (`menu-container`) | y 2, h 53 | y 2, h 56 |
| icon button | y 5, h 48 | y 3, h 55 |
| its client | y 5, h 48 | y 6, h 49 |
| icon | y 11 | y 12 |
| text button (Enyo's own padding) | y 3, h 52 | y 4.5, h 52 |

A text button keeps its padding, so its client's margins stay inside it on both engines; that is why zeroing the client's margins everywhere is wrong (tried live: the icon buttons came right and the text button shrank to 46). The client is also 1 px taller here (49 against 48), the line box under the inline-block icon, from font metrics.

**The fix.** enyoprobe 0.0.2 added eight cases without Enyo, run on the TouchPad and in Lunacy (Nexus 5):

| case | TouchPad | Lunacy before | Lunacy after |
|---|---|---|---|
| horizontal box, padding-free child, block with 3 px margins | child 20, block at 0 | 26, at 3 | 20, at 0 |
| the same in a vertical box | 20, at 0 | 26, at 3 | 20, at 0 |
| child with 1 px padding | 28, at 4 | 28, at 4 | 28, at 4 |
| top margin only | 20 | 23 | 20 |
| inline-block block | 31, at 3 | 32, at 3 | 32, at 3 |
| margin two blocks down | 20 | 30 | 20 |
| child of fixed height | block at 0 | at 3 | at 0 |
| two children of a vertical box | 20 + 20 | 26 + 26 | 20 + 20 |

So WebKit 534.6 dropped any margin that would collapse out through the top or bottom of a box's child with no padding or border there; a padded child and an inline-block keep theirs on both. compat.js now sets such margins to 0 inline (and gives them back if the child gains padding), every engine and every app. The toolbar row is 53 px as on the device, the icon button 49 (48 there: the 1 px line box below), the text button y 7, h 52 as there. The Web app's load progress now starts at its action bar's bottom edge (WebView 44) or 2 px over it (WebView 153); the device's starts 1 px over it. Corrected 2026-10-14: a pass that reached only part of the way up the tree gave such a margin back and the next frame's pass took it away again, so a scroller's rows shook by their margin as they scrolled (World Today; [fix-log.md](fix-log.md)); each zeroed margin is now tied to the box child it was zeroed for. A child that is a box itself is left alone, as its items' margins are its own; that case was never measured on the TouchPad.

### A13. Selecting text in a web page, in the Web app

**A deliberate delta, codepoet's decision, 2026-10-04 ("i like it").** On the reference TouchPad, holding on a web page's text in the Web app selects the word, shows both handles and a "Copy" popup over it, all at once (`Workbench/results/tp-sel-6-landscape.png`). In Lunacy the page is drawn by Android's own WebView (Enyo patch 0005), and holding on its text gives Android's selection: its teardrop handles and its floating toolbar. Fields - the Web app's address bar included, and every field in an app - behave as the TouchPad's (architecture.md, "Text editing"). The community's patch that adds a menu for holding on a page's white space is not reproduced either; the stock browser had none.

### A14. Email's default signature

**A deliberate delta, codepoet's decision, 2026-10-07 ("please break rule 0").** New mail from Palm's Email ends "-- Sent from Lunacy", where the TouchPad's said "-- Sent from my HP TouchPad". Email itself is unchanged: it takes its default signature from a `com.palm.app.email.carrier_defaults:1` record when there is one (`Launch._hookupCarrierSettings`, `AccountPreferences.getSignature`), which on webOS the customization service (`com.palm.service.customization`, the only writer the kind grants besides Email) wrote for a carrier's build. The TouchPad's customization data has no such record, so the TouchPad shows Palm's string. Lunacy's `Configurator.carrierDefaults` writes the record under the customization service's name at startup and after each install, the same object each time. A signature set on an account still wins, as it did over a carrier's. Since 2026-11-08 (codepoet: "scrub that signature from all email templates") Email's own built-in string is Lunacy's too, in English and its four translations, marked [Lunacy] in the bundled app: before the record loads, and in Account Settings, Email used its built-in string. Account Settings filled an empty signature field with Palm's string and saving stored it on the account, which then beat the record (three accounts on the Fold3 had it). A saved signature that is Palm's, in any language Email shipped, is now taken as the default and cleared the next time the account's settings are saved.

### A15. Editable boxes moved under half a device pixel

**Done 2026-10-07 (compat), forced by the engine.** Chromium draws no caret at the start of a line in a contenteditable box when that start falls just past a device pixel on a screen with a fractional pixel ratio. Email's compose body on the Galaxy Tab A7 Lite (1.33) showed no caret on its empty first line until something was typed. Measured over DevTools by moving a box along the line: line starts at 399.03 and 403.02 device px drew no caret; at 400.36, 401.69 and 404.35 they did. The TouchPad drew it everywhere. `textedit.js` moves a focused editable box (not one the page transforms) with a `translateX` of under half a device pixel, which puts its line starts mid-pixel. Nothing moves by a whole pixel, and screens with a whole-number ratio are left alone. codepoet checked the caret by eye on the A7 Lite. Since 2026-10-12 inputs and textareas are moved too, and a device pixel is counted as `devicePixelRatio` times the page's scale (compat.js pins it at about 0.75 on a scaled card): Messaging's Add Buddy fields showed no caret until something was typed, their text starting at 275.35 device px (no caret in 10 frames; moved 0.2 px, a caret in 9). codepoet checked those fields and Email's To, Subject and body on the A7 Lite.

### A16. Documents' index answered from the files

**A deliberate delta, codepoet's decision, 2026-10-07.** webOS kept `com.palm.media.misc.file:1` (every file under `/media/internal` that isn't audio, an image or a video) as a copy that filenotifyd built and refreshed, often late. Lunacy's db8 brings the kind into line with the folders whenever it is read, and every 5 s while a watch is open (`FileIndex.kt`, `Db8.mirror`), so a document copied into Android's Documents or Download is listed at once rather than after an indexing pass. Everything else is the TouchPad's, measured on it: the records' fields, which files count (hidden ones don't), the kind's indexes and its consumers (Quick Office, Adobe Reader, the system UI, which may read and add to the records; other apps are refused). codepoet: "the file index was one of the worst parts of webOS, and an awkward fit for our Android integration." Since 2026-10-08 images, videos and their albums are answered the same way (`MediaIndex.kt`: `com.palm.media.image.file:1`, `video.file:1`, `image.album:1`, under `com.palm.media.types:1`), with filenotifyd's records, indexes and consumers measured on the TouchPad; the photos service still makes the thumbnails, called as filenotifyd called it after a pass that found new files. One naming delta, codepoet's decision (2026-10-08): Android's camera folder (DCIM/Camera) is the "Photo roll" album, which on webOS was only Palm's camera folder (`DCIM/1xxPALM`), and its videos count as captured on the device. Audio is not indexed yet.

### A17. Callable collections say "function"

**Done 2026-10-07 (compat), forced by the engine.** The reference TouchPad's WebKit (534.6) let a page call a DOM collection: `coll(i)` was `coll[i]`, a numeric string counted as an index, an index out of range gave `null`, and a name found the element by id (Workbench/probe jsprobe 0.0.2: `children`, `cells`, `rows`, `tBodies`, `childNodes`, `getElementsByTagName`'s results and `document.forms` all answered). Chromium dropped that, and Quick Office's spreadsheet grid, which calls `table.children(i)` and `row.cells(i)`, threw before drawing a cell. compat.js gives `children`, `cells`, `rows` and `tBodies` back as a Proxy over the live collection that can also be called, answering everything else from the collection itself: its prototype (`instanceof HTMLCollection` holds), its toString tag (`[object HTMLCollection]`, which is what Prototype, Enyo and jQuery look at), its keys and its live length, a new one at each read as the TouchPad gave. The one visible difference: `typeof` says `"function"` where the TouchPad said `"object"`; a callable object can't say otherwise. `childNodes` and the `getElementsBy*` results, which frameworks walk in hot loops, stay uncallable until an app needs them, and an engine without Proxy (Chromium 37) keeps its own collections, so Quick Office's spreadsheets don't open there.

### A18. The network goes down in Doze

**A delta forced by Android, 2026-10-08.** A TouchPad kept its Wi-Fi up through a suspend and its connections survived it (`isWakeOnWifiEnabled: true`), so its connection manager never reported the network down for sleep. Android's Doze cuts an app off the network and its sockets with it, without a broadcast, and Lunacy's connection manager went on reporting Wi-Fi up: Email's syncs ran, failed and backed off all night on the Pixel Tablet. While Android blocks Lunacy's network (the default network's `onBlockedStatusChanged`, or Doze below API 29) the connection manager now reports it down, and up when it is back; that is what mojomail, Synergy's sync requirements and the activity manager already act on. A second part follows from the first: a service takes the cut for a failure and sets a retry minutes on (mojomail 5 minutes, Synergy `5m`), which a TouchPad would never have needed, so a one-shot schedule with a network requirement that was set during a block, or in the 10 s before Android reported it, falls due as the block ends. Measured on the A7 Lite: push mail back 3 s after a short Doze, where it had taken 3 min 18 s. Nothing is drawn differently. See [sleep-and-wake.md](sleep-and-wake.md).

### A19. The App Catalog's icon, not HP's shopping bag

**A deliberate delta, codepoet's decision, 2026-10-09, following webOS CE.** The TouchPad drew HP's shopping bag wherever the App Catalog was offered: the "Find more" rows in Exhibition and in the accounts list Contacts and Calendar show on first launch. Each app and framework shipped its own copy, with no shared asset. The webOS CE project replaced every copy with the community webOS App Catalog's own icon, at each file's original size (webos-doctor-ce 4e7ff32 and 67ad3d8), so the rows match the app they open, and Lunacy takes the same files: Exhibition's and Just Type's settings apps' `images/appcatalog.png` (32 px, one file; recorded in each app's NOTICE, an exception to rule 5; Just Type's added 2026-11-04) and the accounts library's `appcatalog-32x32.png` and `appcatalog-48x48.png` (from `Workbench/vendor/webos-ce`, laid over the TouchPad's Enyo by `fetch-assets.sh`). CE's other copies belong to parts of webOS that Lunacy doesn't ship (the software manager, the catalog's service and payment packages, accounts.ui) or draws itself (the system UI's notification icons), so they have no counterpart here. The SDK's Enyo is the TouchPad's and keeps the bag.

### A20. The status bar flows around a display cutout

**An engine-forced delta, 2026-10-09, measured on the Kyocera A101BM, codepoet's direction.** The TouchPad's screen had no cutout. A phone with a camera in the screen reports a cutout (on the Kyocera a band 164 px high across the top, the camera's bounds at x 885 to 993), and Android places a full-screen window below it, so the shell started 164 px down under a black band. Android's own launchers draw there. The shell's window now takes the cutout (`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`, Android 9 and later) and runs up to the screen's top edge as on a device without one (`ShellActivity.fitCutout`). Where the camera crosses the status bar, the bar's items step past it whole (`StatusBar.cutout`, with a 3 px margin). The title moves right of it, and the system group and the dashboard icons move left of it, so on the Kyocera the whole system group sits to the camera's left. The bar's ends also keep inside the screen's rounded top corners: the title and the ▾ move in as far as the curve reaches at the height of the title's capitals, plus 2 px. Android 12 and later report the corners' radii. The Kyocera reports 0, so a screen with a cutout that reports no corners is taken to have rounded ones, a tenth of its short side in radius (108 px on the Kyocera; the title moves from 19 px to 48 px). The taps follow the items. What the camera covers below the bar (on the Kyocera, the top right of a card or the launcher) is lost behind it, which codepoet accepted. A cutout at the side or the bottom (the phone turned) stays a black band beside the shell, as Android left it, so a card's edge never goes under the camera. **The bottom corners too** (2026-11-07, codepoet: "that actually looks good"): in phone mode the notification bar along the bottom keeps inside the bottom corners the same way: a banner's icon and text start, and the dashboards' icons end, where the curve has reached at the height of the bar's text, plus 2 px (`NotificationArea.corners`, set in `ShellChrome.fitCutout`), from the corners Android reports or the same assumed tenth of the short side. On the Kyocera the banner starts about 33 px further in and the icons end about 50 px from the edge; on the Fold3's cover screen (it reports 58 px) about 30 px each. The Pre3's screen was square, so its bar ran to the edges. Without a cutout, nothing changes.

### A21. The device lock is Android's

**A deliberate delta, codepoet's decision, 2026-10-10.** On the TouchPad, LunaSysMgr kept a
passcode of its own and its lock screen asked for it; an Exchange server's policy (a PIN of
at least so many digits, say) was enforced against that passcode. Lunacy has no lock screen:
Android's is the real one, and a webOS passcode would protect nothing. So
`com.palm.systemmanager`'s lock calls answer from Android (`SecurityPolicy.kt`). A policy that
requires a password is enforced when Android has a secure screen lock, `getDeviceLockMode`
reports `none` when it hasn't, and `pin` or `password` (whichever was last set through webOS,
`password` otherwise) when it has. What a person sees:

- **Setting a PIN or password** (Email's "Device Password Required", Screen & Lock's Secure
  Unlock) shows webOS's dialogs as on the TouchPad, and the passcode is checked against the
  policy with the TouchPad's own messages. Then **Android's Screen lock type chooser opens**,
  and the person sets the lock there, typing it again. The answer is whatever Android has on
  return: no secure lock is an error ("Android's screen lock was not set", -7). The passcode
  typed into webOS's dialog is not kept.
- **Turning it off** (Screen & Lock's Off) opens the same chooser, where Android first asks for
  the current credential.
- **Checking it** (`matchDevicePasscode`, Screen & Lock's Change PIN) opens Android's own
  credential confirmation; the passcode typed into webOS's dialog is ignored.
- **A lock set or removed in Android's settings** is noticed when Lunacy comes back to the
  front, and the policy's status follows it.
- **Not done:** Screen & Lock's Lock After stores webOS's `lockTimeout` but Android's lock delay
  stays Android's (an app can't set it); a policy's inactivity timeout and failed-attempt limit
  are reported but not enforced (Android counts its own attempts); a server's remote wipe
  (`com.palm.storage`) is not answered.

### A22. Memos fills a card taller than a TouchPad's

**A deliberate delta, codepoet's decision, 2026-10-14.** Palm's Memos (3.0.20) gives its cream wall and its memo grid the TouchPad's own heights in `css/memos.css`: 995 and 943 px in portrait, 739 and 687 in landscape, each with Palm's arithmetic in a comment (1024 or 768, less the title and the status bar). On a TouchPad that is exactly the card. On any taller card (both screens of a Galaxy Z Fold3; a 16:10 tablet in portrait) the grid stopped short and Enyo's grey body showed beneath it, over the bottom 40 % of the Fold3's outer screen. A block marked `[Lunacy]` at the end of the stylesheet runs the wall to the card's bottom (`bottom: 0` for the fixed `:before`) and lets the grid flex into the rest of its `VFlexBox`; Palm's rules are left as they were above it. On a TouchPad-sized card the result is the same as before. It is an exception to rule 5, recorded in the app's NOTICE. Nothing general could fix it: the heights are the app's own numbers, not something the framework or the compat layer does.

### A23. Photos' videos play in Android's video player

**A deliberate delta, codepoet's decision, 2026-10-14** ("Android's video player is generally better ... this is a good place to behave differently"). webOS CE's Photos & Videos 3.2.0 hands a video to CE's Videos app (`applicationManager/launch` of `com.palm.app.videos` with `target`, `videoTitle` and the rest), and plays it in its own player only if that launch fails. Lunacy doesn't ship CE's Videos app; it answers that launch as one of webOS's own apps Android has (`WebosLinks.kt`, as for Maps and Phone): an `ACTION_VIEW` of the file, typed by its extension, as `content://org.webosarchive.lunacy.media/media/internal/...` (`MediaFiles.kt`, a read-only provider readable only through the intent's grant), or of a stream's http(s) URL. Whatever player the device has opens it, and Back returns to Lunacy. On a device with none, the launch fails and Photos plays the video in its card, as it does on a CE TouchPad without Videos. Palm's Video Player, which other apps launch by its own id, is unchanged.

### A24. An Android package opens in Android's installer

**A deliberate delta, codepoet's decision, 2026-10-14.** On webOS, opening an `.apk` by path (the Web app's downloads list calls `applicationManager/open` with the file as `target`) found no handler and failed. Lunacy runs on Android, so it hands the file to Android's package installer instead (`WebosLinks.androidPackage`): an `ACTION_VIEW` typed `application/vnd.android.package-archive`, the file lent as a content URI (`MediaFiles.kt`) from Android 7, and as a file URI before that, which the installer can read only in Android's shared storage (`downloads` is Android's Download folder). From Android 8 the user first allows Lunacy as a source in Android's own dialog; Lunacy declares `REQUEST_INSTALL_PACKAGES` for it. Google Play restricts that permission, so a Play build would need to drop this or justify it. Every other file without a handler still fails as on webOS.

### A25. Software Manager hides apps from the launcher

**A deliberate delta, codepoet's decision, 2026-10-16.** The TouchPad's Software Manager (`com.palm.app.swmanager` 3.0.3400, in the launcher's Settings tab) listed installed apps under Apps and Other, deleted them, and offered HP's catalog updates. webOS had no way to keep an installed app off the launcher: only an app's own appinfo `"visible": false` did that. An Android device ships apps that can't be removed, so Lunacy's Software Manager ([CoreApps/com.palm.app.swmanager](../CoreApps/com.palm.app.swmanager), Lunacy's own code in Palm's look, rows and art) lists every app the launcher can show, under webOS and Android tabs, with a Show/Hide switch on each. A hidden app leaves the launcher's pages, the dock and Just Type, and stays installed: another app can still open it, and `applicationManager` lists it as before. It keeps its place in its tab, its group and the dock, and comes back there when shown (`Launcher.saveOrder`, `ShellActivity.setDock`). The set is the shell's (`HiddenApps`, the "launcher" prefs), served by Lunacy's own service as `launcher/listApps` (subscribable; icons as PNG data: URLs, as Android's have no file) and `launcher/setHidden`, both only for Lunacy's own apps. Software Manager can't hide itself. Delete and updates are left out; each row keeps room on the right for a second action.

### A26. Other apps can pin shortcuts to the launcher

**A deliberate delta, codepoet's decision, 2026-10-16.** A browser on Android pins a page to the home screen through the home app. With Lunacy as the home screen, it now takes those pins as launcher tiles among Android's apps (`shell/PinnedShortcuts.kt`): from Android 8, ShortcutManager.requestPinShortcut reaches `PinShortcutActivity` (CONFIRM_PIN_SHORTCUT), which accepts at once, the browser having asked the user already, and the pins themselves are the ones LauncherApps keeps for the home app, started with `startShortcut` and followed with a LauncherApps callback when their app changes them. Before Android 8, the INSTALL_SHORTCUT broadcast (only from apps holding that permission) is kept in `files/shortcuts.json`; its intent is another app's, started with Lunacy's identity, so one aimed at Lunacy is refused, and its selector and URI grants are dropped. A pin is an Android tile (`shortcut:<package>/<id>`): it lands on the android tab, Software Manager lists it under Android and can hide it, and edit mode's delete decorator unpins it, leaving its app installed. When Lunacy isn't the home app Android lets it see no pins, and there are none. webOS had no such thing; its launcher's only shortcuts were the launch points apps added over the bus (`addLaunchPoint`), which Lunacy keeps as they were.

### A27. A webOS app on Android's home screen opens straight into the app

**A deliberate delta, codepoet's decision, 2026-10-16.** When Lunacy isn't Android's home app, Software Manager offers Pin in place of the Show/Hide switch on each webOS app's row: someone who keeps Android's launcher never sees Lunacy's, so there is nothing to hide. Pin asks Android's home app for an icon (`shell/HomeScreenPins.kt`): ShortcutManager.requestPinShortcut from Android 8, whose home app asks the user itself, and the INSTALL_SHORTCUT broadcast before that (Lunacy asks for that normal permission). The icon's intent is `org.webosarchive.lunacy.action.OPEN_APP` to the shell, and it opens the app with its card full screen at once (`CardLayer.openMaximized`, `ShellActivity.openDirect`), the app's icon on it until the page draws: on webOS every launch came through the card view (the startup card), which this skips. Leaving the app goes back to Android rather than to Lunacy's card view: whatever would show the card view (Android's Back, which is the TouchPad's home button; the card closed) moves Lunacy behind Android's home screen instead. A running app's card comes up at once. Lunacy opened from its own icon is the whole shell, as before. With Lunacy as the home app, Software Manager shows the switches and the intent is an ordinary launch. Launcher and service: `launcher/pinStatus`, `launcher/pin`, only for Lunacy's own apps.

### A28. A first sync says what it is syncing

**A deliberate delta, codepoet's decision, 2026-11-07.** On webOS a first sync showed "Syncing account..." in its banner and dashboard until the whole account was done (SystemUI's `SyncUI.syncDashboard`, measured on the reference TouchPad with an Exchange account). A large account can take minutes, and codepoet wanted the person to see what is happening. Lunacy's Sync Status (`CoreApps/org.webosarchive.lunacy.syncstatus`) names the capabilities whose first sync is still running, from the same `com.palm.account.syncstate:1` records: "Syncing contacts and calendars...", then "Syncing calendars..." once the contacts are in, and for three or more "Syncing email, contacts and calendars...". The opening banner says the same; nothing more is announced as each part ends, and the end is webOS's "Sync completed". The layout, icons, removal and login dashboards are webOS's. An account with a part it can't name (a capability not in its list) keeps webOS's text. The words are English only for now.

### A29. Location: Android's permission, and Always Ask from the start

**A deliberate delta, codepoet's decision, 2026-11-07.** On webOS the location service owned the sources and only its own question was put to the owner. Here Android owns them, so Lunacy as a whole needs Android's location permission as well: First Use asks for it on its Location page, explained, and if it was never given, the first webOS app the owner allows brings Android's question once, after webOS's. A new install starts with "Always Ask" for applications, where Palm's code started a device on Auto Locate (the reference TouchPad itself was on Always Ask); websites start on Always Ask, as Palm's did. Palm's Google terms of use never show, and its "Background data collection" switch is hidden: both were for Palm's Google location service, long gone, and Android's network location has its own consent. Everything else (the settings, the alert, its words and buttons, an app's answer lasting its session) is webOS's.

### A30. System updates are Lunacy's releases on GitHub, checked daily

**A deliberate delta, codepoet's decision, 2026-11-07.** webOS's update daemon checked Palm's servers weekly, downloaded an update itself and installed it; System Updates and SystemUI showed its progress. Lunacy's update service checks the newest release of webOSArchive/Lunacy on GitHub, daily rather than weekly, and an update found there waits for the person: System Updates says "Lunacy 0.9.4 is now available. It's about 90MB." with the release's own notes and a Learn More button (Palm's said Download Now), which opens the release page in Android's browser, from which Android installs the APK. A version found in the background is announced once, with a banner and the "Update available" dashboard. The app's look, words and states, and the dashboard, are webOS's; the note under the version and the notes' source are Lunacy's (marked in its source).

### A31. Android apps in webOS cards

**A deliberate delta (2026-11-23; taken by codepoet with the contribution, 2026-12-17, as it is seen only by an owner who turns it on).** webOS ran only its own apps, so there is nothing on the TouchPad to measure this against. On Android 14 and later, an Android app opens live in a card (`card/AndroidTaskWindow.kt`), on a display made by a helper running as the shell user (or root) in Shizuku-Next, a fork of Shizuku that the owner installs and starts (`card/ShizukuCards.kt`). The card shows that display's windows themselves, composed once with the rest of the screen, so Night Light and Android's other colour transforms change an app in a card exactly as they change everything else (2026-11-27; before, a picture of the display took them twice). Nothing puts them to the owner unasked (codepoet, 2026-12-17: they need an app from outside Lunacy, and the Zen of Palm doesn't nag): First Use's run of pages doesn't ask where cards go, and no page comes up after an update. Choosing webOS Cards + Android Apps in Screen & Lock opens First Use's set-up page on its own, which says which of Shizuku-Next's three steps is next (installed, running, allowing Lunacy) and opens the place it is done. Screen & Lock's Cards setting (below) turns them on and off, and opens that page while they aren't set up; chosen with Shizuku-Next missing, stopped or refusing Lunacy, it says so in a row of its own, whose tap opens the page again. The card holds the app's launcher icon as webOS's startup card did (`CardSplash`) until the app draws, or for 5 s, and its status-bar title is the app's name. The card view, maximize, minimize and swipe-off are the shell's own. The webOS back gesture is Android's Back key, sent to the app; Android's own Back follows B15's one rule, as over any card: the TouchPad's home with Edge Swipe for Home on, the app's back gesture with it off. Android doesn't say whether an app used the key, so it counts as used, as for a PDK game, and never goes on to the card view. If the app can't start in the card, or Shizuku-Next isn't running, Android opens the app as it does without cards. An app opened over the shell on Android's own display by anything but Lunacy - a notification tapped in Android's shade or in Lunacy's dashboards, another app - moves into its card, opened or brought forward: Android's own opening shows for a moment first (a frame of its splash screen), then the card opens as webOS's did. A notification of an app already in a card opens in it, and the card comes forward. Over the lock screen, where a card couldn't be seen, the app stays on Android's display. The keyboard is Android's, as for webOS apps: a field tapped in the card puts it up at the bottom of the screen, and the card shrinks above it as a webOS app's card does. Android gives the keyboard only to the display with the focus, so a touch on the card lends its display the focus, which comes back to the shell 0.6 s after the finger is lifted (time for a tapped field to ask for the keyboard), or once the keyboard has gone: Android's Back key closes the app's keyboard while it is up, and is the home button again after.

**A deliberate delta (2026-11-28).** A card held to be reordered, 80 % opaque, shows an Android card under it dark rather than through it, as the apps' windows are in a layer under Lunacy's window, where the held app's covers the other's. Measured on a phone, Fossify Gallery held over Fossify Clock: the held app at 0.878 over black, where the shell's drawing gives 0.8 of it over 0.2 of the dimmed card and the shadow under it; over the wallpaper and over webOS cards, 0.80 exactly.

**One choice with spun-out cards (B26), 2026-12-16.** The two are opposites: here Android's apps come into webOS's card view, there webOS's apps go into Android's recent apps, and both on would have each kind in the other's switcher. Screen & Lock's Multitasking group has one Cards setting for them: webOS Cards, Android Cards and webOS Cards + Android Apps (from Android 14), in that order (codepoet, 2026-12-17, who also wrote its footnote). It stands in place of this entry's own switch and B26's "Use Android Cards". Turning either on turns the other off, wherever it is done, First Use's page included (`AndroidCards.set`, `SpunOutCards.setOn`). Changing from webOS Cards + Android Apps closes the Android apps' cards, as turning them off always did; spun-out cards already open stay until closed, and an Android app that opens over one stays on Android's display (`CardShell.lookAtTasks`), as it isn't over the shell.

## B. The shell

### B1. Card view: stacks, reorder, dimming, the angry card

Lunacy's `CardLayer` is one row of single cards. The device's is groups of cards, and four
behaviours hang off that. Do them in this order; each is independent of the next.

1. **Dimming.** **Done 2026-09-22.** Only a card that *was* active is dimmed (`setActiveCardWindow` dims the old one and brightens the new), so a card that has never been active stays bright; in practice every launched card has been. Measured: (23, 61, 73) on the device, (23, 62, 74) on the tablet for #1d4d5c. Every non-active card is drawn at RGB × 0.8, animated 300 ms OutCubic when the
   active card changes. §2.3 "Dimming",
   [CardWindow.cpp#L248](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindow.cpp#L248).
   *Lunacy:* `Card.fade` is only used for throw-away. *Do:* a `ColorMatrixColorFilter` (scale
   0.8 on RGB) on a `Card` whose index ≠ `position.roundToInt()`, animated in
   `CardLayer.applyTransforms`. *Check:* the reference card-view screenshot's side cards.
2. **The angry card.** **Done 2026-09-22.** Correction from the source: `closeWindow(win, true)` sends the card off the *top* like any other close (only the keep-alive and the sound differ), so the "animating `lift` to `+height`" below is wrong. A card released with its centre *below* the screen bottom closes, like
   one thrown off the top (with a bird sound when upside-down, which needs no doing).
   [CardWindowManager.cpp#L2047](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindowManager.cpp#L2047).
   *Lunacy:* `CardLayer.onTouchEvent` `Drag.THROW` springs back. *Do:* add
   `centreBelowBottom` beside `centreAboveTop`, animating `lift` to `+height`.
3. **Tap-and-hold to reorder**, **done 2026-09-22** (correction: it is a tap-*and-hold* on the empty space that goes to the previous or next group - a plain tap there does nothing, `handleTapAndHoldGestureMinimized`; there is no reorder sound, see B8). And tap on the empty space left or right of centre to go to
   the previous or next card. §2.6, §2.7,
   [CardWindowManager.cpp#L1511](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindowManager.cpp#L1511)
   (hold), [#L1777](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindowManager.cpp#L1777)
   (reorder: card at 80 % opacity, detached, follows the finger; zones at ±`W·activeScale/2`;
   shuffle 350 ms OutCubic, cross-group 500 ms OutCubic). *Lunacy:* neither. *Do:* a
   `Drag.REORDER` state entered from a long-press runnable in `ACTION_DOWN`, moving the card's
   index in `cards` when its `cx` crosses a neighbour's; `carddrag` sound on pick-up
   ([#L1702](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindowManager.cpp#L1702),
   see B8).
4. **Groups (stacks).** **Done 2026-09-22**, measured with `winprobe`'s `card` action on both machines (`Workbench/results/b1-tp-stack.png`, `b1-and-stack8.png`). Also from the source: a new group goes just right of the *active* group, not at the end. Side groups are laid out at their target offset, where LunaCE uses the offset they had when the slide began. A card an app opens while its own card is focused joins that card's
   group, to its right; the group fans as §2.3 (x offsets `((i−p)/3)·activeW·0.35`, a few
   pixels of y, ±1° of tilt); side groups collapse to a 10 px stagger at `nonActiveScale`;
   maximizing lays other groups out side by side. [CardGroup.cpp#L753](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardGroup.cpp#L753),
   [CardWindowManager.cpp#L644](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindowManager.cpp#L644)
   (auto-grouping), §2.5. *Lunacy:* `cards: ArrayList<Card>` and `cardViewTarget(i)`. *Do:*
   `cards` becomes a list of groups; `cardViewTarget` takes `(group, index)`;
   `ShellActivity.onWindowOpened` puts a child card into its parent's group. This is the
   largest shell item on the list; the roadmap already has "card stacks/groups".
5. **Scale computed once.** The device computes `activeScale` from the *first* layout and
   never again, so a TouchPad that booted landscape keeps 0.5143 in portrait (§2.2). *Lunacy:*
   `activeScale()` recomputes from the current height. This is Q10, a product decision, not a
   bug: leave it unless codepoet says otherwise.

### B2. The bottom-edge gesture: flick, not follow, and the dead zone

**Done 2026-09-22.** codepoet chose to keep the fluid mode (recorded in the architecture doc). The dead zone is in: measured in Lunacy, taps at x 5, x 795 and the bottom row never reach the page, x 20 does, and the swipe up still minimizes. The device's `sysUiEnableNextPrevGestures` reads **true** (`getPreferences`), which is what turns the dead zone on - and which contradicts D's "left/right edge app-switch gestures ... off on the reference device". Open for codepoet: does a swipe in from the left or right edge switch cards on the reference TouchPad?

- **LunaCE, on the reference device:** `sysUiGestureDetection = 0`, so the swipe up is a
  *flick*: nothing moves until the finger lifts with a qualifying flick (25–100 px per touch
  update), then `handleUpSwipe` runs. The fluid, card-shrinks-with-the-finger mode is setting
  2 and is off. §1.4, [BezelGestureRecognizer.cpp#L130](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/gesture/BezelGestureRecognizer.cpp#L130),
  [SystemUiController.cpp#L412](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/SystemUiController.cpp#L412).
  Also: with the dead zone on (it is), a pen-down in the 15 px left, right or bottom band
  never reaches the app ([#L344](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/SystemUiController.cpp#L344)).
- **Lunacy:** `CardLayer.minimizeFollow` is the fluid mode, and the app receives the
  `ACTION_DOWN` in the bottom band until the trigger distance is reached.
- **Do:** this is a choice, not a defect - the fluid mode is LunaCE's own and arguably
  nicer. Record which one Lunacy wants in `Docs/architecture.md`; if the device's, replace
  `minimizeFollow` with a flick test on `ACTION_UP` (per-move delta 25–100 px in the
  reference's units, Q6). The dead zone: intercept `ACTION_DOWN` in the three bands
  unconditionally, which also stops a bottom toolbar button firing on a swipe up.
- **Check:** a swipe up that starts on a Mojo command menu button, on both machines.

### B3. Status bar: the transitions, the icons, the empty search group

**Done 2026-09-22, the system menu only begun** (date, battery and brightness rows, as codepoet asked; Wi-Fi, VPN, Bluetooth, airplane, rotation lock and mute rows still to come). Corrections from the source and the device: info icons right to left are Bluetooth *then* Wi-Fi (the reference's "[BT][wifi]" had them reversed); dashboard icons are painted newest-*leftmost*; the title group's separator fades with its ▾, so the card view has none; and the invisible search group takes **no** space next to the notification group (measured: the notification group sits against the system separator on the device). Not yet compared: the system menu against the device's, which needs a tap on the TouchPad.

**The rest of the system menu, 2026-11-03** (`SystemMenu`, `SystemControls`), read from the device's QML and `SystemMenu.cpp`: the Wi-Fi and Bluetooth drawers (header with the network or device name, or ON/OFF, in 13 px #AAA capitals; Wi-Fi's spinner while it lists; Turn on/off, the list, Preferences; 350 ms OutCubic), Airplane Mode, Rotation Lock and Mute with their icons, the pressed-row gradient (`-last` for the bottom row), the 410 px cap (or the room under the bar plus 10) with the Flickable's scroll-fade masks and arrows, and the close timers (250 ms after a toggle, 300 ms after Turn off or Preferences, 1 s after a network the menu joined comes up). A toggle's new text shows only once the menu has gone (`delayUpdate`). Each setting is Android's own, read and written live. Where Android keeps it from apps, the menu hands over to Android's screen, as webOS handed over to its preferences app, codepoet's choice: **Airplane Mode** always opens Android's airplane settings; a **Wi-Fi network** that is secured and unknown opens Android's Wi-Fi screen for its password (a known or open one is joined in place); a **Bluetooth device** opens Android's Bluetooth screen, since an app can't connect one. **Turn on Wi-Fi or Bluetooth while airplane mode is on** opens Android's Wi-Fi or Bluetooth panel too: Android lets only Settings switch those radios then (`WifiServiceImpl.setWifiEnabled` refuses unprivileged callers from Android 8.1; Bluetooth's `enable()` refuses on most versions unless the radio is in `AIRPLANE_MODE_TOGGLEABLE_RADIOS`), so the refusal falls through to the same handover (`SystemControls.setWifi`/`setBluetooth`, which log "Android refused"). Expected behaviour, not a bug; seen by codepoet 2026-11-12, panel opened. **VPN's drawer is left out**, as webOS left it out on a device without VPN: Android gives apps no VPN list. Rotation Lock holds the way the screen is turned now (`USER_ROTATION`, then `ACCELEROMETER_ROTATION` 0), as LunaSysMgr locked to the current orientation. Mute is the ringer, as the status bar's icon already read it: vibrate on a device with a vibrator, else silent, which from Android 7 needs Do Not Disturb access (Android's screen for it opens the first time; untested, every device to hand has a vibrator). The Wi-Fi list needs location access, asked for the first time the drawer opens (codepoet's choice). **The brightness slider** sets the screen at once, as the TouchPad's did: with adaptive brightness off, while it moves the shell's window holds its value as a brightness override, which goes 3 s after the finger lifts. With adaptive brightness on it writes Android's setting alone, as Android's slider does, so Android learns the value and keeps it (2026-12-09, `MenuBrightness`): the override, used there from 2026-11-03 because Android ramped a written setting down at about 0.02 a second (measured on the Fold3), turns adaptive brightness off, and the value was overruled a couple of seconds after the finger lifted (codepoet). On the Surface Duo (Android 15) the screen follows the setting in about a second; the Fold3 and the Pixel Tablet are to be measured again. It also goes through Android's own slider curve (HLG, Android 9 on). **The ▾'s tab and separator** cross-fade with the menu, one 200 ms linear value as StatusBarItemGroup's `overlayOpacity` (the notification group's too); the tab used to go at once while the menu faded, which read as abrupt (codepoet). Turn off Wi-Fi or Bluetooth closes the menu after 300 ms, as the device's QML does; codepoet remembered it staying up and chose the QML's close with the fade. Checked on the Fold3 and the A7 Lite; not yet against the TouchPad's menu side by side.

Lunacy's `StatusBar` draws the right things at the right sizes but changes instantly where the
device animates, and is missing a few states.

| What | LunaCE | Lunacy today | Do |
|---|---|---|---|
| Title change | text cross-fades 300 ms while the width interpolates; the ▾ fades in 500 ms only when the app is "actionable" | `title` setter invalidates | animate `alpha` of old/new text in `onDraw`; §4.2, [StatusBarTitle.cpp#L203](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBarTitle.cpp#L203) |
| Icons appearing | width 0→100 % over 1000 ms InOutQuad; the notification group fades 300 ms when its first icon arrives and out when none remain | list replaced, redrawn | per-icon width animator; [StatusBarIcon.cpp#L81](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBarIcon.cpp#L81), [StatusBarNotificationArea.cpp#L254](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBarNotificationArea.cpp#L254) |
| Battery image | 13 states by threshold: ≤12,20,28,36,44,52,60,68,76,84,88,99,100 % → `battery-0…11`, 100 % reuses 11; `battery-error` when the battery service is gone | `level*11/scale` | the threshold table; [StatusBarBattery.cpp#L148](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBarBattery.cpp#L148) |
| Wi-Fi connecting | `wifi-connecting.png` while associating | off or 0–3 | `NetworkInfo.DetailedState.CONNECTING`; [StatusBarInfo.cpp#L221](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBarInfo.cpp#L221) |
| Other info icons | right to left: Bluetooth, rotation lock, mute, airplane, VPN; each only when active | none | `icon-rotation-lock`, `icon-mute`, `icon-airplane`, `bluetooth-*`, `vpn-status-icon` (§7.2) from Android's `Settings.System.ACCELEROMETER_ROTATION`, `AudioManager.ringerMode`, `Settings.Global.AIRPLANE_MODE_ON`, `BluetoothAdapter`; [StatusBarInfo.cpp#L162](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBarInfo.cpp#L162) |
| The invisible search group | LunaCE's status-bar search is off on the device, but its group still takes **65 px** between the notification group and the system group (3 + 12 + 5 + 28 + 5 + 12) | notification group sits directly left of the system separator | *measure first:* crop the reference screenshot with a dashboard up and check the gap before adding it; §4.2 search-group row, [StatusBarItemGroup.cpp#L488](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBarItemGroup.cpp#L488) |
| System menu | QML drop-down: battery, date, brightness slider, Wi-Fi, VPN, Bluetooth, airplane, rotation lock, mute; 300 wide, rows 42 px, right-aligned 11 px in | all but VPN, 2026-11-03 (above) | done. Read the *device's* `/usr/palm/sysmgr/uiComponents/SystemMenu/*.qml`, not the repo's (lessons.md); §4.3, [SystemMenu.qml](https://github.com/webOSArchive/LunaCE/blob/master/uiComponents/SystemMenu/SystemMenu.qml). The open group gets the same `status-bar-menu-dropdown-tab.png` the notification group already draws |

### B4. Notifications: taller dashboards, the scrolling drop-down, the swipe backing

**Done 2026-09-22, except taller dashboards** (skipped by codepoet's choice: no app is known to have used `dashheight`). The scroller, masks, swipe backing and badge handle are in. From the source: the badge area only matters for `webosDragMode: "manual"` dashboards (all of Enyo's), which get every touch right of the badge; a Mojo dashboard is dragged from anywhere. Persistent dashboards and transient alerts moved to D. Row order: newest on top, read from `layoutAllWindowsInMenu` (Q8). Found on the way: the status-bar and banner fallback icon is the app's mini icon, grey (measured).

| What | LunaCE | Lunacy today | Do |
|---|---|---|---|
| Dashboard height | a `dashheight` stage argument up to 320 px sets the row's height; default 52 | `DashboardMenu.ROW_H` = 52 for all | `bridge.js` `window.open` wrapper already parses `height=`; pass `attributes.dashHeight`/`height` and size the `Row` with it, capped at 320; [DashboardWebApp.cpp#L110](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/notifications/DashboardWebApp.cpp#L110). Check what Enyo's `enyo.Dashboard` and Mojo's `createStageWithCallback` actually put in the features string |
| More than 410 px of rows | the list scrolls inside the frame, with `menu-dropdown-scrollfade-top/bottom.png` and `menu-arrow-up/down.png` fading in over 70 ms when it can scroll | `DashboardMenu` caps its height; rows past 410 px are clipped and unreachable | wrap `rows` in a `ScrollView`; draw the fades and arrows in `dispatchDraw`; [MenuContainer.qml#L79](https://github.com/webOSArchive/LunaCE/blob/master/uiComponents/MenuContainer/MenuContainer.qml#L79) |
| Swipe backing | while a row is dragged, the strip behind it shows `menu-dropdown-swipe-bg.png` (3-slice, 5 px caps) and a `menu-dropdown-swipe-highlight.png` edge line | row slides over the frame | draw both under the row in `Row.onDraw`; [DashboardWindowContainer.cpp#L1377](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/notifications/DashboardWindowContainer.cpp#L1377) |
| Persistent dashboards | can't be swiped away | every row can | find how a persistent one is declared (grep `persistent` in `DashboardWindowContainer.cpp` and in `mojo.js`); refuse the drag |
| Badge area | the left 50 px of a row (the icon) is the drag handle; touches there are not forwarded to the app | whole row drags after slop | [#L50](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/notifications/DashboardWindowContainer.cpp#L50), [#L216](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/notifications/DashboardWindowContainer.cpp#L216) |
| Transient alerts | 320 px, `transient-alart-bg.png`, centred in positive space, opacity-animated | none | first find who opens one: grep `transient` in `mojo.js` and `enyo-1.0/framework/source`. If nothing does, drop it; §5.1 |
| Row order | not traced (Q8) | newest first | check on the device with two dashboards from notifytest |

### B5. Launcher: the small things the reference lists

Everything here is §3; Lunacy's is `Launcher.kt`.

**Stock items done 2026-09-22** (empty page, bottom shadow, kinetic scroll, auto-scroll, side-edge flip at the source's 50 px / 1500 ms - the 600 ms was chosen, not measured - installing). Found on the way and fixed: a user-installed app belongs on DOWNLOADS (`installedAppsPageIndex`), which is where the reference TouchPad has every one, and the status bar reads "Launcher" while the launcher is up. Column spacing (Q14) settled: measured 5 icons 149 px apart on the reference TouchPad in portrait, which is exactly `calculateAndSetHorizontalSpaceParameters` with the whole page width and the adjustment still counting seven icons (`free = W − 128(n+1) + 84`, gap `⌊free/(n−1)⌋`); Lunacy's even spread gave 146.5 there, and now uses the formula (157 on this 800-px tablet). The LunaCE extras (tab editing, app groups) are below.

| What | LunaCE | Lunacy today | Do |
|---|---|---|---|
| Empty page | "Tap and hold any app to drag it to this page." 18 px `#AAAAAA` in a 350 px box centred +190 px, over `launcher-empty-page.png` (280×220) | nothing | draw in `onDraw` when `page.apps.isEmpty()`; §3.6, [reorderablepage.cpp#L65](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/launcher/elements/page/reorderablepage.cpp#L65) |
| Page bottom shadow | `quicklaunch-shadow.png` (8×8) tiled along the page bottom, under the icons | only `tab-shadow.png` at the top | one more `luna.tile` at `pageBottom() - 8`; [page.cpp#L547](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/launcher/elements/page/page.cpp#L547) |
| Kinetic scroll | `KineticScroller`: velocity ÷ 2225 capped at 100, friction 8e-4, overscroll ≤ 100 px, snap back 500 ms OutCubic; a flick past the end runs under a friction that grows each frame by the fraction of the overscroll used (`FlickOverScroll`), then the 350 ms correction | `fling()`: `v * 0.35`, duration heuristic. **2026-10-03:** the constants were ported but a flick past the end still ran its full eased time against the 100 px clamp, so an over-scrolled grid hung pulled out of place for most of a second (codepoet); `overscrollFlick` now does the growing-friction phase, and the grid is back about 370 ms after release on the Pixel Tablet | port the constants; [KineticScroller.cpp#L33](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/launcher/elements/util/KineticScroller.cpp#L33). Roadmap has "tuning scroll inertia" |
| Auto-scroll while dragging | near the page's top/bottom 20 px the page scrolls 150 px steps (300 ms, 800 ms delay) | none | `dragTo`: a runnable like `edgeFlip` for the vertical edges; [reorderablepage.cpp#L474](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/launcher/elements/page/reorderablepage.cpp#L474) |
| Side-edge page flip | 50 px band, 1500 ms | `EDGE` 30 px, `EDGE_MS` 600 | *verify on the device first* - the architecture doc says 600 ms was chosen; if that was measured, leave it and fix the reference |
| Installing | icon at 0.5 opacity with `loading-strip.png` (19 frames of 32×32) at (+50, −50) while a package installs; `warning-icon.png` on failure | the launcher only changes when the install finishes | `Launcher.installing: Set<String>` driven from `ShellActivity.install`; [iconheap.cpp#L44](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/launcher/elements/icons/iconheap.cpp#L44) |
| Column spacing | `free = rowWidth − 128·(n+1) + 12·n; spacing = ⌊free/(n−1)⌋` (Q14) | even spacing across `width − 2·27` | compare a 7-icon row against the reference screenshot before touching it |
| Tab rename / add / delete [LunaCE] **(done 2026-09-22)** | long-press a tab → rename dialog; hold the empty bar 650 ms → "+"; tabs ≥ 4 get a trash; `MaxTabs` 6 | fixed four | §3.5; only after the stock items. `luna-send … systemUi launchertitlechange` is the bus side (C2) |
| App groups (folders) [LunaCE] **(done 2026-09-22)** | hover the centre 60 % of an icon 300 ms → group; 68×68 tile with 2×2 thumbnails; overlay panel | none | §3.8; low priority, LunaCE-only |

### B6. Just Type

**Done 2026-09-22 for the launch results and "Search DuckDuckGo"; on 2026-11-03 for what
apps add to it, web search, and its settings app (codepoet: port app and web search, not
the dead integrations; contacts later).** Drawn natively to the device app's measurements and
with its art (`JustTypePanel`), compared with the reference TouchPad
(`Workbench/results/b6-tp-justtype.png`, `jt-tp-ne*.png`, `jt-tp-com.png`,
`jt-tp-content.png`) on the Galaxy Tab A7 Lite.

- **LunaCE:** tapping the pill opens Just Type, a web app (com.palm.launcher,
  luna-applauncher) in a `Type_Launcher` window under the status bar, cross-faded in over
  150 ms. Apps add to it with `universalSearch` in appinfo.json: `search` (a row under Search
  Using…), `action` (a Quick Action) and `dbsearch` (a db8 query run with the typed words, its
  results counted under the app's name). `com.palm.universalsearch` keeps the lists and their
  on/off state (`/var/luna/preferences/universalsearchprefs.db`), and Palm's Just Type app in
  Settings (com.palm.app.searchpreferences) sets them. The device's search app has no app menu.
- **Lunacy:** `UniversalSearch` builds the three lists from the installed apps' appinfo and
  answers every call the settings app and the Web app make, with subscriptions that send the
  whole list again with `"event"` `update`, `newapp` or `remove`, as measured. Palm's settings
  app is bundled unchanged (CoreApps). `JustTypePanel` draws the tabs, Go to website, LAUNCH,
  the content groups (Email's five or fewer open under it), Search <engine>, Search Using…
  and Quick Actions (four, then More…), and a group's results under CONTENT; the default
  engine has the focus ring when no app matches, and Return does what is focused. Its calls
  go over the bus as com.palm.launcher, which the kinds' own permissions let read, and each
  launch is built as Palm's code built it (a search's words URI-encoded, an action's as typed,
  an email address to `mailto:`). Results follow the typing by 0.5 s and content by 0.5 s
  more, the device's two debounces; before 2026-11-03 Lunacy's followed each keystroke.
- **Left out:** Twitter (its search API is gone) and Maps (its app is gone), codepoet's call.
- **Still to do:** contacts and Address Lookup (the CONTACTS tab shows "No Search Results
  Found"); Recent Searches and "Start typing to search or create" before the first search
  (Lunacy shows the plain background); the Suggest button (no engine has a suggest URL);
  engines a page offers through OpenSearch (`getOptionalSearchList` is empty). "Go to
  website" is drawn to the stylesheet (a 32-px line) but wasn't measured on the device.

### B7. The emulated card's chrome

**Done 2026-09-22**, compared with `emuprobe` on both machines, maximized and in the card view (`Workbench/results/b7-*`). Corrections: the keyboard button is placed from the *card's* corner (the screen's bottom-right), not the phone's; the backdrop is #0F0F0F (`emucard-bg.png` doesn't exist on the device, so LunaSysMgr's fill shows); in the card view there is no phone - a black card with the page drawn about 1.5× (`2 − scale`); and the main status bar shows the carrier string with a ▾ while an emulated card is up. Not done: turning the chrome with the screen (the strip and bar move to the sides in landscape, `layoutWidgets`) - Lunacy's emulated card stays upright.

On the roadmap; the pointers so it can be done without re-reading the C++:

- **What the device draws around a 320×452 phone-sized page:** the tablet screen goes black
  and `emucard-device-frame.png` sits centred (Lunacy has these); *plus* its own status bar
  of `StatusBar::TypeEmulatedCard` across the top of the phone, with the title in the
  `appname-background.png` pill ([StatusBarTitle.cpp#L121](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBarTitle.cpp#L121));
  a 66 px `VirtualCoreNavi` gesture strip below it whose tap is the back gesture
  (`Key_CoreNavi_Back`); and a 52×44 keyboard button (`emucard-kb-up_icon.png`, a two-state
  sprite at rows 0 and 44) at the phone's bottom-right, 17 px in and 18 px up.
  [EmulatedCardWindow.cpp#L105](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/emulation/EmulatedCardWindow.cpp#L105)
  to L126 (construction), [#L854](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/emulation/EmulatedCardWindow.cpp#L854)
  (keyboard button position), [#L903](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/emulation/EmulatedCardWindow.cpp#L903)
  to L937 (where each piece goes in each orientation - the strip and bar rotate with the
  card), [#L952](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/emulation/EmulatedCardWindow.cpp#L952)
  (all three hidden while minimized), and the strip's own code in
  [virtual-corenavi/](https://github.com/webOSArchive/LunaCE/tree/master/Src/lunaui/cards/emulation/virtual-corenavi).
  Assets: `emucard-bg.png`, `wm-corner-*.png`, `emucard-kb-up_icon.png`.
- **Lunacy:** `Card` with `emulatedSize` and `frame`; `ShellActivity.showAsCard`. Nothing
  else.
- **Do:** a `EmulatedChrome` view inside `Card` that draws the three pieces, only while the
  card is maximized; the strip's tap calls `window.sendBack()`; the keyboard button calls
  `host.keyboard(window, true)`. The card-view thumbnail should be the phone alone
  (`emulationBoundingRect`, [#L456](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/emulation/EmulatedCardWindow.cpp#L456)).
- **Check:** the emuprobe app (`Workbench/probe/org.webosarchive.lunacy.emuprobe`) beside the
  device, both orientations.

### B8. System sounds

**Done 2026-09-22.** Two corrections from the source: `carddrag` is the *angry card's* stretch sound (played once the card is pulled 30 % of half the screen down, and only in landscape turned upside down - the TouchPad's UI orientation "Down" is relative to its natively landscape panel), not a reorder pick-up sound - reordering is silent; and the launcher plays `LauncherOpenApp`/`LauncherCloseApp` as it shows and hides (`SystemUiController::setLauncherShown`). The samples are in `/usr/share/systemsounds` on the device as raw PCM (s16le, mono, 44.1 kHz). `lunaSystemSoundAppOpen` is empty (no default in `Settings.cpp`, not in the device's luna.conf). `shutter` is not used: Lunacy has no screen capture. Android's Touch sounds is deliberately not read (off out of the box on the tablet); the system volume and the ringer switch are.

- **LunaCE:** `appclose` when a card is thrown away, `carddrag` on reorder pick-up, `shutter`
  for screenshots, `battery_full.mp3` at 100 %, and the notification/alert sounds of A5.
  [Settings.cpp#L106](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/settings/Settings.cpp#L106)
  (names), [CardWindowManager.cpp#L3314](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindowManager.cpp#L3314)
  (close), [#L1702](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindowManager.cpp#L1702)
  (drag), [StatusBarBattery.cpp#L218](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/status-bar/StatusBarBattery.cpp#L218).
  `appclose`, `carddrag` and `shutter` are PulseAudio feedback samples, **not files in the
  repo's `sounds/`**: copy them from the reference device (`ls /usr/palm/sounds` and
  `/usr/share/sounds` over novaterm) and give them a NOTICE.
- **Lunacy:** silent.
- **Do:** a `Sounds` object on `Luna` with a `SoundPool`; play from `CardLayer.throwAway`
  and the reorder of B1. Respect Android's ringer mode.
- **Check:** by ear, and that `lunaSystemSoundAppOpen` really is empty on the device
  (`grep -i sound /etc/palm/luna.conf`).

### B9. Wallpaper smaller than the screen

**Done 2026-09-22.** Measured on the reference TouchPad with a 600 x 400 image: drawn at its own size, centred on the whole screen, and the surround is Qt's `darkGray` (#808080), not black (`WindowServerLuna.cpp#L219`, `setBackgroundBrush(Qt::darkGray)`). Screenshots `Workbench/results/b9-tp-small.png`, `b9-and-small.png`. One deliberate difference: "screen-sized" means at most 1024 x 768, so the shipped 1024 x 1024 TouchPad wallpapers still fill a larger screen.

- **LunaCE:** an image at least screen-sized in either orientation is centre-cropped; a
  smaller one is drawn unscaled and centred on black. §1.3,
  [WindowServerLuna.cpp#L931](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/WindowServerLuna.cpp#L931).
- **Lunacy:** `wallpaperView.scaleType = CENTER_CROP` always (`ShellActivity.onCreate`).
- **Do:** in `showWallpaper`, `CENTER` on a black background when
  `bmp.width < shortSide && bmp.height < shortSide` (in shell pixels).

### B10. The launching card at launch, not window-open

**Done 2026-09-26, and the launch is a deliberate difference now: see D, "The startup card".**
Measured 2026-09-22 with `Workbench/probe/org.webosarchive.lunacy.headprobe` (a `noWindow` app that opens its card after `{"delay": ms}`): launched with a 15 s delay, the reference TouchPad showed no card at all until the app opened one (LunaSysMgr's log: `APP START ... type: headless` at 21:42:45, `type: card` at 21:43:01; screenshots in between show the card view unchanged). `prepareAddWindow` runs when a window is created, and a headless app has none until it opens it - which is when Lunacy shows it too.

On the roadmap; the pointer: LunaSysMgr creates the card in
`CardWindowManager::prepareAddWindow` when the *launch* is requested, before the app's page
exists ([CardWindowManager.cpp#L709](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindowManager.cpp#L709));
a `noWindow` app's first `window.open` then fills it. *Lunacy:* `ShellActivity.launch` adds
the root window to `hidden` for a `noWindow` app and the card only appears in
`onWindowOpened`. *Do:* create the `Card` with its `CardSplash` in `launch` for every
non-`noWindow` app (already so) and, for `noWindow` apps, create a placeholder card whose
`AppWindow` is attached when the first `card` child opens; time out and remove it if the app
never opens one (the Clock's alarm relaunch doesn't).

---

### B11. Screen & Lock's Layout group

**A deliberate delta, codepoet's decision, 2026-10-03.** Palm's Screen & Lock has a Layout group on its main view, between the screen settings and Wallpaper: a Screen Layout selector (Automatic, Phone, Tablet) for Lunacy's phone or tablet layout ([phone.md](phone.md) §1), with a note saying what the screen reads as. A TouchPad's Screen & Lock had no such group, and the app is otherwise Palm's, unchanged. The exception is to rule 0 (a screen that isn't the TouchPad's) and to rule 5 (an edit to a packaged app): the setting is Lunacy's own, has no webOS equivalent to be faithful to, and belongs with the screen's other settings in plain sight rather than behind a tap on Device Info's information row, where it was. The addition is marked `[Lunacy]` in `source/ScreenLockPrefApp.js` and recorded in the app's NOTICE, with two stylesheet rules: a media query under 540 px that lets Palm's fixed 500 px column fit a phone's card (a tablet's view is unchanged by it), and 6 px above and 9 px below every footnote under a group, Palm's two included (codepoet, 2026-10-03; Palm's had none above and 0 or 24 below, so this one shows on a tablet too). Choosing a layout that differs from the one showing restarts the shell (`LunacyService.setLayout` → `ShellActivity.recreate`); since 2026-10-14 it rebuilds the shell's views in place with the cards kept (`ShellActivity.reshell`), as a foldable's fold does. Checked on the Pixel Tablet: Automatic → Phone restarted into the phone layout; `--es layout auto` put it back.

### B12. A phone's notifications are the Pre3's

**codepoet's decision, 2026-10-16:** rule 0 covers the Pre3 in phone mode wherever it has an equivalent. A phone's notifications are the Pre3's area along the bottom of the screen ([phone.md](phone.md) §7, `shell/NotificationArea.kt`) in place of LunaCE's status-bar icons and drop-down, which a tablet keeps. Measured on the reference Pre3 (webOS 2.2.4); Palm's 3.0 source has the same rules on its phone path (DashboardWindowManager, DashboardWindowContainer and BannerWindow with `isOverlay()` false). What differs from the Pre3, each the smallest the engine allows:

- **The card is resized once per change, not every frame:** the area moves over the screen and the shell gives up or takes back its space as the area starts to shrink or finishes growing, behind it. Nothing different shows.
- **The open area's most is measured, not the source's:** 513 of the Pre3's 800 px over Calculator, where 3.0's MaximumNegativeSpaceHeightRatio of 0.55 gives 440. Lunacy uses the Pre3's proportion of the screen.
- **The keyboard:** the area steps aside while Android's keyboard is up (the Pre3 had a hardware one).
- **Mojo's dashboard boxes** are served per layout: the TouchPad's Mojo has `dashboard-container.png`, `-active` and `-sprite` transparent, the Pre3's translucent; a phone gets the Pre3's (`AppServer.asset`, one rule for every app; the three images and a NOTICE are in `assets/luna/images/pre3/`).
- **On its side a phone's notifications are a tablet's** (codepoet, 2026-10-16): the Pre3 kept the area along the bottom in landscape, but a phone on its side is short, so turning it moves the dashboards, alerts and banners to the status bar and the TouchPad's drop-down, and turning it back brings them down again (`NotificationPlacement.place`). Each screen decides for itself: the shell, and each spun-out card from its own shape (2026-12-14). Mojo's boxes follow where each dashboard is (`AppWindow.pre3Dashboards`, set by the surface that shows it), fetched again by its page as it moves.
- **Not yet done:** the Pre3's rounded card corners above the area.

### B13. Notification icons, colour or grey

**A deliberate delta, codepoet's decision, 2026-10-16.** A dashboard or banner with no icon of its own shows its app's icon squeezed to 28 px. The TouchPad turned it grey (ApplicationDescription::miniIcon; measured on the reference TouchPad); the Pre3 showed it in colour. webOS was inconsistent, so it is the owner's choice: a Notifications group in Screen & Lock (after Layout, marked `[Lunacy]`, recorded in the app's NOTICE) with an App Icons switch, Color or Gray, the same on every layout, colour unless changed (`card/NotificationIcons.kt`, `system/setNotificationIcons` on Lunacy's own service, `Luna.miniIcon`). The icons showing change at once. An app's own `miniicon` is shown as it is, as on both devices.

### B14. Android's notifications as dashboards

**An addition, codepoet's decision, 2026-10-16.** With Lunacy as Android's home screen, Android's notification shade is out of sight, so Android's notifications come to webOS's notification area, the webOS way (the zen of Palm). Nothing a webOS device did changes.

- **Access is Android's to give.** `card/AndroidNotifications.kt` holds a `NotificationListenerService` that Android binds only once the owner allows Lunacy on Android's Notification access screen. Screen & Lock's Notifications group has an Android Apps switch (marked `[Lunacy]`, recorded in its NOTICE) that opens that screen and shows what was chosen there. Android has no dialog to ask with, on any version: the screen is the only way. From Android 11 the switch opens Lunacy's own entry there (the listener's detail screen), before that the list of apps; First Use offers the same once, on a Notifications page of its own, and nothing asks again (1.0.2, 2026-11-17: two people on 1.0.1 never found the switch). From Android 13 Android can grey its switch out for an app installed from a file, until "Allow restricted settings" in the app's App info, and the First Use page says so there. The notifications are kept in memory while Android has them, never written down, logged or sent anywhere.
- **What comes through.** A webOS device's kind of notification only: nothing ongoing (a foreground service, a call, a download's progress), no media player, nothing Android ranks below default importance (by channel from Android 8, by priority before). A group's summary shows only when nothing else in its group does. Which apps notify is Android's own per-app setting; Lunacy has no second one.
- **How it looks.** Lunacy's Android Notifications app (`org.webosarchive.lunacy.notifications`, headless, no launcher icon) draws one `enyo.Dashboard` per Android app, its notifications the layers, newest on top with the count badge: Enyo's own dashboard, so the Pre3's area on a phone and the TouchPad's drop-down on a tablet come for free. The app's icon shows in the bar, sized and greyed as a mini icon made from a launcher icon (B13), its art nine tenths of the 28 px square as a webOS icon's is, since Android's fills its square. The layers' icon is a webOS dashboard icon's size, 48 px with the art 42 across (Calendar's, Email's and Messaging's are 40 to 44): an SVG around the full-size PNG, so it stays sharp, served at `/__lunacy/android-icon/<package>.svg`, to that app's origin only, while that package has a notification. Lunacy starts the app when there is something to show; it closes itself when nothing is left.
- **Banners.** Only for what Android ranks high, and only if Do Not Disturb lets it through; an update re-alerts unless the app asked to alert once. Android has already played the app's sound, so the banner is silent.
- **Tap and swipe.** Tapping a dashboard does what the shade does: the notification's own intent, then it clears if it asked to (with no intent, its app opens). Swiping a layer, or the whole dashboard, dismisses those notifications on Android too; one Android won't clear stays gone from Lunacy until its app posts it again.
- **Two shell changes it needed, general ones.** A headless app outlives its last visible window by a second, so a dashboard swiped away can still tell its app as it unloads (Enyo's `onUserClose`), Clock's and Calendar's included. And when another Android app covers the shell with the screen on, the maximized card is deactivated, as a card leaving the screen was on webOS, and activated again on the way back, so a page that reads its state on activation (Screen & Lock, back from Android's settings) sees what changed.
- **What is playing (codepoet, 2026-11-04).** An Android app playing or paused gets webOS Music's own dashboard (Palm's `dashControls.js`, its CSS and button art, unchanged, Apache 2.0): title, artist, and previous / play-pause / next, which go to the player's media session; tapping the title brings the player forward. `card/AndroidMedia.kt` reads Android's active media sessions with the same Notification access, so the player's own media notification stays left out. One per app; it goes when the session stops; swiped away, it stays away until the next track. Seen with Plexamp on the Fold3, every button working.
- **Not yet.** Reply buttons and other actions, progress bars, and pictures in notifications.

## C. Bus services LunaSysMgr provided

Lunacy answers `com.palm.applicationManager` `launch`, `open`, `listApps`, `getAppBasePath`
and the three dock-mode launch-point methods, and nothing on `com.palm.systemmanager`. The
device's full tables: [ApplicationManagerService.cpp](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp)
(callbacks are `servicecallback_<name>`, lines noted below) and
[SystemService.cpp](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/SystemService.cpp).
Every reply shape must be **measured on the reference device** before it is written
(`luna-send -n 1 palm://com.palm.applicationManager/<method> '{…}'` over `Workbench/tp.sh`);
the C++ says which keys exist, not their exact form. Unknown methods already get the right
error from `Bus`; these are the ones apps and frameworks call.

### B15. Edge swipe for home

**An addition, codepoet's decision, 2026-10-19.** With Android's three-button navigation nothing turned a swipe in from a side edge into anything: the TouchPad's side edges did nothing by default (`sysUiEnableAppSwitchGestures` off), and Lunacy's dead zone kept those touches from the app. With Android's gesture navigation, Android takes the side edges for its back gesture, and Lunacy's Back is the TouchPad's Home, so the same swipe cards an app there.

- **The gesture.** Over a maximized card, a touch that starts in the dead zone's left or right band and moves inward 15 px, more across than up or down (LunaCE's BezelGestureRecognizer side edges), does what Back does (`ShellActivity.homePressed`): closes what Lunacy has open on top, else cards the app. At once, not following the finger. In the card view and the launcher the side edges keep their swipes. The bottom swipe is unchanged.
- **The setting.** Palm's Advanced Gestures toggle in Screen & Lock, relabelled "Edge swipe for home" with a line saying what it does (marked `[Lunacy]`, recorded in its NOTICE). It keeps its key, `sysUiEnableNextPrevGestures`, on by default as on the reference TouchPad. With Android's gesture navigation on (`navigation_mode` 2, Android 10 and later) Android has the side edges for its back gesture, and the line says the setting takes effect with three-button navigation (`system/getEnvironment` reports `navigationMode`); the toggle stays free, so it can be set ahead (greyed out until codepoet freed it, 2026-12-07).
- **Android's back gesture as the app's** (codepoet, 2026-12-09). With gesture navigation on and
  Edge swipe for home off, Android's Back over a maximized card with nothing open on top goes
  to the app first as webOS's back gesture, as a webOS phone's card had it; an app that doesn't
  use it (most TouchPad apps never listened for it) is carded as before
  (`ShellChrome.backPressed`). Web goes back a page, then to its start page, then is carded.
- **One rule for the edges** (codepoet, 2026-12-10, replacing "don't overload the edge
  gestures"): a swipe in from a side edge is webOS's Home with Edge Swipe for Home on and
  webOS's back gesture with it off, whichever navigation Android has and in the shell or a
  spun-out card alike (`shell/EdgeSwipe.kt`). With gesture navigation that swipe is Android's
  back gesture; with three-button navigation it is Lunacy's side bands, which now always take
  the touch. Three-button navigation's Back button follows the same switch in the shell, and is
  webOS's back gesture in a spun-out card either way. Screen & Lock's line under the setting says which navigation is on
  and what the swipe does.

| Where | Android navigation | Edge Swipe for Home | Side-edge swipe | Back button |
|---|---|---|---|---|
| Shell | Gesture | On | Home | (none) |
| Shell | Gesture | Off | webOS back; unused, card view | (none) |
| Shell | Three-button | On | Home | Home |
| Shell | Three-button | Off | webOS back; unused, card view | webOS back; unused, card view |
| Spun-out card | Gesture | On | Home: the card goes behind | (none) |
| Spun-out card | Gesture | Off | webOS back; unused, the card goes behind | (none) |
| Spun-out card | Three-button | On | Home: the card goes behind | webOS back; unused, the card goes behind |
| Spun-out card | Three-button | Off | webOS back; unused, the card goes behind | webOS back; unused, the card goes behind |

### B26. Spun-out cards (Use Android Cards)

**An opt-in mode, codepoet's decision, 2026-12-06; in Lunacy since 1.2.5.**
webOS had one card view; with Screen & Lock's "Use Android Cards" on (a Multitasking group,
marked `[Lunacy]`, off by default; "Spun-out Cards" in 1.2.5, renamed by codepoet as plainer) each app's card opens as an Android task of its own
(`CardActivity`), shown in Android's recent apps instead of the card view, from the launcher,
the dock, Just Type and pins on Android's home screen alike. The shell stays as the launcher.
Windows already open keep where they are; only what opens next follows the setting.
Since 2026-12-16 the switch is the Android Cards choice of one Cards setting, with Android's
apps in webOS cards (A31) its opposite.

- **Gestures.** The shell leaves the swipe up from the bottom edge, and the bottom band of its
  dead zone, to Android, whose own gestures would otherwise compete with it. The edge swipe for
  home (B15) stays, in the shell and in each spun-out card, where it sends the card's task
  behind, to Android. Android's Back, button or gesture, is webOS's back gesture in a spun-out
  card (except Android's back gesture with Edge Swipe for Home on, which is Home: B15's one rule, 2026-12-10), as on a webOS phone: the app goes back a step, and a back it doesn't use (Mojo's stage
  and Enyo's panes say when they used one) sends the card behind, as an Android app's Back does
  (codepoet, 2026-12-07). A PDK game gets Escape and nothing more. In the shell, Back stays the
  TouchPad's Home.
- **The status bar.** A spun-out card has webOS's status bar over its page, as a maximized
  card has in the shell: the app's title and colour, whose ▾ opens the app menu, and the clock,
  battery and radios; none for a full-screen card. Android's bars are hidden as the shell hides
  them (sticky immersive). A swipe down over the title toggles the app menu, from the bar or from
  the screen's top edge, where Android also shows its own bars over the webOS one for a few
  seconds (measured on the Surface Duo, 2026-12-07). A tap on the clock and radios opens the
  system menu, the shell's own, closed by a tap beside it or Android's Back (codepoet,
  2026-12-07). The bar has no notifications: those are the shell's.
- **The launcher stays open** when it launches a webOS app into its own card, as it does for an
  Android app: Android's back to Lunacy finds it as it was left (codepoet, 2026-12-07).
- **Exhibition** is the shell's: Start Exhibition in a spun-out Exhibition card brings the shell
  forward, and Exhibition starts there (codepoet, 2026-12-07).
- **Banners** show in the status bar of the spun-out card in front, any app's, as webOS's one
  status bar showed them whichever app was up (an app's own banners were webOS's toasts); with
  no card in front they go to the shell's bar (codepoet, 2026-12-07).
- **Dashboards and popup alerts** show in the spun-out card in front too, with Screen &
  Lock's Notifications in Cards, on by default under Use Android Cards (codepoet,
  2026-12-09): each card's bar has the shell's notification group, drop-down and alert
  layer, and they move to whichever screen comes to the front, a card or the shell, as
  webOS's one status bar had them whichever app was up. Android apps' notifications come
  with them. Turned off, they are the shell's, as before; a card shows banners either way.
- **A card in the background goes on running**, as a webOS card did. Chromium stops a page
  it thinks hidden a few minutes on unless it plays sound, and a spun-out card's activity
  behind another puts its window off the screen: drPodder, paused with screen-saver Exhibition
  up, took Play from its dashboard 20 minutes later and stayed silent (Pixel Tablet,
  2026-12-08). Every webOS window (`AppWindow`) tells Chromium its window is showing, so no
  page is stopped for being out of sight: not a spun-out card, a headless page, nor the
  shell's cards while Lunacy is behind an Android app. Apps still hear `stageDeactivate`.
- **Not yet decided:** whether the card view shows spun-out cards. (Dashboards and alerts
  with no shell up show in the card in front; with no screen up at all they run out of sight
  until one comes.)

### C1. `com.palm.applicationManager`

| Method | What it does | Pointer | Who calls it | Lunacy step |
|---|---|---|---|---|
| `open` with `target` / `mime` | the resource-handler table: a URL or file is matched by scheme (redirect handlers), then by MIME (from the extension), to the app that handles it; remote files go through the download manager first; `params` become the launch parameters | [#L566](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L566); the table is `/usr/palm/command-resource-handlers.json` **on the device** (not in the repo: [Settings.cpp#L101](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/settings/Settings.cpp#L101)), parsed by [MimeSystem.cpp](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/MimeSystem.cpp), plus each app's `appinfo.json` `mimeTypes` | any app that opens a file or link; `WebosLinks.kt` already covers `http`, `mailto`, `tel`, maps and the four Palm apps | copy the device's `command-resource-handlers.json` (with a NOTICE), build the table from it and installed apps' `mimeTypes` (`AppRegistry`); route to `launch` with `{"target": …}`; fall back to `WebosLinks` for what no app handles |
| `listAllHandlersForUrl`, `getHandlerForUrl`, `getHandlerForMimeType`, `getHandlerForExtension`, `mimeTypeForExtension` | queries on the same table | [#L2463](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L2463), [#L2322](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L2322), [#L2389](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L2389), [#L2259](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L2259) | Enyo calls `listAllHandlersForUrl` in two places (`grep -rn listAllHandlersForUrl Workbench/vendor/enyo-1.0/framework/source`) | same table; measure the reply shapes |
| `running` | the running apps: `{"running":[{"id":…,"processid":…}]}` (shape from `WebAppManager`, measure it) | [#L89](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L89) | task-switcher and utility apps | from `ShellActivity.running` |
| `close` | closes by `processId` | [#L131](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L131) | apps closing themselves or a child | map the pid Lunacy already hands out (`AppWindow.pid`) back to its windows |
| `getAppInfo` | `{"appId":…,"appInfo":<the listApps entry>}` | [#L348](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L348) | | `AppInfo.listEntry()` already exists |
| `listLaunchPoints`, `launchPointChanges` (subscription) | launch points, and a subscription that fires on install/remove | [#L1338](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L1338), [#L1980](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L1980) | launcher replacements, Preware | `registry.launchPoints`; fire from `ShellActivity.install`/`remove`. Rule 2: the subscription must deliver |
| `launch` reply | `processId` is the real id string | [#L867](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/application/ApplicationManagerService.cpp#L867) | | Lunacy returns `"success"`; **measure** what the device returns for a fresh launch and a relaunch and match it |
| `listPackages`, `searchApps`, `getSizeOfApps`, `inspect`, `rescan`, `install` (`addLaunchPoint`, `removeLaunchPoint` and `updateLaunchPointIcon` done 2026-10-05, from LunaSysMgr's source: architecture.md, "Launch points") | package management | | Preware, the App Museum's Preware path | only if an app is seen to call them; `install` already goes through the Preware launch shape |

### C2. `com.palm.systemmanager`

Only the lock's four methods are registered (A21); any other gets "Unknown method", which is
honest. The methods the C++ registers ([SystemService.cpp](https://github.com/webOSArchive/LunaCE/blob/master/Src/base/SystemService.cpp),
the `{ "name", cb… }` table near the top) and which are worth having:

| Method | What | Lunacy step |
|---|---|---|
| `getForegroundApplication` (subscription) | the maximized card's app id, updated as it changes | from `CardLayer.maximized`; fire from `onMaximized`/`onCardView` |
| `getDockModeStatus` (subscription) | whether the device is in Exhibition | from `ExhibitionController.exhibitionOn`; Exhibition apps ask |
| `getLockStatus`, `getBootStatus`, `getSystemStatus` | locked/unlocked, boot finished, a summary | constants: never locked, boot `finished` |
| `systemUi` | the launcher and system-UI verbs (`launchertitlechange`, `launcheraction`, `showAppMenu`, `quicklaunch`, `virtualkeyboard`, `addcard`, `deletecard`…); the key list is in the file | only `launchertitlechange` (with B5's tab rename) is worth doing; the rest served luna-systemui |
| `subscribeToSystemUI` / `publishToSystemUI` | the channel luna-systemui listened on | not needed: Lunacy's own picker replaces luna-systemui |
| `takeScreenShot` | writes a PNG, plays `shutter` | easy (`PixelCopy` isn't on API 21; draw the root view to a bitmap); low priority |
| `getSecurityPolicy`, `getDeviceLockMode`, `setDevicePasscode`, `matchDevicePasscode` | the lock screen's | **done 2026-10-10**, answered from Android's lock (A21, `SecurityPolicy.kt`) |
| `launchModalApp` / `dismissModalApp` | a 320×480 modal child card over the caller, with the `#0F0F0F` 60 % scrim | see D; only Palm's Accounts uses it |
| `runProgressAnimation`, `applicationHasBeenTerminated`, `setAnimationValues`, the debug ones | n/a | never |

Enyo calls `com.palm.systemmanager` in four places with the method built at runtime
(`grep -rn "com.palm.systemmanager" Workbench/vendor/enyo-1.0/framework/source`); read those
four before choosing which of the above to do first.

### C3. Services on the roadmap already, for completeness

`com.palm.power/timeout` with `activitymanager`'s scheduling (one want, `AlarmManager`),
`com.palm.audio` (volume, `lockVolumeKeys`, and `systemsounds/playFeedback`, which Enyo calls
for its click sounds - the same samples as B8), `com.palm.zeroconf`, `com.palm.accountservices`,
the media indexer's db8 kinds. All in [fix-log.md](fix-log.md) "Known gaps".

### C4. Bluetooth's `visible`: the radio, not discoverability (2026-11-15)

`com.palm.btmonitor/monitor/radioon {"visible":true,"connectable":true}` turned the
TouchPad's radio on and made it discoverable, as asked. Android makes a device discoverable
for an app only through its own dialog ("An app wants to make your tablet visible..."), which
asks the person, and Night Moves sends it from a schedule, at night. So Lunacy checks both
booleans as the TouchPad did (errorCode 134217729 for one missing) and turns the radio on;
the device is discoverable while Android's Bluetooth screen is open, as on any Android device,
and Lunacy never raises the dialog (the Zen of Palm: nothing that nags). Connectable is what
Android's radio is whenever it is on. `card/BtMonitorService.kt`; measured on the TouchPad and
checked on the Pixel Tablet.

---

## D. Not deltas - so nobody chases them

- **A remote's focus (branch android-tv, experimental; codepoet's call 2026-11-23).** webOS had
  no remote and no focus, so on a TV a card shows its focused control in the frameworks' own
  pressed states (Enyo's down and held looks, Mojo's selected), which a finger never left on
  a control it wasn't touching. Only with a remote; touch is unchanged. See
  [android-tv.md](android-tv.md).
- **The startup card (was B10; changed 2026-09-26, codepoet's call).** LunaSysMgr held a
  launching card just below the screen until its app was ready (cardPrepareAddDuration +
  cardAddMaxDuration, 900 ms) and slid a slower app's card into the card view to pulse there;
  measured with the slow probe, a page that had painted but not called stageReady stayed off
  the screen. Lunacy's WebView is single-process, so the app's page runs on the shell's own
  thread, and a launch that waited for the app left the launcher frozen for the seconds a big
  app takes to load with nothing on the screen (Clock and App Catalog, measured 2026-09-26:
  about 2 s and 3 s from the tap to anything at all). Now the loading card goes straight into
  the card view, pulses there and maximizes when the app is ready, as a slow app's did on a
  device - only without the 900 ms off-screen first - and the page loads once the card is in
  the card view (`CardLayer.openLaunching`, `AppLifecycle.loadWhenShown`; Clock's card shows
  0.4 s after the launch). A headless app gets a placeholder card at launch
  too, which its first card window fills, and which goes if the app is up and running without
  one (`CardHost.withdrawPlaceholder`, 1 s after it is ready). Exhibition's launches put
  no startup card up at all, as on a device (codepoet): only the window the app opens for the
  dock is shown.
- **`PalmSystem.deactivate`** (was A4). Measured 2026-09-22: a maximized card that calls it
  stays maximized and hears nothing.
- **`suppressBannerMessages`, `suppressGestures`, `rotationLockMaximized`** (were in A3).
  LunaSysMgr stores all three and nothing reads them - in LunaCE and in HP's luna-sysmgr alike:
  the banner signal has no receiver, `suppressGestures` only eats the phone's quick-launch key
  (`Key_CoreNavi_QuickLaunch`), not the tablet's swipe up, and `CardWindow::rotationLockMaximized`
  has no caller. Measured for the first: a banner added while it is set shows as usual. The
  bridge accepts all three and does nothing.
- **`PalmSystem.keepAlive`.** Only apps named in luna.conf's `appsToKeepAlive` are kept
  ([WebAppManager.cpp#L1119](https://github.com/webOSArchive/LunaCE/blob/master/Src/webbase/WebAppManager.cpp#L1119));
  an ordinary app's call is ignored. Lunacy's no-op is right.
- **`addNewContentIndicator` / `removeNewContentIndicator`.** Ends in
  `CoreNaviManager::addStandbyRequest`, the CoreNavi LED's standby pulse
  ([WebAppMgrProxy.cpp#L382](https://github.com/webOSArchive/LunaCE/blob/master/Src/remote/WebAppMgrProxy.cpp#L382));
  the TouchPad has no LED and nothing in `Src/lunaui` draws it. Enyo calls it from
  `DashboardContent`; the no-op is right.
- **`editorFocused`, `hasAlphaHole`, `printFrame`, `runAnimationLoop`,
  `hideSpellingWidget`, `getDeviceKeys`.** Plugins, PDK, printing, the phone's keyboard.
- **Scene and cross-app transitions** (`prepareSceneTransition`, `runSceneTransition`,
  `runCrossAppTransition`). Lunacy cuts a Mojo scene change rather than animating it, and a
  cross-app scene cuts the same way. (An earlier note here said the TouchPad's Mojo never
  calls these. It does: Simple Chat 1.9.2 on the reference TouchPad reaches them through
  submission 506's builtins, which `mojo/mojo.js` doesn't contain.) Enyo's cross-app UI is
  an iframe, which works.
- **Child cards** (`StageType.stackedCard`, `window: "childcard"`): done 2026-12-04. A Mojo
  cross-app scene's target (`Mojo.FilePicker`, through `com.palm.mojo-systemui`) opens its
  stage as a child card. LunaCE's `CardWebApp` drew it into the parent's card at the
  parent's size and gave it the parent's input. Lunacy lays it over the parent's page in
  the same card (`Card.attachChild`), at the page's size, emulated or not as the parent is.
  The status bar keeps the parent's title; measured on the reference TouchPad, Simple Chat's
  picker filled its card under "SimpleChat". `cancelCrossAppScene` closes the child, and
  `crossAppSceneActive` is a no-op because the child takes the card's focus when it is
  placed.
- **Modal child cards** (`launchModalApp`). Only Palm's Accounts app; when the settings apps
  reach it, the spec is `CardWebApp.cpp#L136` (320×480, no status bar) and
  [CardWindow.cpp#L1626](https://github.com/webOSArchive/LunaCE/blob/master/Src/lunaui/cards/CardWindow.cpp#L1626)
  (the scrim).
- **Left/right edge app-switch gestures, mini cards, pinch zoom and spread, infinite card
  cycling, tabbed cards, the wave launcher, drag-to-open status bar menus, the status-bar
  search icon.** All LunaCE toggles that are *off* on the reference device (§0.4). Only the
  search group's 65 px of empty space (B3) survives being off.
- **Card corner radius.** The device uses the GLSL path (≈4 px at card-view scale), not the
  25 px software path; Lunacy's `CORNER` 9 px unscaled matches (§2.4, Q4).
- **The dock's `backgroundOpacity` fade, `quicklaunch-bg-solid.png`, `search-pill*.png`,
  the `[Launcher]` keys in luna.conf, `cardMinimizeDuration` and the other unread animation
  keys.** Dead code and dead config (§0.3, §3.2, §3.4, Q17).
- **The virtual keyboard** (`Src/ime`). Lunacy uses Android's IME and ships the TouchPad's
  keyboard as the separate `LunaKeyboard` APK; not a shell delta.
- **The lock screen** (`Src/lunaui/lockscreen`), **brick/USB screens, boot animation,
  first-use, emergency, Touchstone dock detection, PDK card hosting** (`CardHostWindow`).
  Android's, or later layers (architecture doc, "Later layers").
- **A card for a `noWindow` app at launch** (was B10). Measured: the reference TouchPad shows
  nothing until the headless app opens its first card, as Lunacy does.
- **Persistent dashboards** (was in B4). `DashboardWebApp::attach` honours the `persistent`
  stage argument only for `com.palm.systemui`; no app can make one.
- **Transient alerts** (was in B4). The only transient alert is LunaSysMgr's own volume display
  (`VolumeControlAlertWindow`); neither Mojo nor Enyo opens one.
- **The 300 ms rotation animation** (`rotationAnimationDuration`). Android animates its own
  rotation; matching webOS's would mean drawing the rotation by hand. Not worth it.

### B24. Exhibition's "Android Screen Saver Settings" button

**An addition, codepoet's request (2026-11-07).** Palm's Exhibition app has one more button
under "Find More...": "Android Screen Saver Settings", with a line under it ("Choose Lunacy
Exhibition as Android's screen saver to show Exhibition while the device charges or sits in its
dock."), in the TouchPad's button and body-text styles and the app's four languages. It opens
Android's own screen saver settings (`android/openSettings`, panel `screensaver`), where Lunacy
Exhibition (`shell/ExhibitionDream`) is chosen; that screen's gear opens this app, so each leads
to the other. A device without the screen says so in the line. Marked [Lunacy] in the app
(an exception to rule 5, in its NOTICE). Seen on the Fold3 (Android 15): Settings' Screen saver
opened with Lunacy Exhibition listed.

### B16. Exhibition windows at the TouchPad's dock size

**codepoet's decision, 2026-10-19.** An Exhibition (dock mode) window is laid out at the TouchPad's dock size, its 1024 x 768 screen less the 28 px status bar - 768 x 996 upright, 1024 x 740 on its side - and scaled to fit the dock area under the status bar, centred, black around it (`ShellActivity.layDockWindow`, `AppWindow.designSize`). Rule 3 would give it the screen's own size; but Exhibition was the Touchstone's, and its apps were written for exactly that window: Photos hard-codes its height in Exhibition (`h = 1024-28`, "a very-very-very bad special hack" in its own words), so on a taller dock its slideshow stopped short and its hidden controls sat on the screen. On a screen of the TouchPad's shape nothing changes; on another, the window is letterboxed (about 50 px a side on the Galaxy Z Fold3's inner screen). The shell's own Time face is not a window and still fills the screen.

### B17. Timer animations at the TouchPad's pace

**2026-10-29, codepoet: "much better, not perfect, good enough".** An app that animated with a chain of short timers moved as fast as the TouchPad could run and draw it, not by the clock: Photos' slideshow slides each photo 90 px per `setTimeout(..., 1)`, and the TouchPad took about 770 ms for one slide (filmed; about 70 ms to draw each step), where Chromium drew it in a frame or two. compat.js now gives every page the TouchPad's two limits ([fix-log.md](fix-log.md), 2026-10-29): no timer under 10 ms, and 70 ms for the next step of a chain that changed the page. What stays different: the TouchPad's step time grew with how much of the screen a step redrew (about 60 ms early in a slide, 135 ms late, in `Workbench/probe`'s slideprobe), and Lunacy's is a flat 70 ms, the full-screen photo's. A small element animated the same way steps at 70 ms here where the TouchPad would have drawn it faster.

### B18. A web page's alert, confirm and prompt

On webOS the Web app's page drew these (AcceptCancelPopup) while the browser server, another
process, waited for the answer. A WebView has one renderer for every page in the app, the Web
app's own included, so a page waiting for an answer stops the page that would draw the question:
nothing appeared and every card stood still, for good. `PageDialog` draws them natively, in the
card, from the same Onyx art and sizes, checked against the TouchPad's prompt (2026-11-01).

**codepoet's decision, 2026-11-01:** on hold is how webOS would have handled it, so it stays;
revisit if it becomes a problem. Until the dialog is answered, or its card is closed, the pages of
every other card wait and then carry on; the shell, services and PDK games have their own threads
or processes. A page in a card that isn't up holds them the same way, its dialog waiting in that
card until someone goes there; the shell doesn't bring the card forward. Two smaller differences: the keyboard offers suggestions on a prompt's field if it ignores the field's
no-suggestions flag, and the dialog appears at once, without Enyo's popup animation.

### B19. Android's contacts and calendars as a webOS account

**An addition, codepoet's decision, 2026-11-02.** A TouchPad has no Android, so nothing here can be measured against it; it is built from what webOS already does for a read-only account such as Facebook.

- **Off until the owner asks.** The account is listed under Add an Account; adding it asks for Android's permission, and only then is anything read. Refused, nothing changes. Refusing one of the two permissions leaves the other side working. Removing it removes the copy, unless Remove Account's "keep data" box is ticked.
- **One way.** Lunacy holds `READ_CONTACTS` and `READ_CALENDAR` and never writes to Android, so nothing here can reach an account Android syncs. Editing such a contact in Lunacy makes a linked contact in the default account, as for any read-only account, which is where a person's edit lands if that default is Exchange.
- **How it looks.** Accounts' own pages, plus a page in place of the sign-in form that says what the account does and, once it exists, lists Android's calendars to show: leaving one out is how an account set up on both sides isn't shown twice. Its icon is Contacts', scaled.
- **Reminders are the owner's choice** (codepoet). Calendar's Preferences has an Android Calendars group with a Reminders switch, on by default. Android's own notifications are Android's setting, so either, both or neither can sound. A TouchPad has no such group; it shows only with the account.
- **Known limit.** A permission taken away keeps the last copy; one given back from Android's settings takes effect at the next start of Lunacy.

### B20. Calendar's Pre3 layout: what still differs from a Pre3

**The layout is measured from a Pre3 ([phone.md](phone.md) §8). These differences come from
keeping CE's Enyo app rather than Palm's Mojo one, and codepoet decides each.** Nothing here touches a tablet.

- **A tap on an empty hour** opens the New Event form. The Pre3 opens an inline event on the day.
- **Moving an event.** The Pre3 drags an event to a new time or length. Enyo's Calendar has no such thing.
- **An event's page** has Edit, Delete and Close, and editing is a second page. The Pre3's page is editable in place, with a calendar pill in its header.
- **Swiping days.** Enyo's carousel slides the day with its header. The Pre3 keeps the header still and shows a scrim with the big date.
- **Month** pages sideways with cells that fill the card. The Pre3 scrolls weeks vertically with 50 px rows.
- **One calendar chosen.** The Pre3 tints month and week hatching in that calendar's colour; here it stays grey.
- **The App Menu** has CE's Import Calendar and Enyo's wording, and no Edit item.
- **Landscape.** Not compared: the Pre3 wasn't turned. Here the layout holds and the accordion stays on.

### B21. Blink Notifications on a notification light; no Show When Locked

**codepoet's decision, 2026-11-04.** The TouchPad pulsed its centre button while notifications waited with the screen off (Screen & Lock's Blink Notifications, `BlinkNotifications`, off out of the box). Android lets an app light the LED only through a notification of its own, so with Blink on, a webOS banner or dashboard that arrives while the screen is off posts one silent Android notification on the "Notification light" channel (default importance, the lowest Android lights; no sound or vibration), removed when the screen comes on or the last dashboard goes (`shell/NotificationLight.kt`). On a device without a light (Android's `config_intrusiveNotificationLed`) nothing is posted and Screen & Lock hides the switch. Android 8 and later take only the colour from the channel; the pulse is the device's (the Kyocera A101BM: 100 ms every 4.75 s, seen by codepoet). Show When Locked is gone from Screen & Lock: the lock screen is Android's, and Lunacy shows nothing on it. Open: whether the TouchPad also blinked for a notification that arrived with the screen on and was still waiting when the screen went off; Lunacy doesn't.

### B22. Music

**codepoet's decision, 2026-11-04.** Palm's Music (com.palm.app.musicplayer 3.0.8000, HP's Apache 2.0 core app, as the TouchPad has it) is bundled. What differs from a TouchPad:
- **Its library is Android's.** `card/MusicLibrary.kt` files every song Android's media library counts as music, in a folder webOS apps reach, as filenotifyd's records (songs, albums, artist-albums, artists, genres), each song's cover the image embedded in its file (`path:offset:length`, read by extractfs). Checked field for field against the TouchPad's records for the same tagged MP3s. Songs in other apps' private storage, or outside the mapped folders, aren't there. Playlist files (.m3u, .pls) are filed; `com.palm.media.playlist.object:1` is registered empty, unmeasured.
- **It plays on in the background.** Music's broadcasts to `com.palm.service.mediabroadcast` (webOS's feed for Bluetooth AVRCP) drive an Android media session in a foreground service (`shell/NowPlaying.kt`), so Android shows its standard media notification while Music plays and keeps Lunacy running; its controls, the lock screen's, a headset's and a car's come back to Music as webOS's AVRCP keys on `com.palm.keys/media/status`. Seen playing on with the Fold3 locked.
- **The media class's volume** is Android's music stream; Music's volume-key lock points the device's volume keys at it.
- **On a phone** its library panel and lists take turns (codepoet's exception to rule 5; its NOTICE). The Pre3's Music is an older app and not copied; it drilled down the same way.
- **Not yet:** album art in Android's notification; `mediabroadcast`'s answer to a registered Music is unmeasured (Lunacy answers success).

### B23. Signing in to Google and Microsoft mail

**An addition, for codepoet's decision.** The TouchPad signed these accounts in with a username
and password (Palm's Google template; Microsoft through Exchange); both providers refuse that
now ([oauth.md](oauth.md)). What a person sees instead:

- **Add Account** lists Google (the TouchPad's Google icon) and Microsoft Outlook (an Outlook icon; "Microsoft" until 2026-11-07)
  beside Palm's types, in Email and in Accounts. Since 2026-11-08 (codepoet's call) that is one
  entry, still "Microsoft Outlook" but now the Exchange type, its line reading "Email (Calendar and Contacts, if available)" (the
  template's `loc_subtitle`, which CE's Add Account list shows in place of the capabilities it
  would list; LunaRuntimes/enyo-accounts): a work or school account over Exchange
  ActiveSync, a personal one, which Microsoft refuses Exchange, over IMAP with mail only
  ([outlook-eas.md](outlook-eas.md)). The sign-in page says Lunacy keeps the mail, contacts and
  calendar; for a personal account its "Checking your account" line says it gets mail only.
  Microsoft accounts made with the earlier "Microsoft Outlook" entry keep their name.
- **Email's "Change login settings"** for these accounts opens the same page (Sign In Again,
  Remove Account), as the Accounts app's account page does, in place of Palm's password form
  with its Manual Setup, which can't sign them in. A change to Email, marked [Lunacy]
  (`MasterSettings.js`), codepoet's call (2026-11-08); every other account type keeps Palm's form.
- **A sign-in page** in place of the username and password form, in the TouchPad's account-page
  look: a line on what happens, Sign In, and Sign In on Another Device (the broker's short code
  and address, for a device whose engine can't show the provider's page).
- **The provider's own page** inside that page, for Microsoft. For Google, which refuses web
  views, Android's browser opens over Lunacy, and the person comes back to Lunacy when it says
  they're signed in. That is the visible difference to decide on. Since 2026-11-07 it is a
  Custom Tab where the browser has them (the browser's page with its own toolbar and close
  button, over Lunacy in Lunacy's task), and Lunacy comes forward by itself when the provider
  hands back, closing it (Fold3, Firefox); a "Back to Lunacy" button on the "Signed in" page
  covers an Android that won't allow that.
- After that, Accounts' own Account Settings and Create Account, as for any account. A sign-in
  that stops working shows Email's own "Check your login and password"; the account's page in
  Accounts has Sign In Again. An Exchange server's security policy brings webOS's own "Device
  Password Upgrade Required", as Email's wizard does, met by Android's screen lock.


### B24. Running in the background when Lunacy isn't the home screen

**An addition, codepoet's decision, 2026-11-06.** A webOS device's system never stopped: mail
synced and pushed with the screen off and other apps open. As Android's home app Lunacy is the
home process and runs the same way. Opened as an ordinary app, Android caches it about a minute
after the owner leaves it, and from Android 12 freezes it whole (measured on the Pixel Tablet,
Android 17: frozen at 60 to 90 s, with or without the battery exemption), which stops the
whole webOS system until it is opened again. What a person sees instead:

- **First Use asks to leave battery optimisation** on a page of its own, Running in the
  Background, and says what may misbehave without it (mail and messages late, reminders
  missed, apps slow to open). An install that had done First Use before that page gets it by
  itself, once. Android's own dialog asks the question.
- **One notification while Lunacy has a mail account and isn't the home app:** "Lunacy,
  Keeping your mail up to date", silent and at the lowest priority Android has, from a
  foreground service (`shell/BackgroundWork.kt`), which is what Android keeps running. None as
  the home app, none without mail. Android hides it if Lunacy may not post notifications, and
  the service runs the same. Swiping Lunacy out of the recent apps ends it all, as before.

### B25. A password field's Show/Hide control

**A deliberate delta, codepoet's decision, 2026-12-04: Lunacy leads, and a future webOS release
takes the change.** LuneOS added an opt-in Show/Hide control to Enyo's `PasswordInput`
([webOS-ports/enyo-1.0@4efd9b9](https://github.com/webOS-ports/enyo-1.0/commit/4efd9b9332a7cd00319b23ddf5adbc427d07c417));
Lunacy takes it whole as Enyo patch 0018 ([CHANGES.md](../LunaRuntimes/enyo-1.0/CHANGES.md)),
with the sign-in fields that LuneOS turned it on in: the accounts library's credentials view
(also enyo-accounts 0002, for CE's copy), Wi-Fi's join password, authlib's set-password dialog
and the captive portal. Where a TouchPad shows a plain masked field, those show a "SHOW" label
at the field's right end in the theme's label style, which reads "HIDE" while the password is
shown. An app's own `PasswordInput` is unchanged unless it asks for `revealable`, which no
TouchPad app does. The fields also hold autocorrect, spell checking and word completion off
whatever the app asks; that changes nothing a person sees. Measured on the Pixel Tablet:
the keyboard stays up through Show and Hide, and Gboard neither suggests nor learns while the
password is shown.

### B27. Calendar's Pop-up Alerts switch

**An addition, codepoet's decision, 2026-12-09: Lunacy builds it, and webOS CE takes it.**
A TouchPad's Calendar opens a pop-up alert over whatever is on the screen for every reminder,
with no way to keep it in the notification area: codepoet's "zen of Palm" call. Calendar's
Preferences has a Pop-up Alerts switch under Event Reminders, on by default, which is the
TouchPad's behaviour. Off, no reminder opens a pop-up; each goes straight to Calendar's
dashboard, the one a TouchPad shows for reminders waiting behind the pop-up, and tapping or
swiping it there works as it does on a TouchPad. The switch covers every calendar. It is an
app setting saved with Calendar's other preferences (`reminderPopups` in its prefs record;
a record without it keeps pop-ups). The edits are marked `[Lunacy]` in
`app/shared/ReminderManager.js` and `app/prefs/PreferencesView.js`, recorded in Calendar's NOTICE.
