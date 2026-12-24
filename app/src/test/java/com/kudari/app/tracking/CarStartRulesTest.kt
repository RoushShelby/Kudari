package com.kudari.app.tracking

import com.kudari.app.tracking.CarStartRules.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarStartRulesTest {
    private fun decide(
        cue: Boolean = true,
        autoStop: Boolean = true,
        location: Boolean = true,
        background: Boolean = true,
        visible: Boolean = false,
        recording: Boolean = false
    ) = CarStartRules.decide(cue, autoStop, location, background, visible, recording)

    @Test fun startsByItselfWithLocationAllowedAllTheTime() = assertEquals(Decision.START, decide())

    @Test fun asksWhenLocationIsOnlyAllowedInUse() = assertEquals(Decision.ASK, decide(background = false))

    @Test fun startsWithoutAskingWhileTheAppIsOnScreen() =
        assertEquals(Decision.START, decide(background = false, visible = true))

    @Test fun doesNothingWhenOffOrAlreadyRecording() {
        assertEquals(Decision.IGNORE, decide(cue = false))
        assertEquals(Decision.IGNORE, decide(location = false))
        assertEquals(Decision.IGNORE, decide(recording = true))
    }

    /** Auto stop is what ends the drive, so nothing may start by itself without it. */
    @Test fun neverStartsWithAutoStopOff() = assertEquals(Decision.IGNORE, decide(autoStop = false))

    @Test fun oldDrivingEventsAreIgnored() {
        assertTrue(CarStartRules.isFresh(60_000L))
        assertFalse(CarStartRules.isFresh(30 * 60_000L))
    }

    @Test fun onlyPickedCarsCount() {
        val picked = setOf("AA:BB:CC:DD:EE:FF")
        assertTrue(CarStartRules.isPickedCar("aa:bb:cc:dd:ee:ff", picked))
        assertFalse(CarStartRules.isPickedCar("11:22:33:44:55:66", picked)) // headphones
        assertFalse(CarStartRules.isPickedCar(null, picked))
        assertFalse(CarStartRules.isPickedCar("AA:BB:CC:DD:EE:FF", emptySet()))
    }

    // Device classes as Android reports them.
    private fun device(name: String, deviceClass: Int?) = PairedDevice(name, name, CarStartRules.deviceKind(deviceClass))
    private val car = device("car", 0x0420)
    private val handsFree = device("hands-free", 0x0408)
    private val watch = device("watch", 0x0704)
    private val controller = device("controller", 0x0508)
    private val earbuds = device("earbuds", 0x0418)
    private val nameless = device("nameless", 0x1F00)
    private val silent = device("silent", null)

    @Test fun onlyCarsAreOfferedWhenPickingOne() {
        val all = listOf(car, handsFree, watch, controller, earbuds, nameless, silent)
        assertEquals(listOf(car, handsFree), CarStartRules.likelyCars(all, emptySet()))
    }

    @Test fun withNoClearCarTheUnknownDevicesAreOffered() {
        assertEquals(listOf(nameless, silent), CarStartRules.likelyCars(listOf(watch, controller, nameless, silent), emptySet()))
        assertTrue(CarStartRules.likelyCars(listOf(watch, controller), emptySet()).isEmpty())
    }

    @Test fun aPickedDeviceStaysListedSoItCanBeTurnedOff() =
        assertEquals(listOf(car, watch), CarStartRules.likelyCars(listOf(car, watch, controller), setOf("WATCH")))
}
