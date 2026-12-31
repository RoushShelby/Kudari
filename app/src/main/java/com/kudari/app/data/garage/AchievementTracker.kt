package com.kudari.app.data.garage

import android.util.Log
import com.kudari.app.data.roads.RoadBook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.TimeZone

/**
 * Gives the driver their achievements as soon as the saved drives, the Road Book, the Garage or the
 * binder show they are earned. Nothing happens while a drive is being recorded.
 *
 * Only what was earned, and when, is saved. An achievement stays even if its drives are deleted later.
 * Only when the driver says a drive was in another car does it go, if it isn't earned without that drive.
 */
class AchievementTracker(
    private val garage: GarageRepository,
    private val book: Flow<RoadBook?>,
    private val recording: Flow<Boolean>,
    /** Called after something new was earned, to back it up. */
    private val onEarned: () -> Unit = {}
) {
    private val _progress = MutableStateFlow<Map<GarageAchievement, AchievementProgress>>(emptyMap())

    /** How far each one has come. Empty until it has been worked out. */
    val progress: StateFlow<Map<GarageAchievement, AchievementProgress>> = _progress.asStateFlow()

    private val _unseen = MutableStateFlow<List<GarageAchievement>>(emptyList())

    /** Earned since the app started and not shown to the driver yet. */
    val unseen: StateFlow<List<GarageAchievement>> = _unseen.asStateFlow()

    private var started = false

    /** The car of every drive at the last check. */
    private var checkedCars: Map<String, String> = emptyMap()

    fun markSeen(seen: Collection<GarageAchievement>) = _unseen.update { it - seen.toSet() }

    /** Starts keeping up for as long as [scope] lives. Later calls do nothing. */
    fun start(scope: CoroutineScope) {
        synchronized(this) {
            if (started) return
            started = true
        }
        scope.launch {
            garage.binder.load()
            val garageChanges = combine(garage.store.observeCounts(), GarageRepository.pictureRevision) { _, _ -> }
            combine(
                combine(garage.observeDrives(), garage.observeCars(), garage.binder.cards, ::Saved),
                book,
                recording.distinctUntilChanged(),
                garageChanges
            ) { saved, roads, busy, _ -> Triple(saved, roads, busy) }
                .collectLatest { (saved, roads, busy) ->
                    // A drive in progress is saved every few seconds. It counts once it is over.
                    if (busy) return@collectLatest
                    delay(SETTLE_MS)
                    try {
                        check(saved, roads)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Couldn't check the achievements", e)
                    } catch (e: OutOfMemoryError) {
                        // This runs at every start of the app, so it mustn't crash.
                        Log.w(TAG, "Out of memory checking the achievements")
                    }
                }
        }
    }

    private class Saved(val drives: List<GarageDriveRow>, val cars: List<GarageCarEntity>, val cards: List<BinderCard>)

    private suspend fun check(saved: Saved, roads: RoadBook?) = withContext(Dispatchers.Default) {
        val facts = AchievementFacts(
            drives = saved.drives.map { row ->
                val trace = garage.driveOf(row).trace
                AchievementDrive(
                    id = row.id,
                    vehicleId = row.vehicleId,
                    finishedAtMs = row.createdAtMs,
                    seconds = row.durationSeconds,
                    meters = row.distanceMeters,
                    ends = trace.ends,
                    roadMeters = trace.meters.sumOf { it.toDouble() }
                )
            },
            carsAddedAtMs = saved.cars.map { it.createdAtMs },
            // Most friends put a name on their cards. Without one, each car counts as a friend.
            friends = saved.cards.map { MetFriend(it.card.driver.trim().lowercase().ifEmpty { it.card.id }, it.metAtMs) },
            roads = roads?.roads,
            hasOwnArt = saved.cars.any { it.presetKey.isEmpty() && garage.hasChibi(it.id) },
            hasOwnScene = garage.ownSceneFile() != null,
            cardFlips = garage.store.count(GarageCounter.CARD_FLIPS),
            garageChanges = garage.store.count(GarageCounter.GARAGE_CHANGES)
        )
        val now = AchievementRules.check(facts, System.currentTimeMillis(), TimeZone.getDefault())
        val changed = correctMovedDrives(saved.drives, now)
        val had = garage.store.achievements
        val new = now.filter { (achievement, p) -> p.reachedAtMs != null && achievement !in had }
        new.forEach { (achievement, p) -> garage.store.earn(achievement, p.reachedAtMs!!) }
        _progress.value = now
        if (new.isNotEmpty()) _unseen.update { (it + new.keys).distinct() }
        if (new.isNotEmpty() || changed) onEarned()
    }

    /**
     * A drive is saved to the selected car first, and the driver can move it to another one after. What it
     * earned for the wrong car is then taken back, or gets the time it was really earned. True if anything changed.
     */
    private fun correctMovedDrives(drives: List<GarageDriveRow>, now: Map<GarageAchievement, AchievementProgress>): Boolean {
        val before = checkedCars
        checkedCars = drives.associate { it.id to it.vehicleId }
        // Deleting a car leaves its drives without one. That isn't a correction.
        val moved = drives.any { row -> row.vehicleId.isNotEmpty() && before[row.id].let { !it.isNullOrEmpty() && it != row.vehicleId } }
        if (!moved) return false
        val last = _progress.value
        val wrong = garage.store.achievements.filter { (achievement, atMs) ->
            achievement in GarageAchievement.PER_CAR && last[achievement]?.reachedAtMs == atMs && now[achievement]?.reachedAtMs != atMs
        }.keys
        wrong.forEach { garage.store.correct(it, now[it]?.reachedAtMs) }
        _unseen.update { list -> list.filterNot { it in wrong && now[it]?.reachedAtMs == null } }
        return wrong.isNotEmpty()
    }

    private companion object {
        const val TAG = "Achievements"
        /** A saved drive, its car and its roads arrive one after another. */
        const val SETTLE_MS = 700L
    }
}
