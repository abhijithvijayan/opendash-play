package com.shilapi.xcertplay

import android.content.Context
import com.shilapi.xcertplay.orchestration.CarPlayTransport
import com.shilapi.xcertplay.orchestration.ManualHotspotValidation
import com.shilapi.xcertplay.orchestration.MfiTarget
import com.shilapi.xcertplay.orchestration.WirelessHotspotMode

/**
 * What a scooter allows. Its USB port cannot be reached without taking the scooter apart, and there is no
 * CH341 or I2C authentication chip, so CarPlay is always wireless with the built-in identity. The saved
 * upstream settings stay readable, but every read of them returns these values.
 */
internal object ScooterConnection {
    val TRANSPORT = CarPlayTransport.WIRELESS
    val MFI_TARGET = MfiTarget.LOCAL
    /** The name the iPhone shows for the scooter: CarPlay's tile, the accessory and its maker. */
    const val ACCESSORY_NAME = "OpenDash"

    private const val AIRPLAY_PREFS = "xcertplay_airplay"
    private const val DIPLAY_PREFS = "diplay"
    private const val KEY_APPLIED = "scooter_wireless_applied"

    /**
     * Once per install: a rider who saved USB (or "last used" after a USB start, or a wireless switch turned
     * off) goes back to wireless over Wi-Fi Direct. Saved hotspot details are never touched, and a hotspot
     * choice with a usable name and password is kept: it may be what works on that scooter.
     */
    fun migrate(context: Context) {
        val airplay = context.getSharedPreferences(AIRPLAY_PREFS, Context.MODE_PRIVATE)
        if (airplay.getBoolean(KEY_APPLIED, false)) return
        val diplay = context.getSharedPreferences(DIPLAY_PREFS, Context.MODE_PRIVATE)
        val wirelessSaved = airplay.getBoolean("wireless_enabled", true)
        val mode = diplay.getString("default_connection_mode", null)
        val wasUsb = mode == "usb" || (!wirelessSaved && mode != "wireless")
        if (wasUsb) {
            val stored = WirelessHotspotMode.entries.firstOrNull { it.name == airplay.getString("wireless_hotspot_mode", null) }
            val workingHotspot = stored == WirelessHotspotMode.MANUAL && ManualHotspotValidation.error(
                AirPlayPersistence.loadManualHotspotSsid(context),
                AirPlayPersistence.loadManualHotspotPassphrase(context),
            ) == null
            if (!workingHotspot) airplay.edit().putString("wireless_hotspot_mode", WirelessHotspotMode.WIFI_P2P.name).apply()
        }
        diplay.edit().putString("default_connection_mode", DefaultConnectionMode.WIRELESS.key).apply()
        airplay.edit()
            .putBoolean("wireless_enabled", true)
            .putString("mfi_target", MFI_TARGET.name)
            .putBoolean(KEY_APPLIED, true)
            .apply()
    }
}
