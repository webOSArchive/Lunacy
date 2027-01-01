// Lunacy bridge: PalmSystem, PalmServiceBridge, palmGetResource. ES5 only: must run on Chromium 37.
(function () {
	var N = window.LunacyNative;
	if (!N) { return; }
	var pending = {};

	// Frames. On webOS every frame of a window had its own PalmServiceBridge binding, and
	// webOS's own cross-app UI is a frame: enyo.CrossAppUI loads the system's FilePicker in
	// an iframe. Here a reply comes back through evaluateJavascript, which only ever runs in
	// the main frame, so each same-origin frame registers itself with the main frame and
	// replies are handed on to whichever frame is waiting for that token. Tokens come from
	// one counter shared by the frames, so they can't be confused.
	// A frame from another origin can't reach the main frame's objects, and webOS's cross-app UI
	// is often one here: the Accounts app shows Email's account wizard, from Email's origin. On
	// webOS every frame of a card made its calls as the card's app (which is why Accounts asks
	// for the mail services' permissions), and so do they here. Such a frame numbers its calls
	// from a range of its own, which the main frame hands out from a counter (so no two frames
	// share one) in answer to the frame's hello; the main frame posts each reply in it to that
	// frame alone, and a frame that goes gives its range back. Calls made before the range
	// arrives wait for it. See the ratchet item on frames in docs/architecture.md.
	var shared = (function () {
		try {
			var t = window.top;
			if (!t.__lunacyFrames) { t.__lunacyFrames = []; }
			t.__lunacyFrames.push(window);
			return t;
		} catch (e) { return null; }
	})();
	var RANGE = 1000000, RANGES = 2000;   /* the highest token stays under 2^31 */
	var ownBase = 0;
	var waiting = [];   /* bridges whose call waits for this frame's range */
	if (!shared) {
		// Strings, as Enyo's own messages are: its handlers read every message with indexOf.
		try { window.top.postMessage("lunacyFrameHello", "*"); } catch (e) {}
		window.addEventListener("message", function (e) {
			if (typeof e.data !== "string" || e.source !== window.top) { return; }
			var b = /^lunacyFrameBase=(\d+)$/.exec(e.data);
			if (b) {
				if (ownBase) { return; }
				ownBase = Number(b[1]);
				window.__lunacyToken = ownBase;
				var w = waiting; waiting = [];
				for (var i = 0; i < w.length; i++) { if (w[i].waitingCall) { var c = w[i].waitingCall; w[i].waitingCall = null; w[i].call(c[0], c[1]); } }
				return;
			}
			if (!/^lunacyReply=/.test(e.data)) { return; }
			var d; try { d = JSON.parse(e.data.slice(12)); } catch (x) { return; }
			if (ownBase && d.token >= ownBase && d.token < ownBase + RANGE) { Bridge.__replyLocal(d.token, d.json); }
		});
		window.addEventListener("pagehide", function () {
			if (ownBase) { try { window.top.postMessage("lunacyFrameGone=" + ownBase, "*"); } catch (e) {} }
		});
	}
	// The main frame: which cross-origin frame owns which range of tokens, handed out in turn.
	var foreign = {}, nextRange = 0;
	if (window.top === window) {
		window.addEventListener("message", function (e) {
			if (typeof e.data !== "string" || !e.source) { return; }
			if (e.data === "lunacyFrameHello") {
				var base = 0;
				for (var n = 0; n < RANGES && !base; n++) {
					var b = RANGE * (1 + nextRange);
					nextRange = (nextRange + 1) % RANGES;
					if (!foreign[b]) { base = b; }
				}
				if (!base) { return; }
				foreign[base] = e.source;
				try { e.source.postMessage("lunacyFrameBase=" + base, "*"); } catch (x) {}
				return;
			}
			var gone = /^lunacyFrameGone=(\d+)$/.exec(e.data);
			if (gone && foreign[Number(gone[1])] === e.source) { delete foreign[Number(gone[1])]; }
			// A frame made a native browser view (Enyo patch 0015): its events go to that frame.
			// The first frame to name a view keeps it.
			var owner = /^lunacyWebViewOwner=(\d+)$/.exec(e.data);
			if (owner && !viewOwners[owner[1]]) { viewOwners[owner[1]] = e.source; }
		});
	}

	// Native browser views' events (BrowserViews.send). Native can only reach the main frame;
	// a view made in a frame - webOS's cross-app UI, where an account's sign-in page shows the
	// provider's page in a WebView - hears its events through it, as the frame's bus replies do.
	var viewOwners = {};
	window.__lunacyWebViewEvent = function (id, method, args) {
		var f = viewOwners[id];
		if (f && f !== window) {
			try { f.postMessage("lunacyWebView=" + JSON.stringify([id, method, args]), "*"); } catch (e) {}
			return;
		}
		if (window.__lunacyWebView) { window.__lunacyWebView(id, method, args); }
	};
	if (window.top !== window) {
		window.addEventListener("message", function (e) {
			if (typeof e.data !== "string" || e.source !== window.top || e.data.indexOf("lunacyWebView=") !== 0) { return; }
			var d; try { d = JSON.parse(e.data.slice(14)); } catch (x) { return; }
			if (window.__lunacyWebView) { window.__lunacyWebView(d[0], d[1], d[2]); }
		});
	}
	function nextToken() {
		var holder = shared || window;
		holder.__lunacyToken = (holder.__lunacyToken || 0) + 1;
		return holder.__lunacyToken;
	}
	function frames() {
		try { return (shared && shared.__lunacyFrames) || [window]; } catch (e) { return [window]; }
	}

	// One call at a time per bridge. A call with "subscribe": true keeps answering until
	// cancel() (or the page goes away); calling again ends the earlier call.
	function Bridge() { this.token = 0; }
	Bridge.prototype.call = function (url, params) {
		this.cancel();
		// A cross-origin frame's first calls wait for the range the main frame gives it.
		if (!shared && !ownBase) { this.waitingCall = [url, params]; waiting.push(this); return; }
		var t = nextToken();
		this.token = t;
		pending[t] = this;
		// Open calls (subscriptions, db8 watches) by the bus's own rule (Bus.staysOpen).
		this.subscribed = N.call(t, String(url), String(params)) === true;
	};
	Bridge.prototype.cancel = function () {
		this.waitingCall = null;
		if (this.token && pending[this.token]) {
			delete pending[this.token];
			if (this.subscribed) { N.cancel(this.token); }
		}
	};
	//* The frame this reply belongs to, if it is this one.
	Bridge.__replyLocal = function (t, json) {
		var b = pending[t];
		if (!b) { return false; }
		if (!b.subscribed) { delete pending[t]; }
		if (b.onservicecallback) { b.onservicecallback(json); }
		return true;
	};
	//* Native calls this in the main frame; the waiting frame may be a child of it.
	Bridge.__reply = function (t, json) {
		if (Bridge.__replyLocal(t, json)) { return; }
		var all = frames();
		for (var i = 0; i < all.length; i++) {
			try {
				var f = all[i];
				if (f !== window && f.PalmServiceBridge && f.PalmServiceBridge.__replyLocal(t, json)) { return; }
			} catch (e) {}
		}
		var base = Math.floor(t / RANGE) * RANGE, target = foreign[base];
		if (target) { try { target.postMessage("lunacyReply=" + JSON.stringify({ token: t, json: json }), "*"); } catch (e) {} }
	};
	window.PalmServiceBridge = Bridge;

	var launchParams = "";
	// Launch parameters arrive in the query string; webOS reports "" when there are none.
	var lp = location.search.match(/[?&]launchParams=([^&]*)/);
	if (lp) { try { launchParams = JSON.stringify(JSON.parse(decodeURIComponent(lp[1]))); } catch (e) {} }

	// The locale fields and the clock format follow the device's own settings, as webOS's did.
	var locale = { locale: "en_us", localeRegion: "us", phoneRegion: "us", timeFormat: "HH12" };
	try { if (N.localeInfo) { locale = JSON.parse(N.localeInfo()); } } catch (e) {}

	var palmSystem = {
		deviceInfo: N.deviceInfo(),
		launchParams: launchParams,
		// "<appid> <pid>", as a device reports it.
		identifier: location.hostname.replace(/\.media\.cryptofs\.apps$/, "") + " " + (N.processId ? N.processId() : 1000),
		version: "Webkit4/V8; device",  // as the TouchPad reports it: not the webOS version
		locale: locale.locale,
		localeRegion: locale.localeRegion,
		phoneRegion: locale.phoneRegion,
		timeFormat: locale.timeFormat,
		// The screen's orientation, kept current by the shell as LunaSysMgr did; Enyo reads it
		// when the page's resize event arrives. "up", "down", "left" or "right".
		screenOrientation: N.screenOrientation ? N.screenOrientation() : "up",
		// The shell sets this as cards gain and lose focus; a device always has it.
		isActivated: false,
		isMinimal: false,
		stageReady: function () { N.stageReady(); },
		// Mojo's StageController.setWindowOrientation assigns to the property, so the two are
		// the same thing; see the windowOrientation property below for what webOS did with it.
		setWindowOrientation: function (o) { this.windowOrientation = o; },
		// What the app last asked for, which is where "free" belongs. Null until it asks, as
		// LunaSysMgr's m_specifiedWindowOrientation is.
		specifiedWindowOrientation: null,
		// The card grows over the status bar's 28 px and the bar slides away while the card is
		// maximized; the page hears about it through its own resize. A video player and most
		// games ask for it.
		enableFullScreenMode: function (on) { N.fullScreen(Boolean(on)); },
		// webOS's window properties. blockScreenTimeout (a video player holds the screen on
		// while it plays) and statusBarColor (the bar's fill while the card is maximized, taken
		// up at the next maximize, as a device does) are answered. fullScreen is the same as
		// enableFullScreenMode, which is how LunaSysMgr read it back.
		//
		// suppressBannerMessages, suppressGestures and rotationLockMaximized are stored by
		// LunaSysMgr and then read by nothing, in LunaCE and in HP's luna-sysmgr alike: a
		// TouchPad shows the banner, takes the swipe and turns the screen regardless (measured,
		// Docs/luna-deltas.md "D"). So they are accepted and do nothing here either. The rest
		// are hardware the tablet hasn't got, and are logged.
		setWindowProperties: function (p) {
			var props = p || {};
			var ignored = { suppressBannerMessages: true, suppressGestures: true, rotationLockMaximized: true };
			var rest = [];
			for (var k in props) {
				if (!Object.prototype.hasOwnProperty.call(props, k) || ignored[k]) { continue; }
				if (k === "blockScreenTimeout") { N.blockScreenTimeout(Boolean(props[k])); }
				else if (k === "statusBarColor") { N.statusBarColor(Number(props[k]) | 0); }
				else if (k === "fullScreen") { N.fullScreen(Boolean(props[k])); }
				else { rest.push(k); }
			}
			if (rest.length) { N.log("PalmSystem.setWindowProperties " + rest.join(",") + " (not implemented)"); }
		},
		// addBannerMessage(message, launchParamsJson, icon, soundClass, soundFile, duration, doNotSuppress)
		// returns the banner's id at once, as webOS did. The sound plays as the banner shows;
		// doNotSuppress only mattered to suppressBannerMessages, which a TouchPad ignored.
		addBannerMessage: function (msg, params, icon, soundClass, soundFile, duration) {
			return N.addBanner(String(msg), params ? String(params) : "", icon ? absolute(icon) : "",
				soundClass ? String(soundClass) : "", soundFile ? String(soundFile) : "", Number(duration) || 0);
		},
		removeBannerMessage: function (id) { N.removeBanner(Number(id)); },
		clearBannerMessages: function () { N.clearBanners(); },
		// playSoundNotification(soundClass, soundFile, duration, wakeupScreen): a sound with no banner.
		playSoundNotification: function (soundClass, soundFile, duration) {
			if (typeof soundClass !== "string") { return; }
			N.playSound(soundClass, soundFile ? String(soundFile) : "", Number(duration) || 0);
		},
		keepAlive: function () {},
		shutdown: function () {},
		receivePageUpDownInLandscape: function () {},
		show: function () {},
		hide: function () {},
		markFirstUseDone: function () {},
		setAlertSound: function () {},
		enableDockMode: function () {},
		// Enyo and Mojo focus a field with these: on webOS the host put a real mousedown and
		// mouseup into the page at the point, and the field took focus from them. The events
		// matter as well as the focus. Enyo marks itself "focusing" before the call and only
		// clears it on the mouseup that follows (enyo.gesture.mouseup); without one the next
		// tap the user made was swallowed instead, and a tap away from a field did nothing.
		// Mojo makes the call with its own mouse handling switched off, so the events go out
		// now, inside the call, as they did there.
		useSimulatedMouseClicks: function () {},
		simulateMouseClick: function (x, y, down) {
			var el = document.elementFromPoint(x, y);
			if (!el) { return; }
			var e = document.createEvent("MouseEvents");
			e.initMouseEvent(down ? "mousedown" : "mouseup", true, true, window, 1, x, y, x, y,
				false, false, false, false, 0, null);
			el.dispatchEvent(e);
			if (!down && el.focus) { el.focus(); }
		}
	};
	// On a device PalmSystem is a host object, and none of its members enumerate: a page that
	// walks it with for..in sees nothing (measured, docs/spike-1.md). Same here, so an app that
	// copies or inspects it behaves as it did on a TouchPad. Everything stays writable, because
	// the shell sets isActivated and launchParams from outside.
	function publish(obj) {
		var host = {};
		for (var k in obj) {
			if (Object.prototype.hasOwnProperty.call(obj, k)) {
				try {
					Object.defineProperty(host, k, { value: obj[k], writable: true, configurable: true, enumerable: false });
				} catch (e) { host[k] = obj[k]; }
			}
		}
		return host;
	}
	function define(obj, name, value) {
		try {
			Object.defineProperty(obj, name, { value: value, writable: true, configurable: true, enumerable: false });
		} catch (e) { obj[name] = value; }
	}
	window.PalmSystem = publish(palmSystem);

	// PalmSystem.windowOrientation reads and writes two different things, and webOS meant it to.
	//
	// Reading it gives the *window's* own orientation - the screen's, turned by where the home
	// button is (LunaSysMgr's mapScreenOrientationToWindowOrientation; the shell does the
	// turning, from the device profile). Writing it does not set that: it records what the app
	// is *asking* for and applies it as a policy, "free" meaning "let the card rotate with the
	// screen". LunaSysMgr keeps the request in m_specifiedWindowOrientation, which is a
	// separate property, and the getter never returns it. Both getters answer one of "up",
	// "down", "left" and "right", and never "free".
	//
	// Lunacy used to store the write and hand it back on the read, which meant every app that
	// asks to rotate freely - Mojo does it for the app - then read "free" and branched on it.
	// A Mojo app handles rotation by comparing the value with the four names, so it did
	// nothing at all: drPodder's playback slider stayed the width of its own text, huddled in
	// the corner, because the branch that sizes it never ran.
	(function () {
		var PS = window.PalmSystem;
		try {
			Object.defineProperty(PS, "windowOrientation", {
				configurable: true, enumerable: false,
				get: function () {
					try { return N.windowOrientation ? N.windowOrientation() : PS.screenOrientation; }
					catch (e) { return PS.screenOrientation; }
				},
				// "free" (the default, and what Mojo asks for) lets the card follow the screen; any
				// other value fixes it there while the card is maximized. On a TouchPad the whole
				// screen turned to suit the card, status bar and all, and so does Lunacy's.
				set: function (o) {
					PS.specifiedWindowOrientation = String(o);
					if (N.requestOrientation) { N.requestOrientation(String(o)); }
				}
			});
		} catch (e) {}
	})();

	// PalmSystem.activityId: the app's own activity, which WebAppManager created for each app
	// as it started (WebAppBase::createActivity: foreground, named for the app) and which its
	// windows share. -1 until the activity manager has answered, as a device's page reads it.
	// Mojo's service requests (and the contacts UI's copy of them) send it as "$activity", so
	// a service the app calls can adopt the app's activity.
	(function () {
		var PS = window.PalmSystem;
		try {
			Object.defineProperty(PS, "activityId", {
				configurable: true, enumerable: false,
				get: function () {
					try { return N.activityId ? N.activityId() : -1; } catch (e) { return -1; }
				}
			});
		} catch (e) {}
	})();

	// Relaunch, as LunaSysMgr did it: the root window's launchParams become the new
	// parameters, then Mojo.relaunch() runs. True means the app handled it (Enyo's app menu,
	// for one: tapping the title relaunches with {"palm-command":"open-app-menu"}).
	window.__lunacyRelaunch = function (params) {
		PalmSystem.launchParams = params;
		return Boolean(window.Mojo && Mojo.relaunch && Mojo.relaunch());
	};

	// The virtual keyboard. Automatic mode (the default) shows it while a text field has focus;
	// manual mode leaves it to keyboardShow and keyboardHide (Enyo's enyo.keyboard).
	var manualKeyboard = false;
	function editable(el) {
		if (!el || el.nodeType !== 1 || el.readOnly || el.disabled) { return false; }
		if (el.tagName === "TEXTAREA" || el.isContentEditable) { return true; }
		return el.tagName === "INPUT" && !/^(button|checkbox|radio|submit|reset|file|image|range|color|hidden)$/i.test(el.type || "");
	}
	document.addEventListener("focusin", function (e) {
		if (!manualKeyboard && editable(e.target)) { N.keyboard(true); }
	}, true);
	document.addEventListener("focusout", function () {
		setTimeout(function () { if (!manualKeyboard && !editable(document.activeElement)) { N.keyboard(false); } }, 0);
	}, true);
	// A tap on a field that already has focus brings the keyboard back (after Android's back hid it).
	window.__lunacyFieldTapped = function (el) {
		if (!manualKeyboard && editable(el)) { N.keyboard(true); }
	};

	// Synchronous file read. With a "json" hint webOS returned the parsed object.
	function absolute(url) {
		var a = document.createElement("a");
		a.href = url;
		return a.href;
	}

	// Window types. webOS read "attributes={...}" from window.open's features (window: "card",
	// "dashboard", "popupalert"). Android's onCreateWindow never sees the features, so hand
	// them to native just before the window is created.
	var nativeOpen = window.open;
	window.open = function (url, name, features) {
		var m = /attributes=(\{.*\})/.exec(features || "");
		var attrs = {};
		if (m) { try { attrs = JSON.parse(m[1]); } catch (e) {} }
		if (attrs.icon) { attrs.icon = absolute(attrs.icon); }
		var h = /(?:^|[, ])height=(\d+)/.exec(features || "");
		if (h) { attrs.height = Number(h[1]); }
		N.nextWindow(JSON.stringify(attrs));
		return nativeOpen.call(window, url, name, features);
	};

	// A missing or disallowed file gives null, and a path that isn't rooted is refused: on a
	// TouchPad, palmGetResource("appinfo.json") returns null while the same file named from
	// the root reads fine (Workbench/probe, docs/spike-1.md).
	//
	// "Rooted" here means a full URL or a path starting with "/". On a device that path is
	// file:///usr/palm/..., and on Lunacy's origins the same file is /usr/palm/... - Enyo
	// builds one or the other depending on where the page is served from, and both name the
	// file the device would have read. Refusing the second form broke enyo.g11n, which reads
	// its date and number formats that way, so every app lost date formatting.
	window.palmGetResource = function (path, hint) {
		var p = String(path);
		if (!/^[a-z][a-z0-9+.-]*:/i.test(p) && p.charAt(0) !== "/") {
			N.log("palmGetResource needs a rooted path: " + p);
			return null;
		}
		// Ask the card host for the file as it is on disk. On a device this call read the
		// file; no browser was involved, so none of the transforms that belong to loading a
		// *page* apply. Mojo reads every widget template and every scene this way, and a
		// template that arrives with Lunacy's boot scripts in front of it is not the
		// template the framework wrote: Mojo's menu widget looks up an element inside the
		// rendered node, finds the injected <link> instead and throws.
		var x = new XMLHttpRequest();
		x.open("GET", p + (p.indexOf("?") < 0 ? "?" : "&") + "__lunacy_res=1", false);
		try { x.send(null); } catch (e) { N.log("palmGetResource failed " + path); return null; }
		if (x.status !== 200) { N.log("palmGetResource missing " + path); return null; }
		if (hint && /json/.test(hint)) {
			try { return JSON.parse(x.responseText); } catch (e) { N.log("palmGetResource bad json " + path); return null; }
		}
		return x.responseText;
	};
	// Note: no PalmSystem.getResource and no PalmSystem.getIdentifier. Both are undefined on a
	// TouchPad (docs/spike-1.md), and an app that feature-detects one should get the same
	// answer here.
	// enyo.windows.activate: bring this window's card forward.
	define(PalmSystem, "activate", function () { N.activate(); });
	define(PalmSystem, "setManualKeyboardEnabled", function (manual) { manualKeyboard = Boolean(manual); });
	define(PalmSystem, "keyboardShow", function () { N.keyboard(true); });
	define(PalmSystem, "keyboardHide", function () { N.keyboard(false); });
	// false: the keyboard covers the card, which gets Mojo.positiveSpaceChanged instead of a resize.
	define(PalmSystem, "allowResizeOnPositiveSpaceChange", function (resize) { N.keyboardResizes(Boolean(resize)); });

	// webOS's linkifier: the text comes back with web addresses, e-mail addresses and
	// telephone numbers wrapped in anchors, and everything else untouched. Mojo hands every
	// piece of user text through it (Mojo.Format.runTextIndexer), and an app then works on
	// what comes back - SimpleChat reads .length off it - so a no-op returning undefined
	// stops the app dead.
	//
	// Measured on the reference TouchPad (Workbench/probe 0.1.2):
	//   "call 555-1234"            -> 'call <a href="tel:555-1234">555-1234</a>'
	//   "www.example.com"          -> '<a href="http://www.example.com">www.example.com</a>'
	//   "a@b.com"                  -> '<a href="mailto:a@b.com">a@b.com</a>'
	//   "(555) 123-4567"           -> the href keeps the number exactly as written
	//   "2026-09-21", "100-200", "1234", a newline, "<b>bold</b> & 'quoted'" -> unchanged
	// The device's is a single naive pass over the whole string: text already inside an
	// anchor's href gets linkified again there too, and & is not escaped. This does the same
	// in one pass, so it can't re-process what it just inserted either. The telephone shapes
	// are the four the device was seen to match; webOS's own indexer may know more.
	var INDEXER = new RegExp([
		"(?:[a-z][a-z0-9+.\\-]*://|www\\.)[^\\s<>\"']+",
		"[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}",
		"\\(\\d{3}\\)[\\s.\\-]?\\d{3}[\\s.\\-]?\\d{4}",
		"\\b(?:\\d{3}[\\s.\\-]\\d{3}[\\s.\\-]\\d{4}|\\d{10}|\\d{3}[\\s.\\-]\\d{4})\\b"
	].join("|"), "gi");
	define(PalmSystem, "runTextIndexer", function (text) {
		if (typeof text !== "string" || !text) { return text === undefined ? "" : String(text); }
		return text.replace(INDEXER, function (m) {
			var href;
			if (/^[a-z][a-z0-9+.\-]*:\/\//i.test(m)) { href = m; }
			else if (/^www\./i.test(m)) { href = "http://" + m; }
			else if (m.indexOf("@") >= 0) { href = "mailto:" + m; }
			else { href = "tel:" + m; }
			return '<a href="' + href + '">' + m + '</a>';
		});
	});

	// The rest of the PalmSystem surface measured on a TouchPad (docs/spike-1.md). Calls with no
	// Lunacy equivalent yet are logged no-ops, so apps don't throw; the log shows what's used.
	// The clipboard. paste() pastes the system clipboard into the focused field of whichever
	// card is up (LunaSysMgr sent it to the active window, not the caller - a Mojo card's
	// framework runs in the app's own page, so that is where Mojo's Edit menu calls it from);
	// copiedToClipboard() says "Selection Copied" in a banner; pastedFromClipboard() did
	// nothing on a device.
	define(PalmSystem, "paste", function () { N.paste(); });
	define(PalmSystem, "copiedToClipboard", function () { N.copiedToClipboard(); });
	define(PalmSystem, "pastedFromClipboard", function () {});
	// Copy and cut. webOS's WebKit put a page's execCommand("copy") or ("cut") on the system
	// clipboard; this engine refuses both to web content (Chromium let pages copy only from
	// version 43), so Enyo's Copy and Cut - Input.js and enyo.dom.setClipboard - did nothing.
	// When the engine says no, the selection goes to Android's clipboard from here, and a cut
	// takes it out of the field as the device did.
	var nativeExec = document.execCommand;
	function selectedText() {
		var el = document.activeElement;
		if (el && (el.tagName === "TEXTAREA" || el.tagName === "INPUT") && typeof el.selectionStart === "number") {
			return el.value.substring(el.selectionStart, el.selectionEnd);
		}
		return String(window.getSelection ? window.getSelection() : "");
	}
	document.execCommand = function (cmd) {
		var done = false;
		try { done = nativeExec.apply(document, arguments); } catch (e) {}
		var c = String(cmd).toLowerCase();
		if (!done && (c === "copy" || c === "cut")) {
			var text = selectedText();
			if (!text) { return false; }
			N.setClipboard(text);
			if (c === "cut") { nativeExec.call(document, "delete", false, null); }
			return true;
		}
		return done;
	};
	window.__lunacyPaste = function (text) {
		var el = document.activeElement;
		if (!el || el === document.body) { return false; }
		return document.execCommand("insertText", false, text);
	};

	// A Mojo cross-app scene (Mojo.FilePicker and the like). Its target's stage is a child card
	// over the caller's page (WindowType.CHILD_CARD); the caller ending the scene early closes it,
	// as LunaCE's CardWebApp did. The child takes the card's focus as the shell puts it there, so
	// crossAppSceneActive, which told LunaSysMgr to, has nothing left to do.
	define(PalmSystem, "cancelCrossAppScene", function () { N.cancelCrossAppScene(); });
	define(PalmSystem, "crossAppSceneActive", function () {});
	["deactivate", "addNewContentIndicator", "removeNewContentIndicator",
	 "cancelSceneTransition", "editorFocused", "hideSpellingWidget",
	 "prepareSceneTransition", "printFrame", "runAnimationLoop", "runCrossAppTransition",
	 "runSceneTransition", "stagePreparing"].forEach(function (name) {
		if (!PalmSystem[name]) {
			define(PalmSystem, name, function () { N.log("PalmSystem." + name + " (not implemented)"); });
		}
	});
	// Plugins: a hybrid app's <object type="application/x-palm-remote" exe="..."> (Docs/pdk.md,
	// "Hybrid apps"). On webOS the browser's RemoteAdapter plugin started the exe when the object
	// went into the page and ended it when the object left. Once the plugin had registered its
	// handlers they were the object's methods, synchronous, answering with the string the
	// handler replied or throwing what it threw; PDL_CallJS called a function the page had put
	// on the object; and the object's __PDL_PluginStatusChange__ heard "connected", "ready" and
	// "disconnected". The shell runs the exe (HybridPlugins.kt); this side finds the objects.
	// Only the main frame's: the shell's events reach that one.
	(function () {
		if (!N.pluginStart || window.top !== window || !window.MutationObserver) { return; }
		var TYPE = "application/x-palm-remote", objects = {};
		function isPlugin(n) {
			return n.nodeType === 1 && n.tagName === "OBJECT" && String(n.getAttribute("type")).toLowerCase() === TYPE;
		}
		function each(n, fn) {
			if (n.nodeType !== 1) { return; }
			if (isPlugin(n)) { fn(n); }
			var list = n.getElementsByTagName ? n.getElementsByTagName("object") : [];
			for (var i = 0; i < list.length; i++) { if (isPlugin(list[i])) { fn(list[i]); } }
		}
		// The exe is the object's attribute (Enyo's Hybrid) or its <param name="exe"> (Bubbles
		// 1.0.2; a TouchPad starts its plugin).
		function exeOf(o) {
			var exe = o.getAttribute("exe");
			for (var n = o.firstElementChild; n && !exe; n = n.nextElementSibling) {
				if (n.tagName === "PARAM" && String(n.getAttribute("name")).toLowerCase() === "exe") { exe = n.getAttribute("value"); }
			}
			return String(exe || "");
		}
		function start(o) {
			if (o.__lunacyPlugin || !document.documentElement.contains(o)) { return; }
			var id = N.pluginStart(exeOf(o));
			if (id < 0) { return; }
			o.__lunacyPlugin = id;
			objects[id] = o;
		}
		function stop(o) {
			var id = o.__lunacyPlugin;
			if (!id || document.documentElement.contains(o)) { return; }
			delete objects[id];
			o.__lunacyPlugin = 0;
			N.pluginStop(id);
		}
		// An argument goes to the plugin as a string; one left undefined goes as nothing, which
		// is how Adobe Reader's render calls name their pages (measured: "page-0000-152").
		function text(v) {
			if (v === undefined || v === null) { return ""; }
			return typeof v === "object" ? JSON.stringify(v) : String(v);
		}
		function method(id, name) {
			return function () {
				var args = [];
				for (var i = 0; i < arguments.length; i++) { args.push(text(arguments[i])); }
				while (args.length && arguments[args.length - 1] === undefined) { args.pop(); }
				var r = JSON.parse(N.pluginCall(id, name, JSON.stringify(args)));
				if (r.exception !== undefined) { throw new Error(r.exception); }
				return r.value;
			};
		}
		function status(o, s) {
			if (typeof o.__PDL_PluginStatusChange__ === "function") { o.__PDL_PluginStatusChange__(s); }
		}
		window.__lunacyPlugin = function (id, kind, a, b) {
			var o = objects[id];
			if (!o) { return; }
			if (kind === "status") {
				if (a === "disconnected") { delete objects[id]; }
				status(o, a);
			} else if (kind === "ready") {
				for (var i = 0; i < a.length; i++) { o[a[i]] = method(id, a[i]); }
				status(o, "ready");
			} else if (kind === "call") {
				if (typeof o[a] === "function") { o[a].apply(o, b); }
				else { console.warn("plugin called " + a + ", which the page hasn't set"); }
			}
		};
		new MutationObserver(function (records) {
			for (var i = 0; i < records.length; i++) {
				var r = records[i], j;
				if (r.type === "attributes") { if (isPlugin(r.target)) { start(r.target); } continue; }
				for (j = 0; j < r.removedNodes.length; j++) { each(r.removedNodes[j], stop); }
				for (j = 0; j < r.addedNodes.length; j++) { each(r.addedNodes[j], start); }
			}
		}).observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ["type"] });
		document.addEventListener("DOMContentLoaded", function () { each(document.documentElement, start); });
	})();
})();
