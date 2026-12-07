package com.kudari.app.model

import java.util.Date

/**
 * Lightweight replacement for the Firebase Timestamp that trips and preferences used to carry.
 * Kept API-compatible (seconds, nanoseconds, toDate(), now()) so screens did not need rewiring.
 */
data class Timestamp(
    val seconds: Long,
    val nanoseconds: Int = 0
) : Comparable<Timestamp> {
    constructor(date: Date) : this(
        seconds = Math.floorDiv(date.time, 1000L),
        nanoseconds = (Math.floorMod(date.time, 1000L) * 1_000_000L).toInt()
    )

    fun toDate(): Date = Date(toEpochMillis())

    fun toEpochMillis(): Long = seconds * 1000L + nanoseconds / 1_000_000L

    override fun compareTo(other: Timestamp): Int =
        compareValuesBy(this, other, Timestamp::seconds, Timestamp::nanoseconds)

    companion object {
        fun now(): Timestamp = Timestamp(Date())
        fun fromEpochMillis(ms: Long): Timestamp = Timestamp(Date(ms))
    }
}
