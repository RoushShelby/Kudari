package com.kudari.app.ui.screens

import com.kudari.app.data.garage.Crew
import com.kudari.app.data.garage.CrewMember
import com.kudari.app.data.garage.FriendCardCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Reads codes out of made-up camera images: padded rows, a turned phone, noise and dim light. */
class CardCodeReaderTest {
    private val texts = FriendCardCode.encodePicture(Random(4).nextBytes(1_500))
    private val codes = qrCodes(texts)

    private fun image(code: QrCode, width: Int, height: Int, stride: Int, square: Double, degrees: Double, noise: Int): ByteBuffer {
        val random = Random(9)
        val out = ByteBuffer.allocateDirect(stride * (height - 1) + width)
        val c = cos(Math.toRadians(degrees))
        val s = sin(Math.toRadians(degrees))
        for (y in 0 until height) for (x in 0 until width) {
            val dx = x - width / 2.0
            val dy = y - height / 2.0
            val col = Math.floor((dx * c + dy * s) / square + code.size / 2.0).toInt()
            val row = Math.floor((-dx * s + dy * c) / square + code.size / 2.0).toInt()
            val inside = col in -4 until code.size + 4 && row in -4 until code.size + 4
            val dark = col in 0 until code.size && row in 0 until code.size && code.dark[row * code.size + col]
            val level = if (!inside) 60 else if (dark) 45 else 170
            out.put(y * stride + x, (level + random.nextInt(-noise, noise + 1)).toByte())
        }
        return out
    }

    @Test fun codesAreReadFromCameraImages() {
        val reader = CardCodeReader()
        for (degrees in listOf(0.0, 90.0, 12.0, 183.0)) {
            codes.forEachIndexed { i, code ->
                assertEquals(texts[i], reader.read(image(code, 1280, 720, 1344, 7.3, degrees, noise = 12), 1344, 1280, 720))
            }
        }
    }

    @Test fun aFullCrewIsReadFromACameraImage() {
        val members = (1..Crew.MAX_MEMBERS).map { CrewMember("%012x".format(it), "Longname $it", 1, "a1b2c3d4") }
        val crew = Crew("3c".repeat(16), "Night Owls", 0x38BDF8, members)
        val text = FriendCardCode.encodeCrew(crew, members[0].id, "ABCDEF", FriendCardCode.MAX_CREW_QR_BYTES)
        val code = qrCodes(listOf(text)).first()
        // It fills most of the picture's height.
        assertEquals(text, CardCodeReader().read(image(code, 1280, 720, 1280, 620.0 / code.size, 3.0, noise = 12), 1280, 1280, 720))
    }

    @Test fun anImageWithNoCodeGivesNothing() {
        assertNull(CardCodeReader().read(ByteBuffer.allocate(640 * 480), 640, 640, 480))
    }

    @Test fun codesShownInTurnAreAllTheSameSize() {
        assertEquals(1, qrCodes(texts + "KUDARI:ABC").map { it.size }.distinct().size)
    }
}
