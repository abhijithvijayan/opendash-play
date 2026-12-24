package com.shilapi.xcertplay.opendash

import com.shilapi.xcertplay.transport.EvChargingConnectors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenDashPlayTest {
    @Test fun aLinkedScooterDeclaresNoStandardConnector() {
        assertNull(OpenDashPlay.chargingConnectors(openDashLinked = true) { error("BYD setting read") })
    }

    @Test fun withoutOpenDashTheBydSettingStands() {
        assertEquals(EvChargingConnectors.GB_T, OpenDashPlay.chargingConnectors(openDashLinked = false) { EvChargingConnectors.GB_T })
    }
}
