package com.shilapi.xcertplay

/**
 * The CarPlay accessory identity is a CI secret and is not in the repository, and the scooter always uses it
 * ([ScooterConnection]). Tests that need a screen past the identity check mark it loaded; [reset] undoes it.
 */
internal object TestIdentity {
    private val ready = DiPlayBootstrap::class.java.getDeclaredField("ready").apply { isAccessible = true }

    fun assumeLoaded() = ready.setBoolean(DiPlayBootstrap, true)

    fun reset() = ready.setBoolean(DiPlayBootstrap, false)
}
