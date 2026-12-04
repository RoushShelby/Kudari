package com.example.data

import android.content.Context
import com.example.R
import com.example.model.DriveTrip
import com.example.model.DriverPreferences
import com.example.model.MapStyle
import com.example.model.RoadReport
import com.example.model.RoadReportType
import com.example.model.RouteLineColor
import com.example.model.RouteLineStyle
import com.example.model.RoutePointSample
import com.example.model.SpeedSample
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.UUID

class TripRepository(
    private val db: FirebaseFirestore,
    private val localTripDao: LocalTripDao,
    private val localPrefsStore: LocalBackupPreferencesStore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        localTripDao = DrivePulseDatabase.getInstance(context).localTripDao(),
        localPrefsStore = LocalBackupPreferencesStore(context)
    )

    private fun isCloudSessionReady(userId: String?, cloudBackupEnabled: Boolean): Boolean {
        if (!cloudBackupEnabled || userId.isNullOrBlank()) return false
        return auth.currentUser?.uid == userId
    }

    private fun requireUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId) { "Signed-in user mismatch; refusing cross-user Firestore operation." }
        return uid
    }

    fun observeUnsyncedLocalCount(): Flow<Int> = localTripDao.observeUnsyncedCount()

    fun observeTrips(
        userId: String?,
        cloudBackupEnabled: Boolean
    ): Flow<List<DriveTrip>> {
        val localFlow = localTripDao.observeAllTrips().map { entities ->
            entities.map { it.toDriveTrip() }
        }

        if (!isCloudSessionReady(userId, cloudBackupEnabled)) {
            return localFlow
        }

        val uid = userId!!
        val path = "users/$uid/trips"
        val cloudFlow = flow {
            emitAll(
                db.collection("users")
                    .document(uid)
                    .collection("trips")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            DriveTrip::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val exceptionToLog = firestoreError ?: (error as? Exception)
                        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                        }
                        emit(emptyList())
                    }
            )
        }

        return combine(localFlow, cloudFlow) { localTrips, cloudTrips ->
            val mergedById = LinkedHashMap<String, DriveTrip>()
            cloudTrips.forEach { trip -> mergedById[trip.id] = trip }
            localTrips.forEach { trip ->
                if (!mergedById.containsKey(trip.id)) {
                    mergedById[trip.id] = trip
                }
            }
            mergedById.values.sortedByDescending { it.createdAt?.seconds ?: 0L }
        }
    }

    fun observePreferences(
        userId: String?,
        cloudBackupEnabled: Boolean
    ): Flow<DriverPreferences> {
        if (!isCloudSessionReady(userId, cloudBackupEnabled)) {
            return localPrefsStore.localDriverPreferences
        }
        val uid = userId!!
        val path = "users/$uid/preferences/settings"
        return flow {
            emit(localPrefsStore.localDriverPreferences.value)
            emitAll(
                db.collection("users")
                    .document(uid)
                    .collection("preferences")
                    .document("settings")
                    .snapshots()
                    .map { snapshot ->
                        if (snapshot.exists()) {
                            val remote = snapshot.toObject(
                                DriverPreferences::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )?.copy(
                                // Navigation options such as avoid-tolls live on this device only.
                                avoidTolls = localPrefsStore.localDriverPreferences.value.avoidTolls
                            ) ?: localPrefsStore.localDriverPreferences.value
                            localPrefsStore.saveDriverPreferences(remote)
                            remote
                        } else {
                            localPrefsStore.localDriverPreferences.value.copy(userId = uid)
                        }
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val exceptionToLog = firestoreError ?: (error as? Exception)
                        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                            handleFirestoreError(exceptionToLog, OperationType.GET, path)
                        }
                        emit(localPrefsStore.localDriverPreferences.value)
                    }
            )
        }
    }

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
        routePoints: List<RoutePointSample>
    ): Result<DriveTrip> {
        val safeTitle = sanitizePlainText(title, 100).ifBlank { "Recorded Drive" }
        val safeDest = sanitizePlainText(destinationLabel, 140)
        val safeTraffic = sanitizePlainText(trafficSummary, 200)
        val safeDistance = distanceMeters.coerceIn(0.0, 50_000_000.0)
        val safeDuration = durationSeconds.coerceIn(0L, 864_000L)
        val safeMaxSpeed = maxSpeedMph.coerceIn(0.0, 350.0)
        val safeAvgSpeed = avgSpeedMph.coerceIn(0.0, 350.0)
        val safeAvgAccel = avgAccelerationMs2.coerceIn(0.0, 50.0)
        val safeMaxAccel = maxAccelerationMs2.coerceIn(0.0, 50.0)
        val safeViolations = speedLimitViolations.coerceIn(0L, 10_000L)
        val safeMaxExcess = maxExcessSpeedMph.coerceIn(0.0, 250.0)
        val safeSpeedingDur = speedingDurationSeconds.coerceIn(0L, 864_000L)

        val boundedSamples = downsample(speedSamples, 240).map { it.toFirestoreMap() }
        val boundedRoute = downsample(routePoints, 300).map { it.toFirestoreMap() }
        val nowMs = System.currentTimeMillis()
        val nowTs = Timestamp(Date(nowMs))

        // Local-Only path: save strictly on-device in Room without touching Firestore
        if (!isCloudSessionReady(userId, cloudBackupEnabled)) {
            return try {
                val localId = "$LOCAL_ID_PREFIX${UUID.randomUUID().toString().replace("-", "").take(16)}"
                val localTrip = DriveTrip(
                    id = localId,
                    userId = userId ?: LocalBackupPreferencesStore.LOCAL_USER_ID,
                    title = safeTitle,
                    destinationLabel = safeDest,
                    distanceMeters = safeDistance,
                    durationSeconds = safeDuration,
                    maxSpeedMph = safeMaxSpeed,
                    avgSpeedMph = safeAvgSpeed,
                    avgAccelerationMs2 = safeAvgAccel,
                    maxAccelerationMs2 = safeMaxAccel,
                    speedLimitViolations = safeViolations,
                    maxExcessSpeedMph = safeMaxExcess,
                    speedingDurationSeconds = safeSpeedingDur,
                    mapStyle = mapStyle.name,
                    lineStyle = lineStyle.name,
                    lineColorKey = lineColor.name,
                    trafficSummary = safeTraffic,
                    speedSamples = boundedSamples,
                    routePoints = boundedRoute,
                    createdAt = nowTs,
                    updatedAt = nowTs
                )
                localTripDao.upsertTrip(localTrip.toLocalEntity(syncedToCloud = false, nowMs = nowMs))
                Result.success(localTrip)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

        // Google Cloud Backup enabled path: save to Firestore + cache locally in Room
        val uid = userId!!
        var docPath = "users/$uid/trips"
        return try {
            val verifiedUid = requireUserId(uid)
            val docRef = db.collection("users")
                .document(verifiedUid)
                .collection("trips")
                .document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to verifiedUid,
                "title" to safeTitle,
                "destinationLabel" to safeDest,
                "distanceMeters" to safeDistance,
                "durationSeconds" to safeDuration,
                "maxSpeedMph" to safeMaxSpeed,
                "avgSpeedMph" to safeAvgSpeed,
                "avgAccelerationMs2" to safeAvgAccel,
                "maxAccelerationMs2" to safeMaxAccel,
                "speedLimitViolations" to safeViolations,
                "maxExcessSpeedMph" to safeMaxExcess,
                "speedingDurationSeconds" to safeSpeedingDur,
                "mapStyle" to mapStyle.name,
                "lineStyle" to lineStyle.name,
                "lineColorKey" to lineColor.name,
                "trafficSummary" to safeTraffic,
                "speedSamples" to boundedSamples,
                "routePoints" to boundedRoute,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            docRef.set(payload).await()

            val savedTrip = DriveTrip(
                id = docRef.id,
                userId = verifiedUid,
                title = safeTitle,
                destinationLabel = safeDest,
                distanceMeters = safeDistance,
                durationSeconds = safeDuration,
                maxSpeedMph = safeMaxSpeed,
                avgSpeedMph = safeAvgSpeed,
                avgAccelerationMs2 = safeAvgAccel,
                maxAccelerationMs2 = safeMaxAccel,
                speedLimitViolations = safeViolations,
                maxExcessSpeedMph = safeMaxExcess,
                speedingDurationSeconds = safeSpeedingDur,
                mapStyle = mapStyle.name,
                lineStyle = lineStyle.name,
                lineColorKey = lineColor.name,
                trafficSummary = safeTraffic,
                speedSamples = boundedSamples,
                routePoints = boundedRoute,
                createdAt = nowTs,
                updatedAt = nowTs
            )
            localTripDao.upsertTrip(savedTrip.toLocalEntity(syncedToCloud = true, nowMs = nowMs))
            Result.success(savedTrip)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            // Graceful offline fallback: keep the drive safely on-device in Room
            val fallbackId = "$LOCAL_ID_PREFIX${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val localFallback = DriveTrip(
                id = fallbackId,
                userId = uid,
                title = safeTitle,
                destinationLabel = safeDest,
                distanceMeters = safeDistance,
                durationSeconds = safeDuration,
                maxSpeedMph = safeMaxSpeed,
                avgSpeedMph = safeAvgSpeed,
                avgAccelerationMs2 = safeAvgAccel,
                maxAccelerationMs2 = safeMaxAccel,
                speedLimitViolations = safeViolations,
                maxExcessSpeedMph = safeMaxExcess,
                speedingDurationSeconds = safeSpeedingDur,
                mapStyle = mapStyle.name,
                lineStyle = lineStyle.name,
                lineColorKey = lineColor.name,
                trafficSummary = safeTraffic,
                speedSamples = boundedSamples,
                routePoints = boundedRoute,
                createdAt = nowTs,
                updatedAt = nowTs
            )
            runCatching {
                localTripDao.upsertTrip(localFallback.toLocalEntity(syncedToCloud = false, nowMs = nowMs))
            }
            Result.success(localFallback)
        }
    }

    suspend fun backupLocalTripsToCloud(userId: String): Result<Int> {
        var docPath = "users/$userId/trips"
        return try {
            val uid = requireUserId(userId)
            val unsynced = localTripDao.getUnsyncedTrips()
            if (unsynced.isEmpty()) return Result.success(0)

            var uploadedCount = 0
            for (entity in unsynced) {
                val trip = entity.toDriveTrip()
                val docRef = db.collection("users")
                    .document(uid)
                    .collection("trips")
                    .document()
                docPath = docRef.path

                val boundedSamples = downsample(trip.parsedSpeedSamples(), 240).map { it.toFirestoreMap() }
                val boundedRoute = downsample(trip.parsedRoutePoints(), 300).map { it.toFirestoreMap() }

                val payload = mapOf(
                    "userId" to uid,
                    "title" to trip.title.trim().ifBlank { "Recorded Drive" }.take(100),
                    "destinationLabel" to trip.destinationLabel.trim().take(140),
                    "distanceMeters" to trip.distanceMeters.coerceIn(0.0, 50_000_000.0),
                    "durationSeconds" to trip.durationSeconds.coerceIn(0L, 864_000L),
                    "maxSpeedMph" to trip.maxSpeedMph.coerceIn(0.0, 350.0),
                    "avgSpeedMph" to trip.avgSpeedMph.coerceIn(0.0, 350.0),
                    "avgAccelerationMs2" to trip.avgAccelerationMs2.coerceIn(0.0, 50.0),
                    "maxAccelerationMs2" to trip.maxAccelerationMs2.coerceIn(0.0, 50.0),
                    "speedLimitViolations" to trip.speedLimitViolations.coerceIn(0L, 10_000L),
                    "maxExcessSpeedMph" to trip.maxExcessSpeedMph.coerceIn(0.0, 250.0),
                    "speedingDurationSeconds" to trip.speedingDurationSeconds.coerceIn(0L, 864_000L),
                    "mapStyle" to MapStyle.fromKey(trip.mapStyle).name,
                    "lineStyle" to RouteLineStyle.fromKey(trip.lineStyle).name,
                    "lineColorKey" to RouteLineColor.fromKey(trip.lineColorKey).name,
                    "trafficSummary" to trip.trafficSummary.trim().take(200),
                    "speedSamples" to boundedSamples,
                    "routePoints" to boundedRoute,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()

                // Replace the local-only row with the synced cloud row
                localTripDao.deleteTripById(entity.id)
                localTripDao.upsertTrip(
                    entity.copy(
                        id = docRef.id,
                        userId = uid,
                        syncedToCloud = true,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
                uploadedCount += 1
            }
            Result.success(uploadedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun renameTrip(
        userId: String?,
        cloudBackupEnabled: Boolean,
        tripId: String,
        newTitle: String
    ): Result<Unit> {
        val docPath = "users/$userId/trips/$tripId"
        return try {
            require(tripId.isNotBlank()) { "Trip ID must not be blank" }
            val safeTitle = sanitizePlainText(newTitle, 100)
            require(safeTitle.isNotEmpty()) { "Trip title cannot be blank" }

            localTripDao.renameTrip(tripId, safeTitle, System.currentTimeMillis())

            if (isCloudSessionReady(userId, cloudBackupEnabled) && !tripId.startsWith(LOCAL_ID_PREFIX)) {
                val uid = requireUserId(userId!!)
                db.collection("users")
                    .document(uid)
                    .collection("trips")
                    .document(tripId)
                    .update(
                        mapOf(
                            "title" to safeTitle,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteTrip(
        userId: String?,
        cloudBackupEnabled: Boolean,
        tripId: String
    ): Result<Unit> {
        val docPath = "users/$userId/trips/$tripId"
        return try {
            require(tripId.isNotBlank()) { "Trip ID must not be blank" }

            localTripDao.deleteTripById(tripId)

            if (isCloudSessionReady(userId, cloudBackupEnabled) && !tripId.startsWith(LOCAL_ID_PREFIX)) {
                val uid = requireUserId(userId!!)
                db.collection("users")
                    .document(uid)
                    .collection("trips")
                    .document(tripId)
                    .delete()
                    .await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun savePreferences(
        userId: String?,
        cloudBackupEnabled: Boolean,
        prefs: DriverPreferences
    ): Result<Unit> {
        localPrefsStore.saveDriverPreferences(prefs)
        if (!isCloudSessionReady(userId, cloudBackupEnabled)) {
            return Result.success(Unit)
        }

        val docPath = "users/$userId/preferences/settings"
        return try {
            val uid = requireUserId(userId!!)
            val docRef = db.collection("users")
                .document(uid)
                .collection("preferences")
                .document("settings")

            val safeMapStyle = MapStyle.fromKey(prefs.mapStyle).name
            val safeLineStyle = RouteLineStyle.fromKey(prefs.lineStyle).name
            val safeLineColor = RouteLineColor.fromKey(prefs.lineColorKey).name
            val safeWidth = prefs.lineWidthDp.coerceIn(2.0, 12.0)
            val safeLimit = prefs.defaultSpeedLimitMph.coerceIn(15L, 90L)

            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "mapStyle" to safeMapStyle,
                        "lineStyle" to safeLineStyle,
                        "lineColorKey" to safeLineColor,
                        "lineWidthDp" to safeWidth,
                        "useMetricUnits" to prefs.useMetricUnits,
                        "defaultSpeedLimitMph" to safeLimit,
                        "vibrationAlertEnabled" to prefs.vibrationAlertEnabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "mapStyle" to safeMapStyle,
                        "lineStyle" to safeLineStyle,
                        "lineColorKey" to safeLineColor,
                        "lineWidthDp" to safeWidth,
                        "useMetricUnits" to prefs.useMetricUnits,
                        "defaultSpeedLimitMph" to safeLimit,
                        "vibrationAlertEnabled" to prefs.vibrationAlertEnabled,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    // --- Real-Time Community Road Reports (Police, Accidents, Hazards, Jams, Speed Cams) ---

    fun observeActiveRoadReports(signedInUserId: String?): Flow<List<RoadReport>> {
        if (signedInUserId.isNullOrBlank() || auth.currentUser?.uid != signedInUserId) {
            return flowOf(emptyList())
        }
        val uid = signedInUserId
        val path = "road_reports"
        return flow {
            emitAll(
                db.collection("road_reports")
                    .whereEqualTo("active", true)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            RoadReport::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val exceptionToLog = firestoreError ?: (error as? Exception)
                        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                        }
                        emit(emptyList())
                    }
            )
        }
    }

    suspend fun createRoadReport(
        userId: String,
        type: RoadReportType,
        lat: Double,
        lng: Double,
        note: String
    ): Result<Unit> {
        var docPath = "road_reports"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("road_reports").document()
            docPath = docRef.path
            // Fuzz public coordinates to 3 decimal places (~110 m area) to protect exact private addresses
            val fuzzedLat = fuzzCoordinate(lat, -90.0, 90.0)
            val fuzzedLng = fuzzCoordinate(lng, -180.0, 180.0)
            val safeNote = sanitizePlainText(note, 140)
            val payload = mapOf(
                "reporterId" to uid,
                "reportType" to type.name,
                "lat" to fuzzedLat,
                "lng" to fuzzedLng,
                "note" to safeNote,
                "confirmations" to 1L,
                "active" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun confirmRoadReport(reportId: String): Result<Unit> {
        val docPath = "road_reports/$reportId"
        return try {
            val uid = auth.currentUser?.uid
                ?: throw IllegalStateException("User must be signed in before confirming a report.")
            check(uid.isNotBlank())
            require(reportId.isNotBlank())
            db.collection("road_reports")
                .document(reportId)
                .update(
                    mapOf(
                        "confirmations" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun resolveRoadReport(userId: String, reportId: String): Result<Unit> {
        val docPath = "road_reports/$reportId"
        return try {
            requireUserId(userId)
            require(reportId.isNotBlank())
            db.collection("road_reports")
                .document(reportId)
                .update(
                    mapOf(
                        "active" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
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
        const val LOCAL_ID_PREFIX = "local_"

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
