package com.kudari.app.model

import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** A month of saved drives, added up. Speed is left out on purpose: it is nothing to beat next month. */
data class DriveMonth(
    val year: Int,
    /** 0 for January, like [Calendar.MONTH]. */
    val month: Int,
    val tripIds: Set<String>,
    val seconds: Long,
    val longestMeters: Double,
    /** Meters for each day of the month with a drive, from 1. A drive counts on the day it was saved. */
    val metersByDay: Map<Int, Double>,
    /** The Garage car with the most distance, or empty when no drive has a car. */
    val vehicleId: String
) {
    val drives: Int get() = tripIds.size
    val meters: Double get() = metersByDay.values.sum()

    /** One number for each month, in order. */
    val key: Int get() = year * 12 + month
    val name: String get() = DateFormatSymbols(Locale.US).months[month]
    val title: String get() = "$name $year"

    companion object {
        /** The months with a drive in them, newest first. */
        fun from(trips: List<DriveTrip>, zone: TimeZone = TimeZone.getDefault()): List<DriveMonth> {
            val calendar = Calendar.getInstance(zone, Locale.US)
            val dated = trips.mapNotNull { trip ->
                calendar.time = trip.createdAt?.toDate() ?: return@mapNotNull null
                Dated(calendar[Calendar.YEAR], calendar[Calendar.MONTH], calendar[Calendar.DAY_OF_MONTH], trip)
            }
            return dated.groupBy { it.year to it.month }.map { (at, own) ->
                DriveMonth(
                    year = at.first,
                    month = at.second,
                    tripIds = own.map { it.trip.id }.toSet(),
                    seconds = own.sumOf { it.trip.durationSeconds },
                    longestMeters = own.maxOf { it.trip.distanceMeters },
                    metersByDay = own.groupBy { it.day }.mapValues { (_, day) -> day.sumOf { it.trip.distanceMeters } },
                    vehicleId = own.filter { it.trip.vehicleId.isNotEmpty() }
                        .groupBy { it.trip.vehicleId }
                        .maxByOrNull { (_, car) -> car.sumOf { it.trip.distanceMeters } }?.key.orEmpty()
                )
            }.sortedByDescending { it.key }
        }
    }

    private class Dated(val year: Int, val month: Int, val day: Int, val trip: DriveTrip)
}
