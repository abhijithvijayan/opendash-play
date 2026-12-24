package com.shilapi.xcertplay

import android.content.Context
import com.shilapi.xcertplay.orchestration.MfiTarget
import com.shilapi.xcertplay.orchestration.WirelessHotspotMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class ScooterConnectionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val airplay get() = context.getSharedPreferences("xcertplay_airplay", Context.MODE_PRIVATE)
    private val diplay get() = context.getSharedPreferences("diplay", Context.MODE_PRIVATE)

    @Before fun clear() {
        airplay.edit().clear().commit()
        diplay.edit().clear().commit()
    }

    @Test fun savedUsbIsNeverReadBack() {
        AirPlayPersistence.saveWirelessEnabled(context, false)
        AirPlayPersistence.saveMfiTarget(context, MfiTarget.USB_CH341)
        DiPlayPreferences.saveDefaultConnectionMode(context, DefaultConnectionMode.USB)
        assertTrue(AirPlayPersistence.loadWirelessEnabled(context))
        assertEquals(MfiTarget.LOCAL, AirPlayPersistence.loadMfiTarget(context))
        assertEquals(DefaultConnectionMode.WIRELESS, DiPlayPreferences.defaultConnectionMode(context))
        assertTrue(DiPlayPreferences.autoConnectWireless(context))
    }

    @Test fun aUsbRiderMovesToWifiDirect() {
        diplay.edit().putString("default_connection_mode", "usb").commit()
        airplay.edit().putBoolean("wireless_enabled", false).putString("mfi_target", "USB_CH341")
            .putString("wireless_hotspot_mode", "EXISTING_WIFI").commit()
        ScooterConnection.migrate(context)
        assertEquals("wireless", diplay.getString("default_connection_mode", null))
        assertEquals(true, airplay.getBoolean("wireless_enabled", false))
        assertEquals("LOCAL", airplay.getString("mfi_target", null))
        assertEquals("WIFI_P2P", airplay.getString("wireless_hotspot_mode", null))
    }

    @Test fun lastUsedAfterAUsbStartMovesToWifiDirect() {
        diplay.edit().putString("default_connection_mode", "last_used").commit()
        airplay.edit().putBoolean("wireless_enabled", false).commit()
        ScooterConnection.migrate(context)
        assertEquals("wireless", diplay.getString("default_connection_mode", null))
        assertEquals(true, airplay.getBoolean("wireless_enabled", false))
        assertEquals(WirelessHotspotMode.WIFI_P2P, AirPlayPersistence.loadWirelessHotspotMode(context))
    }

    @Test fun savedHotspotDetailsStayAndAWorkingHotspotIsKept() {
        airplay.edit().putBoolean("wireless_enabled", false).putString("wireless_hotspot_mode", "MANUAL").commit()
        AirPlayPersistence.saveManualHotspotSsid(context, "Test scooter")
        AirPlayPersistence.saveManualHotspotPassphrase(context, "test-password")
        ScooterConnection.migrate(context)
        assertEquals("MANUAL", airplay.getString("wireless_hotspot_mode", null))
        assertEquals("Test scooter", AirPlayPersistence.loadManualHotspotSsid(context))
        assertEquals("test-password", AirPlayPersistence.loadManualHotspotPassphrase(context))
    }

    @Test fun hotspotDetailsSurviveTheMoveToWifiDirect() {
        airplay.edit().putBoolean("wireless_enabled", false).putString("wireless_hotspot_mode", "MANUAL").commit()
        AirPlayPersistence.saveManualHotspotPassphrase(context, "test-password")
        ScooterConnection.migrate(context)
        assertEquals("WIFI_P2P", airplay.getString("wireless_hotspot_mode", null))
        assertEquals("test-password", AirPlayPersistence.loadManualHotspotPassphrase(context))
    }

    @Test fun aWirelessRiderKeepsTheirConnection() {
        airplay.edit().putString("wireless_hotspot_mode", "EXISTING_WIFI").commit()
        ScooterConnection.migrate(context)
        assertEquals("EXISTING_WIFI", airplay.getString("wireless_hotspot_mode", null))
    }

    @Test fun itRunsOnce() {
        diplay.edit().putString("default_connection_mode", "usb").commit()
        ScooterConnection.migrate(context)
        AirPlayPersistence.saveWirelessHotspotMode(context, WirelessHotspotMode.MANUAL)
        diplay.edit().putString("default_connection_mode", "usb").commit()
        airplay.edit().putBoolean("wireless_enabled", false).commit()
        ScooterConnection.migrate(context)
        assertEquals("usb", diplay.getString("default_connection_mode", null))
        assertEquals(false, airplay.getBoolean("wireless_enabled", true))
        assertEquals("MANUAL", airplay.getString("wireless_hotspot_mode", null))
    }

    @Test fun theIphoneSeesOpenDashWhateverAnUpstreamBuildSaved() {
        AirPlayPersistence.saveOemLabel(context, "BYD")
        AirPlayPersistence.saveManufacturer(context, "DiPlay")
        AirPlayPersistence.saveModel(context, "DiPlay")
        assertEquals("OpenDash", AirPlayPersistence.loadOemLabel(context))
        assertEquals("OpenDash", AirPlayPersistence.loadManufacturer(context))
        assertEquals("OpenPlay", AirPlayPersistence.loadModel(context))
    }
}
