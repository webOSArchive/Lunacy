/**
 * Lunacy's First Use.
 *
 * webOS put a First Use app in front of a new device - language, Wi-Fi, terms, the Palm
 * profile, one page at a time on the blue First Use background - and nothing else was
 * reachable until it was done. Lunacy's First Use asks for what Lunacy needs from Android
 * in the same way: the shared storage that stands in for /media/internal, location (the
 * System menu's Wi-Fi list, and webOS apps the owner allows), the system
 * settings that Screen & Lock's brightness and screen-off time really set, and leave from
 * Android's battery optimisation to keep running in the background. Two more are the
 * owner's choices rather than permissions, offered on every Android version: Android's
 * Notification access, so Android apps' notifications show the webOS way, and Lunacy as the
 * home screen. From Android 14, Screen & Lock's Cards can put Android's apps in webOS cards,
 * which needs Shizuku-Next, an app the owner installs and starts, that lets Lunacy do what
 * Android keeps for itself. Its set-up page, and the choice of cards, are never in the run
 * of pages: only Screen & Lock opens them, each on its own (`only`), for an owner who chose
 * that (codepoet, 2026-12-17). The pages that don't apply on this Android version are skipped: Android 5
 * granted the permissions at install, so there it is a welcome, those two and a Done.
 *
 * Everything it asks is Lunacy's own service, palm://org.webosarchive.lunacy/: permissions
 * are Android's, not webOS's, and the bus says so. The look is Palm's First Use's (NOTICE).
 */
enyo.kind({
	name: "FirstUse",
	kind: "VFlexBox",
	className: "firstuse",
	components: [
		// Fade, as Palm's First Use did, between pages that each carry the background (firstuse.css).
		{kind: "Pane", name: "pane", flex: 1, className: "pages", transitionKind: "enyo.transitions.Fade", components: [
			{name: "welcome", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Welcome"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{content: $L("Lunacy runs webOS apps on this device, the way a TouchPad ran them."), className: "text"},
					{content: $L("A couple of things need Android's permission before the first app opens. Each is asked for once, here."), className: "text"}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", caption: $L("Next"), className: "enyo-button-affirmative", onclick: "next"}
				]}
			]},
			{name: "storage", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Your Files"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{content: $L("On webOS, your photos, music, videos and documents lived in /media/internal, and every app could access them."), className: "text"},
					{content: $L("Lunacy keeps that folder in this device's shared storage, an Android permission is required."), className: "text"},
					{name: "storageOk", className: "ok", showing: false},
					{name: "storageMessage", className: "message", showing: false}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", name: "storageAllow", caption: $L("Allow"), className: "enyo-button-affirmative", onclick: "allowStorage"},
					{kind: "Button", name: "storageNext", caption: $L("Next"), onclick: "next"}
				]}
			]},
			// Android names the Wi-Fi networks around only to an app it lets see the location, and
			// webOS apps get positions through it (LocationService); asked here, explained, rather
			// than out of nowhere by the System menu or an app (codepoet, 2026-11-07).
			{name: "location", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Location"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{content: $L("The System menu lists the Wi-Fi networks around you, and webOS apps can ask where you are."), className: "text"},
					{content: $L("Android shares both with apps allowed to see your location. Each webOS app still asks you first; Location Services sets how."), className: "text"},
					{name: "locationOk", className: "ok", showing: false},
					{name: "locationMessage", className: "message", showing: false}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", name: "locationAllow", caption: $L("Allow"), className: "enyo-button-affirmative", onclick: "allowLocation"},
					{kind: "Button", name: "locationNext", caption: $L("Next"), onclick: "next"}
				]}
			]},
			{name: "settings", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Screen & Lock"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{content: $L("Screen & Lock sets the brightness and how long the screen stays on. On this device those are Android's settings."), className: "text"},
					{content: $L("To use: turn on \"Allow modifying system settings\" for Lunacy there, then come back here."), className: "text"},
					{name: "settingsOk", className: "ok", showing: false},
					{name: "settingsMessage", className: "message", showing: false}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", name: "settingsOpen", caption: $L("Open Android Settings"), className: "enyo-button-affirmative", onclick: "openSettings"},
					{kind: "Button", name: "settingsNext", caption: $L("Next"), onclick: "next"}
				]}
			]},
			// Android's battery optimisation (codepoet, 2026-11-06: always asked). Android stops
			// what it thinks is idle; webOS's mail, calendars and messaging never stopped.
			{name: "background", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Running in the Background"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{content: $L("On webOS, Synergy services kept working with the screen off and other apps open."), className: "text"},
					{content: $L("Lunacy needs background permissions or mail and messages can arrive late, reminders can be missed, and apps can be slow to open."), className: "text"},
					{name: "backgroundOk", className: "ok", showing: false},
					{name: "backgroundMessage", className: "message", showing: false}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", name: "backgroundAllow", caption: $L("Allow"), className: "enyo-button-affirmative", onclick: "allowBackground"},
					{kind: "Button", name: "backgroundNext", caption: $L("Skip"), onclick: "next"}
				]}
			]},
			{name: "home", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Home Screen"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{content: $L("On a TouchPad, webOS was the whole device: the card view was the home screen."), className: "text"},
					{content: $L("Android can start Lunacy the same way, with Android's apps in Lunacy's launcher. You can change this later in Android's settings."), className: "text"},
					{name: "homeOk", className: "ok", showing: false},
					{name: "homeMessage", className: "message", showing: false}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", name: "homeSet", caption: $L("Set Lunacy as Home"), className: "enyo-button-affirmative", onclick: "setHome"},
					{kind: "Button", name: "homeNext", caption: $L("Skip"), onclick: "next"}
				]}
			]},
			// Android's Notification access (codepoet, 2026-11-17): Android has no question for it,
			// only its own screen, and 1.0.1's one way there was a switch in Screen & Lock that
			// people didn't find. Offered here once, and never again unasked.
			{name: "notifications", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Notifications"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{content: $L("Lunacy can show your Android notifications like webOS did: as banners and dashboards."), className: "text"},
					{content: $L("To use: turn on notification access for Lunacy in Android's settings. Notification data will not be used in any other way."), className: "text"},
					{name: "notificationsOk", className: "ok", showing: false},
					{name: "notificationsMessage", className: "message", showing: false}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", name: "notificationsOpen", caption: $L("Open Android Settings"), className: "enyo-button-affirmative", onclick: "openNotifications"},
					{kind: "Button", name: "notificationsNext", caption: $L("Skip"), onclick: "next"}
				]}
			]},
			// Where apps' cards are (Docs/luna-deltas.md, A31 and B26), from Android 14: the same
			// three choices as Screen & Lock's Cards. Only ever on its own (only: "cards").
			{name: "cards", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Cards"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{content: $L("Where should apps open? You can change this later in Screen & Lock, on the launcher's Settings tab."), className: "text"},
					{kind: "HFlexBox", className: "choice", choice: "webos", onclick: "chooseCards", components: [
						{kind: "CheckBox", name: "cardsWebos", choice: "webos", onChange: "chooseCards"},
						{flex: 1, components: [
							{content: $L("webOS Cards"), className: "choice-name"},
							{content: $L("webOS apps open in Lunacy's card view. Android apps open in Android."), className: "choice-text"}
						]}
					]},
					{kind: "HFlexBox", className: "choice", choice: "android", onclick: "chooseCards", components: [
						{kind: "CheckBox", name: "cardsAndroid", choice: "android", onChange: "chooseCards"},
						{flex: 1, components: [
							{content: $L("Android Cards"), className: "choice-name"},
							{content: $L("Each webOS app opens in its own card in Android's recent apps."), className: "choice-text"}
						]}
					]},
					{kind: "HFlexBox", className: "choice", choice: "webosandroid", onclick: "chooseCards", components: [
						{kind: "CheckBox", name: "cardsWebosandroid", choice: "webosandroid", onChange: "chooseCards"},
						{flex: 1, components: [
							{content: $L("webOS Cards + Android Apps"), className: "choice-name"},
							{content: $L("Android apps open in Lunacy's card view too. Needs Shizuku-Next, a free app, which is set up next."), className: "choice-text"}
						]}
					]},
					{name: "cardsMessage", className: "message", showing: false}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", caption: $L("Next"), className: "enyo-button-affirmative", onclick: "next"}
				]}
			]},
			// What webOS Cards + Android Apps needs is done in other apps - Shizuku-Next installed,
			// started and allowing Lunacy - so the page says how far that has got and the one thing
			// to do now, and watches while it is done, as Home's does.
			{name: "androidCards", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Set Up Shizuku-Next"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{name: "androidCardsState", className: "text"},
					{name: "androidCardsStep", className: "text"},
					{name: "androidCardsMore", className: "text small", showing: false},
					{name: "androidCardsMessage", className: "message", showing: false}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", name: "androidCardsGo", caption: $L("Get Shizuku-Next"), className: "enyo-button-affirmative", onclick: "setUpAndroidCards"},
					{kind: "Button", name: "androidCardsNext", caption: $L("Later"), onclick: "next"}
				]}
			]},
			{name: "done", kind: "VFlexBox", className: "page", align: "center", pack: "center", components: [
				{content: $L("Setup Complete"), className: "title"},
				{kind: "VFlexBox", className: "contentDefaults box", components: [
					{content: $L("Lunacy is ready."), className: "text"},
					{content: $L("The launcher has the apps that come with Lunacy; App Catalog, on its Downloads tab, has the rest."), className: "text"},
					{content: $L("Anything not allowed here can be allowed later in Android's settings for Lunacy; Android apps' notifications, and where cards open, in Screen & Lock, on the launcher's Settings tab."), className: "text small"},
					{content: $L("You can add your Android contacts and calendars later in Accounts."), className: "text small"}
				]},
				{kind: "HFlexBox", className: "buttons", pack: "center", components: [
					{kind: "Button", caption: $L("Done"), className: "enyo-button-affirmative", onclick: "finish"}
				]}
			]}
		]},
		// Start Over, bottom left, as Palm's First Use had it, with its confirmation. Above
		// the pane's views, which carry a z-index of their own (their transitions set it).
		{name: "startOver", kind: "Control", showing: false, style: "position: fixed; height: 60px; width: 150px; bottom: 0; left: 0; z-index: 10;", components: [
			{kind: "IconButton", className: "restart", caption: $L("Start Over"), icon: "images/btn_start_over.png", onclick: "confirmStartOver"}
		]},
		{name: "confirmDialog", kind: "ModalDialog", lazy: false, className: "popup", caption: $L("Confirm"), components: [
			{content: $L("Would you like to start over from the beginning?"), className: "enyo-text-body"},
			{kind: "Control", layoutKind: "HFlexLayout", components: [
				{kind: "Button", caption: $L("No"), flex: 1, style: "margin-right: 10px;", onclick: "closeConfirm"},
				{kind: "Button", caption: $L("Yes"), flex: 1, className: "enyo-button-affirmative", onclick: "startOver"}
			]}
		]},
		{kind: "PalmService", name: "status", service: "palm://org.webosarchive.lunacy/", method: "permissions/status", onSuccess: "gotStatus", onFailure: "statusFailed"},
		{kind: "PalmService", name: "request", service: "palm://org.webosarchive.lunacy/", method: "permissions/request", onSuccess: "requested", onFailure: "requestFailed"},
		{kind: "PalmService", name: "setAndroidCards", service: "palm://org.webosarchive.lunacy/", method: "system/setAndroidCards", onResponse: "cardsSet"},
		{kind: "PalmService", name: "setSpunOutCards", service: "palm://org.webosarchive.lunacy/", method: "system/setSpunOutCards", onResponse: "cardsSet"},
		{kind: "PalmService", name: "finishService", service: "palm://org.webosarchive.lunacy/", method: "firstUse/done", onResponse: "finished"},
	],
	/** The pages in order, once the status says which apply. */
	steps: ["welcome", "done"],
	step: 0,
	permissions: null,
	create: function() {
		this.inherited(arguments);
		this.only = enyo.windowParams && enyo.windowParams.only || null;
		this.$.status.call({});
	},
	gotStatus: function(inSender, inResponse) {
		this.permissions = inResponse;
		// The choice of cards is in this status, and the pages that follow from it (cardsSet).
		if (this.cardsAnswered) { this.cardsAnswered = false; this.cardsChosen = null; }
		var steps = ["welcome"];
		if (inResponse.storage && inResponse.storage.asked) { steps.push("storage"); }
		if (inResponse.location && inResponse.location.asked) { steps.push("location"); }
		if (inResponse.systemSettings && inResponse.systemSettings.asked) { steps.push("settings"); }
		if (inResponse.background && inResponse.background.asked) { steps.push("background"); }
		if (inResponse.notifications && inResponse.notifications.asked) { steps.push("notifications"); }
		if (inResponse.homeLauncher && inResponse.homeLauncher.asked) { steps.push("home"); }
		var cards = inResponse.androidCards;
		// Shizuku-Next's page only for the choice that needs it, and kept while it is up: refusing
		// Lunacy in Shizuku-Next's question turns the choice back to webOS Cards.
		var setUp = cards && cards.asked && (cards.on || this.steps[this.step] == "androidCards");
		// The choice of cards is Screen & Lock's, and comes up here only when asked for alone.
		if (cards && cards.asked && this.only == "cards") { steps.push("cards"); }
		if (setUp) { steps.push("androidCards"); }
		steps.push("done");
		// Opened by the shell for one page on an install that has done First Use: that page
		// alone, put up on the first answer (the page's own watch asks again while it waits).
		if (this.only) {
			var first = this.steps[0] != this.only;
			// The choice of cards brings its set-up page with it.
			steps = this.only == "cards" && setUp ? ["cards", "androidCards"] : [this.only];
			this.steps = steps;
			if (first) { this.step = 0; this.showPage(this.only); }
		}
		this.steps = steps;
		this.showStatus();
	},
	statusFailed: function(inSender, inResponse) {
		// Without an answer there is nothing to ask for; the welcome still leads to Done.
		this.cardsChosen = null;
		enyo.log("First Use: permissions/status failed", enyo.json.stringify(inResponse));
	},
	/**
	 * Android's own screens and dialogs (Modify system settings, the home screen choice,
	 * Lunacy's app settings) grant without telling anyone, and the card is never deactivated
	 * while they are up, so a page waiting on one asks again every couple of seconds; the
	 * asking stops once the grant is seen or the page is left.
	 */
	watchStatus: function(on) {
		if (this.statusWatch) { clearInterval(this.statusWatch); this.statusWatch = null; }
		if (on) { this.statusWatch = setInterval(enyo.bind(this, function() { this.$.status.call({}); }), 2000); }
	},
	/** What each page says about its permission, from the latest status. */
	showStatus: function() {
		var p = this.permissions;
		if (!p) { return; }
		var s = p.storage && p.storage.granted;
		if (s && this.steps[this.step] == "storage") { this.watchStatus(false); }
		this.$.storageOk.setContent(s ? $L("Allowed.") : "");
		this.$.storageOk.setShowing(!!s);
		this.$.storageAllow.setShowing(!s);
		// Going on without the grant is a skip, and says so; once granted, the one button
		// left is the green one, as webOS drew a page's one action.
		this.$.storageNext.setCaption(s ? $L("Next") : $L("Skip"));
		this.$.storageNext.addRemoveClass("enyo-button-affirmative", !!s);
		if (s) { this.$.storageMessage.setShowing(false); }
		var l = p.location && p.location.granted;
		if (l && this.steps[this.step] == "location") { this.watchStatus(false); }
		this.$.locationOk.setContent(l ? $L("Allowed.") : "");
		this.$.locationOk.setShowing(!!l);
		this.$.locationAllow.setShowing(!l);
		this.$.locationNext.setCaption(l ? $L("Next") : $L("Skip"));
		this.$.locationNext.addRemoveClass("enyo-button-affirmative", !!l);
		if (l) { this.$.locationMessage.setShowing(false); }
		var w = p.systemSettings && p.systemSettings.granted;
		if (w && this.steps[this.step] == "settings") { this.watchStatus(false); }
		this.$.settingsOk.setContent(w ? $L("Allowed.") : "");
		this.$.settingsOk.setShowing(!!w);
		this.$.settingsOpen.setShowing(!w);
		this.$.settingsNext.setCaption(w ? $L("Next") : $L("Skip"));
		this.$.settingsNext.addRemoveClass("enyo-button-affirmative", !!w);
		if (w) { this.$.settingsMessage.setShowing(false); }
		var h = p.homeLauncher && p.homeLauncher.granted;
		this.$.homeOk.setContent(h ? $L("Lunacy is the home screen.") : "");
		this.$.homeOk.setShowing(!!h);
		this.$.homeSet.setShowing(!h);
		this.$.homeNext.setCaption(h ? $L("Next") : $L("Skip"));
		this.$.homeNext.addRemoveClass("enyo-button-affirmative", !!h);
		if (h) { this.$.homeMessage.setShowing(false); }
		if (this.steps[this.step] == "home") { this.watchStatus(!h); }
		var b = p.background && p.background.granted;
		if (b && this.steps[this.step] == "background") { this.watchStatus(false); }
		this.$.backgroundOk.setContent(b ? $L("Allowed.") : "");
		this.$.backgroundOk.setShowing(!!b);
		this.$.backgroundAllow.setShowing(!b);
		this.$.backgroundNext.setCaption(b ? $L("Next") : $L("Skip"));
		this.$.backgroundNext.addRemoveClass("enyo-button-affirmative", !!b);
		if (b) { this.$.backgroundMessage.setShowing(false); }
		var n = p.notifications && p.notifications.granted;
		if (n && this.steps[this.step] == "notifications") { this.watchStatus(false); }
		this.$.notificationsOk.setContent(n ? $L("Allowed.") : "");
		this.$.notificationsOk.setShowing(!!n);
		this.$.notificationsOpen.setShowing(!n);
		this.$.notificationsNext.setCaption(n ? $L("Next") : $L("Skip"));
		this.$.notificationsNext.addRemoveClass("enyo-button-affirmative", !!n);
		if (n) { this.$.notificationsMessage.setShowing(false); }
		this.showCards(p.androidCards);
		this.showAndroidCards(p.androidCards);
	},
	/** The choice of cards, as Lunacy has it, or as just made until Lunacy has answered. */
	showCards: function(a) {
		if (!a || !a.asked) { return; }
		var now = this.cardsChosen || (a.spunOut ? "android" : a.on ? "webosandroid" : "webos");
		this.$.cardsWebos.setChecked(now == "webos");
		this.$.cardsWebosandroid.setChecked(now == "webosandroid");
		this.$.cardsAndroid.setChecked(now == "android");
	},
	/**
	 * One of the three, by its row or its check mark (which toggles itself, so all three are
	 * set again). Either kind turned on turns the other off, so webOS Cards is the one that was
	 * on turned off.
	 */
	chooseCards: function(inSender) {
		var a = this.permissions && this.permissions.androidCards;
		if (!a) { return; }
		var was = this.cardsChosen || (a.spunOut ? "android" : a.on ? "webosandroid" : "webos");
		var choice = inSender.choice;
		if (choice != was) {
			this.cardsChosen = choice;
			this.androidCardsAsked = false;
			this.$.cardsMessage.setShowing(false);
			if (choice == "android") { this.$.setSpunOutCards.call({on: true}); }
			else if (choice == "webosandroid") { this.$.setAndroidCards.call({on: true}); }
			else if (was == "webosandroid") { this.$.setAndroidCards.call({on: false}); }
			else { this.$.setSpunOutCards.call({on: false}); }
		}
		this.showCards(a);
	},
	cardsSet: function(inSender, inResponse) {
		this.cardsAnswered = true;
		if (!inResponse || !inResponse.returnValue) {
			this.$.cardsMessage.setContent((inResponse && inResponse.errorText) || $L("Unable to change where cards open"));
			this.$.cardsMessage.setShowing(true);
		}
		this.$.status.call({});
	},
	/**
	 * Shizuku-Next's page: how far it has got (AndroidCards.Stage) and the one thing to do now,
	 * which LunacyService's setUpAndroidCards opens.
	 */
	showAndroidCards: function(a) {
		if (!a || !a.asked) { return; }
		var pairing = $L("The first start may ask to pair: choose Manual, tap Pair device with pairing code in Wireless debugging, and type that code into Shizuku-Next's notification. A rooted device starts without pairing. Turn on Start on boot in Shizuku-Next's settings, so it starts by itself after a restart.");
		// The state, what to do, the small print, the button.
		var steps = {
			missing: [$L("Step 1 of 3: Shizuku-Next isn't installed."), $L("Download the APK from its releases page, open it to install it, then come back here."), "", $L("Get Shizuku-Next")],
			other: [$L("Step 1 of 3: another Shizuku is installed."), $L("Remove it first: Android won't put Shizuku-Next over it. Apps that used it are allowed again in Shizuku-Next."), "", $L("Remove Shizuku")],
			// Lunacy knows only that it hasn't heard from Shizuku-Next: stopped, or running but not yet
			// in touch, which opening it and coming back mends (Shizuku-Next calls an app that comes forward).
			stopped: [$L("Step 2 of 3: Shizuku-Next is installed, but Lunacy can't reach it."), $L("Tap Start Shizuku-Next. If it isn't running, start it and wait until it says it is. Then come back here."), pairing, $L("Start Shizuku-Next")],
			allow: [$L("Step 3 of 3: Shizuku-Next is running."), $L("Allow Lunacy when Shizuku-Next asks."), "", $L("Allow Lunacy")],
			refused: [$L("Step 3 of 3: Shizuku-Next is running, but Lunacy isn't allowed."), $L("Allow Lunacy in Shizuku-Next's list of apps, then come back here."), "", $L("Open Shizuku-Next")],
			start: [$L("Shizuku-Next is running and allows Lunacy."), a.trouble ? "" : $L("One moment..."), "", ""],
			ready: [$L("All set."), $L("Android apps now open in Lunacy's card view."), "", ""]
		};
		var done = a.stage == "ready" && a.on;
		// Allowed, but the choice went back to webOS Cards (refused in Shizuku-Next's question): asked again by the button.
		var step = !a.on && (a.stage == "start" || a.stage == "ready") ? steps.allow : steps[a.stage] || steps.missing;
		this.$.androidCardsState.setContent(step[0]);
		this.$.androidCardsStep.setContent(step[1]);
		this.$.androidCardsStep.setShowing(!!step[1]);
		this.$.androidCardsMore.setContent(step[2]);
		this.$.androidCardsMore.setShowing(!!step[2]);
		this.$.androidCardsGo.setCaption(step[3]);
		this.$.androidCardsGo.setShowing(!!step[3]);
		// What Lunacy's own call answered stays until the stage moves (requestFailed).
		if (a.trouble) { this.$.androidCardsMessage.setContent(a.trouble); this.$.androidCardsMessage.setShowing(true); }
		else if (a.stage != this.androidCardsStage) { this.$.androidCardsMessage.setShowing(false); }
		this.androidCardsStage = a.stage;
		this.$.androidCardsNext.setCaption(done ? $L("Next") : $L("Later"));
		this.$.androidCardsNext.addRemoveClass("enyo-button-affirmative", done);
		if (this.steps[this.step] == "androidCards") {
			this.watchStatus(!done);
			// Shizuku-Next's question, once, as storage's is put.
			if (a.on && a.stage == "allow" && !this.androidCardsAsked) { this.androidCardsAsked = true; this.setUpAndroidCards(); }
		}
	},
	next: function() {
		var a = this.permissions && this.permissions.androidCards;
		// Chosen, and Lunacy's answer not in yet: the pages to come depend on it.
		if (this.cardsChosen) { return; }
		var step = this.step + 1;
		// Nothing to set up: Shizuku-Next has been already.
		if (this.steps[step] == "androidCards" && a && a.granted) { step++; }
		// A page opened on its own (with its set-up page, if it has one): the last Next is the end.
		if (this.only && step >= this.steps.length) { this.watchStatus(false); window.close(); return; }
		if (step < this.steps.length) {
			this.step = step;
			this.showPage(this.steps[step]);
		}
	},
	showPage: function(page) {
		this.$.pane.selectViewByName(page);
		this.$.startOver.setShowing(page != "welcome" && !this.only);
		var p = this.permissions;
		var storageGranted = p && p.storage && p.storage.granted;
		var waiting = (page == "settings" && !(p && p.systemSettings && p.systemSettings.granted)) ||
			(page == "home" && !(p && p.homeLauncher && p.homeLauncher.granted)) ||
			(page == "background" && !(p && p.background && p.background.granted)) ||
			(page == "notifications" && !(p && p.notifications && p.notifications.granted)) ||
			(page == "androidCards" && !(p && p.androidCards && p.androidCards.granted));
		this.watchStatus(waiting);
		// Shizuku-Next's question over its page, if that is all that is left.
		if (page == "androidCards") { this.showAndroidCards(p && p.androidCards); }
		// The storage page asks as soon as it is up: Android's dialog over the page that
		// explains it, as a webOS page put its question up at once. Not when Android has
		// refused for good; then the button is the way, and it says where.
		if (page == "storage" && !storageGranted && !this.storageViaSettings) { this.allowStorage(); }
		// Location the same way, once: the explanation first, Android's question over it.
		var locationGranted = p && p.location && p.location.granted;
		if (page == "location" && !locationGranted && !this.locationViaSettings && !this.locationAsked) { this.locationAsked = true; this.allowLocation(); }
	},
	confirmStartOver: function() {
		this.$.confirmDialog.openAtCenter();
	},
	closeConfirm: function() {
		this.$.confirmDialog.close();
	},
	startOver: function() {
		this.$.confirmDialog.close();
		this.step = 0;
		this.locationAsked = false;
		this.showPage("welcome");
	},
	/** Android won't put its storage question again once it has been refused twice; then the button opens Android's settings for Lunacy instead. */
	storageViaSettings: false,
	allowStorage: function() {
		this.$.storageAllow.setDisabled(true);
		this.$.request.call({permission: "storage", viaSettings: this.storageViaSettings});
		if (this.storageViaSettings) { this.watchStatus(true); }
	},
	/** As storage: once Android won't ask again, the button opens Android's settings for Lunacy. */
	locationViaSettings: false,
	allowLocation: function() {
		this.$.locationAllow.setDisabled(true);
		this.$.request.call({permission: "location", viaSettings: this.locationViaSettings});
		if (this.locationViaSettings) { this.watchStatus(true); }
	},
	setHome: function() {
		this.$.request.call({permission: "homeLauncher"});
		this.watchStatus(true);
	},
	allowBackground: function() {
		this.$.request.call({permission: "background"});
		this.watchStatus(true);
	},
	openSettings: function() {
		this.$.request.call({permission: "systemSettings"});
	},
	openNotifications: function() {
		this.$.request.call({permission: "notifications"});
		this.watchStatus(true);
	},
	setUpAndroidCards: function() {
		this.$.androidCardsMessage.setShowing(false);
		this.$.request.call({permission: "androidCards"});
		this.watchStatus(true);
	},
	requested: function(inSender, inResponse) {
		if (inResponse.permission == "storage") {
			this.$.storageAllow.setDisabled(false);
			if (!inResponse.granted && !inResponse.opened) {
				if (inResponse.askAgain === false) {
					this.storageViaSettings = true;
					this.$.storageAllow.setCaption($L("Open Android Settings"));
					this.$.storageMessage.setContent($L("Not allowed, and Android won't ask again. Apps won't see your files in /media/internal unless it is allowed under Permissions in Android's settings for Lunacy."));
				} else {
					this.$.storageMessage.setContent($L("Not allowed. Apps won't see your files in /media/internal until it is allowed."));
				}
				this.$.storageMessage.setShowing(true);
			}
		}
		if (inResponse.permission == "location") {
			this.$.locationAllow.setDisabled(false);
			if (!inResponse.granted && !inResponse.opened) {
				if (inResponse.askAgain === false) {
					this.locationViaSettings = true;
					this.$.locationAllow.setCaption($L("Open Android Settings"));
					this.$.locationMessage.setContent($L("Not allowed, and Android won't ask again. The System menu can't list Wi-Fi networks, and webOS apps can't find you, unless Location is allowed in Android's settings."));
				} else {
					this.$.locationMessage.setContent($L("Not allowed. The System menu can't list Wi-Fi networks, and webOS apps can't find you, until it is allowed."));
				}
				this.$.locationMessage.setShowing(true);
			}
		}
		// Android 13 and later can grey the switch out for an app installed from a file.
		if (inResponse.permission == "notifications" && inResponse.opened && inResponse.restrictable) {
			this.$.notificationsMessage.setContent($L("If Android shows the switch grayed out, open Lunacy's App info in Android's settings, choose Allow restricted settings, then try again."));
			this.$.notificationsMessage.setShowing(true);
		}
		this.$.status.call({});
	},
	requestFailed: function(inSender, inResponse) {
		var text = (inResponse && inResponse.errorText) || $L("Android didn't answer.");
		var which = inSender && inSender.params && inSender.params.permission;
		var where = which == "systemSettings" ? this.$.settingsMessage : which == "background" ? this.$.backgroundMessage :
			which == "location" ? this.$.locationMessage : which == "notifications" ? this.$.notificationsMessage :
			which == "androidCards" ? this.$.androidCardsMessage : this.$.storageMessage;
		this.$.storageAllow.setDisabled(false);
		this.$.locationAllow.setDisabled(false);
		where.setContent(text);
		where.setShowing(true);
	},
	finish: function() {
		this.watchStatus(false);
		this.$.finishService.call({});
	},
	finished: function() {
		window.close();
	}
});
