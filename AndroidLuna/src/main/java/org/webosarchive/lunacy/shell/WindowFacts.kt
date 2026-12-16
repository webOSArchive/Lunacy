package org.webosarchive.lunacy.shell

import android.content.Context
import org.json.JSONObject
import org.webosarchive.lunacy.card.DeviceProfile
import org.webosarchive.lunacy.card.EmulatedCard
import org.webosarchive.lunacy.card.FixedViewport
import org.webosarchive.lunacy.card.FormFactor
import org.webosarchive.lunacy.card.forScreen
import org.webosarchive.lunacy.card.serial

/**
 * What a window is told about the device and its screen (WindowHost's deviceInfo, screenSize,
 * the orientations and the locale), for the screen [context] is on, at [density] Android px
 * per TouchPad px. The shell's and the spun-out cards' alike (LunaSystem.Front).
 */
class WindowFacts(private val context: Context, private val density: () -> Float) {
    private val profile get() = DeviceProfile.forScreen(context)

    private fun realMetrics() = android.util.DisplayMetrics().also {
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(it)
    }

    /**
     * The device an app sees. Which one is DeviceProfile's decision - a TouchPad on a
     * tablet-sized screen, a Pre3 on a phone - and everything else an app can look at (the
     * user agent, the system properties, X-Palm-Carrier) comes from the same place, so they
     * can never disagree.
     *
     * Like a TouchPad's, this doesn't change when the screen turns: the device reports
     * 1024 x 768 in both orientations. So the screen's long side is the width here too, and a
     * page that read deviceInfo at load never goes stale. Rotation reaches apps through
     * PalmSystem.screenOrientation and the window's own resize, as it did on webOS. The sizes
     * are this screen's real ones: a TouchPad reported its own screen, and an app that lays
     * out from them should use the room it actually has.
     */
    fun deviceInfo(emulated: Boolean): String {
        // In TouchPad px, the unit apps lay out in.
        val dm = realMetrics().apply { density = this@WindowFacts.density() }
        val long = (maxOf(dm.widthPixels, dm.heightPixels) / dm.density).toInt()
        val short = (minOf(dm.widthPixels, dm.heightPixels) / dm.density).toInt()
        val d = profile
        // Which side the device calls its width: a TouchPad names its screen 1024 x 768, a
        // Pre3 names its own 480 x 800. Measured on both (Docs/pre3.md).
        var w = if (d.naturalLandscape) long else short
        var h = if (d.naturalLandscape) short else long
        var minCardHeight = d.minimumCardHeight
        var rows = d.touchableRows
        // An app that never said it was laid out for a tablet is told about the phone-sized
        // card it is running in, not about the screen. Measured on the reference TouchPad
        // (EmulatedCard): 320 x 480, a 452-high card and 8 touchable rows. Everything else -
        // the model, the version, the serial - is the device's own, as it is there.
        if (emulated) {
            w = EmulatedCard.WIDTH
            h = EmulatedCard.HEIGHT
            minCardHeight = EmulatedCard.MINIMUM_CARD_HEIGHT
            rows = EmulatedCard.TOUCHABLE_ROWS
        }
        return JSONObject(mapOf(
            "modelName" to d.modelName, "modelNameAscii" to d.modelNameAscii,
            "platformVersion" to d.platformVersion, "platformVersionMajor" to d.platformVersionMajor,
            "platformVersionMinor" to d.platformVersionMinor, "platformVersionDot" to d.platformVersionDot,
            "carrierName" to d.carrierName,
            "serialNumber" to DeviceProfile.serial(context, d),
            "screenWidth" to w, "screenHeight" to h,
            "minimumCardWidth" to w, "minimumCardHeight" to minCardHeight,
            "maximumCardWidth" to w, "maximumCardHeight" to h - d.positiveSpaceTopPadding,
            "touchableRows" to rows,
            "keyboardAvailable" to d.keyboardAvailable, "keyboardSlider" to d.keyboardSlider,
            "keyboardType" to d.keyboardType,
            "wifiAvailable" to true, "bluetoothAvailable" to d.bluetoothAvailable,
            // The TouchPad has this member between bluetoothAvailable and coreNaviButton; the
            // Pre3 hasn't got it at all, and a page that enumerates deviceInfo would see it.
            *(if (d.reportsCarrierAvailable) arrayOf("carrierAvailable" to d.carrierAvailable) else emptyArray()),
            "coreNaviButton" to d.coreNaviButton, "swappableBattery" to d.swappableBattery,
            // True on both reference devices, and Lunacy has dock mode: the Exhibition app
            // puts the shell into it, and Android's screen saver starts it.
            "dockModeEnabled" to true,
        )).toString()
    }

    /**
     * PalmSystem's locale fields and clock format. webOS reported what the device was set to,
     * so these follow Android's settings: an app that formats a date or a time gets the same
     * answer as the shell's own clock.
     */
    fun localeInfo(): String {
        val locale = context.resources.configuration.locale
        val language = locale.language.lowercase().ifEmpty { "en" }
        val country = locale.country.lowercase().ifEmpty { "us" }
        return JSONObject()
            .put("locale", language + "_" + country)
            .put("localeRegion", country)
            .put("phoneRegion", country)
            .put("timeFormat", if (android.text.format.DateFormat.is24HourFormat(context)) "HH24" else "HH12")
            .toString()
    }

    /**
     * webOS's screen orientation. The reference TouchPad reports "right" in landscape and
     * "up" in portrait (Docs/spike-1.md): its panel is portrait, as this tablet's is, so
     * Android's display rotation maps straight onto webOS's strings.
     */
    fun screenOrientation(): String {
        @Suppress("DEPRECATION")
        return when ((context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.rotation) {
            android.view.Surface.ROTATION_90 -> "left"
            android.view.Surface.ROTATION_180 -> "down"
            android.view.Surface.ROTATION_270 -> "right"
            else -> "up"
        }
    }

    /**
     * webOS's window orientation, which is the screen's turned by where this device's home
     * button would be. LunaSysMgr kept the two apart and so does Lunacy: an app reads
     * `PalmSystem.screenOrientation` for the screen and `PalmSystem.windowOrientation` for
     * the window, and a Mojo app branches on the second. See [DeviceProfile.windowOrientationFor].
     */
    fun windowOrientation(emulated: Boolean): String =
        // An emulated card is drawn upright whichever way the tablet is held, and the
        // reference device reports it as "up" where a full card in the same orientation
        // reports "right".
        if (emulated) "up" else profile.windowOrientationFor(screenOrientation())

    /**
     * The display in webOS pixels, the way round it is now. `getRealMetrics` follows the
     * rotation, so this turns with the screen the way a device's `screen.width` did: the
     * reference TouchPad, in portrait, reported 768 x 1024 where its `deviceInfo` says
     * 1024 x 768 whichever way up it is.
     */
    fun screenSize(emulated: Boolean): String {
        if (emulated) {
            return JSONObject()
                .put("width", EmulatedCard.WIDTH)
                .put("height", EmulatedCard.HEIGHT)
                .toString()
        }
        val dm = realMetrics()
        return JSONObject()
            .put("width", Math.round(dm.widthPixels / density()))
            .put("height", Math.round(dm.heightPixels / density()))
            .toString()
    }

    // A phone's: a tablet's card is a TouchPad's size already, and its landscape card, shorter
    // than the 640 px a phone's shorter side is laid out at, would otherwise be shrunk.
    fun fixedViewportWidth(appId: String) =
        if (FormFactor.isPhone(context) && FixedViewport.isOn(context, appId))
            FormFactor.appLayoutWidth(context) else 0
}
