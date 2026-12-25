package com.shilapi.xcertplay.opendash

import `in`.abhijithvijayan.opendash.projection.ProjectionContract
import com.shilapi.xcertplay.transport.VehicleGear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenDashVehicleTest {
    private fun vehicle(vararg values: Pair<String, Any?>): OpenDashVehicle {
        val map = mapOf(*values)
        return OpenDashVehicle.from { map[it] }
    }

    @Test fun theLockIsReadAndItsAbsenceIsNotUnlocked() {
        assertEquals(true, vehicle(ProjectionContract.K_LOCKED to true).locked)
        assertEquals(false, vehicle(ProjectionContract.K_LOCKED to false).locked)
        assertNull(vehicle().locked)
        assertNull(vehicle(ProjectionContract.K_LOCKED to 1).locked)
    }

    @Test fun noStatusWithoutTheCharge() {
        assertNull(vehicle(ProjectionContract.K_RANGE_KM to 80.0).statusSnapshot())
    }

    @Test fun noStatusWithoutTheRange() {
        assertNull(vehicle(ProjectionContract.K_BATTERY_PCT to 60).statusSnapshot())
    }

    @Test fun noStatusFromAnEmptySnapshot() {
        assertNull(OpenDashVehicle().statusSnapshot())
    }

    @Test fun chargeAndRangeWithoutCapacityOmitTheEnergy() {
        val status = vehicle(
            ProjectionContract.K_BATTERY_PCT to 50,
            ProjectionContract.K_RANGE_KM to 60.4,
        ).statusSnapshot()!!
        assertEquals(60, status.rangeKm)
        assertEquals(50.0, status.batteryPercent, 0.0)
        assertNull(status.currentChargeWh)
        assertNull(status.maxChargeWh)
        assertEquals(121, status.maxRangeKm)
        assertFalse(status.rangeWarning)
        assertFalse(status.charging)
    }

    @Test fun capacityGivesTheEnergyAndConsumptionTheFullRange() {
        val status = vehicle(
            ProjectionContract.K_BATTERY_PCT to 40,
            ProjectionContract.K_RANGE_KM to 50.0,
            ProjectionContract.K_CAPACITY_WH to 3000,
            ProjectionContract.K_WH_PER_KM to 25.0,
            ProjectionContract.K_LOW_BATTERY to true,
            ProjectionContract.K_CHARGING to true,
        ).statusSnapshot()!!
        assertEquals(1200L, status.currentChargeWh)
        assertEquals(3000L, status.maxChargeWh)
        assertEquals(120, status.maxRangeKm)
        assertTrue(status.rangeWarning)
        assertTrue(status.charging)
    }

    @Test fun capacityWithoutConsumptionScalesTheRange() {
        val status = vehicle(
            ProjectionContract.K_BATTERY_PCT to 80,
            ProjectionContract.K_RANGE_KM to 100.0,
            ProjectionContract.K_CAPACITY_WH to 2500,
        ).statusSnapshot()!!
        assertEquals(2000L, status.currentChargeWh)
        assertEquals(125, status.maxRangeKm)
    }

    @Test fun anEmptyBatteryKeepsTheRangeAsTheFullRange() {
        val status = vehicle(ProjectionContract.K_BATTERY_PCT to 0, ProjectionContract.K_RANGE_KM to 0.0).statusSnapshot()!!
        assertEquals(0, status.maxRangeKm)
        assertEquals(0.0, status.batteryPercent, 0.0)
    }

    @Test fun outOfRangeOrWrongTypedValuesCountAsAbsent() {
        assertNull(vehicle(ProjectionContract.K_BATTERY_PCT to 101, ProjectionContract.K_RANGE_KM to 10.0).statusSnapshot())
        assertNull(vehicle(ProjectionContract.K_BATTERY_PCT to 50, ProjectionContract.K_RANGE_KM to -1.0).statusSnapshot())
        assertNull(vehicle(ProjectionContract.K_BATTERY_PCT to "50", ProjectionContract.K_RANGE_KM to 10.0).statusSnapshot())
        val zeroCapacity = vehicle(
            ProjectionContract.K_BATTERY_PCT to 50,
            ProjectionContract.K_RANGE_KM to 10.0,
            ProjectionContract.K_CAPACITY_WH to 0,
        ).statusSnapshot()!!
        assertNull(zeroCapacity.maxChargeWh)
    }

    @Test fun gearsMapToPascd() {
        assertEquals(VehicleGear.PARK, vehicle(ProjectionContract.K_GEAR to ProjectionContract.GEAR_PARK).vehicleGear())
        assertEquals(VehicleGear.DRIVE, vehicle(ProjectionContract.K_GEAR to ProjectionContract.GEAR_DRIVE).vehicleGear())
        assertEquals(VehicleGear.REVERSE, vehicle(ProjectionContract.K_GEAR to ProjectionContract.GEAR_REVERSE).vehicleGear())
        assertNull(vehicle(ProjectionContract.K_GEAR to "neutral").vehicleGear())
        assertNull(OpenDashVehicle().vehicleGear())
    }

    @Test fun nightIsReadWhenSent() {
        assertEquals(true, vehicle(ProjectionContract.K_NIGHT to true).night)
        assertNull(OpenDashVehicle().night)
    }
}
