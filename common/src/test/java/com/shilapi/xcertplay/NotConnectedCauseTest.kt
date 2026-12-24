package com.shilapi.xcertplay

import com.shilapi.xcertplay.opendash.OpenDashPlay
import com.shilapi.xcertplay.opendash.OpenDashVehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotConnectedCauseTest {
    @Test fun aMissingPairingComesFirst() {
        assertEquals(NotConnectedCause.PAIR_IPHONE, NotConnectedCause.of(pairedIphone = false, wifiResetRequired = true, noPicture = true))
    }

    @Test fun aStuckGroupAsksForTheWifiReset() {
        assertEquals(NotConnectedCause.RESET_WIFI, NotConnectedCause.of(pairedIphone = true, wifiResetRequired = true, noPicture = true))
    }

    @Test fun noPictureAsksToRestartCarPlay() {
        assertEquals(NotConnectedCause.NO_PICTURE, NotConnectedCause.of(pairedIphone = true, wifiResetRequired = false, noPicture = true))
    }

    @Test fun otherwiseTheIphoneIsToBeKeptReady() {
        assertEquals(NotConnectedCause.KEEP_IPHONE_READY, NotConnectedCause.of(pairedIphone = true, wifiResetRequired = false, noPicture = false))
    }

    @Test fun theCarPlayMenuNeverOpensWhileRiding() {
        assertFalse(OpenDashPlay.menuAllowed(OpenDashVehicle(riding = true)))
        assertTrue(OpenDashPlay.menuAllowed(OpenDashVehicle(riding = false)))
        assertTrue(OpenDashPlay.menuAllowed(OpenDashVehicle()))
        assertTrue(OpenDashPlay.menuAllowed(null))
    }
}
