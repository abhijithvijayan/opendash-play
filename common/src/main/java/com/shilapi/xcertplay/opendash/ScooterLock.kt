package com.shilapi.xcertplay.opendash

/**
 * Whether CarPlay may run, by the scooter's lock as OpenDash tells it (`K_LOCKED`). While locked no
 * session starts, whatever asks for one; a session the lock ended or a start it refused is owed, and
 * comes back on unlock. Pure, so it is unit tested; main thread only, [locked] can be read anywhere.
 */
internal class ScooterLock {
    enum class Step { NONE, LOCKED, UNLOCKED, UNLOCKED_RESUME }

    /** The last word heard. It holds while OpenDash is silent: only OpenDash or the rider's return ends it. */
    @Volatile var locked = false
        private set
    private var known = false
    private var owed = false

    /** The lock in a snapshot; null when it is absent or the link is gone, which changes nothing by itself. */
    fun heard(value: Boolean?): Step {
        known = value != null
        if (value == null) return Step.NONE
        val was = locked
        locked = value
        if (value) return if (was) Step.NONE else Step.LOCKED
        if (owed) {
            owed = false
            return Step.UNLOCKED_RESUME
        }
        return if (was) Step.UNLOCKED else Step.NONE
    }

    /** The lock ended a session that was up or connecting, or refused one that was starting. */
    fun owe() {
        if (locked) owed = true
    }

    /** A session starts: nothing is owed any more. */
    fun started() {
        owed = false
    }

    /** The rider disconnected: the unlock brings nothing back. */
    fun riderStopped() {
        owed = false
    }

    /** The rider is on an OpenPlay screen. With OpenDash silent, that ends a lock nobody can lift any more. */
    fun riderBack() {
        if (!known) locked = false
    }
}
