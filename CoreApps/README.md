# Core apps

The webOS apps Lunacy bundles, one folder per app id, each as it is installed under
`/usr/palm/applications`. They live outside the shell so they can be compared with and shared
with other webOS platforms, LuneOS among them. The build copies this folder into the APK at
`assets/apps/` (`bundleCoreApps` in [AndroidLuna/build.gradle.kts](../AndroidLuna/build.gradle.kts)).

Every app carries a NOTICE: where it came from, its licence or abandonware status, and any
change Lunacy made to it. Rule 5 in [CLAUDE.md](../CLAUDE.md) keeps installed apps as packaged.
The only exceptions are Email, Screen & Lock, Web's narrow layout, Contacts' narrow layout, Calendar's Android reminders switch, Calendar's Pre3 layout, Help's tablet test and Location Services' hidden data-collection switch and System Updates' GitHub release text, which codepoet approved,
and each of those changes is marked `[Lunacy]` in its source.

| App | Id | Version | From |
|---|---|---|---|
| Accounts | `com.palm.app.accounts` | 3.1.1 | Open webOS (Apache 2.0), as on the reference TouchPad (webOS CE 3.1.0) |
| Bluetooth | `com.palm.app.bluetooth` | 1.0.0 | Lunacy's shortcut to Android's Bluetooth settings |
| Web | `com.palm.app.browser` | 1.0.0 | Palm, from the reference TouchPad (abandonware) |
| Calculator | `com.palm.app.calculator` | 3.2.0 | webOS Archive's modernized Calculator (webOS CE) |
| Calendar | `com.palm.app.calendar` | 3.2.0 | webOS Archive's modernized Calendar, from the webOS CE tree |
| Clock | `com.palm.app.clock` | 3.1.1904 | Palm, HP webOS 3.x (abandonware) |
| Android | `org.webosarchive.lunacy.androidaccount` | 1.0.0 | Lunacy's own: the hidden page and account type that mirror Android's contacts and calendars into Contacts and Calendar |
| Sync Status | `org.webosarchive.lunacy.syncstatus` | 1.0.0 | Lunacy's own: hidden and headless, hosts Enyo's SyncUI sync dashboard as webOS's System UI did |
| Sign In | `org.webosarchive.lunacy.signin` | 1.0.0 | Lunacy's own: the hidden page and account types that sign Google and Microsoft mail in with OAuth ([oauth.md](../Docs/oauth.md)) |
| Contacts | `com.palm.app.contacts` | 3.2.0 | webOS Archive's modernized Contacts, from the webOS CE tree |
| Date & Time | `com.palm.app.dateandtime` | 1.0.0 | Lunacy's shortcut to Android's date and time settings |
| Device Info | `com.palm.app.deviceinfo` | 1.0.0 | Lunacy's own, in Palm's look |
| Email | `com.palm.app.email` | 3.0.13600 | Palm, HP webOS 3.x (abandonware), with Lunacy's phone-layout changes |
| App Catalog | `com.palm.app.enyo-findapps` | 6.3.3000 | webOS Archive's restoration of the TouchPad's own |
| Exhibition | `com.palm.app.exhibitionpreferences` | 1.0.0 | Palm, HP webOS 3.x (abandonware) |
| Help | `com.palm.app.help` | 2.0.0 | Palm, HP webOS 3.x, content host moved to help.webosarchive.org |
| Messaging | `com.palm.app.messaging` | 3.2.0 | Palm, HP webOS 3.0.5 (abandonware), with the webOS CE project's changes |
| Location Services | `com.palm.app.location` | (none in its appinfo) | Palm, from the reference TouchPad (abandonware), with Lunacy's change; sets what webOS apps and sites get from Lunacy's location service |
| System Updates | `com.palm.app.updates` | 1.1.0 | HP, from the reference TouchPad (abandonware), with Lunacy's changes; Lunacy's releases on GitHub |
| System Alerts | `org.webosarchive.lunacy.systemalerts` | 1.0.0 | Lunacy's own: hidden and headless, opens webOS SystemUI's popup alerts (the location question) |
| Memos | `com.palm.app.notes` | 3.0.20 | Palm, HP webOS 3.x (abandonware) |
| Photos & Videos | `com.palm.app.photos` | 3.2.0 | webOS Archive's modernized Photos & Videos (rotate and crop), from the webOS CE tree |
| Regional Settings | `com.palm.app.languagepicker` | 1.0.0 | Lunacy's shortcut to Android's language settings |
| Just Type | `com.palm.app.searchpreferences` | 1.0.0 | Palm, from the reference TouchPad (abandonware): what Just Type offers |
| Screen & Lock | `com.palm.app.screenlock` | 1.0.0 | Palm, HP webOS 3.x (abandonware), with Lunacy's changes |
| Sounds & Alerts | `com.palm.app.soundsandalerts` | 1.1.0 | Lunacy's own, in Palm's look |
| Software Manager | `com.palm.app.swmanager` | 1.0.0 | Lunacy's own, in Palm's look: shows or hides each launcher app ([luna-deltas A25](../Docs/luna-deltas.md)) |
| Video Player | `com.palm.app.videoplayer` | 1.0.0 | Palm, HP webOS 3.x (abandonware); no icon, launched by other apps |
| Wi-Fi | `com.palm.app.wifi` | 1.0.0 | Lunacy's shortcut to Android's Wi-Fi settings |
| First Use | `org.webosarchive.lunacy.firstuse` | 1.0.0 | Lunacy's own, in Palm's First Use look; no icon |
| Mojo SystemUI | `com.palm.mojo-systemui` | 1.0.0 | Palm, HP webOS 3.0.5 (abandonware), with webOS CE's appinfo: Mojo's cross-app scenes (`Mojo.FilePicker`); hidden and headless |
| Android Notifications | `org.webosarchive.lunacy.notifications` | 1.0.0 | Lunacy's own: Android's notifications as Enyo dashboards ([luna-deltas B14](../Docs/luna-deltas.md)); headless, no icon |

These folders hold only the apps. The services they talk to (mail, Exchange, calendar,
contacts, accounts, photos) are the TouchPad's own (Photos' edit service is webOS CE's), laid into Lunacy's webOS root by
[AndroidLuna/fetch-assets.sh](../AndroidLuna/fetch-assets.sh) (see
[Docs/dev-workflow.md](../Docs/dev-workflow.md)).
