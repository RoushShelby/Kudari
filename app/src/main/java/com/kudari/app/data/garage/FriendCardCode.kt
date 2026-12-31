package com.kudari.app.data.garage

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import kotlin.random.Random

/**
 * Packs a [FriendCard] into QR codes and reads it back, with no server in between.
 *
 * Every code is `KUDARI:` and then Base45 text, which QR codes store compactly. The bytes are the
 * format version, the kind of code, and its content:
 * - A **card** is a list of fields, each a tag, a length and a value. Unknown tags are skipped, so
 *   later versions can add fields (more stats, styles) and older apps still read the rest.
 * - A **picture piece** is the picture's checksum, the piece's number, how many there are, and the
 *   data. The owner's own car picture and background are too big for one QR code, so the phone shows
 *   the pieces one after another and the friend's phone collects them in any order.
 * - A **link** is a [SwapCode]. It has no card in it: scanning it connects the two phones, and both
 *   cards are swapped over that connection, with sharper pictures than QR codes have room for.
 * - A **crew** is a group's name and list of drivers, as fields like a card's. It can also have a
 *   [SwapCode] in it, so the phone that scans it can tell the one that shows it who joined.
 *
 * Only raise [FORMAT] when older apps could no longer read a card at all.
 */
object FriendCardCode {
    const val PREFIX = "KUDARI:"
    const val FORMAT = 1

    /** The largest own picture that is sent as QR codes. */
    const val MAX_PICTURE_BYTES = 12_000

    /** The largest own background, or photo of the real car, that is sent as QR codes. */
    const val MAX_SCENE_BYTES = 9_000

    /** Picture bytes per QR code. More makes fewer codes, but each one is finer and harder to scan. */
    const val PIECE_BYTES = 300

    /** The largest pictures that are sent straight from phone to phone, and so the largest a card can have. */
    const val MAX_LINK_PICTURE_BYTES = 60_000
    const val MAX_LINK_SCENE_BYTES = 90_000
    private const val LINK_PIECE_BYTES = 4_000
    private const val MAX_PIECES = 64

    private const val KIND_CARD = 1
    private const val KIND_PIECE = 2
    private const val KIND_LINK = 3

    /** Not agreed with the iPhone app yet. Settle it before a release has crews, because it can't change after. */
    internal const val KIND_CREW = 4

    private const val TAG_ID = 1
    private const val TAG_DRIVER = 2
    private const val TAG_CAR_NAME = 3
    private const val TAG_PRESET = 4
    private const val TAG_BACKGROUND = 5
    private const val TAG_XP = 6
    private const val TAG_STATS = 7
    private const val TAG_BETA_TESTER = 8
    private const val TAG_PICTURE = 9
    private const val TAG_FINISH = 10
    private const val TAG_ACCENT = 11
    private const val TAG_SOCIAL = 12
    private const val TAG_SCENE = 13

    private const val CREW_ID = 1
    private const val CREW_NAME = 2
    private const val CREW_COLOR = 3
    private const val CREW_MEMBER = 4
    private const val CREW_FROM = 5
    private const val CREW_LINK = 6

    private const val MEMBER_ID = 1
    private const val MEMBER_NAME = 2
    private const val MEMBER_REVISION = 3
    private const val MEMBER_CAR = 4

    /** What a crew's QR code may hold, so it stays easy to scan. */
    const val MAX_CREW_QR_BYTES = 700

    sealed interface Scan {
        data class Card(val card: FriendCard) : Scan
        class Piece(val checksum: Long, val index: Int, val count: Int, val data: ByteArray) : Scan
        /** Another phone is waiting to swap cards with whoever has this [SwapCode]. */
        data class Link(val code: String) : Scan
        /** [from] is the id of the driver who shows it, and [link] a [SwapCode] their phone waits with. */
        data class Crew(val crew: com.kudari.app.data.garage.Crew, val from: String?, val link: String? = null) : Scan
        /** Made by a newer Kudari that this one can't read. */
        data object NeedsUpdate : Scan
        data object NotACard : Scan
    }

    fun checksum(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value

    fun encodeCard(card: FriendCard): String {
        val out = Writer(KIND_CARD)
        out.text(TAG_ID, card.id)
        out.text(TAG_DRIVER, card.driver)
        out.text(TAG_CAR_NAME, card.carName)
        out.text(TAG_PRESET, card.presetKey)
        out.text(TAG_BACKGROUND, card.backgroundKey)
        out.field(TAG_XP) { number(card.xp.toLong()) }
        out.field(TAG_STATS) {
            for (s in card.stats) {
                write(s.stat.code)
                number(s.value)
            }
        }
        if (card.betaTester) out.field(TAG_BETA_TESTER) {}
        card.picture?.let { out.picture(TAG_PICTURE, it) }
        card.scene?.let { out.picture(TAG_SCENE, it) }
        out.text(TAG_FINISH, card.finishKey)
        card.accentRgb?.let { out.field(TAG_ACCENT) { number((it and 0xFFFFFF).toLong()) } }
        card.social?.let {
            out.field(TAG_SOCIAL) {
                write(it.platform.code)
                write(it.handle.toByteArray(Charsets.UTF_8))
            }
        }
        return PREFIX + Base45.encode(out.bytes.toByteArray())
    }

    /** The QR code that links two phones. */
    fun encodeLink(code: String): String =
        PREFIX + Base45.encode(byteArrayOf(FORMAT.toByte(), KIND_LINK.toByte()) + code.toByteArray(Charsets.US_ASCII))

    /**
     * [crew] as the driver [from] shares it. In a QR code, with [maxBytes], drivers who don't fit are
     * left out, but never the one who shares it.
     */
    fun encodeCrew(crew: Crew, from: String, link: String? = null, maxBytes: Int = Int.MAX_VALUE): String {
        val out = Writer(KIND_CREW)
        out.field(CREW_ID) { write(crew.id.hexBytes()) }
        out.text(CREW_NAME, crew.name)
        out.field(CREW_COLOR) { number((crew.color and 0xFFFFFF).toLong()) }
        out.field(CREW_FROM) { write(from.hexBytes()) }
        link?.let { out.text(CREW_LINK, it) }
        for (member in crew.members.sortedByDescending { it.id == from }) {
            val packed = Writer()
            packed.field(MEMBER_ID) { write(member.id.hexBytes()) }
            packed.text(MEMBER_NAME, member.name)
            packed.field(MEMBER_REVISION) { number(member.revision.toLong()) }
            if (member.carKey.isNotEmpty()) packed.field(MEMBER_CAR) { write(member.carKey.hexBytes()) }
            // Three more for its own tag and length.
            if (member.id != from && out.bytes.size() + packed.bytes.size() + 3 > maxBytes) continue
            out.field(CREW_MEMBER) { write(packed.bytes.toByteArray()) }
        }
        return PREFIX + Base45.encode(out.bytes.toByteArray())
    }

    /** Big pictures never become QR codes, so their pieces are bigger too. */
    internal fun pieceBytes(pictureBytes: Int): Int = if (pictureBytes > MAX_PICTURE_BYTES) LINK_PIECE_BYTES else PIECE_BYTES

    /** The codes that carry [picture], in order. They only fit in QR codes up to [MAX_PICTURE_BYTES]. */
    fun encodePicture(picture: ByteArray): List<String> {
        require(picture.size in 1..MAX_LINK_SCENE_BYTES) { "picture is ${picture.size} bytes" }
        val sum = checksum(picture)
        val pieceBytes = pieceBytes(picture.size)
        val count = (picture.size + pieceBytes - 1) / pieceBytes
        return List(count) { i ->
            val out = ByteArrayOutputStream()
            out.write(FORMAT)
            out.write(KIND_PIECE)
            for (shift in 24 downTo 0 step 8) out.write((sum shr shift).toInt() and 0xFF)
            out.write(i)
            out.write(count)
            val from = i * pieceBytes
            out.write(picture, from, minOf(pieceBytes, picture.size - from))
            PREFIX + Base45.encode(out.toByteArray())
        }
    }

    /**
     * The order to show the codes in for one round: 0 is the card, 1 to [pieces] are the picture.
     * It is mixed up each round, so a piece that a camera missed once doesn't keep falling on the
     * same bad moment, and the card comes back often so a friend sees it straight away.
     */
    fun playOrder(pieces: Int, random: Random = Random.Default): List<Int> {
        if (pieces <= 0) return listOf(0)
        return (1..pieces).shuffled(random).chunked(CARD_EVERY).flatMap { listOf(0) + it }
    }

    fun decode(text: String): Scan {
        if (!text.startsWith(PREFIX)) return Scan.NotACard
        val bytes = Base45.decode(text.substring(PREFIX.length)) ?: return Scan.NotACard
        if (bytes.size < 2) return Scan.NotACard
        if (bytes[0].toInt() and 0xFF > FORMAT) return Scan.NeedsUpdate
        return try {
            when (bytes[1].toInt()) {
                KIND_CARD -> readCard(Reader(bytes, 2, bytes.size))
                KIND_PIECE -> readPiece(bytes)
                KIND_LINK -> SwapCode.typed(String(bytes, 2, bytes.size - 2, Charsets.US_ASCII))?.let(Scan::Link) ?: Scan.NotACard
                KIND_CREW -> readCrew(Reader(bytes, 2, bytes.size))
                else -> Scan.NeedsUpdate
            }
        } catch (_: MalformedCard) {
            Scan.NotACard
        }
    }

    private fun readPiece(bytes: ByteArray): Scan {
        if (bytes.size < 9) throw MalformedCard()
        var sum = 0L
        for (i in 2..5) sum = (sum shl 8) or (bytes[i].toLong() and 0xFF)
        val index = bytes[6].toInt() and 0xFF
        val count = bytes[7].toInt() and 0xFF
        val data = bytes.copyOfRange(8, bytes.size)
        if (count !in 1..MAX_PIECES || index >= count || data.size > LINK_PIECE_BYTES) throw MalformedCard()
        return Scan.Piece(sum, index, count, data)
    }

    private fun readCard(reader: Reader): Scan {
        var id = ""
        var driver = ""
        var carName = ""
        var preset = ""
        var background = ""
        var xp = 0
        var stats = emptyList<CardStatValue>()
        var beta = false
        var picture: CardPicture? = null
        var scene: CardPicture? = null
        var finish = ""
        var accent: Int? = null
        var social: SocialHandle? = null
        while (!reader.atEnd) {
            val tag = reader.byte()
            val value = reader.slice(reader.number())
            when (tag) {
                TAG_ID -> id = value.text()
                TAG_DRIVER -> driver = FriendCard.cleanDriver(value.text())
                TAG_CAR_NAME -> carName = value.text()
                TAG_PRESET -> preset = value.text().take(MAX_KEY)
                TAG_BACKGROUND -> background = value.text().take(MAX_KEY)
                TAG_XP -> xp = value.number().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                TAG_STATS -> {
                    val read = mutableListOf<CardStatValue>()
                    while (!value.atEnd) {
                        val stat = CardStat.fromCode(value.byte())
                        val amount = value.number()
                        if (stat != null) read += CardStatValue(stat, amount)
                    }
                    stats = read.distinctBy { it.stat }
                }
                TAG_BETA_TESTER -> beta = true
                TAG_PICTURE -> picture = value.picture(MAX_LINK_PICTURE_BYTES)
                TAG_SCENE -> scene = value.picture(MAX_LINK_SCENE_BYTES)
                TAG_FINISH -> finish = value.text().take(MAX_KEY)
                TAG_SOCIAL -> social = SocialPlatform.fromCode(value.byte())?.let { SocialHandle.read(it, value.text()) }
                TAG_ACCENT -> accent = (value.number() and 0xFFFFFF).toInt()
            }
        }
        // The id names the picture file, so it is held to the same rule as the driver's own cars.
        if (!GarageBackup.isCarId(id)) throw MalformedCard()
        return Scan.Card(
            FriendCard(
                id = id,
                driver = driver,
                carName = GarageRepository.cleanName(carName),
                presetKey = preset,
                backgroundKey = background,
                xp = xp,
                stats = stats,
                betaTester = beta,
                picture = picture,
                scene = scene,
                finishKey = finish,
                accentRgb = accent,
                social = social
            )
        )
    }

    private fun readCrew(reader: Reader): Scan {
        var id = ""
        var name = ""
        var color = Crew.COLORS.first()
        var from: String? = null
        var link: String? = null
        val members = mutableListOf<CrewMember>()
        while (!reader.atEnd) {
            val tag = reader.byte()
            val value = reader.slice(reader.number())
            when (tag) {
                CREW_ID -> id = value.hex(Crew.ID_BYTES)
                CREW_NAME -> name = Crew.cleanName(value.text())
                CREW_COLOR -> color = (value.number() and 0xFFFFFF).toInt()
                CREW_FROM -> from = value.hex(Crew.MEMBER_ID_BYTES)
                CREW_LINK -> link = SwapCode.typed(value.text())
                CREW_MEMBER -> if (members.size < Crew.MAX_LISTED) members += readMember(value)
            }
        }
        if (id.isEmpty()) throw MalformedCard()
        return Scan.Crew(Crew(id, name.ifEmpty { CrewBook.UNNAMED }, color, members.distinctBy { it.id }), from, link)
    }

    private fun readMember(reader: Reader): CrewMember {
        var id = ""
        var name = ""
        var revision = 0
        var car = ""
        while (!reader.atEnd) {
            val tag = reader.byte()
            val value = reader.slice(reader.number())
            when (tag) {
                MEMBER_ID -> id = value.hex(Crew.MEMBER_ID_BYTES)
                MEMBER_NAME -> name = FriendCard.cleanDriver(value.text())
                MEMBER_REVISION -> revision = value.number().coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
                MEMBER_CAR -> car = value.hex(Crew.CAR_KEY_BYTES)
            }
        }
        if (id.isEmpty()) throw MalformedCard()
        return CrewMember(id, name, revision, car)
    }

    private const val CARD_EVERY = 8
    private const val MAX_KEY = 32

    private class MalformedCard : Exception()

    private class Writer(kind: Int? = null) {
        val bytes = ByteArrayOutputStream()

        init {
            if (kind != null) {
                bytes.write(FORMAT)
                bytes.write(kind)
            }
        }

        /** Empty text is left out. */
        fun text(tag: Int, value: String) {
            if (value.isNotEmpty()) field(tag) { write(value.toByteArray(Charsets.UTF_8)) }
        }

        fun picture(tag: Int, picture: CardPicture) = field(tag) {
            number(picture.checksum)
            number(picture.bytes.toLong())
        }

        fun field(tag: Int, content: ByteArrayOutputStream.() -> Unit) {
            val value = ByteArrayOutputStream().apply(content).toByteArray()
            bytes.write(tag)
            bytes.number(value.size.toLong())
            bytes.write(value)
        }
    }

    /** Seven bits a byte, lowest first; the top bit says that more follow. */
    private fun ByteArrayOutputStream.number(value: Long) {
        var rest = value.coerceAtLeast(0)
        while (rest > 0x7F) {
            write((rest and 0x7F).toInt() or 0x80)
            rest = rest ushr 7
        }
        write(rest.toInt())
    }

    private class Reader(private val bytes: ByteArray, private var at: Int, private val end: Int) {
        val atEnd: Boolean get() = at >= end

        fun byte(): Int {
            if (atEnd) throw MalformedCard()
            return bytes[at++].toInt() and 0xFF
        }

        fun number(): Long {
            var value = 0L
            for (shift in 0..56 step 7) {
                val b = byte()
                value = value or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return value
            }
            throw MalformedCard()
        }

        fun slice(length: Long): Reader {
            if (length > end - at) throw MalformedCard()
            return Reader(bytes, at, at + length.toInt()).also { at += length.toInt() }
        }

        fun text(): String = String(bytes, at, end - at, Charsets.UTF_8)

        /** Exactly [size] bytes. */
        fun hex(size: Int): String = if (end - at == size) bytes.copyOfRange(at, end).toHex() else throw MalformedCard()

        /** Null for a picture this version can't take. The card still works without it. */
        fun picture(maxBytes: Int): CardPicture? {
            val sum = number()
            val size = number()
            return if (size in 1..maxBytes) CardPicture(sum, size.toInt()) else null
        }
    }
}

/** Base45 (RFC 9285): two bytes become three characters that QR codes store in 5.5 bits each. */
internal object Base45 {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

    fun encode(bytes: ByteArray): String = buildString((bytes.size * 3 + 1) / 2) {
        for (i in bytes.indices step 2) {
            val pair = i + 1 < bytes.size
            var n = bytes[i].toInt() and 0xFF
            if (pair) n = (n shl 8) or (bytes[i + 1].toInt() and 0xFF)
            append(ALPHABET[n % 45])
            append(ALPHABET[n / 45 % 45])
            if (pair) append(ALPHABET[n / 2025])
        }
    }

    /** The bytes, or null when [text] is not Base45. */
    fun decode(text: String): ByteArray? {
        if (text.length % 3 == 1) return null
        val out = ByteArrayOutputStream(text.length * 2 / 3)
        for (i in text.indices step 3) {
            val chunk = text.substring(i, minOf(i + 3, text.length)).map { ALPHABET.indexOf(it) }
            if (chunk.any { it < 0 }) return null
            val n = chunk[0] + chunk[1] * 45 + (chunk.getOrNull(2) ?: 0) * 2025
            if (chunk.size == 3) {
                if (n > 0xFFFF) return null
                out.write(n shr 8)
            } else if (n > 0xFF) {
                return null
            }
            out.write(n and 0xFF)
        }
        return out.toByteArray()
    }
}

/**
 * Collects what the camera reads off a friend's phone until the card and the owner's own pictures,
 * if it has any, are complete. [hasPicture] and [hasScene] say whether the car picture and the
 * background are already here from an earlier scan.
 */
class FriendCardReceiver(
    private val hasPicture: (FriendCard) -> Boolean = { false },
    private val hasScene: (FriendCard) -> Boolean = { false }
) {
    /**
     * [card] is known. [have] of [total] picture pieces are in; [total] is 0 when none are needed.
     * [picture] and [scene] are there once they are complete.
     */
    data class State(
        val card: FriendCard,
        val have: Int,
        val total: Int,
        val done: Boolean,
        val picture: ByteArray? = null,
        val scene: ByteArray? = null
    )

    private class Pieces(count: Int) {
        val parts = arrayOfNulls<ByteArray>(count)
    }

    private var card: FriendCard? = null

    /** The pictures of [card] that are not here yet. */
    private var wanted = emptyList<CardPicture>()
    private val complete = HashMap<Long, ByteArray>()
    private val pieces = LinkedHashMap<Long, Pieces>()

    /** What is known after adding [scan], or null while no card has been read. */
    fun accept(scan: FriendCardCode.Scan): State? {
        when (scan) {
            is FriendCardCode.Scan.Card -> if (scan.card != card) {
                card = scan.card
                wanted = listOfNotNull(
                    scan.card.picture?.takeUnless { hasPicture(scan.card) },
                    scan.card.scene?.takeUnless { hasScene(scan.card) }
                ).distinct()
                complete.keys.retainAll(wanted.mapTo(HashSet()) { it.checksum })
            }
            is FriendCardCode.Scan.Piece -> if (scan.checksum !in complete) {
                val known = pieces[scan.checksum]?.takeIf { it.parts.size == scan.count }
                    ?: Pieces(scan.count).also {
                        pieces[scan.checksum] = it
                        // Pieces of other cards the camera passed over.
                        if (pieces.size > MAX_PICTURES) pieces.remove(pieces.keys.first())
                    }
                known.parts[scan.index] = scan.data
            }
            else -> Unit
        }
        return state()
    }

    private fun state(): State? {
        val card = card ?: return null
        wanted.forEach(::putTogether)
        val total = wanted.sumOf { it.pieces }
        val have = wanted.sumOf { picture ->
            if (picture.checksum in complete) {
                picture.pieces
            } else {
                pieces[picture.checksum]?.parts?.count { it != null }?.coerceAtMost(picture.pieces) ?: 0
            }
        }
        return State(
            card = card,
            have = have,
            total = total,
            done = wanted.all { it.checksum in complete },
            picture = card.picture?.let { complete[it.checksum] },
            scene = card.scene?.let { complete[it.checksum] }
        )
    }

    private fun putTogether(picture: CardPicture) {
        val parts = pieces[picture.checksum]?.parts ?: return
        if (picture.checksum in complete || parts.any { it == null }) return
        val whole = ByteArrayOutputStream().apply { parts.forEach { write(it!!) } }.toByteArray()
        pieces.remove(picture.checksum)
        // A damaged picture is collected again from the start.
        if (whole.size == picture.bytes && FriendCardCode.checksum(whole) == picture.checksum) complete[picture.checksum] = whole
    }

    /** How many codes carry it. */
    private val CardPicture.pieces: Int get() = FriendCardCode.pieceBytes(bytes).let { (bytes + it - 1) / it }

    private companion object {
        const val MAX_PICTURES = 4
    }
}
