package com.kudari.app.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EvenHistoryTest {
    private fun fill(history: EvenHistory<Int>, count: Int, check: (List<Int>) -> Unit = {}): List<Int> {
        var list = emptyList<Int>()
        for (i in 0 until count) {
            list = history.add(list, i)
            check(list)
        }
        return list
    }

    @Test fun aShortDriveKeepsEverything() {
        assertEquals((0 until 10).toList(), fill(EvenHistory(10), 10))
    }

    @Test fun aLongDriveKeepsItsStartItsEndAndEvenSteps() {
        for (max in listOf(10, 11)) {
            var added = 0
            fill(EvenHistory(max), 1_000) { list ->
                assertEquals(0, list.first())
                assertEquals(added++, list.last())
                assertTrue("${list.size} kept", list.size <= max + 1)
                val steps = list.zipWithNext { a, b -> b - a }
                // The newest one can be closer to the one before it.
                assertTrue("$list", steps.dropLast(1).toSet().size <= 1)
                if (steps.size > 1) assertTrue("$list", steps.last() <= steps.first())
                if (added > max) assertTrue("$list", list.size >= max / 2)
            }
        }
    }

    @Test fun aNewDriveStartsOver() {
        val history = EvenHistory<Int>(10)
        fill(history, 100)
        assertEquals((0 until 10).toList(), fill(history, 10))
        fill(history, 100)
        // A drive can also start with the spot the car is at.
        assertEquals(listOf(7, 8, 9), history.add(history.add(listOf(7), 8), 9))
    }
}
