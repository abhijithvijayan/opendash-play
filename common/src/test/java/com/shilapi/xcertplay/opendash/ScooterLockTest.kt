package com.shilapi.xcertplay.opendash

import com.shilapi.xcertplay.opendash.ScooterLock.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScooterLockTest {
    private val lock = ScooterLock()

    @Test fun aSessionTheLockEndedComesBackOnce() {
        assertEquals(Step.LOCKED, lock.heard(true))
        assertTrue(lock.locked)
        lock.owe()
        assertEquals(Step.NONE, lock.heard(true))
        assertEquals(Step.UNLOCKED_RESUME, lock.heard(false))
        assertFalse(lock.locked)
        assertEquals(Step.NONE, lock.heard(false))
        lock.heard(true)
        assertEquals(Step.UNLOCKED, lock.heard(false))
    }

    @Test fun nothingComesBackWhenNothingRan() {
        lock.heard(true)
        assertEquals(Step.UNLOCKED, lock.heard(false))
    }

    @Test fun aRiderWhoDisconnectedStaysDisconnected() {
        lock.heard(true)
        lock.owe()
        lock.riderStopped()
        assertEquals(Step.UNLOCKED, lock.heard(false))
    }

    @Test fun anUnlockedScooterOwesNothing() {
        lock.owe()
        lock.heard(false)
        lock.heard(true)
        assertEquals(Step.UNLOCKED, lock.heard(false))
    }

    @Test fun withoutTheLockNothingChanges() {
        assertEquals(Step.NONE, lock.heard(null))
        assertEquals(Step.NONE, lock.heard(false))
        assertEquals(Step.NONE, lock.heard(null))
        assertFalse(lock.locked)
    }

    @Test fun aLinkLostWhileLockedStaysLockedUntilOpenDashSpeaks() {
        lock.heard(true)
        lock.owe()
        assertEquals(Step.NONE, lock.heard(null))
        assertTrue(lock.locked)
        assertEquals(Step.NONE, lock.heard(true))
        assertEquals(Step.NONE, lock.heard(null))
        assertEquals(Step.UNLOCKED_RESUME, lock.heard(false))
    }

    @Test fun theRiderBackEndsOnlyALockNobodyHolds() {
        lock.heard(true)
        lock.riderBack()
        assertTrue(lock.locked)
        lock.heard(null)
        lock.riderBack()
        assertFalse(lock.locked)
        assertEquals(Step.LOCKED, lock.heard(true))
    }

    @Test fun aSessionStartedAfterTheRiderCameBackIsNotStartedTwice() {
        lock.heard(true)
        lock.owe()
        lock.heard(null)
        lock.riderBack()
        lock.started()
        assertEquals(Step.NONE, lock.heard(false))
    }
}
