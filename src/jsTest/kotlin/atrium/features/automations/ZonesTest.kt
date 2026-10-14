package atrium.features.automations

import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ZonesTest {
    private fun ms(iso: String) = Date.parse(iso)

    @Test
    fun knowsZones() {
        assertTrue(Zones.isKnown("Europe/Berlin"))
        assertTrue(Zones.isKnown("UTC"))
        assertFalse(Zones.isKnown("Mars/Base"))
        assertFalse(Zones.isKnown(""))
        val all = Zones.all("Etc/GMT+5")
        assertTrue("UTC" in all && "America/New_York" in all && "Etc/GMT+5" in all)
        assertEquals(all.sorted(), all)
    }

    @Test
    fun offsetsFollowDaylightSaving() {
        assertEquals(120, Zones.offsetMinutes(ms("2026-07-01T12:00:00Z"), "Europe/Berlin"))
        assertEquals(60, Zones.offsetMinutes(ms("2026-12-01T12:00:00Z"), "Europe/Berlin"))
        assertEquals(-300, Zones.offsetMinutes(ms("2026-12-01T12:00:00Z"), "America/New_York"))
        assertEquals(330, Zones.offsetMinutes(ms("2026-12-01T12:00:00Z"), "Asia/Kolkata"))
    }

    @Test
    fun localTimesBecomeInstants() {
        assertEquals("2026-10-15T06:30:00.000Z", Zones.toInstant("2026-10-15T08:30", "Europe/Berlin"))
        assertEquals("2026-11-02T14:00:00.000Z", Zones.toInstant("2026-11-02T09:00", "America/New_York"))
        assertEquals("2026-10-15T08:30:00.000Z", Zones.toInstant("2026-10-15T08:30", "UTC"))
        assertNull(Zones.toInstant("2026-10-15 08:30", "UTC"))
        assertNull(Zones.toInstant("2026-13-15T08:30", "UTC"))
        assertNull(Zones.toInstant("2026-10-15T08:30", "Mars/Base"))
    }

    @Test
    fun daylightSavingGapsAndOverlapsAsTheServerReadsThem() {
        // Berlin, 2027-03-28: 02:00 jumps to 03:00. 02:30 does not exist and moves forward by the gap: 03:30 CEST.
        assertEquals("2027-03-28T01:30:00.000Z", Zones.toInstant("2027-03-28T02:30", "Europe/Berlin"))
        assertEquals("2027-03-28T03:30", Zones.localOf("2027-03-28T01:30:00.000Z", "Europe/Berlin"))
        // Berlin, 2026-10-25: 03:00 goes back to 02:00. 02:30 happens twice; the first one (CEST) counts.
        assertEquals("2026-10-25T00:30:00.000Z", Zones.toInstant("2026-10-25T02:30", "Europe/Berlin"))
    }

    @Test
    fun instantsReadInAZone() {
        assertEquals("2026-10-15T08:30", Zones.localOf("2026-10-15T06:30:00.000Z", "Europe/Berlin"))
        assertEquals("", Zones.localOf("not a time", "UTC"))
        assertEquals("Mon Nov 2, 2026 · 09:00", Zones.describe("2026-11-02T14:00:00.000Z", "America/New_York"))
        assertEquals("Mon Nov 2, 2026 · 09:00 EST", Zones.describe("2026-11-02T14:00:00.000Z", "America/New_York", withZone = true))
        assertEquals("Thu Oct 15, 2026 · 08:30", Zones.describeLocal("2026-10-15T08:30"))
        assertEquals("2026-10-15T09:00", Zones.todayAt("Europe/Berlin", "09:00", nowMs = ms("2026-10-14T23:30:00Z")))
        assertEquals("2026-10-15T09:00", Zones.todayAt("UTC", "09:00", days = 1, nowMs = ms("2026-10-14T23:30:00Z")))
        assertEquals(3, Zones.weekdayOf(2026, 10, 14))
    }
}
