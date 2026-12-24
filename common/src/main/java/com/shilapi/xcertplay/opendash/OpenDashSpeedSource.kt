package com.shilapi.xcertplay.opendash

import com.shilapi.xcertplay.transport.VehicleGear
import com.shilapi.xcertplay.transport.VehicleSpeedReading
import com.shilapi.xcertplay.transport.VehicleSpeedSample
import com.shilapi.xcertplay.transport.VehicleSpeedSource

/**
 * The scooter's speed and gear from OpenDash, for CarPlay's `$PASCD` dead reckoning. OpenDash sends
 * a snapshot only when something changes, so a steady speed is repeated at each drain while the
 * link holds one; without a speed or a known gear nothing is sent.
 */
internal class OpenDashSpeedSource(private val elapsedMillis: () -> Long) : VehicleSpeedSource {
    private val samples = ArrayList<VehicleSpeedSample>()
    private var gear: VehicleGear? = null
    private var lastMetersPerSecond: Double? = null
    private var running = false
    private var drained = 0
    private var empty = 0

    @Synchronized override fun start() {
        running = true
    }

    @Synchronized override fun stop() {
        running = false
        samples.clear()
    }

    /** A new snapshot from OpenDash; null [vehicle] is the link gone, which forgets the speed. */
    @Synchronized fun accept(vehicle: OpenDashVehicle?) {
        gear = vehicle?.vehicleGear()
        val kmh = vehicle?.speedKmh?.takeIf { it.isFinite() && it >= 0 }
        val metersPerSecond = kmh?.div(3.6)
        lastMetersPerSecond = metersPerSecond
        if (!running || metersPerSecond == null) return
        samples += VehicleSpeedSample(elapsedMillis(), metersPerSecond)
        if (samples.size > MAX_SAMPLES) samples.removeAt(0)
    }

    @Synchronized override fun drain(): VehicleSpeedReading? {
        val currentGear = gear
        val held = lastMetersPerSecond
        val reading = when {
            currentGear == null -> null
            samples.isNotEmpty() -> VehicleSpeedReading(currentGear, samples.toList())
            held != null -> VehicleSpeedReading(currentGear, listOf(VehicleSpeedSample(elapsedMillis(), held)))
            else -> null
        }
        samples.clear()
        if (reading == null) empty++ else drained++
        return reading
    }

    @Synchronized override fun status(): String =
        "opendash gear=${gear?.letter ?: '-'} speed=${if (lastMetersPerSecond == null) "none" else "known"} " +
            "sent=$drained empty=$empty"

    private companion object {
        const val MAX_SAMPLES = 32
    }
}
