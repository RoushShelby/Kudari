package com.kudari.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test

/** Location history and the signed-in account must never go to Google's automatic cloud backup. */
class BackupRulesTest {
  private val privateFiles = setOf(
    "database:kudari_local_trips.db",
    "database:kudari_local_trips.db-wal",
    "database:kudari_local_trips.db-shm",
    // The pre-rename DrivePulse trips database, moved on first launch but still excluded.
    "database:drivepulse_local_trips.db",
    "database:drivepulse_local_trips.db-wal",
    "database:drivepulse_local_trips.db-shm",
    "sharedpref:kudari_saved_places.xml",
    "sharedpref:kudari_google_account.xml",
    "sharedpref:kudari_known_speed_limits.xml",
    "sharedpref:kudari_last_location.xml",
    // Garage car pictures and settings.
    "file:garage/",
    "sharedpref:kudari_garage.xml",
    // Names the driver's Bluetooth devices.
    "sharedpref:kudari_car_start.xml",
    // Whole drives a backup held that this version could not read.
    "file:drive-backup-unreadable-trips.json",
  )

  private fun excludes(file: String, parentTag: String): Set<String> {
    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
      .parse(File("src/main/res/xml/$file"))
    val parent = doc.getElementsByTagName(parentTag).item(0) as org.w3c.dom.Element
    val nodes = parent.getElementsByTagName("exclude")
    return (0 until nodes.length).map {
      val e = nodes.item(it) as org.w3c.dom.Element
      "${e.getAttribute("domain")}:${e.getAttribute("path")}"
    }.toSet()
  }

  @Test fun legacyBackupExcludesPrivateFiles() =
    assertEquals(privateFiles, excludes("backup_rules.xml", "full-backup-content"))

  @Test fun cloudBackupExcludesPrivateFiles() =
    assertEquals(privateFiles, excludes("data_extraction_rules.xml", "cloud-backup"))
}
