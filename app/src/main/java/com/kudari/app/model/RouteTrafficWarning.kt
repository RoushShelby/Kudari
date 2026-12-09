package com.kudari.app.model

/** The "crash on your route" banner and spoken line. */
object RouteTrafficWarning {

    data class Message(val text: String, val spoken: String)

    /** Below this much delay a freshly planned route doesn't need a traffic warning. */
    const val HEAVY_TRAFFIC_MIN = 3L

    /**
     * Builds the warning for [newAlerts] (crashes or jams not yet announced) on the chosen route,
     * or, when the route is first planned ([firstLook]), for heavy traffic alone. Null when there
     * is nothing worth saying.
     */
    fun message(newAlerts: List<RouteTrafficAlert>, delayMin: Long, firstLook: Boolean): Message? {
        val delayText = if (delayMin >= 1L) " Traffic is adding about $delayMin min." else ""
        val delaySpoken = if (delayMin >= 1L) " About $delayMin minute${if (delayMin == 1L) "" else "s"} of delay." else ""
        val lead = newAlerts.firstOrNull()
        if (lead != null) {
            val kind = kindFor(lead.type)
            val more = newAlerts.size - 1
            val extra = if (more > 0) " and $more more alert${if (more == 1) "" else "s"}" else ""
            val detail = cleanLabel(lead.label).let { if (it.isBlank()) "" else " ($it)" }
            return Message(
                text = "$kind on your route$detail$extra.$delayText",
                spoken = "Heads up. $kind reported on your route ahead.$delaySpoken"
            )
        }
        if (firstLook && delayMin >= HEAVY_TRAFFIC_MIN) {
            return Message(
                text = "Heavy traffic on your route.$delayText",
                spoken = "Heads up. Heavy traffic on your route.$delaySpoken"
            )
        }
        return null
    }

    private fun kindFor(type: RoadReportType): String = when (type) {
        RoadReportType.ACCIDENT -> "Crash"
        RoadReportType.TRAFFIC_JAM -> "Heavy traffic"
        else -> "Hazard"
    }

    /** Where and what, without the kind or source ("Crash • I-35 • Stopped (TomTom)" -> "I-35 • Stopped"). */
    internal fun cleanLabel(label: String): String =
        label.removeSuffix(" (TomTom)").split(" • ").drop(1).joinToString(" • ").trim()
}
