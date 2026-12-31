package com.kudari.app

import com.kudari.app.model.DriveMonth
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.Timestamp
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveMonthTest {
    private val chicago = TimeZone.getTimeZone("America/Chicago")

    private fun drive(id: String, year: Int, month: Int, day: Int, hour: Int = 12, km: Double = 10.0, car: String = "", seconds: Long = 600) = DriveTrip(
        id = id, distanceMeters = km * 1000, durationSeconds = seconds, vehicleId = car,
        createdAt = Timestamp(Calendar.getInstance(chicago).apply { clear(); set(year, month - 1, day, hour, 0) }.time)
    )

    @Test fun drivesAreAddedUpByMonthNewestFirst() {
        val months = DriveMonth.from(
            listOf(
                drive("a", 2026, 11, 30), drive("b", 2026, 12, 1, km = 4.0), drive("c", 2026, 12, 1, km = 6.0),
                drive("d", 2026, 12, 20, km = 30.0, seconds = 1_800), drive("e", 2025, 12, 5)
            ),
            chicago
        )
        assertEquals(listOf("December 2026", "November 2026", "December 2025"), months.map { it.title })
        val december = months.first()
        assertEquals(3, december.drives)
        assertEquals(40_000.0, december.meters, 0.01)
        assertEquals(3_000L, december.seconds)
        assertEquals(30_000.0, december.longestMeters, 0.01)
        assertEquals(mapOf(1 to 10_000.0, 20 to 30_000.0), december.metersByDay)
    }

    @Test fun aLateDriveCountsWhereTheDriverIs() {
        // 11 PM on New Year's Eve in Chicago is already January in London.
        val late = listOf(drive("a", 2026, 12, 31, hour = 23))
        assertEquals("December 2026", DriveMonth.from(late, chicago).single().title)
        assertEquals("January 2027", DriveMonth.from(late, TimeZone.getTimeZone("Europe/London")).single().title)
    }

    @Test fun theCarIsTheOneDrivenFurthest() {
        val drives = listOf(
            drive("a", 2026, 12, 1, km = 5.0, car = "one"), drive("b", 2026, 12, 2, km = 5.0, car = "one"),
            drive("c", 2026, 12, 3, km = 20.0, car = "two"), drive("d", 2026, 12, 4, km = 90.0)
        )
        assertEquals("two", DriveMonth.from(drives, chicago).single().vehicleId)
        assertEquals("", DriveMonth.from(drives.takeLast(1), chicago).single().vehicleId)
    }

    @Test fun nothingSavedMeansNoMonths() {
        assertTrue(DriveMonth.from(emptyList()).isEmpty())
        assertTrue(DriveMonth.from(listOf(DriveTrip(id = "undated"))).isEmpty())
    }
}
