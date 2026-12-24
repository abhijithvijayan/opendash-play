package `in`.abhijithvijayan.opendash.applog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppEventLogTest {
    @get:Rule val tmp = TemporaryFolder()

    private var up = 0L

    private fun log(maxBytes: Long = EventLogFile.MAX_BYTES, perMinute: Int = 1000) =
        EventLogFile(tmp.root, "openauto", maxBytes, perMinute, wallClock = { 1_766_570_400_000L }, upClock = { up })

    @Test
    fun linesAreJsonAndOnlyReachTheFileOnDrain() {
        val l = log()
        l.append("session", "state=connecting \"quoted\" back\\slash")
        assertFalse(l.current.exists())
        l.drain()
        val lines = l.current.readLines()
        assertEquals(1, lines.size)
        assertEquals(
            "{\"ts\":\"2025-12-24T10:00:00.000Z\",\"up\":0,\"evt\":\"session\",\"d\":\"state=connecting \\\"quoted\\\" back\\\\slash\"}",
            lines[0],
        )
    }

    @Test
    fun turnsOverAtTheCapAndKeepsOnlyTwoFiles() {
        val l = log(maxBytes = 2048)
        repeat(200) {
            l.append("e", "x".repeat(50))
            l.drain()
        }
        assertTrue(l.current.length() <= 2048)
        assertTrue(l.previous.exists())
        assertTrue(l.previous.length() <= 2048)
        assertEquals(setOf("openauto.jsonl", "openauto.1.jsonl"), tmp.root.list()!!.toSet())
    }

    @Test
    fun aBusyMinuteIsCappedAndTheDropIsCounted() {
        val l = log(perMinute = 3)
        repeat(10) { l.append("e", "$it") }
        up = 60_000
        l.append("e", "next")
        l.drain()
        val lines = l.current.readLines()
        assertEquals(5, lines.size)
        assertTrue(lines[3].contains("\"evt\":\"log/dropped\",\"d\":\"lines=7\""))
        assertTrue(lines[4].contains("next"))
    }

    @Test
    fun masksAddressesNamesAndSecrets() {
        val masked = LogRedact.clean(
            "dial 192.168.43.1:5288 peer aa:bb:cc:dd:ee:ff v6 fe80::1c2b:3cff:fe4d%wlan0 " +
                "ssid=\"Home WiFi\" name=Pixel password=hunter2 joined \"Rider's phone\" mail a.b@c.com " +
                "token deadbeefdeadbeefdeadbeef id 123e4567-e89b-12d3-a456-426614174000 at 10:00:05",
        )
        for (leak in listOf("192.168", "aa:bb", "fe80", "Home", "Pixel", "hunter2", "Rider", "a.b@c", "deadbeef", "123e4567")) {
            assertFalse("$leak in $masked", masked.contains(leak))
        }
        assertTrue(masked.contains("<ip>"))
        assertTrue(masked.contains("<mac>"))
        assertTrue(masked.contains("ssid=<hidden>"))
        assertTrue(masked.contains("10:00:05"))
    }

    @Test
    fun keepsStateNamesAndNumbers() {
        val d = "state=projecting transport=wifi reason=link_lost uptime_s=42 video=1280x720 density=160"
        assertEquals(d, LogRedact.clean(d))
    }

    @Test
    fun detailIsOneShortLine() {
        val masked = LogRedact.clean("a\nb\r\n" + "z".repeat(500))
        assertFalse(masked.contains('\n'))
        assertTrue(masked.length <= LogRedact.MAX_DETAIL + 1)
    }

    @Test
    fun eventNamesAreShortAndPlain() {
        assertEquals("link/bound", LogRedact.eventName("Link/Bound"))
        assertEquals("a_b_", LogRedact.eventName("a b\""))
        assertEquals(48, LogRedact.eventName("x".repeat(100)).length)
    }

    @Test
    fun aCrashGivesClassesAndFramesNotItsMessage() {
        val e = IllegalStateException("phone Pixel at 10.0.0.2", RuntimeException("inner secret"))
        val c = LogRedact.crash(e)
        assertTrue(c.startsWith("IllegalStateException at "))
        assertTrue(c.contains("<- RuntimeException"))
        assertFalse(c.contains("Pixel"))
        assertFalse(c.contains("secret"))
    }
}
