package com.kudari.app.data

import com.kudari.app.BuildConfig

/** How the app names itself to the free map servers (OSM, Nominatim, Overpass, OSRM), as their usage policies require. */
object AppIdentity {
    val USER_AGENT = "Kudari/${BuildConfig.VERSION_NAME} (Android; ${BuildConfig.APPLICATION_ID})"
}
