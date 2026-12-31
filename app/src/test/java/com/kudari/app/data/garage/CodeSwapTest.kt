package com.kudari.app.data.garage

import com.kudari.app.data.garage.CodeSwap.State
import com.kudari.app.data.garage.CodeSwap.Why
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CodeSwapTest {
    private class Phone(test: TestScope, air: FakeAir, private val car: String?) {
        val link = air.link()
        val kept = mutableListOf<FriendCard>()
        val swap = CodeSwap(
            link = link,
            scope = test.backgroundScope,
            keep = { codes ->
                val card = (FriendCardCode.decode(codes.first()) as? FriendCardCode.Scan.Card)?.card
                card?.also(kept::add)
            },
            slowWork = StandardTestDispatcher(test.testScheduler)
        )
        val state get() = swap.state.value
        val code get() = (state as State.Showing).code

        fun host() = swap.host { card() }
        fun use(car: String) = swap.useCard(card(car))
        fun join(code: String) = swap.join(code) { card() }
        private fun card(car: String? = this.car) = listOfNotNull(car).map { FriendCardCode.encodeCard(FriendCard(it, "", it, "coupe-blue", "minimal", 700, emptyList())) }
    }

    private fun TestScope.pass(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun wrongFor(code: String) = code.dropLast(1) + SwapCode.ALPHABET.first { it != code.last() }

    @Test fun bothFriendsGetEachOthersCard() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        val bob = Phone(this, air, "bob-car")
        ann.host()
        pass(100)
        bob.join(ann.code)
        pass(5_000)
        assertEquals("ann-car", (bob.state as State.Done).card?.id)
        assertEquals("bob-car", (ann.state as State.Done).card?.id)
        assertEquals(1, ann.kept.size)
        assertEquals(1, bob.kept.size)
    }

    @Test fun aCodeWorksOnceAndTheNextOneIsDifferent() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        ann.host()
        pass(100)
        val code = ann.code
        Phone(this, air, "bob-car").join(code)
        pass(5_000)
        val cat = Phone(this, air, "cat-car")
        cat.join(code)
        pass(61_000)
        assertEquals(State.Stopped(Why.NOT_FOUND), cat.state)
        assertEquals(listOf("bob-car"), ann.kept.map { it.id })
        ann.host()
        pass(100)
        assertNotEquals(code, ann.code)
    }

    @Test fun aCodeRunsOutAfterTenMinutes() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        ann.host()
        pass(100)
        val code = ann.code
        pass(SwapCode.LIFETIME_MS - 1_000)
        assertEquals(code, ann.code)
        pass(1_000)
        assertEquals(State.Stopped(Why.EXPIRED), ann.state)
        assertNull(ann.link.name)
        val bob = Phone(this, air, "bob-car")
        bob.join(code)
        pass(61_000)
        assertEquals(State.Stopped(Why.NOT_FOUND), bob.state)
        assertTrue(ann.kept.isEmpty())
    }

    @Test fun aNewCodeOrLeavingTurnsTheOldOneOff() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        ann.host()
        pass(100)
        val old = ann.code
        ann.host()
        pass(100)
        assertNotEquals(old, ann.code)
        ann.swap.stop()
        assertEquals(State.Idle, ann.state)
        assertNull(ann.link.name)
    }

    @Test fun aFriendWithoutACarCanStillSendACrew() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        ann.host()
        pass(100)
        val crew = FriendCardCode.encodeCrew(Crew("00".repeat(16), "Owls", 1, listOf(CrewMember("00".repeat(6), "Bob"))), "00".repeat(6))
        val bob = Phone(this, air, null)
        bob.swap.join(ann.code) { listOf(crew) }
        pass(5_000)
        assertEquals(State.Done(null), ann.state)
        assertEquals("ann-car", (bob.state as State.Done).card?.id)
    }

    @Test fun aWrongCodeFindsNobody() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        val bob = Phone(this, air, "bob-car")
        ann.host()
        pass(100)
        bob.join(wrongFor(ann.code))
        pass(120_000)
        assertEquals(State.Stopped(Why.NOT_FOUND), bob.state)
        assertTrue(ann.state is State.Showing)
        assertTrue(ann.kept.isEmpty() && bob.kept.isEmpty())
    }

    @Test fun guessingTurnsTheCodeOff() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        ann.host()
        pass(100)
        // Skips the hint and connects anyway, the way a tampered app could.
        repeat(SwapCode.MAX_WRONG) {
            assertTrue("try $it", ann.state is State.Showing)
            val guesser = air.link()
            guesser.search(object : SwapLink.Events {
                override fun onFound(phone: String, name: String) = guesser.connect(phone)
                override fun onConnecting(phone: String, token: ByteArray) = guesser.accept(phone)
                override fun onConnected(phone: String) = guesser.send(phone, ByteArray(33) { 1 })
                override fun onMessage(phone: String, bytes: ByteArray) = throw AssertionError("The host answered a wrong code")
                override fun onClosed(phone: String) = Unit
                override fun onUnavailable() = Unit
            })
            pass(1_000)
            guesser.close()
        }
        assertEquals(State.Stopped(Why.TOO_MANY_WRONG), ann.state)
        assertNull(ann.link.name)
    }

    @Test fun aConnectionThatFailsAtFirstIsTriedAgain() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        val bob = Phone(this, air, "bob-car")
        ann.host()
        pass(100)
        air.failing = 2
        bob.join(ann.code)
        pass(10_000)
        assertEquals("ann-car", (bob.state as State.Done).card?.id)
    }

    @Test fun aPhoneFoundAtTheLastMomentStillSwaps() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        ann.host()
        pass(100)
        val code = ann.code
        // The phones are still connecting when the code runs out.
        pass(SwapCode.LIFETIME_MS - 100 - 35)
        val bob = Phone(this, air, "bob-car")
        bob.join(code)
        pass(5_000)
        assertEquals("ann-car", (bob.state as State.Done).card?.id)
        assertEquals("bob-car", (ann.state as State.Done).card?.id)
    }

    @Test fun anotherCarCanBePickedWhileTheCodeIsShown() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        val bob = Phone(this, air, "bob-car")
        ann.host()
        pass(100)
        val code = ann.code
        ann.use("ann-other-car")
        assertEquals(code, ann.code)
        bob.join(code)
        pass(5_000)
        assertEquals("ann-other-car", (bob.state as State.Done).card?.id)
    }

    @Test fun aFriendWhoGoesQuietDoesNotUseUpTheCode() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        val bob = Phone(this, air, "bob-car")
        ann.host()
        pass(100)
        val code = ann.code
        bob.link.silent = true
        bob.join(code)
        pass(25_000)
        bob.swap.stop()
        pass(1_000)
        assertEquals(State.Showing(code), ann.state)
        val cat = Phone(this, air, "cat-car")
        cat.join(code)
        pass(5_000)
        assertEquals("ann-car", (cat.state as State.Done).card?.id)
    }

    @Test fun aDriverWithoutACarStillGetsTheCard() = runTest {
        val air = FakeAir(backgroundScope)
        val ann = Phone(this, air, "ann-car")
        val bob = Phone(this, air, null)
        ann.host()
        pass(100)
        bob.join(ann.code)
        pass(5_000)
        assertEquals("ann-car", (bob.state as State.Done).card?.id)
        assertEquals(State.Done(null), ann.state)
    }

    @Test fun bluetoothOffIsSaid() = runTest {
        val air = FakeAir(backgroundScope)
        air.available = false
        val ann = Phone(this, air, "ann-car")
        ann.host()
        pass(100)
        assertEquals(State.Stopped(Why.UNAVAILABLE), ann.state)
    }
}
