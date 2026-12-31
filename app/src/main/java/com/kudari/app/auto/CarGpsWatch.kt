package com.kudari.app.auto

/**
 * Notices when GPS has stopped during a drive that runs with the phone app closed. Unless location
 * is allowed all the time, Android can hold back GPS from an app that isn't open, and directions,
 * speed limits and callouts then run late without the driver knowing why. Pure logic so it is unit
 * tested.
 */
class CarGpsWatch {
    private var lastFixMs: Long? = null
    private var changedAtMs: Long? = null

    /**
     * True when the driver should be asked to open Kudari on the phone.
     *
     * @param fixMs the time of the newest GPS fix, or null when there is none.
     * @param driving a drive is being recorded from live GPS (not a test drive).
     * @param gpsAllowed the app is showing, or location is allowed all the time: a gap is then only
     * bad reception, such as a tunnel.
     * @param nowMs a clock that never jumps.
     */
    fun needsPhone(fixMs: Long?, driving: Boolean, gpsAllowed: Boolean, nowMs: Long): Boolean {
        val since = changedAtMs
        val newFix = fixMs != null && fixMs != lastFixMs
        if (since == null || newFix || !driving || gpsAllowed) {
            if (fixMs != null) lastFixMs = fixMs
            changedAtMs = nowMs
            return false
        }
        return nowMs - since >= QUIET_MS
    }

    companion object {
        /** GPS normally answers every second. */
        const val QUIET_MS = 15_000L
        const val CHECK_MS = 3_000L
    }
}
