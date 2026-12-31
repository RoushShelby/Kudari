package com.kudari.app.auto

/**
 * Says whether the car's 3D map is really arriving. Phones can hold a map back while their app isn't
 * open, and the car must never sit there without one: the simple map steps in until frames come again.
 * Pure logic so it is unit tested.
 */
internal class CarMapHealth {
    enum class Picture { WAITING, MAP, SIMPLE }

    private var startedMs = -1L
    private var hasFrame = false
    private var askedMs = -1L

    /** The map was started, or shown again: whatever it drew before may be old. */
    fun onStarted(nowMs: Long) {
        startedMs = nowMs
        hasFrame = false
        askedMs = -1L
    }

    /** The camera moved, so a new frame should follow. */
    fun onAsked(nowMs: Long) {
        if (askedMs < 0L) askedMs = nowMs
    }

    fun onFrame() {
        hasFrame = true
        askedMs = -1L
    }

    fun picture(nowMs: Long): Picture = when {
        startedMs < 0L -> Picture.SIMPLE
        !hasFrame -> if (nowMs - startedMs < START_MS) Picture.WAITING else Picture.SIMPLE
        askedMs >= 0L && nowMs - askedMs > LATE_MS -> Picture.SIMPLE
        else -> Picture.MAP
    }

    /** The map still owes a picture and the simple one hasn't stepped in yet. */
    fun isWaiting(nowMs: Long): Boolean =
        startedMs >= 0L && (!hasFrame || askedMs >= 0L) && picture(nowMs) != Picture.SIMPLE

    companion object {
        /** Time to build the map and load its style. */
        const val START_MS = 5_000L
        const val LATE_MS = 2_000L
    }
}
