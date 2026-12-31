package com.kudari.app.data.convoy

import com.kudari.app.data.convoy.ConvoySession.End
import com.kudari.app.data.convoy.ConvoySession.Phase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whole convoys of simulated cars, with the relay in memory. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConvoySessionTest {
    private class Car(val name: String, val link: FakeRelay.Phone, val session: ConvoySession) {
        val state get() = session.state.value
        var place = ConvoyPlace(35.0, -83.0, 90)

        fun drive() {
            place = place.copy(latitude = place.latitude + 0.001)
            session.update(ConvoyCar(name, place = place))
        }

        /** How this car sees the one called [name]. */
        fun sees(name: String) = state.members.find { it.car?.name == name && !it.isMe }
    }

    private class Drive(val scope: TestScope) {
        val relay = FakeRelay(scope.backgroundScope) { scope.currentTime }
        val cars = mutableListOf<Car>()

        fun car(name: String): Car {
            val link = relay.phone()
            return Car(name, link, ConvoySession(link, scope.backgroundScope, { scope.currentTime }, { 1_000_000 + scope.currentTime }))
                .also(cars::add)
        }

        fun host(name: String = "Sam") = car(name).also {
            it.session.start(ConvoyCar(name))
            scope.runCurrent()
        }

        fun join(host: Car, name: String, code: String = host.state.invite!!) = car(name).also {
            it.session.join(ConvoyInvite.fromText(code)!!, ConvoyCar(name))
            scope.runCurrent()
        }

        /** Everyone drives, with a GPS fix each second. */
        fun drive(seconds: Int) = repeat(seconds) {
            cars.forEach { it.drive() }
            scope.advanceTimeBy(1_000)
            scope.runCurrent()
        }
    }

    private fun near(a: ConvoyPlace, b: ConvoyPlace, seconds: Int) =
        assertEquals(a.latitude, b.latitude, 0.001 * seconds + 0.0001)

    @Test
    fun `ten cars see each other`() = runTest {
        with(Drive(this)) {
            val host = host()
            repeat(9) { join(host, "Car$it") }
            drive(12)
            for (car in cars) {
                assertEquals(Phase.ON, car.state.phase)
                assertEquals(10, car.state.members.size)
                for (other in cars - car) near(other.place, car.sees(other.name)!!.car!!.place!!, 6)
            }
            val late = join(host, "Late")
            assertNull(late.state.members.find { !it.isMe })
            assertNotNull(late.state.end)
        }
    }

    @Test
    fun `a friend is on everyone's list before it shares its place, and sees who is there`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            host.drive()
            kai.drive()
            runCurrent()
            val jo = join(host, "Jo")
            assertEquals(setOf("Sam", "Kai", "Jo"), jo.state.members.map { it.car!!.name }.toSet())
            for (car in listOf(host, kai)) assertNull(car.sees("Jo")!!.car!!.place)
        }
    }

    @Test
    fun `places go out every five seconds, and less often when parked`() = runTest {
        with(Drive(this)) {
            val host = host()
            join(host, "Kai")
            drive(10)
            relay.seen.clear()
            drive(60)
            assertTrue("${relay.seen.size} messages from two cars", relay.seen.size in 22..26)
            relay.seen.clear()
            repeat(120) {
                host.session.update(ConvoyCar("Sam", place = host.place, parked = true))
                advanceTimeBy(1_000)
            }
            assertTrue("${relay.seen.size} parked", relay.seen.size in 4..6)
            relay.seen.clear()
            host.session.update(ConvoyCar("Sam", place = host.place, parked = true, needsStop = true))
            assertEquals("needing a stop goes out at once", 1, relay.seen.size)
        }
    }

    @Test
    fun `a dead zone turns a car gray at its last place, and it comes back by itself`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            host.session.closeJoining()
            drive(10)
            kai.link.signal = false
            val lastPlace = host.sees("Kai")!!.car!!.place
            drive(120)
            assertEquals(Phase.NO_SIGNAL, kai.state.phase)
            assertTrue(host.sees("Kai")!!.isLost(currentTime))
            assertEquals(lastPlace, host.sees("Kai")!!.car!!.place)
            assertTrue("the others are gray for the one without signal too", kai.sees("Sam")!!.isLost(currentTime))
            kai.link.signal = true
            drive(40)
            assertEquals(Phase.ON, kai.state.phase)
            assertFalse(host.sees("Kai")!!.isLost(currentTime))
            near(kai.place, host.sees("Kai")!!.car!!.place!!, 6)
            near(host.place, kai.sees("Sam")!!.car!!.place!!, 6)
        }
    }

    @Test
    fun `a car that comes back is told how old a place is`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            val jo = join(host, "Jo")
            drive(10)
            jo.link.signal = false
            kai.link.signal = false
            drive(60)
            kai.link.signal = true
            drive(35)
            assertTrue(kai.sees("Jo")!!.isLost(currentTime))
            assertFalse(kai.sees("Sam")!!.isLost(currentTime))
        }
    }

    @Test
    fun `a removed car can't read anything after`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            val jo = join(host, "Jo")
            drive(6)
            val code = host.state.invite!!
            host.session.remove(host.sees("Jo")!!.slot)
            runCurrent()
            assertEquals(End.REMOVED, jo.state.end)
            assertTrue(jo.state.members.isEmpty())
            assertNull(kai.sees("Jo"))
            cars -= jo
            drive(12)
            near(kai.place, host.sees("Kai")!!.car!!.place!!, 6)
            near(host.place, kai.sees("Sam")!!.car!!.place!!, 6)
            // The code Jo scanned is used up as well.
            assertNotEquals(code, host.state.invite)
            val again = join(host, "Jo again", code)
            assertEquals(End.REMOVED, again.state.end)
            assertNull(host.sees("Jo again"))
        }
    }

    @Test
    fun `a car in a dead zone gets the new key when it is back`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            val jo = join(host, "Jo")
            host.session.closeJoining()
            drive(6)
            kai.link.signal = false
            drive(5)
            host.session.remove(host.sees("Jo")!!.slot)
            cars -= jo
            drive(30)
            kai.link.signal = true
            drive(40)
            near(kai.place, host.sees("Kai")!!.car!!.place!!, 6)
            near(host.place, kai.sees("Sam")!!.car!!.place!!, 6)
            assertNull(kai.sees("Jo"))
        }
    }

    @Test
    fun `removing somebody works from a dead zone`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            val jo = join(host, "Jo")
            drive(6)
            host.link.signal = false
            host.session.remove(host.sees("Jo")!!.slot)
            drive(10)
            assertNotNull(kai.sees("Jo"))
            host.link.signal = true
            drive(40)
            assertEquals(End.REMOVED, jo.state.end)
            assertNull(kai.sees("Jo"))
            near(kai.place, host.sees("Kai")!!.car!!.place!!, 6)
        }
    }

    @Test
    fun `a leaked code is worthless after setting off`() = runTest {
        with(Drive(this)) {
            val host = host()
            join(host, "Kai")
            val code = host.state.invite!!
            host.session.closeJoining()
            runCurrent()
            assertNull(host.state.invite)
            val stranger = join(host, "Stranger", code)
            assertEquals(End.JOINING_CLOSED, stranger.state.end)
            // Opened again for a latecomer: the old picture of the code still doesn't work.
            host.session.openJoining()
            runCurrent()
            val again = join(host, "Stranger", code)
            assertEquals(End.REMOVED, again.state.end)
            assertNull(host.sees("Stranger"))
            assertEquals(Phase.ON, join(host, "Latecomer").state.phase)
        }
    }

    @Test
    fun `the relay never sees a name or a place`() = runTest {
        with(Drive(this)) {
            val host = host("Samantha")
            join(host, "Kaitlyn")
            host.session.update(ConvoyCar("Samantha", place = host.place, destination = ConvoyStop(35.5, -83.5, "Overlook")))
            // Where the cars were, as it would look if it weren't locked.
            val places = List(20) {
                drive(1)
                String(ConvoyFormat.encode(ConvoyCar("", place = host.place)).copyOfRange(3, 11), Charsets.ISO_8859_1)
            }
            assertTrue(relay.seen.size > 5)
            for (message in relay.seen) {
                val text = String(message, Charsets.ISO_8859_1)
                for (secret in places + listOf("Samantha", "Kaitlyn", "Overlook")) assertFalse(secret in text)
            }
        }
    }

    @Test
    fun `leaving takes the car off every list, also without signal`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            val jo = join(host, "Jo")
            drive(6)
            kai.session.leave()
            runCurrent()
            assertEquals(End.LEFT, kai.state.end)
            assertTrue(kai.state.members.isEmpty())
            assertNull(host.sees("Kai"))
            assertNull(jo.sees("Kai"))
            jo.link.signal = false
            jo.session.leave()
            cars -= listOf(kai, jo)
            drive(20)
            assertNotNull(host.sees("Jo"))
            jo.link.signal = true
            drive(40)
            assertNull(host.sees("Jo"))
            assertFalse(jo.link.isOpen)
        }
    }

    @Test
    fun `the host ends it for everyone`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            drive(6)
            host.session.leave()
            runCurrent()
            assertEquals(End.ENDED, kai.state.end)
            assertTrue(kai.state.members.isEmpty())
        }
    }

    @Test
    fun `the others carry on when the host's phone is lost`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            val jo = join(host, "Jo")
            drive(6)
            host.link.signal = false
            drive(60)
            near(jo.place, kai.sees("Jo")!!.car!!.place!!, 6)
            assertTrue(kai.sees("Sam")!!.isLost(currentTime))
        }
    }

    @Test
    fun `joining waits for a host without signal`() = runTest {
        with(Drive(this)) {
            val host = host()
            val code = host.state.invite!!
            host.link.signal = false
            val kai = join(host, "Kai", code)
            assertEquals(Phase.ASKING, kai.state.phase)
            host.link.signal = true
            drive(20)
            assertEquals(Phase.ON, kai.state.phase)
        }
    }

    @Test
    fun `only the host sets the way`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            val stop = ConvoyStop(35.5, -83.5, "Overlook")
            host.session.update(ConvoyCar("Sam", regroup = stop))
            kai.session.update(ConvoyCar("Kai", destination = stop, needsStop = true))
            runCurrent()
            assertEquals(stop, kai.sees("Sam")!!.car!!.regroup)
            assertTrue(host.sees("Kai")!!.car!!.needsStop)
            assertNull(host.sees("Kai")!!.car!!.destination)
        }
    }

    @Test
    fun `convoy pauses when the relay is over its limit, and comes back`() = runTest {
        with(Drive(this)) {
            val host = host()
            val kai = join(host, "Kai")
            drive(6)
            relay.busy = true
            kai.link.cut(ConvoyLink.Closed.LOST)
            drive(10)
            assertEquals(Phase.PAUSED, kai.state.phase)
            relay.busy = false
            drive(310)
            assertEquals(Phase.ON, kai.state.phase)
        }
    }
}
