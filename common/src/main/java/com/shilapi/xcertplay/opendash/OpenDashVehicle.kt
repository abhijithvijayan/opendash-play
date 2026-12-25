package com.shilapi.xcertplay.opendash

import `in`.abhijithvijayan.opendash.projection.ProjectionContract
import com.shilapi.xcertplay.transport.VehicleGear
import com.shilapi.xcertplay.transport.VehicleStatusSnapshot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * One MSG_VEHICLE snapshot from OpenDash. Every field is optional: null is "OpenDash did not say",
 * never zero, and nothing is sent to the iPhone for it.
 */
internal data class OpenDashVehicle(
    val batteryPercent: Int? = null,
    val rangeKm: Double? = null,
    val lowBattery: Boolean? = null,
    val capacityWh: Int? = null,
    val whPerKm: Double? = null,
    val charging: Boolean? = null,
    val speedKmh: Double? = null,
    val riding: Boolean? = null,
    val gear: String? = null,
    val night: Boolean? = null,
    val locked: Boolean? = null,
) {
    /**
     * What CarPlay's VehicleStatusUpdate gets, or null while OpenDash has not given both the charge
     * and the range: the update has no way to leave either out.
     */
    fun statusSnapshot(): VehicleStatusSnapshot? {
        val percent = batteryPercent?.takeIf { it in 0..100 } ?: return null
        val range = rangeKm?.takeIf { it.isFinite() && it >= 0 } ?: return null
        val fraction = percent / 100.0
        val capacity = capacityWh?.takeIf { it > 0 }
        val consumption = whPerKm?.takeIf { it.isFinite() && it > 0 }
        val maxRange = when {
            capacity != null && consumption != null -> capacity / consumption
            fraction > 0 -> range / fraction
            else -> range
        }
        return VehicleStatusSnapshot(
            rangeKm = range.roundToInt(),
            rangeWarning = lowBattery ?: false,
            batteryPercent = percent.toDouble(),
            currentChargeWh = capacity?.let { (it * fraction).roundToLong() },
            maxChargeWh = capacity?.toLong(),
            maxRangeKm = maxRange.roundToInt(),
            charging = charging ?: false,
        )
    }

    /** The gear for `$PASCD`, or null when OpenDash sent none this build knows. */
    fun vehicleGear(): VehicleGear? = when (gear) {
        ProjectionContract.GEAR_PARK -> VehicleGear.PARK
        ProjectionContract.GEAR_DRIVE -> VehicleGear.DRIVE
        ProjectionContract.GEAR_REVERSE -> VehicleGear.REVERSE
        else -> null
    }

    companion object {
        /** Reads a MSG_VEHICLE bundle through [get]; a key of the wrong type counts as absent. */
        fun from(get: (String) -> Any?): OpenDashVehicle = OpenDashVehicle(
            batteryPercent = (get(ProjectionContract.K_BATTERY_PCT) as? Number)?.toInt(),
            rangeKm = (get(ProjectionContract.K_RANGE_KM) as? Number)?.toDouble(),
            lowBattery = get(ProjectionContract.K_LOW_BATTERY) as? Boolean,
            capacityWh = (get(ProjectionContract.K_CAPACITY_WH) as? Number)?.toInt(),
            whPerKm = (get(ProjectionContract.K_WH_PER_KM) as? Number)?.toDouble(),
            charging = get(ProjectionContract.K_CHARGING) as? Boolean,
            speedKmh = (get(ProjectionContract.K_SPEED_KMH) as? Number)?.toDouble(),
            riding = get(ProjectionContract.K_RIDING) as? Boolean,
            gear = get(ProjectionContract.K_GEAR) as? String,
            night = get(ProjectionContract.K_NIGHT) as? Boolean,
            locked = get(ProjectionContract.K_LOCKED) as? Boolean,
        )
    }
}
