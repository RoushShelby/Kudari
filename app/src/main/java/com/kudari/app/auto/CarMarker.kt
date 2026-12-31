package com.kudari.app.auto

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.kudari.app.data.garage.MarkerBlend
import com.kudari.app.data.garage.MarkerPicture

/** Gets the Garage car ready to stand on the car's map: tires on the road and a shadow behind it. */
internal object CarMarker {
    /** The same picture when it is a photo, is ready already, or has no car to be found in it. */
    fun grounded(marker: MarkerPicture): MarkerPicture {
        if (marker.isPhoto || marker.footing != null) return marker
        val saved = marker.image.asAndroidBitmap()
        val w = saved.width
        val h = saved.height
        val pixels = IntArray(w * h)
        saved.getPixels(pixels, 0, w, 0, 0, w, h)
        val footing = MarkerBlend.footing(pixels, w, h) ?: return marker
        MarkerBlend.shadeTowardGround(pixels, w, h)
        val shaded = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        val side = MarkerBlend.SHADOW_PX
        val shadow = Bitmap.createBitmap(MarkerBlend.castShadow(pixels, w, h), side, side, Bitmap.Config.ARGB_8888)
        return MarkerPicture(shaded.asImageBitmap(), isPhoto = false, footing = footing, shadow = shadow.asImageBitmap())
    }
}
