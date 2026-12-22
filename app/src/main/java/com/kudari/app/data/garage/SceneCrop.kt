package com.kudari.app.data.garage

/**
 * The 16:9 part of a picture that becomes a Garage background. [x] and [y] are its middle as a share
 * of the picture, and [zoom] 1 is the biggest part that fits.
 */
data class SceneCrop(val x: Float = 0.5f, val y: Float = 0.5f, val zoom: Float = 1f) {
    /** In pixels of the picture. */
    data class Window(val left: Float, val top: Float, val width: Float, val height: Float)

    /** The part of a [pictureWidth] by [pictureHeight] picture. It never goes over the edges. */
    fun window(pictureWidth: Int, pictureHeight: Int): Window {
        val width = minOf(pictureWidth.toFloat(), pictureHeight * RATIO) / zoom.coerceIn(1f, MAX_ZOOM)
        val height = width / RATIO
        return Window(
            left = (x * pictureWidth - width / 2).coerceIn(0f, pictureWidth - width),
            top = (y * pictureHeight - height / 2).coerceIn(0f, (pictureHeight - height).coerceAtLeast(0f)),
            width = width,
            height = height
        )
    }

    /** After dragging the picture by [dx] and [dy], as shares of the frame's width and height, and zooming. */
    fun moved(dx: Float, dy: Float, zoomBy: Float, pictureWidth: Int, pictureHeight: Int): SceneCrop {
        val zoomed = copy(zoom = (zoom * zoomBy).coerceIn(1f, MAX_ZOOM))
        val size = zoomed.window(pictureWidth, pictureHeight)
        // Kept where it really is, so a drag past the edge doesn't have to be undone first.
        val end = zoomed.copy(x = x - dx * size.width / pictureWidth, y = y - dy * size.height / pictureHeight)
            .window(pictureWidth, pictureHeight)
        return zoomed.copy(
            x = (end.left + end.width / 2) / pictureWidth,
            y = (end.top + end.height / 2) / pictureHeight
        )
    }

    companion object {
        const val RATIO = 16f / 9f
        const val MAX_ZOOM = 4f
    }
}
