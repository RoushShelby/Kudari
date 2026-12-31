package com.kudari.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class KeepUnchangedTest {
    private data class Row(val id: String, val version: Int)

    private val stored = mutableMapOf<String, String>()
    private val loads = mutableListOf<List<String>>()
    private val keep = KeepUnchanged<Row, String>(Row::id) { ids ->
        loads += ids
        ids.mapNotNull { id -> stored[id]?.let { id to it } }.toMap()
    }

    @Test
    fun onlyTheChangedDriveIsLoadedAgain() = runBlocking {
        stored += mapOf("a" to "A1", "b" to "B1", "c" to "C1")
        assertEquals(listOf("A1", "B1", "C1"), keep.of(listOf(Row("a", 1), Row("b", 1), Row("c", 1))))
        stored["b"] = "B2"
        assertEquals(listOf("A1", "B2", "C1"), keep.of(listOf(Row("a", 1), Row("b", 2), Row("c", 1))))
        assertEquals(listOf(listOf("a", "b", "c"), listOf("b")), loads)
    }

    @Test
    fun followsTheOrderAndDropsDeletedDrives() = runBlocking {
        stored += mapOf("a" to "A", "b" to "B")
        keep.of(listOf(Row("a", 1), Row("b", 1)))
        assertEquals(listOf("B", "A"), keep.of(listOf(Row("b", 1), Row("a", 1))))
        assertEquals(listOf("B"), keep.of(listOf(Row("b", 1))))
        // Back again after a delete: read fresh, not from what was kept.
        stored["a"] = "A new"
        assertEquals(listOf("A new", "B"), keep.of(listOf(Row("a", 1), Row("b", 1))))
    }

    @Test
    fun aDriveDeletedWhileLoadingIsLeftOutAndTriedAgain() = runBlocking {
        stored["a"] = "A"
        assertEquals(listOf("A"), keep.of(listOf(Row("a", 1), Row("b", 1))))
        stored["b"] = "B"
        assertEquals(listOf("A", "B"), keep.of(listOf(Row("a", 1), Row("b", 1))))
    }
}
