package com.kudari.app.auto

import android.content.Intent
import android.util.Log
import androidx.car.app.CarContext
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.navigation.MapLink
import com.kudari.app.navigation.MapLinkParser
import com.kudari.app.navigation.MapLinkSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

internal const val CAR_ADD_STOP_UNSUPPORTED_MESSAGE = "Kudari can't add stops yet"
internal const val CAR_NAVIGATE_SEARCHING_MESSAGE = "Searching..."

internal data class CarNavigateRequest(
    val link: MapLink,
    val isAddStop: Boolean = false
)

/**
 * Parses [CarContext.ACTION_NAVIGATE] intents using the existing [MapLinkParser] and reads
 * Google's optional `intent=` parameter (`navigation`, `directions`, `add_a_stop`) without
 * logging the URI or address.
 */
internal object CarNavigateIntentParser {

    fun parse(intent: Intent?): CarNavigateRequest? {
        if (intent?.action != CarContext.ACTION_NAVIGATE) return null
        val rawUri = intent.dataString?.trim().orEmpty()
        if (rawUri.isEmpty()) return null
        val link = MapLinkParser.parse(rawUri) ?: return null
        val intentParam = extractIntentParam(rawUri)
        val isAddStop = intentParam.equals("add_a_stop", ignoreCase = true)
        return CarNavigateRequest(link = link, isAddStop = isAddStop)
    }

    /**
     * Reads only the `intent=` query parameter from a `geo:` or `google.navigation:` URI.
     * Avoids `Uri.getQueryParameter`, which throws on opaque `geo:` URIs.
     */
    internal fun extractIntentParam(rawUri: String): String? {
        val colon = rawUri.indexOf(':')
        if (colon <= 0) return null
        val scheme = rawUri.substring(0, colon).lowercase()
        val rest = rawUri.substring(colon + 1).removePrefix("//")
        val query = when (scheme) {
            "geo" -> {
                val qIdx = rest.indexOf('?')
                if (qIdx < 0) return null
                rest.substring(qIdx + 1)
            }
            "google.navigation" -> rest.removePrefix("?")
            else -> return null
        }
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val key = part.substring(0, eq).trim().lowercase()
            if (key == "intent") {
                return part.substring(eq + 1).trim().ifEmpty { null }
            }
        }
        return null
    }
}

/**
 * Handles incoming [CarContext.ACTION_NAVIGATE] requests from voice assistants and other car apps.
 * - Coordinates go straight to [onSelectDestination] (same path as picking a place on screen).
 * - Words search via [searchProvider] with `fullSearch = true`, never touching the phone search box,
 *   then apply [MapLinkSearch.pick] to the final results or open the car search list prefilled.
 * - `intent=add_a_stop` preserves an active route and shows [CAR_ADD_STOP_UNSUPPORTED_MESSAGE];
 *   with no active route it behaves like a normal destination.
 * - Requests arriving before the ViewModel is ready are queued (newest wins, executed at most once,
 *   and dropped when the session ends).
 * - Never logs the link, query, or address.
 */
internal class CarNavigateIntentHandler(
    private val scope: CoroutineScope,
    private val isPhoneReady: () -> Boolean,
    private val needsPhoneSetup: () -> Boolean,
    private val isStandaloneDriveActive: () -> Boolean,
    private val hasActiveRoute: () -> Boolean,
    private val searchProvider: (query: String, fullSearch: Boolean, nearLat: Double?, nearLng: Double?) -> Flow<List<DestinationSuggestion>>,
    private val isOnlineProvider: () -> Boolean,
    private val onSelectDestination: (DestinationSuggestion) -> Unit,
    private val onOpenSearchResults: (CarSearchUiState) -> Unit,
    private val onShowMessage: (String) -> Unit
) {
    private var pendingRequest: CarNavigateRequest? = null
    private var searchJob: Job? = null
    private var generation: Long = 0L

    /** Returns true if [intent] was a valid `ACTION_NAVIGATE` request; false if ignored quietly. */
    fun handleIntent(intent: Intent?): Boolean {
        val request = CarNavigateIntentParser.parse(intent) ?: return false
        generation++
        searchJob?.cancel()
        searchJob = null

        when {
            needsPhoneSetup() -> {
                pendingRequest = null
                onShowMessage(CAR_SETUP_REQUIRED_MESSAGE)
            }
            isStandaloneDriveActive() -> {
                pendingRequest = null
                onShowMessage(CAR_PHONE_REQUIRED_MESSAGE)
            }
            isPhoneReady() -> {
                pendingRequest = null
                execute(request, generation)
            }
            else -> {
                // ViewModel isn't ready yet: keep only the newest request and run it once ready.
                pendingRequest = request
            }
        }
        return true
    }

    /** Called when the phone/headless ViewModel attaches or bridge readiness changes. */
    fun onPhoneReadyChanged() {
        val request = pendingRequest ?: return
        when {
            needsPhoneSetup() -> {
                pendingRequest = null
                onShowMessage(CAR_SETUP_REQUIRED_MESSAGE)
            }
            isStandaloneDriveActive() -> {
                pendingRequest = null
                onShowMessage(CAR_PHONE_REQUIRED_MESSAGE)
            }
            isPhoneReady() -> {
                // Clear before executing so a single request can never run twice.
                pendingRequest = null
                generation++
                searchJob?.cancel()
                searchJob = null
                execute(request, generation)
            }
        }
    }

    /** Called when the driver picks a place manually on the car screen; cancels any older request. */
    fun onManualDestinationPicked() {
        pendingRequest = null
        generation++
        searchJob?.cancel()
        searchJob = null
    }

    /** Called when the Android Auto session closes; drops any queued request and cancels search. */
    fun onSessionDestroyed() {
        pendingRequest = null
        generation++
        searchJob?.cancel()
        searchJob = null
    }

    internal fun hasPendingRequestForTest(): Boolean = pendingRequest != null

    private fun execute(request: CarNavigateRequest, myGen: Long) {
        if (request.isAddStop && hasActiveRoute()) {
            onShowMessage(CAR_ADD_STOP_UNSUPPORTED_MESSAGE)
            return
        }
        when (val link = request.link) {
            is MapLink.Coordinates -> {
                val title = link.label ?: MapLinkSearch.spotLabel(link.lat, link.lng)
                onSelectDestination(
                    DestinationSuggestion(
                        displayName = title,
                        shortName = title,
                        lat = link.lat,
                        lng = link.lng
                    )
                )
            }
            is MapLink.Search -> {
                onShowMessage(CAR_NAVIGATE_SEARCHING_MESSAGE)
                searchJob = scope.launch {
                    var latest: List<DestinationSuggestion> = emptyList()
                    var failed = false
                    try {
                        searchProvider(link.query, true, link.nearLat, link.nearLng).collect { batch ->
                            if (myGen != generation) return@collect
                            latest = batch
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Never log the link, query, or address.
                        Log.w("CarNavigateIntent", "Car navigation search failed")
                        failed = true
                    }
                    if (myGen != generation) return@launch
                    if (isStandaloneDriveActive()) {
                        onShowMessage(CAR_PHONE_REQUIRED_MESSAGE)
                        return@launch
                    }
                    if (!isPhoneReady()) {
                        onShowMessage(
                            if (needsPhoneSetup()) CAR_SETUP_REQUIRED_MESSAGE else CAR_PHONE_REQUIRED_MESSAGE
                        )
                        return@launch
                    }
                    val picked = MapLinkSearch.pick(link.query, latest)
                    if (picked != null) {
                        onSelectDestination(picked)
                    } else {
                        val message = when {
                            latest.isNotEmpty() -> null
                            !isOnlineProvider() -> CAR_SEARCH_OFFLINE_MESSAGE
                            failed -> "Search failed. Try again."
                            else -> CAR_SEARCH_NOTHING_FOUND_MESSAGE
                        }
                        onOpenSearchResults(
                            CarSearchUiState(
                                query = link.query,
                                loading = false,
                                results = latest,
                                message = message
                            )
                        )
                    }
                }
            }
        }
    }
}
