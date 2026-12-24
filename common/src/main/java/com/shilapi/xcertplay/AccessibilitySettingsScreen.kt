package com.shilapi.xcertplay

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Opens Android's accessibility settings, where the wheel key service is switched on by hand. */
internal object AccessibilitySettingsScreen {
    /** BYD's settings app does not answer the standard action but has its own screen (#409). */
    private val SCREENS = listOf(
        ComponentName("com.byd.systemsettings", "com.byd.systemsettings.accessibility.AccessibilityMainActivity"),
        ComponentName("com.android.settings", "com.android.settings.Settings\$AccessibilitySettingsActivity"),
    )

    fun open(context: Context): Boolean =
        (listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) + SCREENS.map { Intent().setComponent(it) })
            .any { intent ->
                runCatching {
                    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }
}
