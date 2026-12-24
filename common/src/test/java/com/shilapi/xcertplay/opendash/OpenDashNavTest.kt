package com.shilapi.xcertplay.opendash

import `in`.abhijithvijayan.opendash.projection.ProjectionContract
import com.shilapi.xcertplay.glance.CarPlayGlance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class OpenDashNavTest {
    @Test fun appleManeuversMapToTheContract() {
        val expected = mapOf(
            0 to ProjectionContract.MANEUVER_UNKNOWN,
            1 to ProjectionContract.MANEUVER_LEFT,
            2 to ProjectionContract.MANEUVER_RIGHT,
            3 to ProjectionContract.MANEUVER_STRAIGHT,
            4 to ProjectionContract.MANEUVER_U_TURN,
            5 to ProjectionContract.MANEUVER_STRAIGHT,
            6 to ProjectionContract.MANEUVER_ROUNDABOUT,
            7 to ProjectionContract.MANEUVER_ROUNDABOUT,
            8 to ProjectionContract.MANEUVER_STRAIGHT,
            9 to ProjectionContract.MANEUVER_MERGE,
            10 to ProjectionContract.MANEUVER_ARRIVE,
            11 to ProjectionContract.MANEUVER_DEPART,
            12 to ProjectionContract.MANEUVER_ARRIVE,
            13 to ProjectionContract.MANEUVER_FORK_LEFT,
            14 to ProjectionContract.MANEUVER_FORK_RIGHT,
            15 to ProjectionContract.MANEUVER_UNKNOWN,
            16 to ProjectionContract.MANEUVER_UNKNOWN,
            17 to ProjectionContract.MANEUVER_UNKNOWN,
            18 to ProjectionContract.MANEUVER_U_TURN,
            19 to ProjectionContract.MANEUVER_U_TURN,
            20 to ProjectionContract.MANEUVER_LEFT,
            21 to ProjectionContract.MANEUVER_RIGHT,
            22 to ProjectionContract.MANEUVER_SLIGHT_LEFT,
            23 to ProjectionContract.MANEUVER_SLIGHT_RIGHT,
            24 to ProjectionContract.MANEUVER_ARRIVE,
            25 to ProjectionContract.MANEUVER_ARRIVE,
            26 to ProjectionContract.MANEUVER_U_TURN,
            27 to ProjectionContract.MANEUVER_ARRIVE,
            28 to ProjectionContract.MANEUVER_ROUNDABOUT,
            46 to ProjectionContract.MANEUVER_ROUNDABOUT,
            47 to ProjectionContract.MANEUVER_SHARP_LEFT,
            48 to ProjectionContract.MANEUVER_SHARP_RIGHT,
            49 to ProjectionContract.MANEUVER_SLIGHT_LEFT,
            50 to ProjectionContract.MANEUVER_SLIGHT_RIGHT,
            51 to ProjectionContract.MANEUVER_STRAIGHT,
            52 to ProjectionContract.MANEUVER_SLIGHT_LEFT,
            53 to ProjectionContract.MANEUVER_SLIGHT_RIGHT,
            54 to ProjectionContract.MANEUVER_UNKNOWN,
            -1 to ProjectionContract.MANEUVER_UNKNOWN,
        )
        for ((apple, name) in expected) assertEquals("apple $apple", name, OpenDashNav.maneuver(apple))
    }

    @Test fun noPayloadWithoutGuidance() {
        assertNull(OpenDashNav.payload(CarPlayGlance.Snapshot(connected = true)))
        assertNull(OpenDashNav.payload(CarPlayGlance.Snapshot(connected = false, maneuverType = 1)))
    }

    @Test fun fullGuidance() {
        val payload = OpenDashNav.payload(
            CarPlayGlance.Snapshot(
                connected = true, maneuverType = 2, distanceMeters = 250, road = "Ring Road",
                arrivalEpochSeconds = 1_800_000_000L, remainingSeconds = 600L, remainingMeters = 4_200L,
            ),
        )
        assertEquals(
            mapOf(
                ProjectionContract.K_NAV_MANEUVER to ProjectionContract.MANEUVER_RIGHT,
                ProjectionContract.K_NAV_TURN_DISTANCE_M to 250,
                ProjectionContract.K_NAV_ROAD to "Ring Road",
                ProjectionContract.K_NAV_REMAINING_M to 4_200,
                ProjectionContract.K_NAV_REMAINING_S to 600,
                ProjectionContract.K_NAV_ETA_EPOCH_S to 1_800_000_000L,
            ),
            payload,
        )
    }

    @Test fun unknownFieldsAreLeftOut() {
        val payload = OpenDashNav.payload(CarPlayGlance.Snapshot(connected = true, maneuverType = 1, distanceMeters = 40))!!
        assertEquals(setOf(ProjectionContract.K_NAV_MANEUVER, ProjectionContract.K_NAV_TURN_DISTANCE_M), payload.keys)
        assertFalse(ProjectionContract.K_NAV_INSTRUCTION in payload)
    }
}
