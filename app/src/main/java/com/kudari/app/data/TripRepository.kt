package com.kudari.app.data

import android.content.Context
import android.util.Base64
import android.util.Log
import com.kudari.app.data.garage.GarageBackup
import com.kudari.app.data.garage.GarageRepository
import com.kudari.app.data.garage.GarageStore
import com.kudari.app.ui.theme.ThemePreferencesStore
import com.kudari.app.model.DriveTrip
import com.kudari.app.model.DriverPreferences
import com.kudari.app.model.MapStyle
import com.kudari.app.model.RoadReport
import com.kudari.app.model.RoadReportType
import com.kudari.app.model.RouteLineColor
import com.kudari.app.model.RouteLineStyle
import com.kudari.app.model.RoutePointSample
import com.kudari.app.model.SpeedSample
import com.kudari.app.model.Timestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

/**
 * Trips and preferences always live on-device in Room / SharedPreferences. When the driver is
 * signed in with Google and has picked a Google Drive folder, everything is mirrored to that
 * folder: one file per drive, and [BackupIndex] with the rest.
 *
 * The (userId, cloudBackupEnabled) parameters are kept so existing callers did not need to change;
 * "cloud" now means the driver's own Google Drive.
 */
class TripRepository(
    context: Context,
    private val localTripDao: LocalTripDao,
    private val localPrefsStore: LocalBackupPreferencesStore,
    private val drive: DriveBackupClient = DriveBackupClient(context),
    private val theme: ThemePreferencesStore = ThemePreferencesStore(context),
    garageRepository: GarageRepository? = null
) {
    private val appContext = context.applicationContext
    private val garage by lazy { garageRepository ?: GarageRepository(appContext) }
    private val unreadableTrips = UnreadableBackupTrips(appContext.filesDir)

    constructor(context: Context) : this(
        context = context,
        localTripDao = KudariDatabase.getInstance(context).localTripDao(),
        localPrefsStore = LocalBackupPreferencesStore(context)
    )

    private fun isCloudSessionReady(userId: String?, cloudBackupEnabled: Boolean): Boolean {
        if (!cloudBackupEnabled || userId.isNullOrBlank()) return false
        if (localPrefsStore.backupSettings.value.driveFolderId.isNullOrBlank()) return false
        return GoogleAccountStore.current(appContext)?.id == userId
    }

    fun observeUnsyncedLocalCount(): Flow<Int> = localTripDao.observeUnsyncedCount()

    fun observeTrips(
        userId: String?,
        cloudBackupEnabled: Boolean
    ): Flow<List<DriveTrip>> = flow {
        val trips = KeepUnchanged<LocalTripRow, DriveTrip>(LocalTripRow::id) { ids ->
            // SQLite takes a limited number of ids at once.
            ids.chunked(500).flatMap { localTripDao.getTrips(it) }.associate { it.id to it.toDriveTrip() }
        }
        emitAll(localTripDao.observeTripRows().distinctUntilChanged().map { trips.of(it) })
    }

    fun observePreferences(
        userId: String?,
        cloudBackupEnabled: Boolean
    ): Flow<DriverPreferences> = localPrefsStore.localDriverPreferences

    suspend fun saveTrip(
        userId: String?,
        cloudBackupEnabled: Boolean,
        title: String,
        destinationLabel: String,
        distanceMeters: Double,
        durationSeconds: Long,
        maxSpeedMph: Double,
        avgSpeedMph: Double,
        avgAccelerationMs2: Double,
        maxAccelerationMs2: Double,
        speedLimitViolations: Long,
        maxExcessSpeedMph: Double,
        speedingDurationSeconds: Long,
        mapStyle: MapStyle,
        lineStyle: RouteLineStyle,
        lineColor: RouteLineColor,
        trafficSummary: String,
        speedSamples: List<SpeedSample>,
        routePoints: List<RoutePointSample>,
        tripId: String? = null
    ): Result<DriveTrip> {
        return try {
            val nowMs = System.currentTimeMillis()
            val nowTs = Timestamp.fromEpochMillis(nowMs)
            val trip = DriveTrip(
                id = tripId ?: newTripId(),
                userId = userId ?: LocalBackupPreferencesStore.LOCAL_USER_ID,
                title = sanitizePlainText(title, 100).ifBlank { "Recorded Drive" },
                destinationLabel = sanitizePlainText(destinationLabel, 140),
                distanceMeters = distanceMeters.coerceIn(0.0, 50_000_000.0),
                durationSeconds = durationSeconds.coerceIn(0L, 864_000L),
                maxSpeedMph = maxSpeedMph.coerceIn(0.0, 350.0),
                avgSpeedMph = avgSpeedMph.coerceIn(0.0, 350.0),
                avgAccelerationMs2 = avgAccelerationMs2.coerceIn(0.0, 50.0),
                maxAccelerationMs2 = maxAccelerationMs2.coerceIn(0.0, 50.0),
                speedLimitViolations = speedLimitViolations.coerceIn(0L, 10_000L),
                maxExcessSpeedMph = maxExcessSpeedMph.coerceIn(0.0, 250.0),
                speedingDurationSeconds = speedingDurationSeconds.coerceIn(0L, 864_000L),
                mapStyle = mapStyle.name,
                lineStyle = lineStyle.name,
                lineColorKey = lineColor.name,
                trafficSummary = sanitizePlainText(trafficSummary, 200),
                // Speed is sampled once a second. Keep every sample for drives up to an hour (and one
                // every 2-3 s for longer ones) so the speed graph and replay move in real time, not in
                // 8-second steps as when only 240 were kept.
                speedSamples = downsample(speedSamples, MAX_SAVED_SPEED_SAMPLES).map { it.toFirestoreMap() },
                routePoints = downsample(routePoints, MAX_SAVED_ROUTE_POINTS).map { it.toFirestoreMap() },
                createdAt = nowTs,
                updatedAt = nowTs,
                // Logged to the Garage car picked as the one being driven, if any.
                vehicleId = GarageStore(appContext).activeCarId.orEmpty()
            )
            localTripDao.upsertTrip(trip.toLocalEntity(syncedToCloud = false, nowMs = nowMs))

            // The drive is safe on the phone now. The upload runs on its own, so a slow connection
            // never holds up the next drive; a failed one stays queued as "not backed up".
            if (isCloudSessionReady(userId, cloudBackupEnabled)) scheduleDriveSync()
            Result.success(trip)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Uploads every drive not yet in Google Drive. Returns how many were pending. */
    suspend fun backupLocalTripsToCloud(userId: String): Result<Int> {
        return try {
            check(GoogleAccountStore.current(appContext)?.id == userId) {
                "Sign in with Google before backing up."
            }
            check(!localPrefsStore.backupSettings.value.driveFolderId.isNullOrBlank()) {
                "Pick a Google Drive folder for backups first."
            }
            val pending = localTripDao.observeUnsyncedCount().first()
            syncToDrive()
            Result.success(pending)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun renameTrip(
        userId: String?,
        cloudBackupEnabled: Boolean,
        tripId: String,
        newTitle: String
    ): Result<Unit> {
        return try {
            require(tripId.isNotBlank()) { "Trip ID must not be blank" }
            val safeTitle = sanitizePlainText(newTitle, 100)
            require(safeTitle.isNotEmpty()) { "Trip title cannot be blank" }
            localTripDao.renameTrip(tripId, safeTitle, System.currentTimeMillis())
            if (isCloudSessionReady(userId, cloudBackupEnabled)) scheduleDriveSync()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteTrip(
        userId: String?,
        cloudBackupEnabled: Boolean,
        tripId: String
    ): Result<Unit> {
        return try {
            require(tripId.isNotBlank()) { "Trip ID must not be blank" }
            localTripDao.deleteTripById(tripId)
            if (isCloudSessionReady(userId, cloudBackupEnabled)) scheduleDriveSync()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun savePreferences(
        userId: String?,
        cloudBackupEnabled: Boolean,
        prefs: DriverPreferences
    ): Result<Unit> {
        localPrefsStore.saveDriverPreferences(prefs)
        if (isCloudSessionReady(userId, cloudBackupEnabled)) scheduleDriveSync()
        return Result.success(Unit)
    }

    // --- Google Drive mirror ---

    /**
     * Called right after the driver picks a backup folder: pulls in any drives already saved in
     * that folder (e.g. from another phone), then uploads the merged history.
     * Returns how many drives were restored and how many in the backup could not be read.
     */
    suspend fun restoreFromDriveAndSync(applyRemotePreferences: Boolean): Result<RestoreOutcome> {
        return try {
            val folderId = localPrefsStore.backupSettings.value.driveFolderId
                ?: throw IllegalStateException("Pick a Google Drive folder for backups first.")
            val restored = syncMutex.withLock {
                val token = drive.requireAccessToken()
                val files = drive.listFiles(token, folderId)
                val index = files.idOf(BackupIndex.FILE_NAME)?.let { BackupIndex.parse(drive.downloadText(token, it)) }
                // Kudari 1.5.0 and older keep everything in this one file.
                val oldBackup = files.idOf(DriveBackupClient.BACKUP_FILE_NAME)?.let { JSONObject(drive.downloadText(token, it)) }
                val snapshots = listOfNotNull(
                    index?.rest,
                    // Next to an index it only counts when an older app wrote it later.
                    oldBackup?.takeIf { index == null || it.optLong("exportedAtMs") > index.startedAtMs }
                )
                val outcome = mergeDrives(token, files, index, snapshots)
                if (applyRemotePreferences) snapshots.firstOrNull()?.let(::applySettings)
                snapshots.forEachIndexed { i, snapshot ->
                    val cars = snapshot.optJSONObject("garage")
                    // The first one decides how the Garage looks; the other only adds its cars.
                    if (i > 0) cars?.remove("looks")
                    garage.restore(cars) { carId -> downloadCarPicture(token, folderId, carId) }
                }
                localPrefsStore.setDriveRestored(folderId)
                // Nothing counts as backed up here until this phone's own index is there. Drives this
                // version could not read stay in it as they were, so the upload never deletes them.
                localTripDao.markAllTripsUnsynced()
                uploadChangesLocked(token, folderId)
                outcome
            }
            Result.success(restored)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Drive restore failed", e)
            Result.failure(e)
        } catch (e: OutOfMemoryError) {
            Result.failure(tooBig(e))
        }
    }

    /**
     * Uploads what changed to the picked folder now. When bringing back what that folder holds
     * was cut off (no signal, the app closed), that is finished first: this phone's index would
     * otherwise leave out those drives and cars.
     */
    suspend fun syncToDrive() {
        val settings = localPrefsStore.backupSettings.value
        val folderId = settings.driveFolderId ?: return
        if (settings.driveRestorePending) {
            restoreFromDriveAndSync(applyRemotePreferences = true).getOrThrow()
            return
        }
        try {
            syncMutex.withLock {
                val token = drive.requireAccessToken()
                uploadChangesLocked(token, folderId)
            }
        } catch (e: OutOfMemoryError) {
            throw tooBig(e)
        }
    }

    /** Running out of memory fails the backup, never the app. The drives are still on the phone. */
    private fun tooBig(e: OutOfMemoryError): IOException {
        Log.w(TAG, "Backup is too big for this phone's memory")
        return IOException("Not enough memory on this phone", e)
    }

    /**
     * Retries the Drive backup for drives a failed upload left behind. Called when the app starts,
     * so "backup will retry later" is true. Returns how many drives were waiting (0 when backup is
     * off or nothing is pending). Never asks for consent: if Drive needs approval it fails and
     * Settings keeps showing the drives that are not backed up.
     */
    suspend fun retryPendingBackups(userId: String?, cloudBackupEnabled: Boolean): Result<Int> {
        if (!isCloudSessionReady(userId, cloudBackupEnabled)) return Result.success(0)
        return try {
            val pending = localTripDao.observeUnsyncedCount().first()
            if (pending > 0 || localPrefsStore.backupSettings.value.driveRestorePending) syncToDrive()
            Result.success(pending)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Pending Drive backup retry failed: ${e.message}")
            Result.failure(e)
        }
    }

    /** Debounced background sync, used after a drive is saved and after small edits like renames. */
    private fun scheduleDriveSync() {
        pendingSyncJob?.cancel()
        pendingSyncJob = backgroundScope.launch {
            delay(1_500L)
            runCatching { syncToDrive() }.onFailure { e ->
                if (e !is CancellationException) Log.w(TAG, "Background Drive sync failed: ${e.message}")
            }
        }
    }

    /**
     * Uploads the drives that aren't in the folder yet, then the index that names them all, and only
     * then clears away what the index before needed. See [BackupIndex] for why in that order.
     */
    private suspend fun uploadChangesLocked(token: String, folderId: String) {
        val startMs = System.currentTimeMillis()
        val files = drive.listFiles(token, folderId)
        val indexId = files.idOf(BackupIndex.FILE_NAME)
        // Read first: an index this version doesn't understand must not be replaced.
        val before = indexId?.let { BackupIndex.parse(drive.downloadText(token, it)) }
        val uploaded = files.mapTo(HashSet()) { it.name }

        val drives = ArrayList<BackupIndex.Entry>()
        for (version in localTripDao.getTripVersions()) {
            var name = BackupIndex.fileName(version)
            if (name !in uploaded) {
                // Read one at a time. It may have changed or been deleted since the list was made.
                val trip = localTripDao.getTrip(version.id) ?: continue
                name = BackupIndex.fileName(TripVersion(trip.id, trip.updatedAtMs))
                if (name !in uploaded) drive.createJson(token, folderId, name, tripToJson(trip).toString())
            }
            drives += BackupIndex.Entry(version.id, name)
        }
        val ids = drives.map { it.id }
        val onPhone = ids.toHashSet()
        val (keptFiles, keptTrips) = unreadableTrips.load().partition { BackupIndex.keptFile(it) != null }
        drives += keptFiles.mapNotNull(BackupIndex::keptFile).filter { it.id !in onPhone }

        val index = BackupIndex(
            startedAtMs = before?.startedAtMs ?: startMs,
            drives = drives,
            rest = buildSnapshot(
                trips = emptyList(),
                prefs = localPrefsStore.localDriverPreferences.value,
                exportedAtMs = startMs,
                preservedTrips = keptTrips.filter { it.optString("id") !in onPhone },
                garage = garage.backupJson(),
                theme = theme.backupJson()
            )
        )
        backUpCarPictures(token, folderId)
        drive.uploadJson(token, folderId, BackupIndex.FILE_NAME, index.toJson().toString(), indexId)
        // Older Android takes at most 999 values in one query.
        ids.chunked(500).forEach { localTripDao.markTripsSynced(it, startMs) }
        localPrefsStore.setLastDriveBackupAt(startMs)
        clearOldDriveFiles(token, files, needed = drives.mapTo(HashSet()) { it.file })
    }

    /** Deleted drives and older versions go to the trash. What fails is tried again next time. */
    private suspend fun clearOldDriveFiles(token: String, files: List<DriveFile>, needed: Set<String>) {
        for (file in files) {
            if (!BackupIndex.isDriveFile(file.name) || file.name in needed) continue
            try {
                drive.trashFile(token, file.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't clear an old backup file: ${e.message}")
                return
            }
        }
    }

    private fun List<DriveFile>.idOf(name: String): String? = firstOrNull { it.name == name }?.id

    /** Sends each own car and background picture once. A failure here never holds up the drives. */
    private suspend fun backUpCarPictures(token: String, folderId: String) {
        for ((id, file) in garage.ownPictures()) {
            val key = "$folderId/$id"
            if (key in garage.store.backedUpArt) continue
            try {
                val png = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                val json = JSONObject().put("id", id).put("png", png)
                drive.uploadJson(token, folderId, GarageBackup.pictureFileName(id), json.toString())
                garage.store.backedUpArt += key
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Car picture backup failed: ${e.message}")
            }
        }
    }

    private suspend fun downloadCarPicture(token: String, folderId: String, carId: String): ByteArray? {
        val fileId = drive.findFileId(token, folderId, GarageBackup.pictureFileName(carId)) ?: return null
        val text = drive.downloadText(token, fileId)
        return runCatching { Base64.decode(JSONObject(text).getString("png"), Base64.DEFAULT) }.getOrNull()
    }

    /** Backs up a new look or color palette, when Drive backup is on. */
    fun onThemeChanged() = scheduleDriveSyncIfOn()

    /** Backs up a change made in the Garage, when Drive backup is on. */
    fun onGarageChanged() = scheduleDriveSyncIfOn()

    private fun scheduleDriveSyncIfOn() {
        val settings = localPrefsStore.backupSettings.value
        if (isCloudSessionReady(GoogleAccountStore.current(appContext)?.id, settings.cloudBackupEnabled)) scheduleDriveSync()
    }

    /**
     * Brings back the drives this phone doesn't have. Each is saved as soon as it is here, so a
     * restore that is cut off goes on from there.
     */
    private suspend fun mergeDrives(
        token: String,
        files: List<DriveFile>,
        index: BackupIndex?,
        snapshots: List<JSONObject>
    ): RestoreOutcome {
        val existing = localTripDao.getAllTripIds().toHashSet()
        val unreadable = ArrayList<JSONObject>()
        var restored = 0
        for (entry in index?.drives.orEmpty()) {
            if (entry.id in existing) continue
            val text = files.idOf(entry.file)?.let { drive.downloadText(token, it) }
            val trip = text?.let { runCatching { tripFromJson(JSONObject(it)) }.getOrNull() }?.takeIf { it.id == entry.id }
            if (trip == null) {
                unreadable += BackupIndex.keepFile(entry)
                continue
            }
            localTripDao.upsertTrip(trip)
            existing += trip.id
            restored += 1
        }
        for (snapshot in snapshots) {
            val split = splitSnapshotTrips(snapshot)
            for (trip in split.readable) {
                if (!existing.add(trip.id)) continue
                localTripDao.upsertTrip(trip)
                restored += 1
            }
            unreadable += split.unreadable
        }
        // Both files can hold the same one.
        val kept = unreadable.distinctBy { it.toString() }
        unreadableTrips.save(kept)
        return RestoreOutcome(restored = restored, unreadable = kept.size)
    }

    private fun applySettings(snapshot: JSONObject) {
        theme.restore(snapshot.optJSONObject("theme"))
        val p = snapshot.optJSONObject("preferences") ?: return
        val current = localPrefsStore.localDriverPreferences.value
        localPrefsStore.saveDriverPreferences(
            current.copy(
                mapStyle = p.optString("mapStyle", current.mapStyle),
                lineStyle = p.optString("lineStyle", current.lineStyle),
                lineColorKey = p.optString("lineColorKey", current.lineColorKey),
                lineWidthDp = p.optDouble("lineWidthDp", current.lineWidthDp),
                useMetricUnits = p.optBoolean("useMetricUnits", current.useMetricUnits),
                defaultSpeedLimitMph = p.optLong("defaultSpeedLimitMph", current.defaultSpeedLimitMph),
                vibrationAlertEnabled = p.optBoolean("vibrationAlertEnabled", current.vibrationAlertEnabled)
            )
        )
    }

    // --- Road reports (kept on this device now that the shared Firebase backend is gone) ---

    fun observeActiveRoadReports(signedInUserId: String?): Flow<List<RoadReport>> =
        deviceRoadReports.map { reports -> reports.filter { it.active } }

    suspend fun createRoadReport(
        userId: String,
        type: RoadReportType,
        lat: Double,
        lng: Double,
        note: String
    ): Result<Unit> {
        val now = Timestamp.now()
        val report = RoadReport(
            id = "rep_${UUID.randomUUID().toString().take(8)}",
            reporterId = userId,
            reportType = type.name,
            lat = fuzzCoordinate(lat, -90.0, 90.0),
            lng = fuzzCoordinate(lng, -180.0, 180.0),
            note = sanitizePlainText(note, 140),
            confirmations = 1L,
            active = true,
            createdAt = now,
            updatedAt = now
        )
        deviceRoadReports.update { listOf(report) + it }
        return Result.success(Unit)
    }

    suspend fun confirmRoadReport(reportId: String): Result<Unit> {
        deviceRoadReports.update { list ->
            list.map { if (it.id == reportId) it.copy(confirmations = it.confirmations + 1L, updatedAt = Timestamp.now()) else it }
        }
        return Result.success(Unit)
    }

    suspend fun resolveRoadReport(userId: String, reportId: String): Result<Unit> {
        deviceRoadReports.update { list -> list.filterNot { it.id == reportId } }
        return Result.success(Unit)
    }

    private fun <T> downsample(items: List<T>, maxCount: Int): List<T> {
        if (items.size <= maxCount || maxCount <= 1) return items
        val result = ArrayList<T>(maxCount)
        val step = (items.size - 1).toDouble() / (maxCount - 1).toDouble()
        for (i in 0 until maxCount) {
            val idx = (i * step).toInt().coerceIn(0, items.lastIndex)
            result.add(items[idx])
        }
        return result
    }

    companion object {
        private const val TAG = "TripRepository"
        const val LOCAL_ID_PREFIX = "local_"
        /** Most speed samples saved with a drive: one a second for an hour. */
        const val MAX_SAVED_SPEED_SAMPLES = 3_600
        /** Most route points saved with a drive, for the map trace and replay. */
        const val MAX_SAVED_ROUTE_POINTS = 1_800
        const val TRIP_ID_PREFIX = "trip_"

        fun newTripId(): String = "$TRIP_ID_PREFIX${UUID.randomUUID().toString().replace("-", "").take(16)}"
        private const val SNAPSHOT_VERSION = 1

        private val syncMutex = Mutex()
        private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile
        private var pendingSyncJob: Job? = null
        private val deviceRoadReports = MutableStateFlow<List<RoadReport>>(emptyList())

        /** Splits a backup's trips into ones this version can read and ones it must keep as-is. */
        fun splitSnapshotTrips(snapshot: JSONObject): SnapshotTrips {
            val trips = snapshot.optJSONArray("trips") ?: JSONArray()
            val readable = ArrayList<LocalTripEntity>()
            val unreadable = ArrayList<JSONObject>()
            for (i in 0 until trips.length()) {
                val raw = trips.optJSONObject(i) ?: continue
                val entity = runCatching { raw.toLocalTripEntity() }.getOrNull()
                if (entity != null) readable += entity else unreadable += raw
            }
            return SnapshotTrips(readable, unreadable)
        }

        fun buildSnapshot(
            trips: List<LocalTripEntity>,
            prefs: DriverPreferences,
            exportedAtMs: Long,
            preservedTrips: List<JSONObject> = emptyList(),
            garage: JSONObject? = null,
            theme: JSONObject? = null
        ): JSONObject {
            val tripArray = JSONArray()
            trips.forEach { tripArray.put(it.toSnapshotJson()) }
            // Drives from the backup that this version could not read go back unchanged.
            val localIds = trips.mapTo(HashSet()) { it.id }
            preservedTrips
                .filter { it.optString("id").let { id -> id.isBlank() || id !in localIds } }
                .forEach { tripArray.put(it) }
            return JSONObject()
                .put("app", "Kudari")
                .put("version", SNAPSHOT_VERSION)
                .put("exportedAtMs", exportedAtMs)
                .put(
                    "preferences",
                    JSONObject()
                        .put("mapStyle", prefs.mapStyle)
                        .put("lineStyle", prefs.lineStyle)
                        .put("lineColorKey", prefs.lineColorKey)
                        .put("lineWidthDp", prefs.lineWidthDp)
                        .put("useMetricUnits", prefs.useMetricUnits)
                        .put("defaultSpeedLimitMph", prefs.defaultSpeedLimitMph)
                        .put("vibrationAlertEnabled", prefs.vibrationAlertEnabled)
                )
                .put("trips", tripArray)
                .also {
                    if (garage != null) it.put("garage", garage)
                    if (theme != null) it.put("theme", theme)
                }
        }

        private fun LocalTripEntity.toSnapshotJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("userId", userId)
            .put("title", title)
            .put("destinationLabel", destinationLabel)
            .put("distanceMeters", distanceMeters)
            .put("durationSeconds", durationSeconds)
            .put("maxSpeedMph", maxSpeedMph)
            .put("avgSpeedMph", avgSpeedMph)
            .put("avgAccelerationMs2", avgAccelerationMs2)
            .put("maxAccelerationMs2", maxAccelerationMs2)
            .put("speedLimitViolations", speedLimitViolations)
            .put("maxExcessSpeedMph", maxExcessSpeedMph)
            .put("speedingDurationSeconds", speedingDurationSeconds)
            .put("mapStyle", mapStyle)
            .put("lineStyle", lineStyle)
            .put("lineColorKey", lineColorKey)
            .put("trafficSummary", trafficSummary)
            .put("speedSamples", runCatching { JSONArray(speedSamplesJson) }.getOrElse { JSONArray() })
            .put("routePoints", runCatching { JSONArray(routePointsJson) }.getOrElse { JSONArray() })
            .put("createdAtMs", createdAtMs)
            .put("updatedAtMs", updatedAtMs)
            .put("vehicleId", vehicleId)

        /** One drive as it is kept in the backup. */
        fun tripToJson(trip: LocalTripEntity): JSONObject = trip.toSnapshotJson()

        fun tripFromJson(json: JSONObject): LocalTripEntity = json.toLocalTripEntity()

        fun JSONObject.toLocalTripEntity(): LocalTripEntity {
            val id = getString("id")
            require(id.isNotBlank())
            return LocalTripEntity(
                id = id,
                userId = optString("userId"),
                title = sanitizePlainText(optString("title"), 100).ifBlank { "Recorded Drive" },
                destinationLabel = sanitizePlainText(optString("destinationLabel"), 140),
                distanceMeters = optDouble("distanceMeters", 0.0),
                durationSeconds = optLong("durationSeconds", 0L),
                maxSpeedMph = optDouble("maxSpeedMph", 0.0),
                avgSpeedMph = optDouble("avgSpeedMph", 0.0),
                avgAccelerationMs2 = optDouble("avgAccelerationMs2", 0.0),
                maxAccelerationMs2 = optDouble("maxAccelerationMs2", 0.0),
                speedLimitViolations = optLong("speedLimitViolations", 0L),
                maxExcessSpeedMph = optDouble("maxExcessSpeedMph", 0.0),
                speedingDurationSeconds = optLong("speedingDurationSeconds", 0L),
                mapStyle = MapStyle.fromKey(optString("mapStyle")).name,
                lineStyle = RouteLineStyle.fromKey(optString("lineStyle")).name,
                lineColorKey = RouteLineColor.fromKey(optString("lineColorKey")).name,
                trafficSummary = sanitizePlainText(optString("trafficSummary"), 200),
                speedSamplesJson = optJSONArray("speedSamples")?.toString() ?: "[]",
                routePointsJson = optJSONArray("routePoints")?.toString() ?: "[]",
                createdAtMs = optLong("createdAtMs", System.currentTimeMillis()),
                updatedAtMs = optLong("updatedAtMs", System.currentTimeMillis()),
                syncedToCloud = true,
                vehicleId = sanitizePlainText(optString("vehicleId"), 64).trim()
            )
        }

        fun fuzzCoordinate(value: Double, min: Double, max: Double): Double {
            val clamped = value.coerceIn(min, max)
            return kotlin.math.round(clamped * 1000.0) / 1000.0
        }

        fun sanitizePlainText(raw: String, maxLen: Int): String =
            raw.replace(Regex("[<>\\p{Cntrl}]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(maxLen)
    }
}
