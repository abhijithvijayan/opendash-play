package com.shilapi.xcertplay.opendash

import `in`.abhijithvijayan.opendash.applog.AppEventLog
import `in`.abhijithvijayan.opendash.projection.ProjectionContract
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import android.util.Log
import com.shilapi.xcertplay.CarPlayBackgroundSession
import com.shilapi.xcertplay.CarPlayScreen
import com.shilapi.xcertplay.glance.CarPlayGlance
import com.shilapi.xcertplay.transport.VehicleStatusProvider

/**
 * The link to OpenDash, the scooter's dashboard (see [ProjectionContract]). Bound while a CarPlay
 * session runs or reconnects, while an OpenPlay screen exists and while the scooter is locked, and
 * only when OpenDash is installed and has granted its permission; without it nothing here does
 * anything and CarPlay works as it always has.
 *
 * OpenDash decides what the iPhone may know about the scooter; this side only passes it on, reads
 * nothing from the scooter itself and sends no command. Back to OpenDash go the session state and
 * CarPlay's turn-by-turn guidance, which OpenDash may draw on its own screen.
 */
internal object OpenDashLink {
    private const val TAG = "OpenDash-Link"
    private const val NAV_POLL_MILLIS = 5_000L

    /** A recreated screen, or a stop that reconnects, must not drop the link for a moment. */
    private const val LET_GO_MILLIS = 2_000L
    private const val RELINK_FIRST_MILLIS = 5_000L
    private const val RELINK_MAX_MILLIS = 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val incoming = Messenger(Handler(Looper.getMainLooper()) { message -> onMessage(message); true })

    @Volatile var vehicle: OpenDashVehicle? = null
        private set

    /** iAP2 vehicle status from OpenDash's last snapshot; null until it has the charge and the range. */
    val statusProvider = VehicleStatusProvider { vehicle?.statusSnapshot() }

    val speedSource = OpenDashSpeedSource { SystemClock.elapsedRealtime() }

    /** The dashboard's dark style while OpenDash says it, else null. */
    val night: Boolean? get() = vehicle?.night

    /** Called on the main thread when [night] changes. */
    @Volatile var nightListener: (() -> Unit)? = null

    private var app: Context? = null
    private var bound = false
    private var service: Messenger? = null
    private var session = ProjectionContract.SESSION_IDLE
    private var lastNav: Map<String, Any>? = null
    private var screens = 0
    private val lock = ScooterLock()
    private var relinkMillis = RELINK_FIRST_MILLIS

    /** The scooter is locked: nothing may start a session, and nothing may come to the front for one. */
    val locked: Boolean get() = lock.locked

    /** Something may start or hold a session, or an unlock is still to be heard. */
    private val wanted: Boolean get() = session != ProjectionContract.SESSION_IDLE || screens > 0 || lock.locked

    private val letGo = Runnable {
        if (wanted) return@Runnable
        unbind()
        setVehicle(null)
    }
    private val relink = Runnable { bind() }

    private val glanceListener: (CarPlayGlance.Snapshot) -> Unit = { glance -> main.post { onGlance(glance) } }
    private val navPoll = Runnable {
        if (lastNav != null) CarPlayGlance.snapshot()
        scheduleNavPoll()
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = Messenger(binder)
            relinkMillis = RELINK_FIRST_MILLIS
            Log.i(TAG, "connected")
            AppEventLog.event("link/connected", "session=$session")
            AppEventLog.forward = { event, detail -> main.post { sendEvent(event, detail) } }
            send(ProjectionContract.MSG_HELLO, Bundle().apply {
                putInt(ProjectionContract.K_VERSION, ProjectionContract.VERSION)
                putString(ProjectionContract.K_APP, ProjectionContract.APP_CARPLAY)
                app?.let { putInt(ProjectionContract.K_BUILD, versionCode(it)) }
            })
            sendSession()
            lastNav?.let { send(ProjectionContract.MSG_NAV, bundleOf(it)) }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            Log.i(TAG, "disconnected")
            AppEventLog.forward = null
            service = null
            AppEventLog.event("link/disconnected", "session=$session")
            setVehicle(null)
        }

        override fun onBindingDied(name: ComponentName) {
            Log.i(TAG, "binding died")
            AppEventLog.forward = null
            service = null
            AppEventLog.event("link/died", "session=$session")
            setVehicle(null)
            unbind()
            if (wanted) bind()
        }

        override fun onNullBinding(name: ComponentName) {
            Log.i(TAG, "null binding")
            AppEventLog.event("link/null_binding")
            unbind()
            relinkWhileLocked()
        }
    }

    /** Whether OpenDash is installed and this app holds its link permission. */
    fun available(context: Context): Boolean {
        val installed = runCatching {
            context.packageManager.getPackageInfo(ProjectionContract.OPENDASH, 0)
        }.isSuccess
        return installed &&
            context.checkSelfPermission(ProjectionContract.PERMISSION) == PackageManager.PERMISSION_GRANTED
    }

    /** A CarPlay attempt starts: bind, so OpenDash's snapshot is here before the iPhone identifies us. */
    fun sessionStarting(context: Context) = onMain {
        app = context.applicationContext
        AppEventLog.install(context, "openplay")
        lock.started()
        CarPlayGlance.listeners.add(glanceListener)
        setSession(ProjectionContract.SESSION_CONNECTING)
        bind()
    }

    fun projecting() = onMain { setSession(ProjectionContract.SESSION_PROJECTING) }

    /** The session dropped and CarPlay is reconnecting. */
    fun reconnecting() = onMain { setSession(ProjectionContract.SESSION_CONNECTING) }

    /** CarPlay is closing for good: end the guidance, say idle, and let go of OpenDash unless it is still needed. */
    fun sessionStopped() = onMain {
        lock.riderStopped()
        goIdle()
    }

    /** An OpenPlay screen was created: from here the lock is heard with no session too. */
    fun screenOpened(context: Context) = onMain {
        app = context.applicationContext
        screens++
        bind()
    }

    fun screenClosed() = onMain {
        if (screens > 0) screens--
        letGoSoon()
    }

    /** The rider is looking at an OpenPlay screen (see [ScooterLock.riderBack]). */
    fun riderBack() = onMain { lock.riderBack() }

    /** A start met the lock and did not happen; it does on unlock. */
    fun startRefused() = onMain { lock.owe() }

    private fun goIdle() {
        CarPlayGlance.listeners.remove(glanceListener)
        main.removeCallbacks(navPoll)
        if (lastNav != null) {
            lastNav = null
            send(ProjectionContract.MSG_NAV_END, Bundle())
        }
        setSession(ProjectionContract.SESSION_IDLE)
        letGoSoon()
    }

    private fun letGoSoon() {
        main.removeCallbacks(letGo)
        if (!wanted) main.postDelayed(letGo, LET_GO_MILLIS)
    }

    /** The session lives in its CarPlay screen, which stays behind the dashboard; a newer screen may wait beside it. */
    private fun onLock(step: ScooterLock.Step) {
        val owner = CarPlayBackgroundSession.ownerScreen()
        val screen = CarPlayScreen.current()
        when (step) {
            ScooterLock.Step.NONE -> return
            ScooterLock.Step.LOCKED -> {
                val ended = (owner ?: screen)?.endForScooterLock() ?: false
                if (ended) lock.owe()
                AppEventLog.event("link/lock", "on=true ended=$ended")
                goIdle()
            }
            ScooterLock.Step.UNLOCKED, ScooterLock.Step.UNLOCKED_RESUME -> {
                var resumed = false
                if (step == ScooterLock.Step.UNLOCKED_RESUME) {
                    resumed = owner?.resumeAfterScooterLock() ?: false
                    if (screen != null && screen !== owner) resumed = screen.resumeAfterScooterLock() || resumed
                }
                AppEventLog.event("link/lock", "on=false resumed=$resumed")
                letGoSoon()
            }
        }
    }

    /** Locked, the unlock has to be heard, so a link that cannot be made is tried again, ever more slowly. */
    private fun relinkWhileLocked() {
        main.removeCallbacks(relink)
        if (bound || !lock.locked) return
        main.postDelayed(relink, relinkMillis)
        relinkMillis = (relinkMillis * 2).coerceAtMost(RELINK_MAX_MILLIS)
    }

    private fun setSession(next: String) {
        if (session == next) return
        session = next
        AppEventLog.event("link/session", next, forward = false)
        sendSession()
    }

    private fun sendSession() {
        send(ProjectionContract.MSG_SESSION, Bundle().apply { putString(ProjectionContract.K_SESSION, session) })
    }

    private fun bind() {
        if (bound) return
        val context = app ?: return
        if (!available(context)) {
            relinkWhileLocked()
            return
        }
        val intent = Intent().setClassName(ProjectionContract.OPENDASH, ProjectionContract.SERVICE)
        bound = runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
            .onFailure {
                Log.w(TAG, "bind refused: ${it.javaClass.simpleName}")
                AppEventLog.event("link/refused", it.javaClass.simpleName)
            }
            .getOrDefault(false)
        // A refused bind still holds the connection until it is unbound.
        if (!bound) runCatching { context.unbindService(connection) }
        Log.i(TAG, "bind ${if (bound) "requested" else "not possible"}")
        AppEventLog.event("link/bind", if (bound) "requested" else "not_possible")
        relinkWhileLocked()
    }

    private fun unbind() {
        if (bound) AppEventLog.event("link/unbind", "session=$session")
        AppEventLog.forward = null
        if (bound) runCatching { app?.unbindService(connection) }
        bound = false
        service = null
    }

    private fun onMessage(message: Message) {
        when (message.what) {
            ProjectionContract.MSG_WELCOME -> {
                val version = message.data.getInt(ProjectionContract.K_VERSION, 0)
                Log.i(TAG, "welcome version=$version")
                AppEventLog.event("link/welcome", "version=$version", forward = false)
            }
            ProjectionContract.MSG_VEHICLE -> {
                if (!bound) return
                val data = message.data
                @Suppress("DEPRECATION")
                setVehicle(OpenDashVehicle.from { key -> if (data.containsKey(key)) data.get(key) else null })
            }
        }
    }

    private fun setVehicle(next: OpenDashVehicle?) {
        val nightBefore = vehicle?.night
        vehicle = next
        speedSource.accept(next)
        if (next?.night != nightBefore) nightListener?.invoke()
        onLock(lock.heard(next?.locked))
    }

    private fun onGlance(glance: CarPlayGlance.Snapshot) {
        if (session == ProjectionContract.SESSION_IDLE) return
        val next = OpenDashNav.payload(glance)
        if (next == lastNav) return
        val had = lastNav != null
        lastNav = next
        when {
            next != null -> {
                send(ProjectionContract.MSG_NAV, bundleOf(next))
                if (!had) scheduleNavPoll()
            }
            had -> send(ProjectionContract.MSG_NAV_END, Bundle())
        }
    }

    /** Guidance expires without a new frame when the iPhone goes quiet; the glance only notices when asked. */
    private fun scheduleNavPoll() {
        main.removeCallbacks(navPoll)
        if (lastNav != null) main.postDelayed(navPoll, NAV_POLL_MILLIS)
    }

    private fun send(what: Int, data: Bundle) {
        val target = service ?: return
        val message = Message.obtain(null, what).apply {
            this.data = data
            replyTo = incoming
        }
        runCatching { target.send(message) }.onFailure {
            Log.w(TAG, "send $what failed: ${it.javaClass.simpleName}")
            service = null
            AppEventLog.forward = null
            if (what != ProjectionContract.MSG_EVENT) AppEventLog.event("link/send_failed", "what=$what ${it.javaClass.simpleName}", forward = false)
        }
    }

    /** One line of this app's log for OpenDash's ([ProjectionContract.MSG_EVENT]); already masked by [AppEventLog]. */
    private fun sendEvent(event: String, detail: String) = send(ProjectionContract.MSG_EVENT, Bundle().apply {
        putString(ProjectionContract.K_EVENT, event)
        putString(ProjectionContract.K_DETAIL, detail)
    })

    private fun bundleOf(values: Map<String, Any>): Bundle = Bundle().apply {
        for ((key, value) in values) when (value) {
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is Double -> putDouble(key, value)
            is Boolean -> putBoolean(key, value)
            is String -> putString(key, value)
        }
    }

    private fun versionCode(context: Context): Int = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    }.getOrDefault(0)

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
