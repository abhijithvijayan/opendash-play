package com.shilapi.xcertplay.opendash

import com.shilapi.xcertplay.transport.EvChargingConnectors

/** OpenPlay's own credit and source line; English only, as names and addresses are. */
internal object OpenDashPlay {
    const val SOURCE_URL = "https://github.com/abhijithvijayan/opendash-play"
    const val UPSTREAM_URL = "https://github.com/shihabal3amri/DiPlay"

    const val ABOUT = "OpenPlay is the CarPlay receiver for OpenDash, the dashboard for Ola S1 scooters. " +
        "It is based on DiPlay 0.2.23 by shihabal3amri ($UPSTREAM_URL) and, like DiPlay, " +
        "licensed under GPL-3.0.\n\nSource: $SOURCE_URL"

    /**
     * The charging inlets CarPlay is told about. An Ola scooter charges from its own portable
     * charger or an Ola Hypercharger, neither a standard inlet, so with OpenDash linked none is
     * declared rather than BYD's; otherwise the BYD setting, as upstream.
     */
    fun chargingConnectors(openDashLinked: Boolean, byd: () -> EvChargingConnectors): EvChargingConnectors? =
        if (openDashLinked) null else byd()

    /**
     * The CarPlay menu opens only while OpenDash does not say the scooter is moving. Without the link
     * (OpenPlay opened on its own) nothing is known, and the menu opens as upstream.
     */
    fun menuAllowed(vehicle: OpenDashVehicle?): Boolean = vehicle?.riding != true
}
