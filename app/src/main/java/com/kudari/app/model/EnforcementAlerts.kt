package com.kudari.app.model

/**
 * Police and speed-camera alerts are illegal in some countries. Where they are, the app neither
 * shows them nor lets the driver report them. The country comes from the SIM (then the network,
 * then the phone's region), set once at startup.
 */
object EnforcementAlerts {
    // shortcut: a hand-kept list (TomTom's legality notes plus France's 2023 rule), extend when expanding beyond the US.
    private val BANNED = setOf("FR", "DE", "CH", "CY", "MK", "BE")

    @Volatile var allowed: Boolean = true
        private set

    fun allowedIn(countryIso: String?): Boolean = countryIso?.uppercase() !in BANNED

    fun setCountry(countryIso: String?) {
        allowed = allowedIn(countryIso)
    }

    fun isEnforcement(type: RoadReportType): Boolean =
        type == RoadReportType.POLICE || type == RoadReportType.SPEED_CAMERA

    /** Report types the driver may see and report here. */
    fun visibleTypes(): List<RoadReportType> =
        if (allowed) RoadReportType.entries else RoadReportType.entries.filterNot(::isEnforcement)

    fun <T> visible(items: List<T>, typeOf: (T) -> RoadReportType): List<T> =
        if (allowed) items else items.filterNot { isEnforcement(typeOf(it)) }
}
