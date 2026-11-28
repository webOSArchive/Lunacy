package org.webosarchive.lunacy.card

import android.content.ComponentName
import android.content.Intent

/** An Android app's component, for the launcher's Android apps (AppInfo.hostApp, in LunaCore). */
val AppInfo.androidComponent: ComponentName? get() = hostApp as? ComponentName

/** How Android's launcher starts [component]: its task brought back as it was left, or a new one. */
fun androidLaunch(component: ComponentName): Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    .setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
