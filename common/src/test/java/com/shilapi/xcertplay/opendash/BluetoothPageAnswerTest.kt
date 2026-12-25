package com.shilapi.xcertplay.opendash

import `in`.abhijithvijayan.opendash.projection.ProjectionContract as C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothPageAnswerTest {
    private fun step(answer: String?, code: Int = C.PAGE_ANSWERED) = BluetoothPageAnswer.step(code, answer)

    @Test fun openedNeedsNothingMore() = assertEquals(BluetoothPageAnswer.Step.NOTHING, step(C.PAGE_OPENED))

    @Test fun aLockedOrMovingScooterIsSaidAndAndroidsPageStaysShut() {
        assertEquals(BluetoothPageAnswer.Step.SAY_LOCKED, step(C.PAGE_LOCKED))
        assertEquals(BluetoothPageAnswer.Step.SAY_MOVING, step(C.PAGE_MOVING))
    }

    @Test fun anythingElseOpensAndroidsPage() {
        for (answer in listOf(C.PAGE_UNAVAILABLE, "something new", "", null)) {
            assertEquals("$answer", BluetoothPageAnswer.Step.ANDROID_PAGE, step(answer))
        }
        assertEquals(BluetoothPageAnswer.Step.ANDROID_PAGE, step(C.PAGE_OPENED, code = 0))
    }

    @Test fun aSecondTapIsIgnoredOnlyWhileOneIsPending() {
        assertFalse(BluetoothPageAnswer.ignoresTap(null, 5_000))
        assertTrue(BluetoothPageAnswer.ignoresTap(5_000, 5_100))
        assertFalse(BluetoothPageAnswer.ignoresTap(5_000, 5_000 + BluetoothPageAnswer.WAIT_MS))
    }
}
