package com.kudari.app.data.garage

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A friend's card in the binder. [code] is the card as it was scanned. */
data class BinderCard(val card: FriendCard, val code: String, val metAtMs: Long, val updatedAtMs: Long) {
    fun toJson(): JSONObject = JSONObject().put("code", code).put("metAtMs", metAtMs).put("updatedAtMs", updatedAtMs)

    companion object {
        /**
         * The scanned text is what is kept, so a later Kudari also reads the fields this one
         * doesn't know yet.
         */
        fun of(code: String, metAtMs: Long, updatedAtMs: Long): BinderCard? =
            (FriendCardCode.decode(code) as? FriendCardCode.Scan.Card)?.let { BinderCard(it.card, code, metAtMs, updatedAtMs) }

        fun fromJson(json: JSONObject): BinderCard? {
            val met = json.optLong("metAtMs")
            return of(json.optString("code"), met, json.optLong("updatedAtMs", met))
        }

        fun listFromJson(array: JSONArray?): List<BinderCard> =
            (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it)?.let(::fromJson) }.distinctBy { it.card.id }

        /**
         * [cards] after scanning [code]: a car already in the binder gets its new card and keeps the
         * day it was first met. The newest card comes first.
         */
        fun withScanned(cards: List<BinderCard>, code: String, nowMs: Long): List<BinderCard> {
            val scanned = of(code, nowMs, nowMs) ?: return cards
            val old = cards.firstOrNull { it.card.id == scanned.card.id }
            return listOf(scanned.copy(metAtMs = old?.metAtMs ?: nowMs)) + cards.filter { it !== old }
        }
    }
}

/**
 * Friends' cards, kept on this phone in `files/garage/friends/`: `binder.json`, and the
 * small pictures of friends who use their own car picture or background. One copy is shared by the whole app.
 */
class FriendBinder private constructor(context: Context) {
    // Inside the Garage folder, which is already left out of Android's automatic backup.
    private val dir = File(File(context.filesDir, GarageRepository.GARAGE_DIR), "friends")
    private val file = File(dir, "binder.json")
    private val mutex = Mutex()
    private var loaded = false
    private val state = MutableStateFlow<List<BinderCard>>(emptyList())

    /** The binder, newest card first. Empty until [load] has run. */
    val cards: StateFlow<List<BinderCard>> = state.asStateFlow()

    suspend fun load() = change { it }

    /** Adds a scanned card, or updates the one for the same car. */
    suspend fun add(code: String) = change { BinderCard.withScanned(it, code, System.currentTimeMillis()) }

    /**
     * Adds a card that arrived all at once, as the [codes] a phone would show one after another.
     * Returns it, or null when there is no whole card in them, or it is one of the driver's own cars ([mine]).
     */
    suspend fun addWhole(codes: List<String>, mine: Set<String> = emptySet()): FriendCard? {
        val receiver = FriendCardReceiver()
        var state: FriendCardReceiver.State? = null
        var cardCode = ""
        for (code in codes) {
            val scan = FriendCardCode.decode(code)
            if (scan is FriendCardCode.Scan.Card) cardCode = code
            state = receiver.accept(scan)
        }
        val whole = state?.takeIf { it.done && it.card.id !in mine } ?: return null
        add(cardCode)
        whole.picture?.let { savePicture(whole.card, it) }
        whole.scene?.let { saveScene(whole.card, it) }
        return whole.card
    }

    suspend fun remove(id: String) = change { cards ->
        if (GarageBackup.isCarId(id)) dir.listFiles { f -> f.name.startsWith("$id.") }?.forEach { it.delete() }
        cards.filter { it.card.id != id }
    }

    /** The friend's own picture, named by its checksum so a new picture never shows the old one. */
    fun pictureFile(card: FriendCard): File? =
        card.picture?.let { File(dir, "${card.id}.${it.checksum.toString(16)}.webp") }

    /** The friend's own background, named the same way. */
    fun sceneFile(card: FriendCard): File? =
        card.scene?.let { File(dir, "${card.id}.$SCENE.${it.checksum.toString(16)}.webp") }

    fun hasScene(card: FriendCard): Boolean = sceneFile(card)?.isFile == true

    fun hasPicture(card: FriendCard): Boolean = pictureFile(card)?.isFile == true

    /** Saves the picture that came with [card]. False when it isn't a usable image. */
    suspend fun savePicture(card: FriendCard, bytes: ByteArray): Boolean = save(card, pictureFile(card), bytes)

    /** Saves the background that came with [card]. False when it isn't a usable image. */
    suspend fun saveScene(card: FriendCard, bytes: ByteArray): Boolean = save(card, sceneFile(card), bytes)

    private suspend fun save(card: FriendCard, target: File?, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        if (target == null) return@withContext false
        // It comes from someone else's phone, so its size is checked before it is ever drawn.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..MAX_PICTURE_PX || bounds.outHeight !in 1..MAX_PICTURE_PX) return@withContext false
        mutex.withLock {
            runCatching {
                dir.mkdirs()
                // Only what the card no longer has, so its car picture and its background don't remove each other.
                val current = setOfNotNull(pictureFile(card), sceneFile(card))
                dir.listFiles { f -> f.name.startsWith("${card.id}.") && f !in current }?.forEach { it.delete() }
                writeSafely(target, bytes)
                // Lets the screens know that the picture is here.
                state.value = state.value.map { if (it.card.id == card.id) it.copy(updatedAtMs = System.currentTimeMillis()) else it }
            }.onFailure { Log.w(TAG, "Could not save a friend's picture: ${it.message}") }.isSuccess
        }
    }

    /** The binder for the Drive backup, with the pictures inside it, newest cards first, while there is room. */
    suspend fun backupJson(): JSONArray {
        load()
        return withContext(Dispatchers.IO) {
            var room = MAX_BACKUP_PICTURE_BYTES
            JSONArray().apply {
                for (entry in state.value) {
                    val json = entry.toJson()
                    // A picture that can't be read never holds up the backup of the drives.
                    for ((key, file) in listOf("picture" to pictureFile(entry.card), SCENE to sceneFile(entry.card))) {
                        runCatching { file?.takeIf { it.isFile && it.length() <= room }?.readBytes() }.getOrNull()?.let {
                            room -= it.size
                            json.put(key, Base64.encodeToString(it, Base64.NO_WRAP))
                        }
                    }
                    put(json)
                }
            }
        }
    }

    /** Brings back cards from a backup, keeping the ones that are already here. */
    suspend fun restore(array: JSONArray?) {
        val backedUp = BinderCard.listFromJson(array)
        if (backedUp.isEmpty()) return
        val saved = (0 until array!!.length()).mapNotNull { array.optJSONObject(it) }.associateBy { it.optString("code") }
        change { here ->
            val ids = here.mapTo(HashSet()) { it.card.id }
            (here + backedUp.filter { it.card.id !in ids }).sortedByDescending { it.updatedAtMs }
        }
        for (entry in backedUp) {
            val json = saved[entry.code] ?: continue
            if (state.value.none { it.code == entry.code }) continue
            fun image(key: String) = json.optString(key).takeIf { it.isNotEmpty() }
                ?.let { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() }
            if (!hasPicture(entry.card)) image("picture")?.let { savePicture(entry.card, it) }
            if (!hasScene(entry.card)) image(SCENE)?.let { saveScene(entry.card, it) }
        }
    }

    private suspend fun change(edit: (List<BinderCard>) -> List<BinderCard>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                state.value = runCatching {
                    if (file.isFile) BinderCard.listFromJson(JSONArray(file.readText())) else emptyList()
                }.getOrElse {
                    // Kept aside instead of being written over by the next card.
                    file.renameTo(File(dir, "binder-unreadable.json"))
                    emptyList()
                }
                loaded = true
            }
            val next = edit(state.value)
            if (next != state.value) {
                state.value = next
                // On a full phone the cards still show until the app closes.
                runCatching {
                    dir.mkdirs()
                    writeSafely(file, JSONArray().apply { next.forEach { put(it.toJson()) } }.toString().toByteArray())
                }.onFailure { Log.w(TAG, "Could not save the binder: ${it.message}") }
            }
        }
    }

    private fun writeSafely(target: File, bytes: ByteArray) {
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            error("could not save ${target.name}")
        }
    }

    companion object {
        private const val TAG = "FriendBinder"
        private const val SCENE = "scene"
        private const val MAX_PICTURE_PX = 1024

        /** Keeps a big binder from making the backup too big to upload. Other pictures come with the next swap. */
        private const val MAX_BACKUP_PICTURE_BYTES = 6_000_000

        @Volatile private var instance: FriendBinder? = null

        fun get(context: Context): FriendBinder = instance ?: synchronized(this) {
            instance ?: FriendBinder(context.applicationContext).also { instance = it }
        }
    }
}
