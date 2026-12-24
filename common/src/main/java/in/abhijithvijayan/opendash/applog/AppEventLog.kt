package `in`.abhijithvijayan.opendash.applog

import android.content.Context
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The event log of an OpenDash projection app (OpenAuto, OpenPlay). This file is the same in both
 * apps' repos: a change lands in both.
 *
 * The OpenDash Companion's Share logs pulls it over adb, so it lives in the app's own folder on
 * shared storage, which adb reads without root: `Android/data/<package>/files/logs/<name>.jsonl`
 * and the file before it, `<name>.1.jsonl`. One JSON object per line: `ts` (UTC, by the head
 * unit's clock, which can be years off after a boot), `up` (ms since boot), `evt`, `d`.
 *
 * The head unit's eMMC wears out by what is written to it, so the log is bounded: two files of
 * [EventLogFile.MAX_BYTES] at most, [EventLogFile.LINES_PER_MINUTE] lines a minute, writes handed to
 * the kernel at most every [FLUSH_SECONDS] s and never synced.
 *
 * It holds what the app did (discovery, the path it chose, handshake steps, session start and end,
 * the OpenDash link, video size and density, errors with a reason), never a phone's name, an
 * address, a network name or password, a contact, notification or media text, or key material.
 * Callers pass state names and numbers; every detail is still masked by [LogRedact] first.
 */
object AppEventLog {
    private const val FLUSH_SECONDS = 3L

    @Volatile private var file: EventLogFile? = null

    /**
     * Where events also go while the app is linked to OpenDash (its projection link's `MSG_EVENT`,
     * which OpenDash writes to its own log). Given the already masked event and detail.
     */
    @Volatile var forward: ((String, String) -> Unit)? = null

    /** Opens the log once per process; later calls do nothing. Never throws. */
    @Synchronized
    fun install(context: Context, name: String) {
        if (file != null) return
        try {
            val dir = context.applicationContext.getExternalFilesDir("logs") ?: return
            val log = EventLogFile(dir, name, wallClock = System::currentTimeMillis, upClock = SystemClock::elapsedRealtime)
            file = log
            Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "app-event-log").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
            }.scheduleWithFixedDelay({ log.drain() }, FLUSH_SECONDS, FLUSH_SECONDS, TimeUnit.SECONDS)
            val (version, build) = versionOf(context)
            event("app/start", "version=$version build=$build android=${Build.VERSION.SDK_INT}", forward = false)
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    event("app/crash", LogRedact.crash(error), forward = false)
                    log.drain()
                } catch (_: Throwable) {
                }
                previous?.uncaughtException(thread, error)
            }
        } catch (_: Throwable) {
            file = null
        }
    }

    /** One line: [evt] a short name (`session`, `link/bound`), [detail] state names and numbers. */
    fun event(evt: String, detail: String = "", forward: Boolean = true) {
        val log = file ?: return
        val e = LogRedact.eventName(evt)
        val d = LogRedact.clean(detail)
        log.append(e, d)
        if (forward) try {
            this.forward?.invoke(e, d)
        } catch (_: Throwable) {
        }
    }

    private fun versionOf(context: Context): Pair<String, Long> = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        (info.versionName ?: "?") to code
    } catch (_: Exception) {
        "?" to 0L
    }
}

/**
 * The file side of [AppEventLog], free of Android so it can be tested on the JVM. [append] only
 * queues; [drain] writes what is queued in one append, turning the file over first when it would
 * pass [maxBytes]. Never throws.
 */
class EventLogFile(
    private val dir: File,
    private val name: String,
    private val maxBytes: Long = MAX_BYTES,
    private val linesPerMinute: Int = LINES_PER_MINUTE,
    private val wallClock: () -> Long,
    private val upClock: () -> Long,
) {
    companion object {
        const val MAX_BYTES = 512L * 1024
        const val LINES_PER_MINUTE = 120
        /** Queued text beyond this is dropped (and counted) until the next drain. */
        const val MAX_PENDING_CHARS = 64 * 1024
    }

    val current: File get() = File(dir, "$name.jsonl")
    val previous: File get() = File(dir, "$name.1.jsonl")

    private val lock = Any()
    private val pending = StringBuilder()
    private val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private var minute = Long.MIN_VALUE
    private var inMinute = 0
    private var dropped = 0

    fun append(evt: String, detail: String) = synchronized(lock) {
        val up = upClock()
        val m = up / 60_000
        if (m != minute) {
            minute = m
            inMinute = 0
            if (dropped > 0) {
                val n = dropped
                dropped = 0
                queue(line(up, "log/dropped", "lines=$n"))
            }
        }
        if (inMinute >= linesPerMinute) {
            dropped++
            return@synchronized
        }
        val l = line(up, evt, detail)
        if (pending.length + l.length > MAX_PENDING_CHARS) {
            dropped++
            return@synchronized
        }
        inMinute++
        queue(l)
    }

    private fun queue(l: String) {
        pending.append(l).append('\n')
    }

    fun drain() {
        val text = synchronized(lock) {
            if (pending.isEmpty()) return
            pending.toString().also { pending.setLength(0) }
        }
        try {
            dir.mkdirs()
            val bytes = text.toByteArray(Charsets.UTF_8)
            val f = current
            if (f.length() + bytes.size > maxBytes && f.length() > 0) {
                previous.delete()
                if (!f.renameTo(previous)) f.delete()
            }
            FileOutputStream(f, true).use { it.write(bytes) }
        } catch (_: Exception) {
        }
    }

    private fun line(up: Long, evt: String, detail: String): String =
        "{\"ts\":\"${stamp.format(Date(wallClock()))}\",\"up\":$up,\"evt\":\"${json(evt)}\",\"d\":\"${json(detail)}\"}"

    private fun json(s: String): String {
        val b = StringBuilder(s.length + 8)
        for (c in s) when {
            c == '"' -> b.append("\\\"")
            c == '\\' -> b.append("\\\\")
            c < ' ' -> b.append(String.format(Locale.US, "\\u%04x", c.code))
            else -> b.append(c)
        }
        return b.toString()
    }
}

/** What may reach the log: masks anything that names a phone, a network or an address. */
object LogRedact {
    const val MAX_DETAIL = 240
    private const val MAX_EVENT = 48

    private val sensitiveKey = Regex(
        "(?i)\\b(ssid|bssid|name|device|phone|model|password|passphrase|pass|psk|key|token|secret|cert\\w*|serial|mac|address|addr|host|ip|pin|email|number)\\s*[=:]\\s*(\"[^\"]*\"|\\S+)",
    )
    private val quoted = Regex("\"[^\"]*\"")
    private val mac = Regex("(?i)(?<![0-9a-f])(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}(?![0-9a-f])")
    private val ipv4 = Regex("(?<![0-9.])(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?![0-9])")
    private val ipv6 = Regex("(?i)(?<![0-9a-f:])(?:(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}|(?:[0-9a-f]{1,4}:)*[0-9a-f]{0,4}::(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4})*)?)(?:%[\\w.-]+)?(?![0-9a-f:])")
    private val email = Regex("[\\w.+-]+@[\\w-]+\\.[\\w.-]+")
    private val uuid = Regex("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b")
    private val hex = Regex("(?i)\\b[0-9a-f]{16,}\\b")
    private val space = Regex("\\s+")

    fun clean(text: String): String {
        var s = text.replace(space, " ").trim()
        s = s.replace(sensitiveKey) { "${it.groupValues[1]}=<hidden>" }
        s = s.replace(quoted, "\"<text>\"")
        s = s.replace(email, "<email>")
        s = s.replace(mac, "<mac>")
        s = s.replace(uuid, "<id>")
        s = s.replace(ipv6) { if (it.value.contains("::") || it.value.count { c -> c == ':' } == 7) "<ip>" else it.value }
        s = s.replace(ipv4, "<ip>")
        s = s.replace(hex, "<hex>")
        return if (s.length > MAX_DETAIL) s.take(MAX_DETAIL) + "…" else s
    }

    fun eventName(evt: String): String =
        evt.lowercase(Locale.US).map { if (it in 'a'..'z' || it in '0'..'9' || it in "_/.-") it else '_' }.joinToString("").take(MAX_EVENT)

    /** A crash as its exception classes and the first frame of each, never its message. */
    fun crash(error: Throwable): String {
        val parts = ArrayList<String>()
        var t: Throwable? = error
        while (t != null && parts.size < 3) {
            val frame = t.stackTrace.firstOrNull()?.let { " at ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } ?: ""
            parts.add(t.javaClass.simpleName + frame)
            t = t.cause.takeIf { it !== t }
        }
        return parts.joinToString(" <- ")
    }
}
