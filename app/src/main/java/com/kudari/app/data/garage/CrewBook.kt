package com.kudari.app.data.garage

import android.content.Context
import android.util.Log
import java.io.File
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The crews this driver is in, kept on this phone in `files/garage/crews.json`. One copy is shared by the whole app. */
class CrewBook internal constructor(private val file: File) {
    private val mutex = Mutex()
    private var loaded = false

    /** Makes this phone's id in each crew. It never leaves the phone, except in the driver's own Drive backup. */
    private var secret = ByteArray(0)
    private val state = MutableStateFlow<List<JoinedCrew>>(emptyList())

    /** Newest first. Empty until [load] has run. */
    val crews: StateFlow<List<JoinedCrew>> = state.asStateFlow()

    suspend fun load() = change { it }

    /** Starts a crew with only this driver in it. */
    suspend fun start(name: String, color: Int, driver: CrewDriver): JoinedCrew {
        val id = ByteArray(Crew.ID_BYTES).also(SecureRandom()::nextBytes).toHex()
        val crew = Crew(id, Crew.cleanName(name).ifEmpty { UNNAMED }, color, emptyList())
        return add(crew, driver)
    }

    /** Joins the crew in [scan], or updates its list when this driver is already in it. Null when it is full. */
    suspend fun join(scan: FriendCardCode.Scan.Crew, driver: CrewDriver): JoinedCrew? {
        load()
        if (crew(scan.crew.id) != null) {
            merge(scan)
            return crew(scan.crew.id)
        }
        if (!canJoin(scan.crew)) return null
        return add(scan.crew, driver)
    }

    /** Whether there is room, or this driver is on the list already, such as after leaving. */
    fun canJoin(crew: Crew): Boolean =
        !crew.isFull || (secret.isNotEmpty() && Crew.memberId(secret, crew.id).let { me -> crew.members.any { it.id == me } })

    private suspend fun add(crew: Crew, driver: CrewDriver): JoinedCrew {
        change { listOf(JoinedCrew(crew, Crew.memberId(secret, crew.id), joinedAtMs = System.currentTimeMillis()).with(driver)) + it }
        return state.value.first { it.crew.id == crew.id }
    }

    /** Adds what [scan] knows to the list of a crew this driver is in. Any other crew is ignored. */
    suspend fun merge(scan: FriendCardCode.Scan.Crew) = edit(scan.crew.id) { it.with(scan) }

    /** The crew lists among the [codes] another phone sent. */
    suspend fun mergeAll(codes: List<String>) = codes.forEach { code ->
        (FriendCardCode.decode(code) as? FriendCardCode.Scan.Crew)?.let { merge(it) }
    }

    /** Puts this driver's name and car on every list as they are now. */
    suspend fun update(driver: CrewDriver) = change { crews -> crews.map { it.with(driver) } }

    /** Takes a driver off the list on this phone only. */
    suspend fun remove(crewId: String, memberId: String) = edit(crewId) { it.without(memberId) }

    /** Takes the crew off this phone. The others keep this driver on their lists. */
    suspend fun leave(crewId: String) = change { crews -> crews.filter { it.crew.id != crewId } }

    fun crew(id: String): JoinedCrew? = state.value.firstOrNull { it.crew.id == id }

    /** For the Drive backup. */
    suspend fun backupJson(): JSONObject {
        load()
        return toJson(state.value)
    }

    /** Brings back crews from a backup, keeping the ones that are already here. */
    suspend fun restore(json: JSONObject?) {
        val backedUp = json?.let(::crewsOf).orEmpty()
        if (backedUp.isEmpty()) return
        load()
        change { here ->
            // A phone that has no crews yet goes on as the driver in the backup.
            if (here.isEmpty()) secretOf(json)?.let { secret = it }
            val ids = here.mapTo(HashSet()) { it.crew.id }
            here + backedUp.filter { it.crew.id !in ids }
        }
    }

    private suspend fun edit(crewId: String, edit: (JoinedCrew) -> JoinedCrew) =
        change { crews -> crews.map { if (it.crew.id == crewId) edit(it) else it } }

    private suspend fun change(edit: (List<JoinedCrew>) -> List<JoinedCrew>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                val json = runCatching { if (file.isFile) JSONObject(file.readText()) else null }.getOrElse {
                    // Kept aside instead of being written over by the next crew.
                    file.renameTo(File(file.parentFile, "crews-unreadable.json"))
                    null
                }
                secret = secretOf(json) ?: ByteArray(SECRET_BYTES).also(SecureRandom()::nextBytes)
                state.value = json?.let(::crewsOf).orEmpty()
                loaded = true
            }
            val next = edit(state.value)
            if (next != state.value) {
                state.value = next
                // On a full phone the crews still show until the app closes.
                runCatching { save(toJson(next).toString()) }.onFailure { Log.w(TAG, "Could not save the crews: ${it.message}") }
            }
        }
    }

    private fun save(text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            tmp.delete()
            error("could not save ${file.name}")
        }
    }

    private fun toJson(crews: List<JoinedCrew>): JSONObject = JSONObject()
        .put("secret", secret.toHex())
        .put("crews", JSONArray().apply {
            crews.forEach {
                put(
                    JSONObject()
                        .put("code", FriendCardCode.encodeCrew(it.crew, it.me))
                        .put("hidden", JSONArray(it.hidden.toList()))
                        .put("joinedAtMs", it.joinedAtMs)
                )
            }
        })

    private fun crewsOf(json: JSONObject): List<JoinedCrew> {
        val array = json.optJSONArray("crews") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val saved = array.optJSONObject(i) ?: return@mapNotNull null
            val scan = FriendCardCode.decode(saved.optString("code")) as? FriendCardCode.Scan.Crew ?: return@mapNotNull null
            val hidden = saved.optJSONArray("hidden") ?: JSONArray()
            JoinedCrew(
                crew = scan.crew,
                me = scan.from ?: return@mapNotNull null,
                hidden = (0 until hidden.length()).mapTo(LinkedHashSet()) { hidden.optString(it) },
                joinedAtMs = saved.optLong("joinedAtMs")
            )
        }.distinctBy { it.crew.id }
    }

    private fun secretOf(json: JSONObject?): ByteArray? =
        json?.optString("secret")?.takeIf { Regex("[0-9a-f]{${SECRET_BYTES * 2}}").matches(it) }?.hexBytes()

    companion object {
        private const val TAG = "CrewBook"
        private const val SECRET_BYTES = 16
        const val UNNAMED = "My crew"

        @Volatile private var instance: CrewBook? = null

        fun get(context: Context): CrewBook = instance ?: synchronized(this) {
            // Inside the Garage folder, which is already left out of Android's automatic backup.
            instance ?: CrewBook(File(File(context.applicationContext.filesDir, GarageRepository.GARAGE_DIR), "crews.json")).also { instance = it }
        }
    }
}
