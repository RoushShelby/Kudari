package com.kudari.app.navigation

/**
 * How early spoken directions and rally pace notes come, picked in Settings > Driving.
 * [leadSeconds] is how many seconds of travel before a corner its final call starts. Making the
 * voice clip, letting the car switch its speakers and saying the words take 3 to 4 of them, so the
 * driver is left with the rest to slow down and turn;
 * [scale] stretches or shrinks every call point.
 */
enum class CalloutTiming(val label: String, val leadSeconds: Double, val scale: Double) {
    VERY_EARLY("Very early", 15.0, 1.6),
    EARLY("Early", 12.0, 1.3),
    NORMAL("Normal", 10.0, 1.0),
    LATE("Late", 6.0, 0.7);

    companion object {
        fun fromKey(raw: String?): CalloutTiming = entries.firstOrNull { it.name == raw } ?: NORMAL
    }
}
