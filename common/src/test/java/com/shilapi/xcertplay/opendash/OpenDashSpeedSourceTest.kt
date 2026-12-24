package com.shilapi.xcertplay.opendash

import `in`.abhijithvijayan.opendash.projection.ProjectionContract
import com.shilapi.xcertplay.transport.PascdEncoder
import com.shilapi.xcertplay.transport.VehicleGear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenDashSpeedSourceTest {
    private var now = 1_000L
    private val source = OpenDashSpeedSource { now }

    private fun riding(kmh: Double?, gear: String? = ProjectionContract.GEAR_DRIVE) =
        OpenDashVehicle(speedKmh = kmh, gear = gear)

    @Test fun samplesBecomeOneReading() {
        source.start()
        source.accept(riding(36.0))
        now += 500
        source.accept(riding(54.0))
        val reading = source.drain()!!
        assertEquals(VehicleGear.DRIVE, reading.gear)
        assertEquals(listOf(10.0, 15.0), reading.samples.map { it.metersPerSecond })
        assertEquals(listOf(1_000L, 1_500L), reading.samples.map { it.elapsedMillis })
        assertTrue(PascdEncoder.encode(reading)!!.startsWith("\$PASCD,1.000,C,D,0,2,"))
    }

    @Test fun aSteadySpeedIsRepeated() {
        source.start()
        source.accept(riding(18.0))
        source.drain()
        now += 1_000
        val reading = source.drain()!!
        assertEquals(1, reading.samples.size)
        assertEquals(5.0, reading.samples.single().metersPerSecond, 1e-9)
        assertEquals(2_000L, reading.samples.single().elapsedMillis)
    }

    @Test fun nothingWithoutAGear() {
        source.start()
        source.accept(riding(20.0, gear = null))
        assertNull(source.drain())
    }

    @Test fun nothingWithoutASpeed() {
        source.start()
        source.accept(riding(null))
        assertNull(source.drain())
    }

    @Test fun theLinkGoingForgetsTheSpeed() {
        source.start()
        source.accept(riding(20.0))
        source.drain()
        source.accept(null)
        assertNull(source.drain())
    }

    @Test fun samplesAreKeptOnlyWhileStarted() {
        source.accept(riding(20.0))
        source.start()
        val reading = source.drain()!!
        assertEquals(1, reading.samples.size)
        assertEquals(now, reading.samples.single().elapsedMillis)
    }
}
