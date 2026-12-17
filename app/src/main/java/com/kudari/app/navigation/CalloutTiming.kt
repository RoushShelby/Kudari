package com.kudari.app.navigation

/**
 * How early spoken directions and rally pace notes come, picked in Settings > Driving.
 * [leadSeconds] is how many seconds of travel before a corner its final call is read;
 * [scale] stretches or shrinks every call point.
 */
enum class CalloutTiming(val label: String, val leadSeconds: Double, val scale: Double) {
    VERY_EARLY("Very early", 12.0, 1.6),
    EARLY("Early", 9.0, 1.3),
    NORMAL("Normal", 7.0, 1.0),
    LATE("Late", 4.5, 0.7);

    companion object {
        fun fromKey(raw: String?): CalloutTiming = entries.firstOrNull { it.name == raw } ?: NORMAL
    }
}
