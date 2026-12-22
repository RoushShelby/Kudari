package com.kudari.app.ui.components

import com.kudari.app.model.GeoPointData
import com.kudari.app.model.RouteSnapshotFrame
import kotlin.math.atan
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sinh

/** Parts of the map covered by the search bar, the buttons and the Start Drive card, in pixels. */
internal data class MapInsets(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f)

/** Center and [MapCameraState] zoom for a flat, north-up view. */
internal data class PreviewCamera(val lat: Double, val lng: Double, val zoom: Double)

/**
 * The flat, north-up view that shows every one of [points] in the part of the map left clear by
 * [insets], for looking over a whole route before driving it. [pixelScale] is
 * [MapCameraState.pixelScale]. Null when there is nothing to fit or no clear space.
 */
internal fun routePreviewCamera(
    points: List<GeoPointData>,
    widthPx: Float,
    heightPx: Float,
    insets: MapInsets,
    pixelScale: Double,
    marginFraction: Double = 0.08
): PreviewCamera? {
    val clearW = widthPx - insets.left - insets.right
    val clearH = heightPx - insets.top - insets.bottom
    if (points.isEmpty() || clearW <= 0f || clearH <= 0f || pixelScale <= 0.0) return null
    val xs = points.map { RouteSnapshotFrame.mercX(it.lng) }
    val ys = points.map { RouteSnapshotFrame.mercY(it.lat) }
    // A route of a few meters still gets a street-level view, not an endless zoom.
    val spanX = (xs.max() - xs.min()).coerceAtLeast(1e-9)
    val spanY = (ys.max() - ys.min()).coerceAtLeast(1e-9)
    val usable = 1.0 - 2.0 * marginFraction
    val tile = 256.0 * pixelScale
    val zoom = log2(minOf(clearW * usable / spanX, clearH * usable / spanY) / tile).coerceIn(3.0, 16.5)
    val world = tile * 2.0.pow(zoom)
    // The screen's middle is off the clear part's middle by half the difference between the insets.
    val x = (xs.min() + xs.max()) / 2.0 + (insets.right - insets.left) / 2.0 / world
    val y = (ys.min() + ys.max()) / 2.0 + (insets.bottom - insets.top) / 2.0 / world
    val lat = Math.toDegrees(atan(sinh(Math.PI * (1.0 - 2.0 * y))))
    return PreviewCamera(lat, x * 360.0 - 180.0, zoom)
}
