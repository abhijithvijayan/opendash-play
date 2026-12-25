package com.shilapi.xcertplay

import android.os.Handler
import android.os.Looper
import com.shilapi.xcertplay.airplay.AirPlayIdentity
import com.shilapi.xcertplay.media.AndroidMediaSink
import com.shilapi.xcertplay.media.CarPlayNowPlaying
import com.shilapi.xcertplay.opendash.OpenDashLink
import com.shilapi.xcertplay.opendash.OpenDashVehicle
import com.shilapi.xcertplay.orchestration.CarPlayController
import com.shilapi.xcertplay.orchestration.MfiTarget
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedConstruction
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.util.concurrent.PausedExecutorService
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/** What the CarPlay screen does with OpenDash's lock, from a snapshot to the controller. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@LooperMode(LooperMode.Mode.PAUSED)
class ScooterLockHostTest {
    private lateinit var activity: CarPlayHostActivity
    private lateinit var controllers: MockedConstruction<CarPlayController>

    @Before fun setUp() {
        CarPlayBackgroundSession.clear()
        snapshot(false)
        activity = Robolectric.buildActivity(CarPlayHostActivity::class.java).get()
        TestIdentity.assumeLoaded()
        controllers = mockConstruction(CarPlayController::class.java) { controller, _ ->
            `when`(controller.nowPlayingSnapshot()).thenReturn(CarPlayNowPlaying())
            `when`(controller.awaitClosed(org.mockito.ArgumentMatchers.anyLong())).thenReturn(true)
        }
        (field("teardownExecutor") as ExecutorService).shutdownNow()
        set("teardownExecutor", PausedExecutorService())
        val size = Class.forName("com.shilapi.xcertplay.CarPlayHostActivity\$DisplaySize")
            .getDeclaredConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }.newInstance(1280, 768)
        set("activeDisplaySize", size)
        set("airPlayIdentity", AirPlayIdentity.generate())
        set("mfiTarget", MfiTarget.LOCAL)
        set("wirelessEnabled", true)
        set("vpnReady", true)
        set("wirelessPermissionsReady", true)
        set("microphonePermissionResolved", true)
        set("locationPermissionAvailable", true)
        activity.sinkReleaseWaitMillis = 25
        // The screen stands in for the one on display; only a created screen registers itself.
        CarPlayScreen::class.java.getDeclaredField("open").apply { isAccessible = true }
            .set(CarPlayScreen, java.lang.ref.WeakReference(activity))
    }

    @After fun tearDown() {
        TestIdentity.reset()
        OpenDashLink.sessionStopped()
        snapshot(false)
        if (!::controllers.isInitialized) return
        (field("shuttingDown") as AtomicBoolean).set(true)
        (field("mainHandler") as Handler).removeCallbacksAndMessages(null)
        (field("controller") as? CarPlayController)?.let { CarPlayMediaKeys.detach(it) }
        (field("sink") as? AndroidMediaSink)?.close()
        (field("teardownExecutor") as ExecutorService).shutdownNow()
        (field("airPlayCommandExecutor") as ExecutorService).shutdownNow()
        CarPlayScreen.destroyed(activity)
        CarPlayBackgroundSession.clear()
        controllers.close()
    }

    @Test fun theLockEndsTheSessionAndTheUnlockStartsItAgain() {
        call("maybeStartCarPlay")
        val first = field("controller") as CarPlayController

        snapshot(true)
        finishTeardown()
        verify(first).close()
        assertNull(field("controller"))
        assertTrue("The rider can still disconnect, and the screen stays the owner", CarPlayBackgroundSession.hasSession())
        call("maybeStartCarPlay")
        idle(Duration.ofMinutes(5))
        assertEquals("Nothing dials while locked", 1, controllers.constructed().size)

        snapshot(false)
        assertNotNull(field("controller"))
        assertEquals(2, controllers.constructed().size)
    }

    @Test fun theLinkLostWhileLockedStartsNothingAndTheNextSnapshotDecides() {
        call("maybeStartCarPlay")
        snapshot(true)
        finishTeardown()
        link(null)
        call("maybeStartCarPlay")
        idle(Duration.ofMinutes(5))
        snapshot(true)
        assertEquals(1, controllers.constructed().size)
        snapshot(false)
        assertEquals(2, controllers.constructed().size)
    }

    @Test fun aReconnectWaitingAtTheLockIsHeldAndResumed() {
        call("maybeStartCarPlay")
        CarPlayHostActivity::class.java.getDeclaredMethod("reconnectAfterLoss", String::class.java,
            Class.forName("com.shilapi.xcertplay.network.WirelessStartupFailure"), String::class.java,
            Class.forName("com.shilapi.xcertplay.orchestration.ConnectionFailureCause"))
            .apply { isAccessible = true }.invoke(activity, "test", null, "test", null)
        assertTrue(field("reconnectScheduled") as Boolean)
        snapshot(true)
        assertFalse(field("reconnectScheduled") as Boolean)
        finishTeardown()
        idle(Duration.ofMinutes(5))
        assertEquals(1, controllers.constructed().size)
        snapshot(false)
        assertEquals(2, controllers.constructed().size)
    }

    @Test fun aStartRefusedByTheLockHappensOnUnlock() {
        snapshot(true)
        call("maybeStartCarPlay")
        assertTrue(controllers.constructed().isEmpty())
        snapshot(false)
        assertEquals(1, controllers.constructed().size)
    }

    @Test fun anUnlockBeforeTheTeardownIsDoneStartsOnce() {
        call("maybeStartCarPlay")
        snapshot(true)
        snapshot(false)
        assertEquals(1, controllers.constructed().size)
        finishTeardown()
        assertEquals(2, controllers.constructed().size)
    }

    @Test fun disconnectWhileLockedIsNotUndoneByTheUnlock() {
        call("maybeStartCarPlay")
        snapshot(true)
        finishTeardown()
        CarPlayBackgroundSession.stop()
        finishTeardown()
        snapshot(false)
        assertEquals(1, controllers.constructed().size)
        assertFalse(CarPlayBackgroundSession.hasSession())
    }

    @Test fun retriesThatHadStoppedAreNotStartedByTheUnlock() {
        call("maybeStartCarPlay")
        set("startupRetryStopped", true)
        snapshot(true)
        finishTeardown()
        snapshot(false)
        assertEquals(1, controllers.constructed().size)
    }

    private fun snapshot(locked: Boolean) = link(OpenDashVehicle(locked = locked))

    private fun link(vehicle: OpenDashVehicle?) {
        OpenDashLink::class.java.getDeclaredMethod("setVehicle", OpenDashVehicle::class.java)
            .apply { isAccessible = true }.invoke(OpenDashLink, vehicle)
    }

    private fun finishTeardown() {
        (field("teardownExecutor") as PausedExecutorService).runAll()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun idle(time: Duration) = shadowOf(Looper.getMainLooper()).idleFor(time)

    private fun field(name: String): Any? =
        CarPlayHostActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(activity)

    private fun set(name: String, value: Any?) =
        CarPlayHostActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.set(activity, value)

    private fun call(name: String): Any? =
        CarPlayHostActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity)
}
