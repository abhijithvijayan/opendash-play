package com.shilapi.xcertplay.opendash

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.StringRes
import com.shilapi.xcertplay.host.R
import `in`.abhijithvijayan.opendash.applog.AppEventLog
import `in`.abhijithvijayan.opendash.projection.ProjectionContract as C

/** The words for a step that only says why the page stays shut. */
@StringRes
internal fun BluetoothPageAnswer.Step.message(): Int =
    if (this == BluetoothPageAnswer.Step.SAY_LOCKED) R.string.unlock_scooter_to_pair else R.string.stop_to_pair

/** What to do with OpenDash's answer, and which taps to ignore meanwhile. Pure, so it is unit tested. */
internal object BluetoothPageAnswer {
    /** OpenDash gives up after 2.5 s; past this it is not answering at all. */
    const val WAIT_MS = 4_000L

    enum class Step { NOTHING, SAY_LOCKED, SAY_MOVING, ANDROID_PAGE }

    fun step(code: Int, answer: String?): Step = when {
        code != C.PAGE_ANSWERED -> Step.ANDROID_PAGE
        answer == C.PAGE_OPENED -> Step.NOTHING
        answer == C.PAGE_LOCKED -> Step.SAY_LOCKED
        answer == C.PAGE_MOVING -> Step.SAY_MOVING
        else -> Step.ANDROID_PAGE
    }

    /** A tap while OpenDash is still being asked. [askedAtMs] is null when nothing is pending. */
    fun ignoresTap(askedAtMs: Long?, nowMs: Long): Boolean = askedAtMs != null && nowMs - askedAtMs < WAIT_MS
}

/**
 * Opens OpenDash's own Bluetooth page: pairing on Android's page does not work well on the head
 * unit. Without OpenDash, or without an answer, it is Android's page as before. Main thread only.
 */
internal object BluetoothPage {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var askedAtMs: Long? = null

    /** [say] shows the rider why the page stays shut; [androidPage] opens Android's. */
    fun open(activity: Activity, say: (BluetoothPageAnswer.Step) -> Unit, androidPage: () -> Unit) {
        if (activity.checkSelfPermission(C.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            androidPage()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (BluetoothPageAnswer.ignoresTap(askedAtMs, now)) return
        askedAtMs = now
        var done = false
        fun finish(code: Int, answer: String?) {
            if (done) return
            done = true
            askedAtMs = null
            val step = BluetoothPageAnswer.step(code, answer)
            AppEventLog.event("bt/page", "step=${step.name.lowercase()}", forward = false)
            if (activity.isFinishing || activity.isDestroyed) return
            when (step) {
                BluetoothPageAnswer.Step.NOTHING -> {}
                BluetoothPageAnswer.Step.ANDROID_PAGE -> androidPage()
                else -> say(step)
            }
        }
        val giveUp = Runnable { finish(NO_ANSWER, null) }
        main.postDelayed(giveUp, BluetoothPageAnswer.WAIT_MS)
        try {
            activity.applicationContext.sendOrderedBroadcast(
                Intent(C.ACTION_OPEN_PAGE)
                    .setComponent(ComponentName(C.OPENDASH, C.PAGE_RECEIVER))
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(C.K_PAGE, C.PAGE_BLUETOOTH)
                    .putExtra(C.K_APP, C.APP_CARPLAY),
                null,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        main.removeCallbacks(giveUp)
                        finish(resultCode, resultData)
                    }
                },
                main, NO_ANSWER, null, null,
            )
        } catch (e: Exception) {
            main.removeCallbacks(giveUp)
            finish(NO_ANSWER, null)
        }
    }

    private const val NO_ANSWER = 0
}
