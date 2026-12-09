# Lunacy's changes to Mojo

Upstream: Palm's Mojo as it is on the reference TouchPad (webOS CE 3.1.0),
`/usr/palm/frameworks/mojo`, with `mojocommon` beside it. Palm's code, shipped as abandonware
like the Prelude fonts; see the NOTICE `fetch-assets.sh` writes next to it.

Mojo is not packaged the way Enyo is. **webOS's browser had the framework compiled in**: a
page loads `mojo.js`, which looks for a global `palmInitFramework<submission>` that WebKit
provided and calls it. The submission on disk carries only assets - stylesheets, images,
templates, formats - and `builtins/` carries the code, as the V8 *native* scripts the browser
was built from. Without the global, mojo.js falls back to fetching
`submissions/506/javascripts/loader.js`, which webOS doesn't ship: that is the "The load of
framework submission 506 failed" message.

So Lunacy serves the builtins in front of the app's own `mojo.js` tag (a serve-time transform,
see "Mojo" in [architecture.md](../../Docs/architecture.md)), and the patches below make
those files loadable as ordinary scripts. Everything else is Palm's, unchanged.

**Adding a patch:** edit `AndroidLuna/local-assets/fw/mojo/`, then, from `AndroidLuna/`,
`tools/make-patch.sh mojo 000N-name <file>...`, which diffs it against the TouchPad's Mojo with
the earlier patches applied; `fetch-assets.sh` applies them in order, with no fuzz, and fails
the build if one no longer applies.

**Then the SDK.** Every patch here goes into the SDK too (codepoet, 2026-10-05):
[webos-sdk-redux](https://github.com/webOSArchive/webos-sdk-redux) ships Mojo for desktop
previews, and its `update-frameworks.sh` rebuilds it from this folder; run it and commit the
result there. A desktop page doesn't load the builtins a device's browser had compiled in: it
loads the SDK's `javascripts/`, HP's own desktop build of the same framework. So a patch to the
builtins needs a desktop form as well, the same change made in `javascripts/`, kept in
`sdk-patches/` under the same name (a diff with `a/` and `b/` at the submission folder);
`update-frameworks.sh` applies those. A patch to the submission's stylesheets or other assets
applies to the SDK as it is. Each entry below says which it is.

`sdk-patches/` also carries the desktop form of a fix Lunacy makes in its compat layer when
Mojo can't work without it in a current browser, named `compat-<name>.patch`: a desktop
preview has no compat layer. So far that is `compat-mutation-events.patch`, compat.js's
`DOMNodeRemovedFromDocument`/`DOMNodeInsertedIntoDocument` (Mojo cleans its widgets up on
them, and current engines fire neither), put at the top of `javascripts/framework.js`, the
first file the desktop loader runs. Since 2026-11-14 a listener hears only of changes made after it was
added, and a node removed or moved by `removeChild`, `replaceChild`, `appendChild` or
`insertBefore` is told at once, before it goes, as WebKit told it: told later, Mojo's
`WidgetController.reparent` and a Drawer's move of its children cleaned up the widgets they
were moving (Night Moves' time pickers and Save buttons).

## Patches

### 0001-run-outside-webos-browser.patch

Palm's Mojo expects webOS's browser. Two things about that browser are not true of Chromium,
and both are in this patch because both are in the same two files.

**The builtins are V8 native scripts.** `builtins/InstallPrototypeBuiltIn.js` (webOS's
Prototype 1.6) and `builtins/palmInitFramework506.js` (the framework itself) are written in
V8's internal syntax, which only V8's own compiler accepts. Four things are given their
ordinary JavaScript meanings so a browser can load them:

- `global`, V8's global object, becomes `this` - the window.
- `%SetProperty(global, "name", $name, flags)`, which registers a native on the global,
  becomes an assignment. `%ToFastProperties` and `%FunctionSetPrototype` likewise; they are
  optimisation hints with obvious equivalents.
- `$Object`, `$Function`, `$Array` and the rest of V8's aliases for the built-in
  constructors become the constructors.
- `builtinEval`, V8's own eval, becomes an indirect `(0, eval)` - the same thing in a page.
  webOS's Prototype parses JSON with it, so without this every `evalJSON` threw "Badly formed
  JSON string", and an app's launch parameters never reached it. That is what kept Flying
  Toasters showing its settings scene instead of its exhibition one.

**A page is neither file:// nor http://.** Mojo knows two kinds of host: a device, where a
page is `file:///…`, and a desktop browser on `http://`. Lunacy serves every app from its own
`https://` origin, which is neither: `Mojo._calculateAppRootPath` matched nothing and threw
before the framework started, and `Mojo.hostingPrefix` fell back to `file://`. Both accept
`https` now.

Nothing in the framework's own logic changes. Mojo's device test is separate and already
right: `Mojo.Host.current` is "palm-sys-mgr" when `window.palmGetResource` exists, which
Lunacy's bridge provides, so the framework takes the device path and keeps the launch
parameters the shell passes.

Files: `builtins/InstallPrototypeBuiltIn.js`, `builtins/palmInitFramework506.js`.

SDK: none needed. It makes the builtins load as ordinary scripts, which `javascripts/` already
are, and a desktop page is on `file://` or `http://`, which Mojo knew.

### 0002-mojo2-builtins.patch

The same treatment for **Mojo 2**, which Palm's own Video Player loads and which nothing had
run before. Mojo 2 is packaged differently again: its submission (205) *does* carry
`javascripts/` on disk, but `mojo2/mojo.js` still prefers the builtin when one is on the
window, and MojoLoader hands out the libraries the framework asks for (`underscore`,
`foundations`, `globalization`, `mojo.core`) from builtins of their own. All of them are V8
native scripts, so all of them get the same four substitutions as submission 506, plus one
more the 506 files didn't need: `$Object`, V8's alias for the constructor.

Two host assumptions are corrected as well, the same ones patch 0001 fixed in 506:

- `palmInitFramework2205.js` works out `Mojo.hostingPrefix` from `/http:\/\/(.*:[0-9]+)/`,
  which matches nothing on an https origin.
- `palmmojo_coreVersion1_0.js` works out the app's own folder from the document URI and knows
  only `file:///` (a device) and `http://` (a desktop browser); the `http` branch is
  unguarded, so on Lunacy it threw before `Mojo.Core.App.path` was ever set.

Files: `builtins/palmInitFramework2205.js`, `builtins/palmmojo_coreVersion1_0.js`,
`builtins/palmunderscoreVersion1_0.js`, `builtins/palmfoundationsVersion1_0.js`,
`builtins/palmglobalizationVersion1_0.js`, `builtins/palmcontactsVersion1_0.js`.

`palmcontactsVersion1_0.js` is patched with the others for consistency; nothing has loaded it
yet.

SDK: none needed. The SDK ships Mojo 1's submission 506 only, and these are the same loading
fixes as 0001.

### 0003-scene-fills-its-scroller.patch

A scene element is the content of Mojo's scene scroller, and the scroller is given the card's
height; the scene itself is left at whatever its own content comes to.

On a device that is enough, because the scroller is `overflow: -webkit-palm-overflow` -
webOS's own scrolling model, which has no equivalent here - and the scene fills it. Chromium
doesn't know that value, so `Mojo.Widget.Scroller` takes its own fallback
(`scrollContainer.style.overflow = "hidden"`) and a scene whose content is short collapses to
nothing. Every `height: 100%` child of a scene then collapses with it: drPodder's splash
paints its background with a `position: absolute; height: 100%` div inside the scene, so it
came out as a grey card with the logo adrift in it where the reference device shows a
full-bleed gradient (codepoet's screenshot, 2026-09-22).

`min-height: 100%` rather than `height`, so a scene taller than the card still scrolls, and it
only bites where the scroller has a definite height - which is exactly the case the fallback
broke. A scene that isn't in a scroller (webOS IAmA reddit's is not) is untouched.

File: `submissions/506/stylesheets/global-base.css`, which on the device is a symlink to
`mojocommon/stylesheets/global-base.css`; the patch is applied through the link
(`patch --follow-symlinks`), so it is mojocommon's file that changes, as it would on a device.

SDK: applies as it is (`update-frameworks.sh` applies it to the SDK's copy of the stylesheet).

### 0004-whole-pixel-dimensions.patch

`Mojo.View.getDimensions` is `offsetWidth` and `offsetHeight`. The TouchPad's WebKit laid out
in whole pixels, so those were an element's size. Chromium lays out in fractions and rounds
them to the nearest pixel, which can be a fraction *more* than the element has, and Mojo
sizes things with what it measures. A TextField measures its text area at its natural width
beside the row's floated label and fixes it there; in Keyring SD 0.0.6 the room beside USER
was 1201.875 px, the measurement came back 1202, and a 1202 px box no longer fits beside the
label, so the text dropped onto a second line and the row came out double height (codepoet,
on the Pixel Tablet, 2026-10-05). Measured on the reference TouchPad with
`Workbench/probe`'s mojoprobe 0.0.3: the same rows are 52 px with the text beside the label,
and its engine also moves a box that doesn't fit below a float, so the difference is the
rounding alone.

A size that rounded up by less than a pixel now comes back as the whole pixels the element
has (`Math.floor` of its bounding box); anything else is `offsetWidth`/`offsetHeight` as
before, so a transformed element, whose box differs by more than that, is untouched.

Files: `builtins/palmInitFramework506.js` (Mojo 1), `builtins/palmInitFramework2205.js`
(Mojo 2).

SDK: `sdk-patches/0004-whole-pixel-dimensions.patch`, the same change to `javascripts/view.js`,
which is where a desktop page gets `Mojo.View.getDimensions`.

### 0005-dashboard-count-on-one-line.patch

A dashboard's count badge (`.dashboard-newitem`, the number over the icon) broke a two-digit
count between its digits: SimpleChat's dashboard showed "1" in the badge and "8" under the
icon for 18 new messages (codepoet, on the Fold3 and the Pixel Tablet, 2026-11-15).

The badge floats and shrinks to fit its count, and the count's span has `margin: 0 -6px`, so
the badge's content box is exactly the count's width less 12 px (4 px for "18", 16 px wide in
Prelude bold). `global-base.css` gives every div `overflow-wrap: break-word`, which the span
inherits. Chromium fits the text before it adds the span's closing margin, finds it 6 px too
wide, and `break-word` lets it break inside the word. The TouchPad's WebKit kept the count on
one line with the same CSS. Measured on the Fold3's live dashboard: the span was two line
fragments; with `overflow-wrap: normal` it is one, and the badge reads "18" over the icon as on
a device. A single digit never broke (there is nowhere to break it).

The span gets `overflow-wrap: normal`; nothing else in the dashboard changes.

File: `submissions/506/stylesheets/global-notifications.css`. Mojo 2 (submission 205) has the
same rule but is served unpatched; no Mojo 2 app with a count badge has been seen.

SDK: applies as it is (`update-frameworks.sh` applies it to the SDK's copy of the stylesheet).

### 0006-menu-stops-listening.patch

A closed scene's menu stops listening for its card. A scene with a command menu hides that
menu when its card loses focus and shows it again when the card gets it back: the menu
assistant listens on the document for `Mojo.Event.stageActivate` and `stageDeactivate`. Its
`cleanup` stopped listening for `Mojo.Event.activate` and `deactivate` instead, events it never
listened for, so every scene that had closed went on hearing its card come and go. On the next
activation it showed its command menu again on a scene whose scroller was gone, and threw
"Cannot read properties of undefined (reading 'style')" from `Scroller.handleEdgeVisibility`.
Seen in drPodder: its episode scene (player controls) closed, then the card came back to the
front (Pixel Tablet, 2026-12-09). Harmless to the scene on screen - each listener runs on its
own - but the closed scenes stayed reachable, and the error was logged each time.

The same wrong names are in the TouchPad's builtins and in the SDK's desktop
`widget_menu.js`, so a TouchPad threw the same error unnoticed. `cleanup` now names the events
it listened for. Nothing on screen changes.

File: `builtins/palmInitFramework506.js`.

SDK: desktop form in `sdk-patches/0006-menu-stops-listening.patch` (`javascripts/widget_menu.js`).
