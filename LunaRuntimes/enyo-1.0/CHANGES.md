# Lunacy's changes to Enyo 1.0

Base: Enyo as it is on the reference TouchPad (webOS CE 3.1.0),
`/usr/palm/frameworks/enyo/0.10`, copied off the device into `Workbench/vendor/touchpad/enyo-0.10`.
Enyo is Apache 2.0 ([enyojs/enyo-1.0](https://github.com/enyojs/enyo-1.0)); the libraries and
localized resources HP shipped only on the device are Palm/HP's, shipped as abandonware.

**Rebased 2026-10-05.** Until then the base was the GitHub release (`submissions/128.2`), which
this file called the build HP shipped. It isn't: its built `enyo-build.js` differs from the
device's in about a hundred files' worth of code (clipboard paste and the `webosEvent` setup among
them), it lacks the device's `resources/` and some of its libraries, and its `BasicWebView` has
none of the device's call logging. The TouchPad's built file is byte-identical to the one in HP's
3.0.5 SDK. Every app in Lunacy now runs the framework code the TouchPad runs, plus the patches
below; webos-sdk-redux 0.4 ships the same tree, built from this series, for desktop previews.

Lunacy serves this framework at `/usr/palm/frameworks/enyo/…`, where apps load it from the OS,
so a fix here reaches every app built on it - which is the point (rule 1 in
[CLAUDE.md](../../CLAUDE.md)). The fork is **stock Enyo plus the patches in `patches/`**:
`fetch-assets.sh` copies the device's tree and applies them in order (with no fuzz), and fails
if one doesn't apply. That keeps every change to the framework readable as a diff against what
the device had, which is what rule 4 asks for.

Enyo is served from `framework/build/enyo-build.js` (its non-debug path), so a change has to
be made in the built file as well as in `framework/source/`. Each patch does both.

**Adding one:** edit `AndroidLuna/local-assets/fw/enyo/1.0/`, then

```sh
cd AndroidLuna
tools/make-enyo-patch.sh 000N-name framework/source/<file> framework/build/enyo-build.js
```

and add an entry below. Then update the SDK, which ships the same Enyo for desktop previews:
run [webos-sdk-redux](https://github.com/webOSArchive/webos-sdk-redux)'s
`update-frameworks.sh` (it applies this series to the TouchPad's tree) and commit the result
there. Every patch here goes into the SDK too (codepoet, 2026-10-05).

It runs the other way as well. There is one modernized SDK for every project, and none keeps a
splinter of it: a fix another project makes to the frameworks is one every project takes,
Lunacy included (codepoet, 2026-12-10). Such a fix reaches Lunacy as a patch in the SDK's
`lunacy-pending/<runtime>/`, named as it will be here; `fetch-assets.sh` ends by listing any
that Lunacy doesn't carry yet, from the SDK checkout beside this one (or `LUNACY_SDK`). Take
one by copying it into this series with an entry below, after the usual rule 0 check against
the TouchPad, then run `update-frameworks.sh`, which reports the pending copy as now redundant.

A patch in a series has to be a diff against the tree with the
*earlier* patches applied, not against stock, or applying them in order fails; the script
builds that base itself so it can't be got wrong by hand.

**Both copies.** An app loads either the built file or the source tree - the Enyo Sampler
takes `framework/build/enyo-build.js`, Glimpse takes `framework/source/` - so a change has to
be in both or it will work in some apps and not others. The built file is minified, so its
half of a patch is written as a readable override appended to the end rather than as a
minified diff.

## Patches

### 0001-screen-orientation-changed.patch

`Mojo.screenOrientationChanged` raises Enyo's own orientation change.

Enyo watches `window.resize` to decide the window has rotated, and leaves the host's
`Mojo.screenOrientationChanged` an empty stub - its own note says why: the callback wasn't
made on one of Palm's devices, and the stub exists only so sysmgr doesn't error on the ones
where it is. Turning a tablet end for end changes the orientation while the window keeps its
size, so no resize is fired and an app never hears about it.

Lunacy's shell does make that call, so the stub now feeds `enyo.sendOrientationChange()`, the
same function the resize path uses. It only dispatches `windowRotated` when the orientation
really changed, so the two paths can't double up.

Files: `framework/source/compatibility/webosGesture.js`,
`framework/build/enyo-build.js`.

### 0002-webview-over-iframe.patch

`enyo.WebView` shows web pages, over an iframe.

On webOS this control was the BrowserAdapter: an NPAPI plugin (`<object
type="application/x-palm-browser">`) talking to browserserver, another process. Lunacy has no
such plugin, so the control rendered an object that answered nothing, and an app calling it
got a TypeError - that is what put the "DIAG ERROR" overlay on USA Today (see fix-log.md).

Everything above the plugin is Enyo's own code and still runs; only the bottom layer changes.
The node is an iframe, `adapterReady` is "the node exists", connecting completes at once, and
`_callBrowserAdapter` - the single point every command goes through - maps the plugin's calls
onto what an iframe can do: `openURL`, `reloadPage`, `stopLoad`, `goBack`, `goForward`,
`setHTML`. The load event gives `onLoadStarted`, `onLoadComplete` and `onPageTitleChanged`.

What an iframe can't do is logged once per call, so an app's use of it shows up rather than
vanishing: the filesystem calls (`saveViewToFile`, `resizeImage`, `generateIconFromFile`), the
plugin's own dialogs, printing and find-in-page. A page on another origin keeps its window to
itself, so history and title only work for pages Lunacy serves.

Two things to know if you change this:
- `urlTitleChanged` is the callback for a page's title; there is no `pageTitleChanged` on this
  kind, and calling one silently stopped the load ever reaching the app.
- The load listener is bound when a page is first opened, not in `rendered()`: something in
  the kind machinery replaces `rendered` after the override runs.

The device's `BasicWebView` logs every call it makes to the plugin (`setHTML` without its
arguments, for privacy, as Palm's comment says), so its `palm-log` shows them. The replacement
`_callBrowserAdapter` keeps that logging, in the source and in the built file's override.

Files: `framework/source/palm/controls/BasicWebView.js`, `framework/build/enyo-build.js`.

### 0003-flex-share-flex-basis.patch

A flexed child's share of a horizontal box is said with `flex-basis: 0` instead of `width: 0`
on engines where the two differ.

`FlexLayout` makes a flexed child "exactly its share of the leftover space" by giving it
`width: 0px` next to its `-webkit-box-flex`. The WebKit of 2011 skipped a fixed width of 0
when working out how wide a box's content wanted to be (`RenderBlock` only used a fixed width
above 0 for its preferred width), so a box sized to its content still came out as wide as
its children's content, then split evenly. Newer Chromium counts the 0, so the same box comes
out only as wide as its children's borders. Palm's Clock draws its clock/alarm switch with a
`RadioGroup` between two `Spacer`s in a `Toolbar`. On WebView 131 the group came out 63 px
wide and its two icons spilled out of 32 px buttons.

`enyo.FlexLayout.zeroWidthCounts()` checks the engine once, on a hidden box: does a 0 width
count, and does `flex-basis` share a fixed box out evenly? Only when both are true is the
width said with `flex-basis`, which gives the same even split in a fixed box and counts the
content in a box sized to it. Everywhere else, including the older engines this was written
for, Enyo's `width: 0px` stays as it was. Heights are left alone: the old engine worked out a
box's content height by laying it out, and a 0 height stayed 0 there too.

Files: `framework/source/base/layout/FlexLayout.js`, `framework/build/enyo-build.js`.

### 0004-flex-share-content-sized.patch

A box sized to its content keeps its flexed children at their natural widths on an engine
that takes `flex-basis` literally inside a `-webkit-box`.

Patch 0003 says a child's share with `flex-basis: 0` on engines that count a 0 width. Chromium
37 to 131 laid `-webkit-box` out with the old flexible-box code, which never read `flex-basis`,
so in a box sized to its content each child kept its natural width and the box grew to fit
them, as it did on the TouchPad. WebView 149 builds `-webkit-box` on flexbox and honours the
basis: the same box is split evenly, and the widest child's caption is cut off. App Catalog's
category lists sort with a `RadioGroup` of three buttons centred in a `VFlexBox`; on the Pixel
Tablet "Recommended" lost its last letters.

`enyo.FlexLayout.basisSplitsContent()` checks the engine once, on a hidden box: two children
with `flex-basis: 0` and very different text that come out the same width. On such an engine,
and only for a container Enyo can see is sized to its content (`enyo.FlexLayout.contentSized`:
no width of its own, not flexed, and a child of a horizontal box or of a vertical box that
doesn't stretch its children), the share is not said at all, and the children take their
natural widths. A container with a definite width keeps the even split every engine agrees
on; and the engines patch 0003 was written for answer no and are unchanged.

Measured on 2026-10-01: the three buttons are 142, 110 and 109 px on the reference TouchPad
and 144, 110 and 110 on the Pixel Tablet with this patch, against 121, 121 and 121 without it.
On the Nexus 7's WebView 39 both probes answer no, Enyo's own `width: 0px` stays, and the
buttons measure the same 144, 110 and 110.
`flow()` now notes the container it lays out, which `flowExtent()` reads.

Files: `framework/source/base/layout/FlexLayout.js`, `framework/build/enyo-build.js`.

### 0005-webview-native.patch

In a Lunacy card, `enyo.WebView` shows pages in a native Android WebView rather than an iframe.

Patch 0002's iframe can't show a page that refuses to be framed (most large sites send
`X-Frame-Options` or a `frame-ancestors` policy), and can't see into a page on another origin,
so it had no title, history or load progress. That was enough for an app showing its own
pages, not for a browser: Palm's Web app is `enyo.WebView` and little else.

The override is the same text appended to both copies, and it only takes over where the card
offers `LunacyNative.webViewCreate`; elsewhere (a desktop browser) 0002's iframe stays.

- **The node** is an empty `div`. Connecting makes a native view ([BrowserViews.kt](../../AndroidLuna/src/main/java/org/webosarchive/lunacy/card/BrowserViews.kt)),
  a child of the card's own WebView, so it moves, scales and clips with the card in card view.
- **Its place.** The box's rectangle, the page's width (from which the card's scale follows),
  whether it is shown and whether a popup is over it, sent when any of them changes; they are
  looked at five times a second, since a pane sliding or the keyboard moves the box without an
  event.
- **The plugin's calls** (`_callBrowserAdapter`) go across by name with their arguments as
  JSON; a function argument (`saveImageAtPoint`'s callback) waits on the page under a token.
- **The plugin's callbacks** come back by name onto the BasicWebView (`window.__lunacyWebView`):
  `loadStarted`, `loadProgressChanged`, `loadStopped`, `documentLoadFinished`,
  `urlTitleChanged` (with back and forward), `mainDocumentLoadFailed` (with webOS's error codes
  where the app knows them), `dialogSSLConfirm`,
  `dialogUserPassword`, `mimeNotSupported`, `urlRedirected`, `createPage`, and `eventFired`
  with a `mousehold` on a link or image, which is how the app's context menu opens. A page's
  alert, confirm and prompt don't come this way, though the callbacks remain: the page that
  would draw them is stopped while the page that asked waits (`PageDialog.kt`).
- **Popups.** The plugin drew into the page, so Enyo's popups came out over the web content.
  The native view is over the whole page. While an `enyo.BasicPopup` is open, or is still on
  screen over the box (a toaster sliding away), the view is *covered*: Android draws it into a
  picture, the page shows the picture as the box's background, and the view steps aside once
  the picture is up; it comes back when the popup has gone. `BasicPopup.prepareOpen` and
  `close` are wrapped so that this happens at once rather than at the next look.
- **What the page draws over the box.** Anything else the page puts over the web content - the
  Web app's load progress under its action bar, Lunacy's copy and paste popup over its address
  field - was seen over it on the device and hidden under the native view here. Its place now
  carries *holes*: the parts of positioned elements outside the box (and not holding it) that
  are seen and paint something (a background, an image, a border, text), found again when the
  document changes. The native view is drawn without them, so the card shows there, and a touch
  that starts in one is the card's. Added 2026-10-09 (codepoet: the progress bar was missing,
  and the popup was almost all under the view); checked on the Nexus 5 (WebView 44), Galaxy Tab
  A7 Lite and Pixel Tablet (153).

`destroy` is replaced rather than wrapped: the original sets a property on `this.node`, which
throws when the control is destroyed before it was ever rendered.

Its `_callBrowserAdapter` logs each call first, as the device's does (see 0002).

Files: `framework/source/palm/controls/BasicWebView.js`, `framework/build/enyo-build.js`.

The native view also does what the plugin did for a page set with `setHTML`, which Email's
message view relies on (BrowserViews.kt): an `<object type="application/x-palm-email">` in the
HTML is drawn as the message it names in the file cache; `setHeaderHeight` keeps that much room
at the top of the document and clips the view away over it, so the app's own header shows
through and takes touches there; and `scrolledTo` is sent as the view scrolls, which the app
follows with its header. That is Android's side; this patch carries the calls as before.

### 0006-flex-percent-height.patch

A percentage height inside a child Enyo flexes vertically comes out 0 px, as it did on the
TouchPad.

Enyo gives a vertically flexed child `height: 0px` and lets `-webkit-box` stretch it. The
TouchPad's WebKit worked a percentage height inside that child out against the 0 px, before the
box stretched it, and never again: `height: 100%` there was 0 and the content overflowed.
Email's message view is laid out on it: its `WebView` is `height: 100%` inside a flexed pane,
and the header placed after it "floats over the webview" because the WebView takes no room.
Today's Chromium resolves the percentage against the stretched height, so the WebView took the
whole pane and pushed the header out of sight below it.

`enyo.FlexLayout.percentOfFlexed()` checks the engine once, on a hidden box: a child with
`height: 100%` inside a flexed child of a 100 px vertical box. Where it comes out taller than
0, `flowExtent` gives a child with a percentage height, inside a child it has flexed
vertically, `height: 0px`, which is what the TouchPad computed - once it is drawn, and only if
it is in the flow. An absolutely placed child takes its percentage from its positioned
container, after layout, on every engine; `enyo.Pane`'s views are absolute by their
`enyo-view` class, which Pane adds after the flex pass, so the position is read from the drawn
box rather than the control's own styles (Email's empty message pane lost its toolbar when it
wasn't). Engines that answer 0 are untouched.

Measured on 2026-10-07 with `Workbench/probe`'s webviewprobe (Email's pane, reduced): on the
reference TouchPad the WebView is 1024 x 0 and its view 1024 x 700 at the pane's top, with the
header at the pane's top; in Lunacy on the Galaxy Tab A7 Lite (Android 14) the WebView was 800 x
1272 and the header at 1312, and with this patch the WebView is 800 x 0, the view 800 x 1272 and
the header at the pane's top.

Files: `framework/source/base/layout/FlexLayout.js`, `framework/build/enyo-build.js`.

### 0007-flex-overlap-paint-order.patch

An item of a flexed box that a later item is pulled back over by a negative margin is painted
over that item, as on the TouchPad.

Email's compose view lays out its "Subject:" label and then the subject `Input`, whose
`margin-left: -74px` takes it under the label, with padding to keep its text clear. The
TouchPad's WebKit painted the items of an old `-webkit-box` as ordinary blocks, every
background first and then every text, so the label's text stayed over the Input's background.
Chromium paints each item whole, like an inline block, in order. The focused Input fills its
box white from its border image (`input-focus.png`), and it covered the label until the field
lost focus.

After a flex layout flows its container, `enyo.FlexLayout.liftOverlapped` looks at the drawn
items. An earlier, statically placed item that an item with a negative leading margin overlaps
gets `position: relative`, which paints it over items in the flow on every engine. It gets no
z-index, so nothing else is reordered. On an engine that paints the old way, the only change is
that the lifted item's own background paints over the later item's too; the label has none.
Checked by codepoet on the Galaxy Tab A7 Lite, 2026-10-07.

Files: `framework/source/base/layout/FlexLayout.js`, `framework/build/enyo-build.js`.

### 0008-checkbox-hidpi-sprite.patch

A check box shows its state on a screen of pixel ratio 1.5 or more.

Onyx's `CheckBox.css` draws the box from a sprite, unchecked at `-1px -1px` and checked at
`-1px -33px`, and swaps in `images-1.5/checkbox.png` at 1.5x. The TouchPad's copy of that image
has its rows the other way up from the 1x one: checked first, then unchecked (and the same for
the pale disabled pair). A TouchPad has a pixel ratio of 1 and never loads it, so it never
showed there. At 1.5x and above every box showed the opposite of its state - on the Pixel
Tablet (ratio 2), Palm's Exhibition app ticked the apps that were off, and its own always-on
Time entry looked unticked. Upstream Enyo
([enyojs/enyo-1.0](https://github.com/enyojs/enyo-1.0)) later shipped the sprite the right way
up; of the 69 images in the TouchPad's `images-1.5`, it is the only one whose pixels differ.

The patch swaps the two positions inside the 1.5 media rule, with `.enyo-checkbox.enyo-checkbox-checked`
so it outranks the 1x rule that follows. The image is the device's, unchanged (the series is
text). Checked on the Pixel Tablet over DevTools, 2026-10-08.

Files: `framework/source/palm/themes/Onyx/css/CheckBox.css`, `framework/build/enyo-build.css`.

### 0009-unreachable-root-window.patch

A window from another origin is one Enyo can't reach, as it was on the TouchPad, rather than
an exception.

`enyo.windows.manager.getRootWindow` takes the opener, `rootWindow` or `top` as the root window
and checks it has `setTimeout`, using its own window instead "if we don't have access to the
real root", and `getWindowName` reads a window's `name` "when the window is cross-domain and we
cannot read the name directly" (Palm's comments). On the TouchPad's WebKit a read from another
origin's window answered `undefined`, so both fell back as written. Chromium throws a
SecurityError. On webOS every page was `file://`, so a cross-app frame was rarely another
origin; on Lunacy each app has its own, and the Accounts app showing Email's account wizard (an
`enyo.CrossAppUI` frame from Email's origin) stopped inside `enyo-build.js` as it loaded: no
`enyo.palmServices`, no Toolbar, a blank wizard. Both reads now count a thrown read as no
access (`_readName` for the name).

The built file's half changes the minified functions in place, unlike the other patches' added
overrides: `getRootWindow` is called while `enyo-build.js` is still loading, before anything
appended to it could run.

Files: `framework/source/palm/system/windows/manager.js`, `framework/build/enyo-build.js`.

### 0010-sliding-pane-single-view.patch

A `SlidingPane` narrower than its `multiViewMinWidth` stacks its views at the card's width, so
the next view slides over the one before, as Enyo means it to.

Under that width `applySingleViewLayout` gives every view the pane's whole width and no flex,
and selecting a view slides it over the others: Enyo's phone layout. It sets each view's `flex`
to 0 but never flows the pane again, so a view flexed in the wide layout kept its
`-webkit-box-flex: 1` beside a sibling already as wide as the box, and was squeezed to nothing.
Writing the flow's styles through wasn't enough on its own: an old `-webkit-box` keeps the width
it last gave a flexed child after the flex is gone, and the view stayed 0 px wide until its box
was rebuilt. Photos & Videos is the case: in portrait on a phone, picking an album slides the
album view over the libraries (HP's own "phonification" call), and the album came out 0 px wide
under the libraries panel with its toolbar showing through.

On an engine that honours `flex-basis` inside a `-webkit-box` (WebView 149 and later), patch
0003 says a flexed child's share as `flex-basis: 0px`, and a flow that stopped flexing the child
left that in place, so the view stayed 0 px wide there too. A flow now clears it from a child it
no longer flexes (`FlexLayout.flowExtent`); only Lunacy ever set it.

Both layouts now end with `_reflowViews`: the pane's flow, each view's styles written to its
node, and each view's box rebuilt (`display: none`, a layout read, the display put back). It
runs only when the layout changes, which is at start and when a turn crosses the width.

Going to the stacked layout, `setFixedWidth(true)` told each view's controls to resize at
once (`SlidingView.applySize`), in the middle of the loop: the view still had the wide
layout's flex and `width: 0px`, so a control measuring itself then came out 0 px wide. Plex
for webOS's grid did, turned from landscape to portrait on a phone, and with no columns its
`VirtualList` filled the screen with empty rows for ever (`VirtualScroller.pushPages`): the
card froze, and on Android 6, where every card shares one renderer, the whole shell with it.
The fixed width is now set without the broadcast, and each view that would have been told is
told (`doResize`, then the resize to its controls) once the layout is whole. Measured on
2026-10-09 on the Nexus 5 (WebView 44): before, the grid measured 0 then 360 px on the turn to
portrait; after, 320 px in landscape and 360 px in portrait, two turns each way, nothing else
told twice that wasn't before.

Measured on 2026-10-08 on the Nexus 5 (WebView 44, a 360 px card): the album view was 0 px wide
at the libraries' left edge, and is now 360 px and slides over them; dragging it right brings
the libraries back. Turned to landscape (640 px) the pane is two views again, 280 and 360 px,
and back in portrait it is stacked. On the Kyocera A101BM (WebView 153, a 384 px card) the
album view was 0 px wide with `flex-basis: 0px` left on it, and with the flow clearing it is
384 px and slides over. No TouchPad card was ever narrower than 540 px, so the
device never drew this layout.

Files: `framework/source/palm/containers/SlidingPane.js`,
`framework/source/base/layout/FlexLayout.js`, `framework/build/enyo-build.js`.

### 0011-webview-holes-paint-order.patch

A positioned element counts as drawn over a native `WebView` (0005's holes) only if it paints
above the view's box, not under it.

0005 leaves the native view out wherever the page draws over its box, so the Web app's load
progress and the copy and paste popup show over the web content as they did over the plugin's.
What it counted as "over" was any positioned element that overlapped the box and wasn't inside
it or holding it, whatever its place in the painting order. Email's message view is a
`SlidingPane` view over the folder and message-list views, all three `position: relative` with
no `z-index`, the message view last; in a stacked layout the two under it lie under its box, so
the native view was cut away where they lay and the list's background showed instead of the
message. On a Galaxy Z Fold3's 320 px cover screen that was all of it (an open message showed
its header and nothing below); opened out to 884 px, the left 320 px of the message.

The check now places each side the way CSS paints it, under the element the two share: the
outermost element with a `z-index` on that side gives its level (it makes a stacking context, so
nothing inside gets out), else 0 if anything on that side is positioned, else below everything
positioned; the higher level is above, and on a tie the later in the document
(`level`, `above` in `BasicWebView`). Transforms and opacity make stacking contexts too and are
taken as level 0, which is where their `z-index: auto` puts them.

Measured on 2026-10-16 on the Galaxy Z Fold3 (Android 15, WebView 155): before, the message's
left 320 px showed the list pane's background, opened out, and folded the message showed no body at all;
after, the whole message shows both ways (codepoet, at the device).

Files: `framework/source/palm/controls/BasicWebView.js`, `framework/build/enyo-build.js`.

### 0012-webview-place-each-frame.patch

A native `WebView` follows its box every frame while the box moves, not five times a second.

0005 looks at where the box is every 200 ms, since layout moves it without telling anyone. On
the TouchPad the plugin drew into the page, so it moved with a sliding pane exactly; here
Email's message jumped along behind its pane in steps (a Galaxy Z Fold3, 2026-10-16). Now a
look that finds the box moved asks for another on the next animation frame, and the frames stop
once one finds it where it was; the 200 ms looks go on underneath. Lunacy's side
(`BrowserViews.place`) shifts the view where it is drawn when only its position changed, and
lays it out again only for a new size, so following a slide costs no layout.

Files: `framework/source/palm/controls/BasicWebView.js`, `framework/build/enyo-build.js`.

### 0013-spinner-hidpi-size.patch

The spinner turns as a ring at a pixel ratio of 1.5 or more, as it does at 1.

Onyx's `Spinner.css` swaps in `images-1.5/spinner.png` and `spinner-large.png` at 1.5x with
`background-size: 32px 384px` and `128px 1536px`, sizes for a strip of twelve frames. The
device's images are single frames, 48 and 192 px square, so the image was stretched to eight
times its height and the 32 px box showed a sliver of it, which `enyo.RotatingImage` turned: a
sweeping hand rather than the spinning ring. A TouchPad has a pixel ratio of 1 and uses
`images/spinner.png`, so it never showed there; every modern Android screen is past 1.5 (seen by
codepoet on the Kyocera A101BM, ratio 2.81, and checked there over DevTools, 2026-11-04). The
patch gives each its own square, 32 and 128 px.

Files: `framework/source/palm/themes/Onyx/css/Spinner.css`, `framework/build/enyo-build.css`.

### 0014-scroller-high-refresh.patch

A scroller coasts after a flick and springs back from an overscroll on a screen faster than
100 Hz, as at 60.

`enyo.ScrollStrategy.animate` runs its physics in fixed 10 ms steps (`frame`), as many as the
time since the last animation frame holds, and ends the animation on any frame where the
position didn't change, taking it as stalled. At 60 Hz every frame holds at least one step. At
120 Hz (the Galaxy Z Fold3) a frame is 8.3 ms, so most hold none, nothing moves, and the
animation ended on the first of them: a flick stopped dead when the finger lifted, and a list
dragged past its end stayed there (seen by codepoet in Palm's file picker, 2026-11-04;
recorded with a touch logger: released 300 px into overscroll, it moved 4 px and stopped). The
patch ends the animation only on a frame that ran a step and stood still. The steps, and so
the motion, are unchanged: the TouchPad's physics at any refresh rate. Checked on the Fold3 at
120 Hz over DevTools: a flick coasts about 320 px over 800 ms, and an overscroll springs back.

Files: `framework/source/base/scroller/ScrollStrategy.js`, `framework/build/enyo-build.js`.

### 0015-webview-events-in-frames.patch

A WebView made in a frame hears its own events. webOS's cross-app UI is a frame: an account
type's sign-in page (`validator.customUI`) runs in one inside the app adding the account, and
the Google and Microsoft pages show the provider's own sign-in page in an `enyo.WebView` there
([oauth.md](../../Docs/oauth.md)). Lunacy's native views (0005) send their events with
`evaluateJavascript`, which reaches only the main frame, where the frame's views aren't known:
the page never heard `urlRedirected`, so the sign-in never finished. On webOS each frame's
`BasicWebView` had its own plugin and heard its own events. The patch has a view made in a frame
tell the main frame it owns it; `bridge.js` hands that view's events on to its frame, as it hands
on a frame's bus replies (the first frame to name a view keeps it). And a frame's views go
when the frame unloads: Accounts takes an account's page away without destroying its controls,
and the provider's page stayed on the card over Account Settings. Checked on the A7 Lite and
the Fold3.

Files: `framework/source/palm/controls/BasicWebView.js`, `framework/build/enyo-build.js`.

### 0016-dashboard-any-width.patch

A dashboard fills its window at any width, and its drag shadow stays out of sight.

Enyo's dashboard (`palm/system/dashboard-window/dashboard.css`) was made for the TouchPad's
320 px dashboard window: the content keeps its natural 330 px, and the shadow and highlight
drawn while the whole dashboard is dragged sit at a fixed `left: 320px`, just past the window's
edge. In Lunacy's phone mode a dashboard spans the screen (384 CSS px on the Kyocera), so the
shadow showed as a gray block beside every Enyo dashboard, and a thin highlight line with it
(codepoet, 2026-11-07). The swipeable item now flexes to fill the window, and both sit at
`left: 100%`, its right edge, which is where they were on the TouchPad. Nothing changes at
320 px. CSS only, so the source and built copies take the same change.

### 0017-webview-box-no-transform.patch

A native web view's box takes no transform, so what the page draws over it can be touched.

With patch 0005 a `BasicWebView` in a Lunacy card is an empty box with the native view kept
over it, and whatever the page draws over the box is cut out of the native view (patch 0011
decides what counts as over it, by CSS painting order: position and z-index). The box kept
BasicWebView's own `-webkit-transform: translate3d(0,0,0)`, which was there for the plugin. A
transformed element paints, and is hit, above static content that comes after it, so the page's
content over the box showed through the native view but every tap on it went to the empty box.
Email puts a message's header over its body view, and the header's meeting invite block is
static: Accept, Maybe and Decline did nothing (codepoet, 2026-11-14, on the Pixel Tablet; the
sender and To rows worked, being `position: relative` with a z-index). Seen over DevTools: the
button's centre hit the box; without the transform it hit the button, and Email's handler ran.
The box is empty, so it draws nothing either way; outside a Lunacy card (the iframe of patch
0002) the transform stays.

Files: `framework/source/palm/controls/BasicWebView.js`, `framework/build/enyo-build.js`.

### 0018-password-input-reveal.patch

`enyo.PasswordInput` can show what was typed: LuneOS's opt-in Show/Hide control,
[webOS-ports/enyo-1.0@4efd9b9](https://github.com/webOS-ports/enyo-1.0/commit/4efd9b9332a7cd00319b23ddf5adbc427d07c417)
(2026-12-03), made into a patch in this series on the SDK side
([webos-sdk-redux](https://github.com/webOSArchive/webos-sdk-redux)'s `lunacy-pending`).

`{kind: "PasswordInput", revealable: true}` puts a "Show" label at the right end of the field
(the theme's `.enyo-label`). A tap switches the `<input>` between `password` and `text` on the
node, without re-rendering, so the focus, text and caret stay. The field re-masks when its
value is set to `""`, when it is hidden and when `revealable` is switched off; a disabled field
can be masked but not revealed. A PasswordInput now holds autocorrect, spell checking and word
completion off, and capitals lowercase, whatever the app asks for, and sets
`autocomplete="off"` while revealed. Off by default; an older Enyo ignores the property.

The libraries' sign-in fields turn it on, as LuneOS did: `lib/wifi/wifi.js`,
`lib/accounts/source/credentials.js`, `lib/authlib/source/SetPasswordDialog.js` and
`lib/captiveportal/CaptivePortalControl.js`. That is a visible difference from the TouchPad,
taken on codepoet's decision (2026-12-04): Lunacy leads here, and a future webOS release takes
the change ([luna-deltas.md](../../Docs/luna-deltas.md) B25). Lunacy serves webOS CE's accounts
library, copied over this tree after the series, so the `credentials.js` hunk reaches only the
SDK; Lunacy's own copy gets the same line from
[enyo-accounts 0002](../enyo-accounts/CHANGES.md). No account template Lunacy bundles reaches
that view (each brings its own UI through `validator.customUI`); a catalog connector without one
does.

"Show" and "Hide" are added to the framework's string tables (de, es, fr, it), which LuneOS's
commit lacked. Only in `source/resources`: on the device `build/resources` is a symlink to it.
The SDK's first form of the patch also patched `build/resources`, which applied in the SDK's
dereferenced copy and failed here (the second hunk found the file already patched). The built
file's half replaces the old kind in place rather than appending an override, as the SDK made it.

Checked: [checks/0018-check.html](checks/0018-check.html) (29 checks, from the build and from
`source/` with `?debug=1`) passes in headless Chromium against this tree. On the Pixel Tablet
(Android 17, WebView 157, Gboard), 2026-12-04, with a revealable field rendered in the Accounts
card: Show and Hide with the keyboard up keep the keyboard, focus, text and caret. Masked,
Gboard is given `inputType` `0xe1` (`TYPE_TEXT_VARIATION_WEB_PASSWORD`); revealed, `0x91`
(`TYPE_TEXT_VARIATION_VISIBLE_PASSWORD`, Chromium remembering the field was a password), so
Gboard shows no suggestions there. A made-up word typed revealed was not offered when its first
letters were typed in a plain field, which did get ordinary suggestions (`0x20c0a1`).
LunaKeyboard assists neither variation (`KeyboardService.assisted`). Not yet measured: what
Chromium 37 (Android 5) reports for the revealed field. The label's hit area is its text plus
8 px on the left, 52 x 18 CSS px.

Files: `framework/source/palm/controls/input/PasswordInput.js`,
`framework/source/palm/themes/Onyx/css/PasswordInput.css` (new),
`framework/source/palm/themes/Onyx/depends.js`, `framework/source/resources/{de,es,fr,it}.json`,
`framework/build/enyo-build.js`, `framework/build/enyo-build.css`, and the four library files
above.

### 0019-duplicate-taps.patch

One tap is one tap again in a desktop or mobile browser. From Papyrus (the webOS Archive ePub
reader), made into a patch on the SDK side
([webos-sdk-redux](https://github.com/webOSArchive/webos-sdk-redux)'s `lunacy-pending`).

Off a webOS device Enyo turns touches into mouse events itself
(`compatibility/webkitGesture.js`), listening with `document.ontouchstart`. Current engines
(Chrome 56, iOS Safari 15.4) make that listener passive, so its `preventDefault()` no longer
stops the browser's own mousedown, mouseup and click after the tap, and Enyo got every tap
twice: a popup opened and closed at once, a ToggleButton flipped on and straight back off. The
patch stamps the time once a synthesized tap's mouseup and click have been handled (so a
handler that takes a while does not use up the window; in a `finally`, so one that throws
still stamps), and drops a trusted mousedown, mouseup or click within 500 ms of it, as the
dispatcher's first feature. The clock is `performance.now()` where there is one. dblclick is
let through: nothing synthesizes one, and SizeableImage (ImageView) zooms on the browser's.
A mouse never synthesizes a tap, so mouse clicks are untouched.

Nothing changes in Lunacy: `window.PalmSystem` is set, and this code runs only without it. It
is in the series so that Lunacy's Enyo and the SDK's stay one framework (above). Checked in the
SDK, in headless Chrome with real touch input through the DevTools protocol (three taps on a
ToggleButton: six changes before, three after; a Menu opened from a Button stays open), and in
Node against the filter with a 900 ms click handler: the browser's mousedown, mouseup and click
are dropped, its dblclick and a later mouse click are not.

Files: `framework/source/compatibility/webkitGesture.js`, `framework/build/enyo-build.js`.

### 0020-border-image-needs-style.patch

Border images draw in a current engine without Lunacy's help: `AppServer.borderImageNeedsStyle`,
made once in the framework's files. From Papyrus, by way of the SDK's `lunacy-pending`.

2011 WebKit drew `-webkit-border-image` whatever the `border-style`; a current engine computes
the border width to 0 when the style is `none`, so Onyx's buttons, toggles, radio groups, row
groups and popups came out as flat boxes in a plain browser. Every rule that sets
`-webkit-border-image` to an image also gets `border-style: solid; border-color: transparent`:
559 rules in 77 stylesheets (`build/`, `source/` and `lib/`), made by script with
`borderImageNeedsStyle`'s own two regular expressions.

Nothing changes in Lunacy, which still rewrites every stylesheet it serves the same way: a
framework rule now carries the two declarations twice, with the same values, and an app's own
stylesheets still depend on the rewrite. Checked in the SDK: in Chrome a page drawn from the
patched files matches one drawn through Lunacy's rewrite pixel for pixel. The stylesheets are
the TouchPad's apart from these declarations, so rule 0 is unaffected.

Files: `framework/build/enyo-build.css`, the Onyx and Heritage theme stylesheets under
`framework/source/palm/themes/` and `framework/build/palm/themes/`, both copies of
`palm/system/dashboard-window/dashboard.css`, and `lib/authlib/styles.css`,
`lib/authlib/dialpadwidget/dialpad.css`, `lib/contactsui/css/contactsui.css`,
`lib/telephony/dialpad/dialpad.css`.

## Added

Nothing, since the rebase. `lib/networkproxy` (HP's network-proxy settings library, which the
Wi-Fi library loads, and without which the webOS Community Account Manager's app stopped while
starting) used to be copied in from the TouchPad beside the GitHub release; it is part of the
device's tree, and so are the device's newer `accounts`, `authlib` and `addressing` libraries and
their localized `resources/`, which the earlier base lacked.
