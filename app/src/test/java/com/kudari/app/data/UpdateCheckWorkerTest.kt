package com.kudari.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckWorkerTest {

    @Test
    fun `notifies once for each newer version`() {
        assertTrue(UpdateCheckWorker.shouldNotify(versionCode = 205, lastNotified = 0, dismissed = false))
        assertTrue(UpdateCheckWorker.shouldNotify(versionCode = 206, lastNotified = 205, dismissed = false))
        assertFalse(UpdateCheckWorker.shouldNotify(versionCode = 205, lastNotified = 205, dismissed = false))
    }

    @Test
    fun `no notification for a version the driver chose Later on`() {
        assertFalse(UpdateCheckWorker.shouldNotify(versionCode = 206, lastNotified = 0, dismissed = true))
    }
}
