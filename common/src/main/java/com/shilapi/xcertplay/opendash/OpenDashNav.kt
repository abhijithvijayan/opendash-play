package com.shilapi.xcertplay.opendash

import `in`.abhijithvijayan.opendash.projection.ProjectionContract
import com.shilapi.xcertplay.glance.CarPlayGlance

/** CarPlay's route guidance, as OpenDash's MSG_NAV carries it. */
internal object OpenDashNav {
    /** Apple's iAP2 RouteGuidanceManeuverType -> the contract's `MANEUVER_` names. */
    fun maneuver(appleType: Int): String = when (appleType) {
        1, 20 -> ProjectionContract.MANEUVER_LEFT // left turn, left turn at end of road
        2, 21 -> ProjectionContract.MANEUVER_RIGHT
        3, 5, 8, 51 -> ProjectionContract.MANEUVER_STRAIGHT // straight, follow road, off ramp, change highway
        4, 18, 19, 26 -> ProjectionContract.MANEUVER_U_TURN
        6, 7, in 28..46 -> ProjectionContract.MANEUVER_ROUNDABOUT // enter, exit, exit 1..19
        9 -> ProjectionContract.MANEUVER_MERGE // on ramp
        10, 12, 24, 25, 27 -> ProjectionContract.MANEUVER_ARRIVE
        11 -> ProjectionContract.MANEUVER_DEPART
        13 -> ProjectionContract.MANEUVER_FORK_LEFT // keep left
        14 -> ProjectionContract.MANEUVER_FORK_RIGHT // keep right
        22, 49, 52 -> ProjectionContract.MANEUVER_SLIGHT_LEFT // off ramp left, slight left, change highway left
        23, 50, 53 -> ProjectionContract.MANEUVER_SLIGHT_RIGHT
        47 -> ProjectionContract.MANEUVER_SHARP_LEFT
        48 -> ProjectionContract.MANEUVER_SHARP_RIGHT
        else -> ProjectionContract.MANEUVER_UNKNOWN // no turn, ferries, anything newer
    }

    /** MSG_NAV's keys for [glance], or null while CarPlay has no guidance to show. */
    fun payload(glance: CarPlayGlance.Snapshot): Map<String, Any>? {
        if (!glance.connected) return null
        val type = glance.maneuverType ?: return null
        return buildMap {
            put(ProjectionContract.K_NAV_MANEUVER, maneuver(type))
            put(ProjectionContract.K_NAV_TURN_DISTANCE_M, glance.distanceMeters.coerceAtLeast(0))
            glance.road.takeIf { it.isNotBlank() }?.let { put(ProjectionContract.K_NAV_ROAD, it) }
            glance.remainingMeters?.takeIf { it >= 0 }?.let {
                put(ProjectionContract.K_NAV_REMAINING_M, it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
            glance.remainingSeconds?.takeIf { it >= 0 }?.let {
                put(ProjectionContract.K_NAV_REMAINING_S, it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
            glance.arrivalEpochSeconds?.takeIf { it > 0 }?.let { put(ProjectionContract.K_NAV_ETA_EPOCH_S, it) }
        }
    }
}
