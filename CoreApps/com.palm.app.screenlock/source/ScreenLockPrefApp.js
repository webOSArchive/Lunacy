enyo.kind({
	name: "ScreenLockPrefApp",
	kind: "VFlexBox",
	components: [
		{
			kind: "Control", className: "enyo-toolbar-light header-welcome", components: [
				{ kind: "Image", src: "images/header-icon-screen.png" },
				{ name: "headerTitle", content: $L("Screen & Lock"), style: "padding-left: 10px;" }
			]
		},
		{ className: "header-shadow" },
		{
			kind: "Scroller", flex: 1, components: [
				{
					kind: "Pane", flex: 1, onSelectView: "processViewSelected",
					components: [
						{
							kind: "HFlexBox", flex: 1, pack: "center", align: "center",
							components: [
								{ kind: "Spinner", name: "getPreferencesSpinner" },
								{ content: $L("Loading Preferences...") }
							]
						},
						{
							kind: "Control", name: "prefView", className: "box-center", components: [
								// [Lunacy] The screen's own settings and Secure Unlock are Palm's, and show unless the
								// environment says it has no such thing (handleGetEnvironment): Luna DE's screen is
								// a window on a desktop, which it neither dims, turns off nor locks.
								{
									kind: "RowGroup", name: "screenGroup", style: "margin-top:24px", components: [
										{
											kind: "Item", tapHighlight: false, layoutKind: "HFlexLayout", components: [
												{ flex: 1, content: $L("Auto Dim") },
												{ kind: "ToggleButton", name: "autodim", state: true, onChange: "toggleAutoDim" }
											]
										},
										{
											kind: "Item", layoutKind: "VFlexLayout", tapHighlight: false, components: [
												{ content: $L("Brightness") },
												{ kind: "Slider", name: "brightnessSlider", position: 0, minimum: 10, maximum: 100, onChange: "brightnessChange" }
											]
										},
										{
											kind: "Item", layoutKind: "HFlexLayout", tapHighlight: false,
											components: [
												{ flex: 1, content: $L("Turn off After") },
												{
													kind: "ListSelector", value: 30, name: "displayTimer", onChange: "handleDisplayTimerChange", items: [
														{ caption: $L('1 minute'), value: 60 },
														{ caption: $L('2 minutes'), value: 120 },
														{ caption: $L('5 minutes'), value: 300 },
														{ caption: $L('10 minutes'), value: 600 }
													]
												}
											]
										}
									]
								},
								// ** Screen Layout section
								//	This is unique to Lunacy, to help it adapt to so many Android screen sizes and shapes
								{
									kind: "RowGroup", name: "layoutGroup", showing: false, caption: $L("Layout"), components: [
										{
											kind: "Item", layoutKind: "HFlexLayout", tapHighlight: false, components: [
												{ flex: 1, content: $L("Screen Layout") },
												{
													kind: "ListSelector", value: "auto", name: "layoutSelector", onChange: "handleLayoutChange", items: [
														{ caption: $L('Automatic'), value: 'auto' },
														{ caption: $L('Phone'), value: 'phone' },
														{ caption: $L('Tablet'), value: 'tablet' }
													]
												}
											]
										}
									]
								},
								{ name: "layoutText", showing: false, content: $L("Lunacy will restart to apply."), className: "accounts-gestures-text" },

								// ** Wallpaper Section
								{
									kind: "RowGroup", caption: $L("Wallpaper"),
									components: [
										{ kind: "Item", tapHighlight: true, layoutKind: "HFlexLayout", onclick: "launchFilePicker", components: [{ content: $L("Change Wallpaper") }] },
										// [Lunacy] Android's own wallpaper follows this one, if the owner wants it.
										{
											kind: "Item", name: "hostWallpaperItem", showing: false, tapHighlight: false, layoutKind: "HFlexLayout", components: [
												{ flex: 1, content: $L("Use on Android") },
												{ kind: "ToggleButton", name: "hostWallpaper", state: false, onChange: "toggleHostWallpaper" }
											]
										}
									]
								},
								{ name: "hostWallpaperText", showing: false, content: $L("Android's home and lock screens show this wallpaper too."), className: "accounts-gestures-text" },

								// ** Multitasking section
								// [Lunacy] Cards: where apps' cards are. webOS's own card view; that with Android's apps
								// in it too, from Android 14 (Docs/luna-deltas.md A31; offered by handleGetEnvironment);
								// or Android's recent apps, each webOS app a task of its own, opt-in (B26; codepoet,
								// 2026-12-06, as a "Use Android Cards" switch). One choice, as the last two are opposites.
								{
									kind: "RowGroup", name: "spunOutGroup", showing: false, caption: $L("Multitasking"), components: [
										{
											kind: "Item", tapHighlight: false, layoutKind: "HFlexLayout", components: [
												{ flex: 1, content: $L("Cards") },
												{
													kind: "ListSelector", value: "webos", name: "cardsSelector", onChange: "handleCardsChange", items: [
														{ caption: $L('webOS Cards'), value: 'webos' },
														{ caption: $L('Android Cards'), value: 'android' }
													]
												}
											]
										},
										// [Lunacy] Android's apps chosen and Shizuku-Next not there for them: what is
										// wrong, and First Use's page for it.
										{
											kind: "Item", name: "shizukuItem", showing: false, tapHighlight: true, layoutKind: "HFlexLayout", onclick: "setUpShizuku", components: [
												{ flex: 1, name: "shizukuText" },
												{ content: $L("Set Up") }
											]
										},
										{
											kind: "Item", tapHighlight: false, layoutKind: "HFlexLayout", components: [
												// [Lunacy] Palm's "Enable Gestures", the same setting, now a swipe in from a side edge as Home (Docs/luna-deltas.md B15).
												{ flex: 1, content: $L("Edge Swipe for Home") },
												{ kind: "ToggleButton", name: "enablegesture", state: true, onChange: "toggleEnableGesture" }
											]
										}
									],
								},
								{ name: "spunOutText", showing: false, content: $L("webOS Cards shows Lunacy cards for webOS apps only (default). Android Cards shows webOS apps in the Android task view."), className: "accounts-gestures-text" },
								{ name: "edgeSwipeText", showing: false, content: $L("When edge swipe is enabled, swiping from the left or right edge of the screen sends a webOS Home button event to the focused webOS app."), className: "accounts-gestures-text" },

								// ** Notifications section
								{
									kind: "RowGroup", name: "notificationsGroup", showing: false, caption: $L("Notifications"), components: [
										{
											kind: "Item", tapHighlight: false, layoutKind: "HFlexLayout", components: [
												{ flex: 1, content: $L("App Icons") },
												{ kind: "ToggleButton", name: "colourNotificationIcons", state: true, onLabel: $L("Color"), offLabel: $L("Gray"), onChange: "toggleNotificationIcons" }
											]
										},
										// [Lunacy] Android's notifications as dashboards: on once the owner allows it on
										// Android's own Notification access screen, which the switch opens either way.
										{
											kind: "Item", tapHighlight: false, layoutKind: "HFlexLayout", components: [
												{ flex: 1, content: $L("Android Apps") },
												{ kind: "ToggleButton", name: "androidNotifications", state: false, onChange: "toggleAndroidNotifications" }
											]
										},
										// [Lunacy] Dashboards and popup alerts in the card in front, on by default with Android Cards (codepoet, 2026-12-09).
										{
											kind: "Item", name: "cardNotificationsItem", showing: false, tapHighlight: false, layoutKind: "HFlexLayout", components: [
												{ flex: 1, content: $L("Notifications in Android Cards") },
												{ kind: "ToggleButton", name: "cardNotifications", state: true, onChange: "toggleCardNotifications" }
											]
										}
									]
								},
								{ name: "androidNotificationsText", showing: false, content: $L("Showing Android notifications in webOS requires permission in Android settings. If webOS apps are launched as Android cards, notifications can follow all cards, or only the home card."), className: "accounts-gestures-text" },
								
								// ** Notification Light section
								{
									kind: "RowGroup", name: "blinkGroup", showing: false, caption: $L("Notification Light"), components: [
										{
											kind: "Item", tapHighlight: false, layoutKind: "HFlexLayout", components: [
												{ flex: 1, content: $L("Blink Notifications") },
												{ kind: "ToggleButton", name: "blinknotification", state: false, onChange: "toggleBlinkNotification" }
											]
										}
									]
								},
								{ name: "blinkText", showing: false, content: $L("The notification light, if present, blinks when new notifications arrive."), className: "accounts-body-text" },

								// ** Secure Unlock Section
								{
									kind: "RowGroup", name: "secureUnlockGroup", caption: $L("Secure Unlock"), className: "accounts-group",
									components: [
										{
											kind: "Item", name: "securityOptionsItem", tapHighlight: false, components: [
												{
													kind: "ListSelector", name: "securityOptions", onChange: "changeSecurityOption", value: 'none', items: [
														{ caption: $L('Off'), value: 'none' },
														{ caption: $L('Simple PIN'), value: 'pin' },
														{ caption: $L('Password'), value: 'password' }
													]
												},
											]
										},
										{ kind: "Item", tapHighlight: true, name: "updateSecurityOption", showing: false, className: "enyo-middle", onclick: "updateSecuritySetting" },
										{
											kind: "Item", layoutKind: "HFlexLayout", name: "lockTimerOptionsItem", showing: false, className: "enyo-last", tapHighlight: false,
											components: [
												{ flex: 1, content: $L("Lock After") },
												{ kind: "ListSelector", name: "lockTimerOptions", onChange: "changeLockTimerOption", items: [] }
											]
										},

									]
								}
							]
						},
					]
				}
			]
		},
		{
			kind: "Dialog", lazy: false, components: [
				{ name: "errorMsg" },
				{
					layoutKind: "HFlexLayout", pack: "center", components: [
						{ kind: "Button", caption: $L("Close"), onclick: "closeDialog" }
					]
				}
			]
		},
		{
			kind: "AppMenu", components: [
				{ kind: "HelpMenu", target: "http://help.palm.com/screen/index.html" }
			]
		},
		{
			kind: "PalmService", service: "palm://com.palm.systemservice/",
			components: [
				{ name: "getSystemPreferences", method: "getPreferences", onResponse: "handleGetSystemPref" },
				{ name: "setSystemPreferences", method: "setPreferences", onResponse: "handleSetSystemPref" },
				{ name: "getSystemLockoutTimer", method: "getPreferences", onResponse: "handleSystemlockTimeout" }
			]
		},
		{
			kind: "PalmService", service: "palm://com.palm.display/control/",
			components: [
				{ name: "setProperty", method: "setProperty", onResponse: "handleSetProperty" },
				{ name: "getProperty", method: "getProperty", onResponse: "handleGetProperty" }
			]
		},
		{
			kind: "PalmService", service: "palm://com.palm.systemmanager/",
			components: [
				{ name: "getSecurityPolicy", method: "getSecurityPolicy", onResponse: "handleSecurityPolicy" },
				{ name: "getDeviceLockMode", method: "getDeviceLockMode", onResponse: "handleGetDeviceLockMode" },
				{ name: "setDevicePasscode", method: "setDevicePasscode", onResponse: "handleSetDevicePasscode" }

			]
		},
		{ kind: "PalmService", service: "palm://com.palm.systemservice/wallpaper/", name: "importWallpaper", method: "importWallpaper", onResponse: "handleImportWallpaper" },
		// [Lunacy] The layout setting lives on Lunacy's own service.
		{
			kind: "PalmService", service: "palm://org.webosarchive.lunacy/", components: [
				{ name: "getEnvironment", method: "system/getEnvironment", onResponse: "handleGetEnvironment" },
				{ name: "setLayout", method: "system/setLayout", onResponse: "handleSetLayout" },
				{ name: "setHostWallpaper", method: "system/setHostWallpaper", onResponse: "handleSetHostWallpaper" },
				{ name: "setNotificationIcons", method: "system/setNotificationIcons", onResponse: "handleSetNotificationIcons" },
				{ name: "setSpunOutCards", method: "system/setSpunOutCards", onResponse: "handleSetCards" },
				{ name: "setAndroidCards", method: "system/setAndroidCards", onResponse: "handleSetCards" },
				{ name: "setCardNotifications", method: "system/setCardNotifications", onResponse: "handleSetCardNotifications" },
				{ name: "openAndroidSettings", method: "android/openSettings", onResponse: "handleOpenAndroidSettings" }
			]
		},
		// [Lunacy] First Use's Android cards page, on its own.
		{ kind: "PalmService", name: "launchFirstUse", service: "palm://com.palm.applicationManager/", method: "launch" },
		// [Lunacy] Back from Android's Notification access screen: the switch shows what was chosen there.
		{ kind: "ApplicationEvents", onWindowActivated: "refreshEnvironment" },
		{ name: 'imagePicker', kind: "FilePicker", fileType: ["image"], onPickFile: "selectedImageFile" },
		{ kind: "SetPasswordDialog", lazy: false, onCancel: "handleSetPasswordCancel", onDone: "handleSetPasswordDone" },
		{ kind: "PasswordUnlock", lazy: false, onCancelClick: "handleSetPasswordCancel", onPasswordVerified: "handleVerifyPasswordDone" },

		{
			kind: "Popup", dismissWithClick: false, lazy: false, name: "secPops", width: "360px", height: "360px", className: "cust-enyo-popup",
			components: [
				{
					kind: enyo.VFlexBox, width: "320px", height: "325px", components: [
						{
							kind: "Pane", height: "100%", flex: 1, components: [
								{ name: "pinUnlock", kind: "PinUnlock", onCancelClick: "handleSetPinCancel", onSetPinSuccess: "handleSetPinSuccess", onPinVerified: "handlePinVerified" },
							]
						}
					]
				}
			]
		},
		{
			kind: "AppMenu", components: [
				{ kind: "HelpMenu", target: "http://help.palm.com/screen/index.html" }
			]
		},
	],
	availableLockTimers: [
		{ caption: $L('Screen turns off'), value: 0 },
		{ caption: $L('30 seconds'), value: 30 },
		{ caption: $L('1 minute'), value: 60 },
		{ caption: $L('2 minutes'), value: 120 },
		{ caption: $L('3 minutes'), value: 180 },
		{ caption: $L('5 minutes'), value: 300 },
		{ caption: $L('10 minutes'), value: 600 },
		{ caption: $L('30 minutes'), value: 1800 }
	],
	create: function () {
		this.inherited(arguments);
		this.$.getPreferencesSpinner.show();
		this.$.getSecurityPolicy.call();
		this.$.getEnvironment.call({});
		this.$.lockTimerOptions.setItems(this.availableLockTimers);

		this.currentSecurity = 'none';
		this.requiredLockMode == "password"
	},
	showPrefView: function () {
		//All prefs query done. Remove Spinner.
		this.$.pane.selectViewByName("prefView");
		setTimeout(enyo.bind(this.$.getPreferencesSpinner, "hide"), 1000);
	},
	handleGetSystemPref: function (inSender, inResponse) {

		if (inResponse.sysUiEnableNextPrevGestures != undefined) {
			this.$.enablegesture.setState(inResponse.sysUiEnableNextPrevGestures);
		}

		if (inResponse.enableALS != undefined) {
			this.$.autodim.setState(inResponse.enableALS);
		}

		if (inResponse.BlinkNotifications != undefined) {
			this.$.blinknotification.setState(inResponse.BlinkNotifications);
		}

		//Demo Device -- Hide the PIN / Password options.
		if (inResponse.onDeviceDemoRunning != undefined && inResponse.onDeviceDemoRunning === true) {
			this.$.securityOptions.setValue('none');
			this.$.securityOptions.setItems([{ caption: $L('Off'), value: 'none' }]);
		}
		setTimeout(enyo.bind(this, "showPrefView"), 500);
	},
	handleGetProperty: function (inSender, inResponse) {
		this.$.displayTimer.setValue(inResponse.timeout);
		this.$.brightnessSlider.setPosition(inResponse.maximumBrightness);
		this.$.getSystemPreferences.call({ keys: ["sysUiEnableNextPrevGestures", "BlinkNotifications", "onDeviceDemoRunning", "enableALS"] });
	},
	// [Lunacy] The layout: what the shell decided and why, and the owner's word over it.
	handleGetEnvironment: function (inSender, inResponse) {
		// [Lunacy] Blink Notifications, on a device with a notification light.
		if (inResponse && inResponse.notificationLight !== undefined) {
			this.$.blinkGroup.setShowing(inResponse.notificationLight === true);
			this.$.blinkText.setShowing(inResponse.notificationLight === true);
		}
		// [Lunacy] Each of Android's own settings shows where the environment has it.
		var has = function (k) { return !!inResponse && inResponse[k] !== undefined; };
		this.$.hostWallpaperItem.setShowing(has("hostWallpaper"));
		this.$.hostWallpaperText.setShowing(has("hostWallpaper"));
		this.$.notificationsGroup.setShowing(has("colourNotificationIcons") || has("androidNotifications"));
		this.$.androidNotificationsText.setShowing(has("androidNotifications"));
		this.$.edgeSwipeText.setShowing(has("navigationMode"));
		this.$.spunOutGroup.setShowing(has("spunOutCards"));
		this.$.spunOutText.setShowing(has("spunOutCards"));
		// [Lunacy] Notifications in Cards is a part of Android Cards: shown while they are chosen.
		var cardsOn = !!inResponse && inResponse.spunOutCards === true && has("cardNotifications");
		this.$.cardNotificationsItem.setShowing(cardsOn);
		this.$.layoutGroup.setShowing(has("layout"));
		// [Lunacy] Palm's own rows go only where the environment says it has no screen to set or lock.
		this.$.screenGroup.setShowing(!inResponse || inResponse.screenSettings !== false);
		this.$.secureUnlockGroup.setShowing(!inResponse || inResponse.secureUnlock !== false);
		this.$.layoutText.setShowing(has("layout"));
		if (inResponse && inResponse.hostWallpaper !== undefined) {
			this.$.hostWallpaper.setState(inResponse.hostWallpaper);
		}
		if (has("spunOutCards")) { this.showCards(inResponse.spunOutCards, inResponse.androidCards); }
		if (inResponse && inResponse.cardNotifications !== undefined) {
			this.$.cardNotifications.setState(inResponse.cardNotifications);
		}
		if (inResponse && inResponse.colourNotificationIcons !== undefined) {
			this.$.colourNotificationIcons.setState(inResponse.colourNotificationIcons);
		}
		if (inResponse && inResponse.androidNotifications !== undefined) {
			this.$.androidNotifications.setState(inResponse.androidNotifications);
		}
		// [Lunacy] Android's gesture navigation has the side edges for its back gesture. The toggle
		// stays free (codepoet, 2026-12-07): it is kept for three-button navigation. Off, Android's
		// back gesture is first the app's back gesture (ShellChrome.backPressed, codepoet 2026-12-09).
		if (inResponse && inResponse.navigationMode !== undefined) {
			var gesture = inResponse.navigationMode == "gesture";
			this.$.edgeSwipeText.setContent(gesture ?
				$L("Android gesture navigation is on: when Edge Swipe for Home is on, a left or right edge swipe will be interpreted as a webOS Home gesture. When it's off, it will be interpreted as a webOS Back gesture.") :
				$L("Android gesture navigation is off: when Edge Swipe for Home is on, a left or right edge swipe will be interpreted as a webOS Home gesture. When it's off, it will be interpreted as a webOS Back gesture."));
		}
		var y = inResponse && inResponse.layout;
		if (!y) { return; }
		var name = { phone: $L("phone"), tablet: $L("tablet") };
		this.$.layoutSelector.setValue(y.setting || "auto");
		this.$.layoutText.setContent($L("This device was detected as a") + " " + (name[y.detected] || y.detected) + ", " +
			$L("if things don't look right, change this setting to force a mode. Lunacy will restart to apply."));
	},
	handleLayoutChange: function (inSender, inValue) {
		this.$.setLayout.call({ layout: inValue });
	},
	handleSetLayout: function (inSender, inResponse) {
		if (!inResponse || !inResponse.returnValue) {
			this.showDialog((inResponse && inResponse.errorText) || $L("Unable to set the layout"));
			this.$.getEnvironment.call({});
		}
	},
	// [Lunacy] Android's wallpaper following webOS's.
	toggleHostWallpaper: function (inSender, inEvent) {
		this.$.setHostWallpaper.call({ on: inSender.getState() });
	},
	handleSetHostWallpaper: function (inSender, inResponse) {
		if (!inResponse || !inResponse.returnValue) {
			this.showDialog((inResponse && inResponse.errorText) || $L("Unable to set Android's wallpaper"));
			this.$.getEnvironment.call({});
		}
	},
	// [Lunacy] The Cards setting, from the two things it stands for: inSpunOut, webOS apps as
	// Android's cards, and inAndroid, Android's apps in webOS cards (undefined before Android 14).
	showCards: function (inSpunOut, inAndroid) {
		if (inAndroid && !this.androidCardsOffered) {
			this.androidCardsOffered = true;
			this.$.cardsSelector.setItems([
				{ caption: $L('webOS Cards'), value: 'webos' },
				{ caption: $L('Android Cards'), value: 'android' },
				{ caption: $L('webOS Cards + Android Apps'), value: 'webosandroid' }
			]);
			// The footnote's last sentence is for the third choice, which only Android 14 and later have.
			this.$.spunOutText.setContent($L("webOS Cards shows Lunacy cards for webOS apps only (default). Android Cards shows webOS apps in the Android task view. webOS Cards + Android Apps requires Shizuku, and shows both webOS and Android apps in the Lunacy card view."));
		}
		this.cards = inSpunOut ? "android" : inAndroid && inAndroid.on ? "webosandroid" : "webos";
		this.$.cardsSelector.setValue(this.cards);
		var left = inAndroid && inAndroid.on && !inAndroid.granted && {
			missing: $L("Shizuku-Next isn't installed"), other: $L("Another Shizuku is installed"),
			stopped: $L("Lunacy can't reach Shizuku-Next"), allow: $L("Shizuku-Next hasn't allowed Lunacy"),
			refused: $L("Shizuku-Next hasn't allowed Lunacy"), start: inAndroid.trouble && $L("Shizuku-Next can't help Lunacy")
		}[inAndroid.stage];
		this.$.shizukuText.setContent(left || "");
		this.$.shizukuItem.setShowing(!!left);
		// Android's apps just chosen, and not working yet: straight to First Use's page, which says what is left.
		var setUp = this.androidCardsSetUp;
		this.androidCardsSetUp = false;
		if (setUp && inAndroid && inAndroid.on && !inAndroid.granted && inAndroid.stage != "start") {
			this.setUpShizuku();
		}
	},
	setUpShizuku: function () {
		this.$.launchFirstUse.call({ id: "org.webosarchive.lunacy.firstuse", params: { only: "androidCards" } });
	},
	// [Lunacy] Either kind turned on turns the other off (SpunOutCards, AndroidCards), so webOS's
	// own, neither, is the one that was on turned off.
	handleCardsChange: function (inSender, inValue) {
		var was = this.cards;
		this.cards = inValue;
		this.androidCardsSetUp = inValue == "webosandroid";
		if (inValue == "android") {
			this.$.setSpunOutCards.call({ on: true });
		} else if (inValue == "webosandroid") {
			this.$.setAndroidCards.call({ on: true });
		} else if (was == "webosandroid") {
			this.$.setAndroidCards.call({ on: false });
		} else {
			this.$.setSpunOutCards.call({ on: false });
		}
	},
	// The setting and the footnotes follow what Lunacy says back.
	handleSetCards: function (inSender, inResponse) {
		if (!inResponse || !inResponse.returnValue) {
			this.androidCardsSetUp = false;
			this.showDialog((inResponse && inResponse.errorText) || $L("Unable to change where cards open"));
		}
		this.$.getEnvironment.call({});
	},
	// [Lunacy] Dashboards and alerts in the card in front.
	toggleCardNotifications: function (inSender, inEvent) {
		this.$.setCardNotifications.call({ on: inSender.getState() });
	},
	handleSetCardNotifications: function (inSender, inResponse) {
		if (!inResponse || !inResponse.returnValue) {
			this.showDialog((inResponse && inResponse.errorText) || $L("Unable to turn notifications in cards on or off"));
		}
		this.$.getEnvironment.call({});
	},
	// [Lunacy] Notification icons in colour or grey.
	toggleNotificationIcons: function (inSender, inEvent) {
		this.$.setNotificationIcons.call({ colour: inSender.getState() });
	},
	handleSetNotificationIcons: function (inSender, inResponse) {
		if (!inResponse || !inResponse.returnValue) {
			this.showDialog((inResponse && inResponse.errorText) || $L("Unable to set the notification icons"));
			this.$.getEnvironment.call({});
		}
	},
	// [Lunacy] Android's notifications: Android alone grants Lunacy access, on its own screen.
	toggleAndroidNotifications: function (inSender, inEvent) {
		this.$.openAndroidSettings.call({ panel: "notificationaccess" });
	},
	handleOpenAndroidSettings: function (inSender, inResponse) {
		if (!inResponse || !inResponse.returnValue) {
			this.showDialog((inResponse && inResponse.errorText) || $L("Unable to open Android's Notification access settings"));
		}
		this.$.getEnvironment.call({});
	},
	refreshEnvironment: function () {
		this.$.getEnvironment.call({});
	},
	launchFilePicker: function (inSender, inEvent) {
		this.$.imagePicker.pickFile();
	},
	toggleAutoDim: function (inSender, inEvent) {
		var state = inSender.getState();
		this.$.setSystemPreferences.call({ enableALS: state });
	},
	toggleEnableGesture: function (inSender, inEvent) {
		var state = inSender.getState();
		this.$.setSystemPreferences.call({ sysUiEnableNextPrevGestures: state });
	},
	toggleBlinkNotification: function (inSender, inEvent) {
		var state = inSender.getState();
		this.$.setSystemPreferences.call({ BlinkNotifications: state });
	},
	handleSetSystemPref: function (inSender, inResponse) {
		if (!inResponse.returnValue)
			this.showDialog($L("Unable to set preference"));
	},
	brightnessChange: function (inSender, inPosition) {
		this.$.setProperty.call({ maximumBrightness: parseInt(inPosition) });
	},
	handleDisplayTimerChange: function (inSender, inValue) {
		this.$.setProperty.call({ timeout: parseInt(inValue) });
	},
	handleImportWallpaper: function (inSender, inResponse) {
		if (inResponse.wallpaper)
			this.$.setSystemPreferences.call({ "wallpaper": inResponse.wallpaper });
	},
	selectedImageFile: function (inSender, response) {
		if (response && response.length == 0)
			return;
		var params = { "target": encodeURIComponent(response[0].fullPath) };

		/*var cropInfoWindow = response[0].cropInfo;
		
		if(cropInfoWindow) {
			if(cropInfoWindow.scale)
				params["scale"] = cropInfoWindow.scale;
			
			if(cropInfoWindow.focusX)
				params["focusX"] = cropInfoWindow.focusX;
			
			if(cropInfoWindow.focusY)
				params["focusY"] = cropInfoWindow.focusY;
		}*/
		this.$.importWallpaper.call(params);
	},
	handleSecurityPolicy: function (inSender, inResponse) {

		if (inResponse.returnValue && inResponse.policy) {
			this.parseSecurityPolicy(inResponse.policy);
		}
		else {
			this.securityPolicy = false;
		}
		this.$.getSystemLockoutTimer.call({ keys: ["lockTimeout"] });
		this.$.getDeviceLockMode.call();
	},

	parseSecurityPolicy: function (policy) {

		//save the policy
		this.securityPolicyObj = policy;

		//Find out if the Lock Timer is set.
		if (policy.inactivityInSeconds !== undefined) {
			this.securityPolicyInactivityTimer = policy.inactivityInSeconds;
		}
		else {
			this.securityPolicyInactivityTimer = 0;
		}

		//Find out the password policies and get the password message.
		if (policy.password && policy.password.enabled) {
			this.securityPolicy = true;
			//Remove the 'Off' from the list option, if the policy requires PIN or Password.
			if (policy.password.alphaNumeric === false) {
				this.requiredLockMode = "PinOrPass";
				//	this.$.securityOptions.setItems([{caption: $L('Simple PIN'), value:'pin'},
				//               					{caption: $L('Password'), value:'password'}]);
			}

			this.$.passwordUnlock.setSecurityPolicyState("active");
			this.$.setPasswordDialog.setPolicy(policy.password);
			this.$.pinUnlock.setSecurityPolicyState("active");
		}
		else {
			//Password not enforced.
			this.securityPolicy = false;
		}
		//Find out the Policy Status
		this.policyEnforced = policy.status.enforced;
	},

	handleSystemlockTimeout: function (inSender, inResponse) {

		if (inResponse.lockTimeout !== undefined) {
			this.currentLockTimer = inResponse.lockTimeout;

			if (this.securityPolicyInactivityTimer !== undefined && this.securityPolicy) {
				for (var i = 0; i < this.availableLockTimers.length; i++) {
					if (this.availableLockTimers[i].value > this.securityPolicyInactivityTimer) {
						this.availableLockTimers.splice(i, this.availableLockTimers.length - i);
						break;
					}
				}
				//The last value in the list should be same as the policy inactivity timer value. If not, add it to the list.
				if (this.availableLockTimers[this.availableLockTimers.length - 1].value !== this.securityPolicyInactivityTimer) {
					var obj = {};
					obj.caption = new enyo.g11n.Template($L('#{policyInactivityTimer} minutes')).evaluate({ policyInactivityTimer: this.securityPolicyInactivityTimer / 60 });
					obj.value = this.securityPolicyInactivityTimer;
					this.availableLockTimers.push(obj);
				}
			}
			this.$.lockTimerOptions.setItems(this.availableLockTimers);
			this.$.lockTimerOptions.setValue(this.currentLockTimer);
		}
	},
	handleGetDeviceLockMode: function (inSender, inResponse) {
		this.currentSecurity = inResponse.lockMode || 'none';
		this.showModifyRow();
		this.revertChanges();
		this.$.getProperty.call({ properties: ['timeout', 'maximumBrightness'] });
	},
	showModifyRow: function () {
		if (this.currentSecurity == 'pin' || this.currentSecurity == 'password') {

			if (this.currentSecurity == 'pin') {
				this.$.updateSecurityOption.setContent($L("Change PIN"));
			}
			else {
				this.$.updateSecurityOption.setContent($L("Change Password"));
			}

			if (this.securityPolicy) {
				if (!this.policyEnforced) {
					if (this.requiredLockMode == "password") {
						this.$.securityOptions.setItems([{ caption: $L('Simple PIN'), value: 'pin' },
						{ caption: $L('Password'), value: 'password' }]);
						if (this.currentSecurity == 'pin')
							this.$.updateSecurityOption.setShowing(false);
					}
				}
				else {
					if (this.requiredLockMode == "PinOrPass") {
						this.$.securityOptions.setItems([{ caption: $L('Simple PIN'), value: 'pin' },
						{ caption: $L('Password'), value: 'password' }]);

					}
					if (this.securityPolicyObj.password.alphaNumeric) {
						this.$.securityOptions.setShowing(false);
					}
				}
			}
			this.$.securityOptionsItem.removeClass("enyo-single");
			this.$.securityOptionsItem.addClass("enyo-first");
			this.$.updateSecurityOption.setShowing(true);
			this.$.lockTimerOptionsItem.setShowing(true);
		}
		else {
			this.$.updateSecurityOption.setShowing(false);
			this.$.lockTimerOptionsItem.setShowing(false);
			this.$.securityOptionsItem.removeClass("enyo-first");
			this.$.securityOptionsItem.addClass("enyo-single");
			if (this.securityPolicy) {
				if (this.requiredLockMode == "password") {
					this.$.securityOptions.setItems([{ caption: $L('Off'), value: 'none' }, ,
					{ caption: $L('Password'), value: 'password' }]);
				}
			}
		}
		this.$.securityOptions.setValue(this.currentSecurity);
	},
	revertChanges: function () {
		this.$.securityOptions.setValue(this.currentSecurity);
	},
	changeSecurityOption: function (inSender, inValue) {
		this.newSecurity = inValue;

		if (this.currentSecurity === 'none') {
			this.changeSecureLock(this.newSecurity);
		}
		else if (this.currentSecurity === 'pin') {
			this.$.pinUnlock.setPinSet(false);
			this.$.secPops.openAtCenter();
		}
		else if (this.currentSecurity === 'password') {
			this.$.passwordUnlock.openAtCenter();
		}
	},
	changeSecureLock: function (newSetting) {
		if (newSetting == 'pin') {
			this.$.pinUnlock.setPinSet(true);
			this.$.secPops.openAtCenter();
		}
		else if (newSetting == 'password') {
			this.$.setPasswordDialog.openAtCenter();
		}
		else {
			this.currentSecurity = 'none';
			this.$.setDevicePasscode.call({ passCode: '', lockMode: 'none' });
			this.showModifyRow();
		}
	},
	updateSecuritySetting: function (inSender, inEvent) {
		if (this.currentSecurity == 'pin') {
			this.$.pinUnlock.setPinSet(false);
			this.$.secPops.openAtCenter();
			this.newSecurity = "pin";
		}
		else if (this.currentSecurity == 'password') {
			this.$.passwordUnlock.openAtCenter();
			this.newSecurity = "password";
		}
	},
	changeLockTimerOption: function (inSender, inValue) {
		this.$.setSystemPreferences.call({ lockTimeout: inValue });
	},
	handleSetPinCancel: function () {
		this.$.secPops.close();
		this.revertChanges();
	},
	handleSetPinSuccess: function () {
		this.currentSecurity = 'pin';
		this.$.secPops.close();
		this.showModifyRow();
	},
	handlePinVerified: function () {
		this.$.secPops.close();
		this.changeSecureLock(this.newSecurity);
	},
	handleSetPasswordCancel: function () {
		//revert security options
		this.$.passwordUnlock.close();
		this.revertChanges();
	},
	handleSetPasswordDone: function () {
		this.$.setPasswordDialog.close();
		this.currentSecurity = 'password';
		this.showModifyRow();
	},
	handleVerifyPasswordDone: function (inSender, inEvent) {
		this.$.passwordUnlock.close();
		this.changeSecureLock(this.newSecurity);
	},
	cancelPin: function () {
		//revert security options
		this.$.secPops.close();
	},
	showDialog: function (errMsg) {
		this.$.errorMsg.setContent(errMsg);
		this.$.dialog.open();
	},
	closeDialog: function (inSender, inEvent) {
		this.$.dialog.close();
	}
});
