package com.kudari.app.data.garage

import com.kudari.app.data.garage.FriendCardCode.Scan
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Crew codes, and what several phones know after scanning each other. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrewTest {
    @get:Rule val folder = TemporaryFolder()

    private inner class Phone(val name: String, val car: String? = "$name-car") {
        val file = java.io.File(folder.newFolder(), "crews.json")
        var book = CrewBook(file)
        val driver = CrewDriver(name, car)
        val mine: JoinedCrew get() = book.crews.value.single()
        val names get() = mine.crew.members.map { it.name }.toSet()
        fun code() = FriendCardCode.encodeCrew(mine.crew, mine.me, maxBytes = FriendCardCode.MAX_CREW_QR_BYTES)
        suspend fun scan(other: Phone) = book.join(read(other.code()), driver)
    }

    private fun read(code: String) = FriendCardCode.decode(code) as Scan.Crew

    private fun member(i: Int, name: String = "Driver $i", revision: Int = 1) =
        CrewMember("%012x".format(i), name, revision, Crew.carKey("car-$i"))

    private val id = "00112233445566778899aabbccddeeff"
    private val crew = Crew(id, "Night Owls", 0x38BDF8, listOf(member(1, "Sam"), member(2, "Tälle 🏁")))

    @Test fun aCrewComesBackAsItWas() {
        assertEquals(Scan.Crew(crew, member(1).id, "ABCDEF"), FriendCardCode.decode(FriendCardCode.encodeCrew(crew, member(1).id, "ABCDEF")))
        assertEquals(Scan.Crew(crew, member(1).id, null), FriendCardCode.decode(FriendCardCode.encodeCrew(crew, member(1).id)))
    }

    /** The same code is in the written format, for the iPhone app. */
    @Test fun theFormatDoesNotChange() {
        val one = Crew(id, "Night Owls", 0x38BDF8, listOf(CrewMember("0102030405ff", "Sam", 3, "a1b2c3d4")))
        val bytes = "0104" + "0110$id" + "020a4e69676874204f776c73" + "0304f8fbe201" +
            "05060102030405ff" + "0606414243444546" + "0416" + "01060102030405ff" + "020353616d" + "030103" + "0404a1b2c3d4"
        val code = FriendCardCode.encodeCrew(one, "0102030405ff", "ABCDEF")
        assertEquals(bytes, Base45.decode(code.removePrefix(FriendCardCode.PREFIX))!!.toHex())
    }

    @Test fun aFullCrewFitsAnEasyToScanCodeAndTheOneSharingItIsNeverLeftOut() {
        val typical = crew.copy(members = (1..Crew.MAX_MEMBERS).map { member(it, "Longname $it") })
        assertEquals(Crew.MAX_MEMBERS, read(FriendCardCode.encodeCrew(typical, member(9).id, "ABCDEF", FriendCardCode.MAX_CREW_QR_BYTES)).crew.members.size)
        val long = crew.copy(members = (1..Crew.MAX_LISTED).map { member(it, "漢".repeat(24)) })
        val code = FriendCardCode.encodeCrew(long, member(30).id, "ABCDEF", FriendCardCode.MAX_CREW_QR_BYTES)
        // Version 22 at medium error correction holds 1134 of these characters.
        assertTrue("${code.length}", code.length <= 1134)
        assertEquals(member(30).id, read(code).crew.members.first().id)
        assertEquals(Crew.MAX_LISTED, read(FriendCardCode.encodeCrew(long, member(30).id)).crew.members.size)
    }

    @Test fun damagedCodesNeverCrashAndNeverJoin() {
        val bytes = Base45.decode(FriendCardCode.encodeCrew(crew, member(1).id, "ABCDEF").removePrefix(FriendCardCode.PREFIX))!!
        fun decode(b: ByteArray) = FriendCardCode.decode(FriendCardCode.PREFIX + Base45.encode(b))
        assertEquals(Scan.NotACard, decode(bytes.copyOf(2)))
        assertEquals(Scan.NotACard, decode(bytes.copyOf(10)))
        // A field from a later version is skipped.
        assertEquals(crew, (decode(bytes + byteArrayOf(99, 2, 1, 2)) as Scan.Crew).crew)
        val random = Random(5)
        repeat(3_000) { decode(bytes.copyOf().also { b -> repeat(3) { b[random.nextInt(2, b.size)] = random.nextInt().toByte() } }) }
        val rude = crew.copy(name = "<b>\u0000" + "x".repeat(60), members = listOf(member(1, "a\nb" + "y".repeat(60))))
        val seen = read(FriendCardCode.encodeCrew(rude, member(1).id)).crew
        assertTrue(seen.name.length <= Crew.MAX_NAME && '<' !in seen.name)
        assertTrue(seen.members[0].name.length <= FriendCard.MAX_DRIVER && '\n' !in seen.members[0].name)
    }

    @Test fun listsGrowFromPhoneToPhone() = runBlocking {
        val (ann, bob, cat) = listOf("Ann", "Bob", "Cat").map { Phone(it) }
        ann.book.start("Night Owls", 0x38BDF8, ann.driver)
        bob.scan(ann)
        cat.scan(bob)
        assertEquals(setOf("Ann", "Bob", "Cat"), cat.names)
        assertEquals("Night Owls", cat.mine.crew.name)
        assertEquals(setOf("Ann"), ann.names)
        ann.scan(cat)
        assertEquals(setOf("Ann", "Bob", "Cat"), ann.names)
        // Scanning again changes nothing.
        val before = ann.mine
        ann.scan(cat)
        assertEquals(before, ann.mine)
    }

    @Test fun aNewNameOrCarReplacesTheOldEntry() = runBlocking {
        val ann = Phone("Ann")
        val bob = Phone("Bob")
        ann.book.start("Night Owls", 1, ann.driver)
        bob.scan(ann)
        ann.scan(bob)
        val old = read(bob.code())
        bob.book.update(CrewDriver("Bobby", "new-car"))
        ann.scan(bob)
        assertEquals(setOf("Ann", "Bobby"), ann.names)
        assertEquals(Crew.carKey("new-car"), ann.mine.others.single().carKey)
        // An older copy, from a third phone, doesn't bring the old name back.
        ann.book.merge(old)
        assertEquals(setOf("Ann", "Bobby"), ann.names)
        bob.book.update(CrewDriver("", null))
        assertEquals("Bobby", bob.mine.crew.members.first { it.id == bob.mine.me }.name)
    }

    @Test fun aRemovedDriverOnlyComesBackInPerson() = runBlocking {
        val (ann, bob, cat) = listOf("Ann", "Bob", "Cat").map { Phone(it) }
        ann.book.start("Night Owls", 1, ann.driver)
        bob.scan(ann)
        cat.scan(bob)
        ann.scan(cat)
        ann.book.remove(ann.mine.crew.id, bob.mine.me)
        assertEquals(setOf("Ann", "Cat"), ann.names)
        ann.scan(cat)
        assertEquals(setOf("Ann", "Cat"), ann.names)
        ann.scan(bob)
        assertEquals(setOf("Ann", "Bob", "Cat"), ann.names)
        // Nobody can take themselves off their own list.
        ann.book.remove(ann.mine.crew.id, ann.mine.me)
        assertTrue("Ann" in ann.names)
    }

    @Test fun leavingAndJoiningAgainIsStillOneEntry() = runBlocking {
        val ann = Phone("Ann")
        val bob = Phone("Bob")
        ann.book.start("Night Owls", 1, ann.driver)
        bob.scan(ann)
        ann.scan(bob)
        val me = bob.mine.me
        bob.book.leave(bob.mine.crew.id)
        assertTrue(bob.book.crews.value.isEmpty())
        bob.book.join(read(ann.code()), CrewDriver("Bob again", null))
        assertEquals(me, bob.mine.me)
        ann.scan(bob)
        assertEquals(setOf("Ann", "Bob again"), ann.names)
    }

    @Test fun aFullCrewTakesNobodyNewButStillUpdates() = runBlocking {
        val full = crew.copy(members = (1..Crew.MAX_MEMBERS).map { member(it) })
        val ann = Phone("Ann")
        assertNull(ann.book.join(Scan.Crew(full, member(1).id), ann.driver))
        assertTrue(ann.book.crews.value.isEmpty())
        ann.book.join(Scan.Crew(full.copy(members = full.members.drop(1)), member(2).id), ann.driver)
        assertEquals(Crew.MAX_MEMBERS, ann.mine.crew.members.size)
        ann.book.join(Scan.Crew(full.copy(members = listOf(member(2, "New name", 2))), member(2).id), ann.driver)
        assertTrue("New name" in ann.names)
    }

    @Test fun anotherCrewIsIgnoredAndEachCrewHasItsOwnIds() = runBlocking {
        val ann = Phone("Ann")
        ann.book.start("One", 1, ann.driver)
        val one = ann.mine
        ann.book.mergeAll(listOf(FriendCardCode.encodeCrew(crew, member(1).id), "https://example.com"))
        assertEquals(one, ann.mine)
        ann.book.start("Two", 2, ann.driver)
        val (two, first) = ann.book.crews.value
        assertEquals(listOf("Two", "One"), listOf(two.crew.name, first.crew.name))
        assertNotEquals(two.me, first.me)
    }

    @Test fun crewsAreStillThereAfterARestart() = runBlocking {
        val ann = Phone("Ann")
        ann.book.join(Scan.Crew(crew, member(1).id), ann.driver)
        ann.book.remove(id, member(2).id)
        val again = CrewBook(ann.file)
        again.load()
        assertEquals(ann.book.crews.value, again.crews.value)
        again.leave(id)
        again.join(Scan.Crew(crew, member(1).id), ann.driver)
        assertEquals(ann.mine.me, again.crews.value.single().me)

        ann.file.writeText("{broken")
        val broken = CrewBook(ann.file)
        broken.load()
        assertTrue(broken.crews.value.isEmpty())
        assertTrue(java.io.File(ann.file.parentFile, "crews-unreadable.json").isFile)
    }

    @Test fun aBackupBringsCrewsToANewPhoneAsTheSameDriver() = runBlocking {
        val ann = Phone("Ann")
        ann.book.join(Scan.Crew(crew, member(1).id), ann.driver)
        val backup = org.json.JSONObject(ann.book.backupJson().toString())
        val new = CrewBook(java.io.File(folder.newFolder(), "crews.json"))
        new.restore(null)
        new.restore(org.json.JSONObject())
        new.restore(backup)
        assertEquals(ann.book.crews.value, new.crews.value)
        new.update(CrewDriver("Anna", null))
        // What is on the phone wins over the backup.
        new.restore(backup)
        assertTrue(new.crews.value.single().crew.members.any { it.name == "Anna" })
        // A phone set up again without its latest name still ends up with one entry, the newest.
        ann.book.merge(Scan.Crew(new.crews.value.single().crew, new.crews.value.single().me))
        assertEquals(1, ann.mine.crew.members.count { it.id == ann.mine.me })
        val anns = ann.mine.crew.members.first { it.id == ann.mine.me }
        assertEquals("Ann", anns.name)
        assertTrue(anns.revision > new.crews.value.single().crew.members.first { it.id == anns.id }.revision)
    }

    @Test fun ordinaryCardsAndLinksStillReadTheSame() {
        // The test codes from the 1.5.0 format reference.
        val card = FriendCardCode.decode("KUDARI:W50 50GPCOJE 86-I0BEC6H0Y1BW5BKE1  CCEC8X50WDVYC:U0AEC4WD8Y02EG/*03F0WKT/50N010C1P9E7EC1-D4Q0O8T4+0O01HQE9\$DN4FU2") as Scan.Card
        assertEquals("Sam" to "WRX", card.card.driver to card.card.carName)
        assertEquals(Scan.Link("ABCDEF"), FriendCardCode.decode("KUDARI:Y50BB8UM84Y8"))
        assertFalse(FriendCardReceiver().accept(Scan.Crew(crew, null)) != null)
    }
}
