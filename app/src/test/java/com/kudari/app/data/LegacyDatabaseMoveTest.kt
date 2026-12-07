package com.kudari.app.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegacyDatabaseMoveTest {
  @get:Rule val tmp = TemporaryFolder()

  private val legacy = KudariDatabase.LEGACY_DATABASE_NAME
  private val current = KudariDatabase.DATABASE_NAME

  private fun write(dir: File, name: String, text: String) = File(dir, name).writeText(text)

  @Test fun movesDatabaseAndSideFilesToKudariName() {
    val dir = tmp.root
    write(dir, legacy, "trips")
    write(dir, "$legacy-wal", "wal")
    write(dir, "$legacy-shm", "shm")

    KudariDatabase.moveLegacyDatabaseFiles(dir)

    assertEquals("trips", File(dir, current).readText())
    assertEquals("wal", File(dir, "$current-wal").readText())
    assertEquals("shm", File(dir, "$current-shm").readText())
    assertFalse(File(dir, legacy).exists())
    assertFalse(File(dir, "$legacy-wal").exists())
  }

  @Test fun leavesExistingKudariDatabaseAlone() {
    val dir = tmp.root
    write(dir, legacy, "old")
    write(dir, current, "new")

    KudariDatabase.moveLegacyDatabaseFiles(dir)

    assertEquals("new", File(dir, current).readText())
    assertEquals("old", File(dir, legacy).readText())
  }

  @Test fun doesNothingOnFreshInstall() {
    KudariDatabase.moveLegacyDatabaseFiles(tmp.root)
    assertTrue(tmp.root.listFiles()!!.isEmpty())
  }

  @Test fun rollsBackWhenASideFileCannotMove() {
    val dir = tmp.root
    write(dir, legacy, "trips")
    write(dir, "$legacy-wal", "wal")
    write(dir, "$legacy-shm", "shm")
    // A stray -shm under the new name blocks that rename; nothing should end up half-moved.
    write(dir, "$current-shm", "stray")

    KudariDatabase.moveLegacyDatabaseFiles(dir)

    assertEquals("trips", File(dir, legacy).readText())
    assertEquals("wal", File(dir, "$legacy-wal").readText())
    assertFalse(File(dir, current).exists())
    assertFalse(File(dir, "$current-wal").exists())
  }
}
