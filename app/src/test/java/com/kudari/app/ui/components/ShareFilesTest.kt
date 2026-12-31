package com.kudari.app.ui.components

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShareFilesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** A picture gallery that takes no new pictures, as when the phone is full. */
    private class FullGallery : ContentProvider() {
        override fun onCreate() = true
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    }

    @Test
    fun aPictureThatCannotBeSavedSaysSo() {
        ShadowContentResolver.registerProviderInternal("media", FullGallery())
        val saved = ShareFiles.saveToGallery(context, Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888), "card")
        assertFalse(saved)
        assertTrue(ShadowToast.getTextOfLatestToast().orEmpty().startsWith("Couldn't save the picture"))
    }
}
