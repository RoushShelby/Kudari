package com.kudari.app.data.garage

import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendBinderTest {
    private fun code(id: String, xp: Int = 0) =
        FriendCardCode.encodeCard(FriendCard(id, "Sam", "Coupe", "coupe-blue", "minimal", xp, emptyList()))

    @Test fun scanningACarAgainUpdatesItsCard() {
        var cards = BinderCard.withScanned(emptyList(), code("a"), 1_000)
        cards = BinderCard.withScanned(cards, code("b"), 2_000)
        cards = BinderCard.withScanned(cards, code("a", xp = 600), 3_000)
        assertEquals(listOf("a", "b"), cards.map { it.card.id })
        assertEquals(2, cards[0].card.level)
        assertEquals(1_000L, cards[0].metAtMs)
        assertEquals(3_000L, cards[0].updatedAtMs)
    }

    @Test fun somethingElseDoesNotChangeTheBinder() {
        val cards = BinderCard.withScanned(emptyList(), code("a"), 1_000)
        assertEquals(cards, BinderCard.withScanned(cards, "https://example.com", 2_000))
    }

    @Test fun cardsComeBackFromJson() {
        val cards = BinderCard.withScanned(BinderCard.withScanned(emptyList(), code("a"), 1), code("b"), 2)
        val json = JSONArray().apply { cards.forEach { put(it.toJson()) } }.put(JSONObject().put("code", "broken"))
        assertEquals(cards, BinderCard.listFromJson(JSONArray(json.toString())))
    }

    @Test fun theBinderComesBackFromABackupAndKeepsNewerCards() = runBlocking {
        val binder = FriendBinder.get(ApplicationProvider.getApplicationContext())
        binder.add(code("a", xp = 600))
        val backup = JSONArray()
            .put(BinderCard.of(code("a"), 1, 1)!!.toJson())
            .put(BinderCard.of(code("b"), 1, 1)!!.toJson().put("picture", Base64.encodeToString(ByteArray(9), Base64.NO_WRAP)))
        binder.restore(backup)
        assertEquals(listOf("a", "b"), binder.cards.value.map { it.card.id })
        assertEquals(600, binder.cards.value[0].card.xp)
        assertEquals(2, binder.backupJson().length())
        binder.remove("a")
        binder.remove("b")
        assertTrue(binder.cards.value.isEmpty())
    }
}
