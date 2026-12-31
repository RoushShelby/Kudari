package com.kudari.app.data.garage

import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * One driver on a crew's list. [id] is only used in this crew, so the same driver can't be matched
 * across crews by it. The entry with the highest [revision] is the newest.
 */
data class CrewMember(
    /** 6 bytes, as hex. */
    val id: String,
    val name: String,
    val revision: Int = 1,
    /** [Crew.carKey] of the car they drive, or empty. It only finds their card in the binder. */
    val carKey: String = ""
)

/**
 * A group of friends. There is no server, so every phone keeps its own copy of the list, and two
 * copies are put together whenever one phone reads the other's crew code.
 */
data class Crew(
    /** 16 random bytes, as hex. Whoever knows it can join. */
    val id: String,
    val name: String,
    /** RGB. */
    val color: Int,
    val members: List<CrewMember>
) {
    val isFull: Boolean get() = members.size >= MAX_MEMBERS

    companion object {
        const val ID_BYTES = 16
        const val MEMBER_ID_BYTES = 6
        const val CAR_KEY_BYTES = 4
        const val MAX_NAME = 24

        /** With more, the code would get too fine to scan easily. */
        const val MAX_MEMBERS = 20

        /** Two phones can each let in the last driver, so a list may end up longer than [MAX_MEMBERS]. */
        const val MAX_LISTED = 40

        val COLORS = listOf(0xF97316, 0xFBBF24, 0x4ADE80, 0x38BDF8, 0xC084FC, 0xF87171)

        fun cleanName(raw: String): String =
            raw.replace(Regex("[<>\\p{Cntrl}]"), " ").trim().take(MAX_NAME)

        fun carKey(carId: String): String =
            MessageDigest.getInstance("SHA-256").digest(carId.toByteArray(Charsets.UTF_8)).copyOf(CAR_KEY_BYTES).toHex()

        /** The same every time this phone joins [crewId], so joining again never adds a second entry. */
        fun memberId(secret: ByteArray, crewId: String): String = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(secret, "HmacSHA256"))
            doFinal(crewId.hexBytes()).copyOf(MEMBER_ID_BYTES).toHex()
        }
    }
}

/** What this driver puts on a crew's list. */
data class CrewDriver(val name: String, val carId: String?) {
    internal val cleanName: String get() = FriendCard.cleanDriver(name)
    internal val carKey: String get() = carId?.let(Crew::carKey).orEmpty()
}

/** A crew this driver is in. [me] is their own [CrewMember.id], and [hidden] are drivers taken off the list here. */
data class JoinedCrew(val crew: Crew, val me: String, val hidden: Set<String> = emptySet(), val joinedAtMs: Long = 0) {
    val others: List<CrewMember> get() = crew.members.filter { it.id != me }

    /** This driver's entry brought up to date. A name that was cleared on the card stays on the list. */
    fun with(driver: CrewDriver): JoinedCrew {
        val old = crew.members.firstOrNull { it.id == me }
        val name = driver.cleanName.ifEmpty { old?.name.orEmpty() }
        if (old != null && old.name == name && old.carKey == driver.carKey) return this
        val mine = CrewMember(me, name, next(old?.revision ?: 0), driver.carKey)
        return copy(crew = crew.copy(members = listOf(mine) + others))
    }

    /** This list together with the one in [scan], when it is for the same crew. */
    fun with(scan: FriendCardCode.Scan.Crew): JoinedCrew {
        if (scan.crew.id != crew.id) return this
        // A driver who shows their own code is there in person, so they are back on the list.
        val hidden = hidden - setOfNotNull(scan.from)
        val list = crew.members.associateByTo(LinkedHashMap()) { it.id }
        for (theirs in scan.crew.members) {
            val ours = list[theirs.id]
            when {
                theirs.id == me -> if (ours != null && theirs.revision > ours.revision) {
                    // From before a reinstall. What is on this phone counts, so it has to be the newest.
                    val same = theirs.copy(revision = ours.revision) == ours
                    list[me] = ours.copy(revision = if (same) theirs.revision else next(theirs.revision))
                }
                theirs.id in hidden -> Unit
                ours == null -> if (list.size < Crew.MAX_LISTED) list[theirs.id] = theirs
                theirs.revision > ours.revision -> list[theirs.id] = theirs
            }
        }
        return copy(crew = crew.copy(members = list.values.toList()), hidden = hidden)
    }

    /** Without [memberId], who stays away until they show their own code. Only on this phone. */
    fun without(memberId: String): JoinedCrew =
        if (memberId == me) this
        else copy(crew = crew.copy(members = crew.members.filter { it.id != memberId }), hidden = hidden + memberId)

    private fun next(revision: Int) = if (revision == Int.MAX_VALUE) revision else revision + 1
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xFF) }

internal fun String.hexBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
