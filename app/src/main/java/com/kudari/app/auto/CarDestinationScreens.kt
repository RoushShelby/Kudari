package com.kudari.app.auto

import android.util.Log
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.kudari.app.R
import com.kudari.app.data.GpsTelemetryManager
import com.kudari.app.data.SavedPlacesStore
import com.kudari.app.model.DestinationSuggestion
import com.kudari.app.model.GeoPointData
import com.kudari.app.model.QuickPlaces
import com.kudari.app.model.UnitFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

internal const val CAR_PHONE_REQUIRED_MESSAGE = "Open Kudari on your phone to pick a destination"
internal const val CAR_SETUP_REQUIRED_MESSAGE = "Open Kudari on your phone to finish setup"
internal const val CAR_NO_GPS_TITLE = "No GPS"
internal const val CAR_NO_GPS_MESSAGE = "Open Kudari on your phone to bring back directions"
internal const val CAR_SEARCH_OFFLINE_MESSAGE = "You're offline. Saved places still work."
internal const val CAR_SEARCH_NOTHING_FOUND_MESSAGE = "Nothing found"
internal const val CAR_SEARCH_DEBOUNCE_MS = 300L
internal const val CAR_MAX_SCREEN_STACK_DEPTH = 5

/** Helpers for Android Auto list limits and destination rows, safe at Car App API level 1+. */
internal object CarListConstraints {

    fun listLimit(carContext: CarContext): Int {
        val apiLevel = runCatching { carContext.carAppApiLevel }.getOrDefault(1)
        if (apiLevel < 2) return QuickPlaces.MAX
        val limit = runCatching {
            carContext.getCarService(ConstraintManager::class.java)
                .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
        }.getOrNull()
        return if (limit != null && limit > 0) limit else QuickPlaces.MAX
    }

    /** Picks Home, favorites and recents using [QuickPlaces.pick] while honoring any car list limit. */
    fun pickQuickPlaces(places: CarSavedPlaces, limit: Int): List<QuickPlaces.Item> {
        val safeLimit = limit.coerceAtLeast(1)
        // QuickPlaces.pick reserves up to 2 slots for recents; for tiny limits (< 3), pick at
        // default size first so Home isn't dropped, then cap to safeLimit.
        val pickMax = if (safeLimit < 3) QuickPlaces.MAX else safeLimit
        return QuickPlaces.pick(
            home = places.home,
            favorites = places.favorites,
            recents = places.recents,
            max = pickMax
        ).take(safeLimit)
    }

    fun placeDistanceMeters(place: DestinationSuggestion, currentLocation: GeoPointData?): Double? {
        val known = place.distanceMeters
        if (known != null && known.isFinite() && known >= 0.0) return known
        val loc = currentLocation ?: return null
        return GpsTelemetryManager.haversineMeters(loc.lat, loc.lng, place.lat, place.lng)
    }

    fun placeAddressLine(place: DestinationSuggestion, title: String): String? =
        place.displayName.trim().takeIf { it.isNotEmpty() && !it.equals(title.trim(), ignoreCase = true) }

    fun buildPlaceRow(
        place: DestinationSuggestion,
        title: String,
        currentLocation: GeoPointData?,
        useMetric: Boolean,
        kindLabel: String? = null,
        onClick: () -> Unit
    ): Row {
        val resolvedTitle = title.trim().ifEmpty { place.displayName.trim().ifEmpty { "Destination" } }
        val address = placeAddressLine(place, resolvedTitle)
        val distanceText = placeDistanceMeters(place, currentLocation)?.let {
            UnitFormatter.formatDistance(it, useMetric)
        }
        val secondLine = listOfNotNull(distanceText, kindLabel?.takeIf { it.isNotBlank() })
            .joinToString(" · ")
            .takeIf { it.isNotEmpty() }

        return Row.Builder()
            .setTitle(resolvedTitle)
            .apply {
                if (address != null) addText(address)
                if (secondLine != null) addText(secondLine)
            }
            .setOnClickListener { onClick() }
            .build()
    }
}

internal data class CarSearchUiState(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<DestinationSuggestion> = emptyList(),
    val message: String? = null,
    val phoneUnavailable: Boolean = false
)

/**
 * Isolated debounced search controller for Android Auto's [SearchTemplate].
 * Cancels the prior search whenever a new query starts or the screen closes, and tracks a
 * generation counter so an older search can never overwrite a newer one.
 */
internal class CarDestinationSearchController(
    private val scope: CoroutineScope,
    private val debounceMs: Long = CAR_SEARCH_DEBOUNCE_MS,
    private val searchProvider: (query: String, fullSearch: Boolean) -> Flow<List<DestinationSuggestion>>,
    private val isOnlineProvider: () -> Boolean,
    private val isPhoneAvailable: () -> Boolean,
    private val onStateChanged: (CarSearchUiState) -> Unit,
    initialState: CarSearchUiState = CarSearchUiState()
) {
    var state: CarSearchUiState = initialState
        private set

    private var searchJob: Job? = null
    private var generation: Long = 0L

    fun onQueryChanged(rawQuery: String) {
        startSearch(rawQuery, fullSearch = false, delayMs = debounceMs)
    }

    fun onQuerySubmitted(rawQuery: String) {
        startSearch(rawQuery, fullSearch = true, delayMs = 0L)
    }

    fun cancel() {
        generation++
        searchJob?.cancel()
        searchJob = null
    }

    private fun startSearch(rawQuery: String, fullSearch: Boolean, delayMs: Long) {
        generation++
        val myGen = generation
        searchJob?.cancel()
        searchJob = null

        if (!isPhoneAvailable()) {
            publish(
                CarSearchUiState(
                    query = rawQuery,
                    loading = false,
                    results = emptyList(),
                    message = CAR_PHONE_REQUIRED_MESSAGE,
                    phoneUnavailable = true
                )
            )
            return
        }

        val trimmed = rawQuery.trim()
        if (trimmed.length < 2) {
            publish(CarSearchUiState(query = rawQuery, loading = false, results = emptyList(), message = null))
            return
        }

        publish(CarSearchUiState(query = rawQuery, loading = true, results = emptyList(), message = null))

        searchJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (myGen != generation) return@launch
            if (!isPhoneAvailable()) {
                publish(
                    CarSearchUiState(
                        query = rawQuery,
                        loading = false,
                        results = emptyList(),
                        message = CAR_PHONE_REQUIRED_MESSAGE,
                        phoneUnavailable = true
                    )
                )
                return@launch
            }

            var latest: List<DestinationSuggestion> = emptyList()
            var failed = false
            try {
                searchProvider(trimmed, fullSearch).collect { batch ->
                    if (myGen != generation) return@collect
                    latest = batch
                    publish(
                        CarSearchUiState(
                            query = rawQuery,
                            loading = batch.isEmpty(),
                            results = batch,
                            message = null
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("CarSearchController", "Car place search failed: ${e.message}")
                failed = true
            }

            if (myGen != generation) return@launch
            val message = when {
                latest.isNotEmpty() -> null
                !isOnlineProvider() -> CAR_SEARCH_OFFLINE_MESSAGE
                failed -> "Search failed. Try again."
                else -> CAR_SEARCH_NOTHING_FOUND_MESSAGE
            }
            publish(
                CarSearchUiState(
                    query = rawQuery,
                    loading = false,
                    results = latest,
                    message = message
                )
            )
        }
    }

    private fun publish(next: CarSearchUiState) {
        state = next
        onStateChanged(next)
    }
}

/**
 * Quick-pick destination screen opened from the NavigationTemplate's Search button.
 * Shows Home, favorites and recent places via [QuickPlaces.pick], plus a Search button to open
 * [CarSearchScreen]. When the phone app isn't running, tells the driver cleanly instead of failing.
 */
internal class CarPlacesScreen(
    carContext: CarContext,
    private val onDestinationPicked: (DestinationSuggestion) -> Unit,
    private val onOpenSearch: () -> Unit
) : Screen(carContext) {

    override fun onGetTemplate(): Template = buildTemplate(
        context = carContext,
        phoneAvailable = DriveAutoBridge.phoneDrivesCar(),
        savedPlaces = DriveAutoBridge.getSavedPlaces(),
        snap = DriveAutoBridge.snapshot.value,
        listLimit = CarListConstraints.listLimit(carContext),
        onDestinationPicked = onDestinationPicked,
        onOpenSearch = onOpenSearch,
        unavailableMessage = if (com.kudari.app.tracking.CarStartSession.needsPhoneSetup(carContext)) {
            CAR_SETUP_REQUIRED_MESSAGE
        } else {
            CAR_PHONE_REQUIRED_MESSAGE
        }
    )

    internal companion object {
        fun buildTemplate(
            context: android.content.Context,
            phoneAvailable: Boolean,
            savedPlaces: CarSavedPlaces,
            snap: AutoTelemetrySnapshot,
            listLimit: Int,
            onDestinationPicked: (DestinationSuggestion) -> Unit,
            onOpenSearch: () -> Unit,
            unavailableMessage: String = CAR_PHONE_REQUIRED_MESSAGE
        ): Template {
            if (!phoneAvailable) {
                return MessageTemplate.Builder(unavailableMessage)
                    .setTitle("Destinations")
                    .setHeaderAction(Action.BACK)
                    .build()
            }

            val items = CarListConstraints.pickQuickPlaces(savedPlaces, listLimit)
            val listBuilder = ItemList.Builder()
                .setNoItemsMessage("No saved places yet. Tap Search to find a destination.")
            for (item in items) {
                val title = if (item.kind == QuickPlaces.Kind.HOME) {
                    SavedPlacesStore.HOME_LABEL
                } else {
                    item.place.title
                }
                val kindLabel = when (item.kind) {
                    QuickPlaces.Kind.HOME -> "Home"
                    QuickPlaces.Kind.FAVORITE -> "Favorite"
                    QuickPlaces.Kind.RECENT -> "Recent"
                }
                val targetPlace = if (item.kind == QuickPlaces.Kind.HOME) {
                    SavedPlacesStore.homeSuggestion(item.place)
                } else {
                    item.place
                }
                listBuilder.addItem(
                    CarListConstraints.buildPlaceRow(
                        place = targetPlace,
                        title = title,
                        currentLocation = snap.currentLocation,
                        useMetric = snap.useMetricUnits,
                        kindLabel = kindLabel,
                        onClick = { onDestinationPicked(targetPlace) }
                    )
                )
            }

            val searchAction = Action.Builder()
                .setTitle("Search")
                .setIcon(
                    CarIcon.Builder(
                        IconCompat.createWithResource(context, R.drawable.ic_auto_search)
                    ).build()
                )
                .setOnClickListener { onOpenSearch() }
                .build()

            val actionStrip = ActionStrip.Builder()
                .addAction(searchAction)
                .build()

            return ListTemplate.Builder()
                .setTitle("Destinations")
                .setHeaderAction(Action.BACK)
                .setActionStrip(actionStrip)
                .setSingleList(listBuilder.build())
                .build()
        }
    }
}

/**
 * Android Auto [SearchTemplate] screen for typing or dictating a destination.
 * Runs search through the phone ViewModel's [com.kudari.app.data.TrafficAndRoutingService]
 * in an isolated job without touching the phone's search box or voice search state.
 */
internal class CarSearchScreen(
    carContext: CarContext,
    private val onDestinationPicked: (DestinationSuggestion) -> Unit,
    initialState: CarSearchUiState = CarSearchUiState()
) : Screen(carContext), DefaultLifecycleObserver {

    // Decided once from the state the screen opened with so typing/results refreshes never
    // overwrite the driver's input or dismiss the keyboard mid-search.
    private val initialSearchText: String? = initialState.query.takeIf { it.isNotEmpty() }
    private val showKeyboardByDefault: Boolean = initialState.results.isEmpty() && initialState.message == null

    private val screenScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val controller = CarDestinationSearchController(
        scope = screenScope,
        debounceMs = CAR_SEARCH_DEBOUNCE_MS,
        searchProvider = { q, full -> DriveAutoBridge.searchDestinationsForCar(q, full) },
        isOnlineProvider = { DriveAutoBridge.isOnlineForCarSearch() },
        isPhoneAvailable = { DriveAutoBridge.phoneDrivesCar() },
        onStateChanged = {
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                runCatching { invalidate() }
            }
        },
        initialState = initialState
    )

    init {
        lifecycle.addObserver(this)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        controller.cancel()
        screenScope.cancel()
    }

    override fun onGetTemplate(): Template = buildTemplate(
        state = controller.state,
        phoneAvailable = DriveAutoBridge.phoneDrivesCar(),
        snap = DriveAutoBridge.snapshot.value,
        listLimit = CarListConstraints.listLimit(carContext),
        onQueryChanged = { controller.onQueryChanged(it) },
        onQuerySubmitted = { controller.onQuerySubmitted(it) },
        onDestinationPicked = { place ->
            controller.cancel()
            onDestinationPicked(place)
        },
        unavailableMessage = if (com.kudari.app.tracking.CarStartSession.needsPhoneSetup(carContext)) {
            CAR_SETUP_REQUIRED_MESSAGE
        } else {
            CAR_PHONE_REQUIRED_MESSAGE
        },
        initialSearchText = initialSearchText,
        showKeyboardByDefault = showKeyboardByDefault
    )

    internal companion object {
        fun buildTemplate(
            state: CarSearchUiState,
            phoneAvailable: Boolean,
            snap: AutoTelemetrySnapshot,
            listLimit: Int,
            onQueryChanged: (String) -> Unit,
            onQuerySubmitted: (String) -> Unit,
            onDestinationPicked: (DestinationSuggestion) -> Unit,
            unavailableMessage: String = CAR_PHONE_REQUIRED_MESSAGE,
            initialSearchText: String? = null,
            showKeyboardByDefault: Boolean = true
        ): Template {
            if (!phoneAvailable || state.phoneUnavailable) {
                return MessageTemplate.Builder(unavailableMessage)
                    .setTitle("Search")
                    .setHeaderAction(Action.BACK)
                    .build()
            }

            val callback = object : SearchTemplate.SearchCallback {
                override fun onSearchTextChanged(searchText: String) {
                    onQueryChanged(searchText)
                }

                override fun onSearchSubmitted(searchText: String) {
                    onQuerySubmitted(searchText)
                }
            }

            val builder = SearchTemplate.Builder(callback)
                .setHeaderAction(Action.BACK)
                .setSearchHint("Search destination")
                .setShowKeyboardByDefault(showKeyboardByDefault)
            if (!initialSearchText.isNullOrEmpty()) {
                builder.setInitialSearchText(initialSearchText)
            }

            if (state.loading && state.results.isEmpty()) {
                builder.setLoading(true)
            } else {
                val safeLimit = listLimit.coerceAtLeast(1)
                val listBuilder = ItemList.Builder()
                    .setNoItemsMessage(state.message ?: "Type a place or address")
                state.results.take(safeLimit).forEach { place ->
                    listBuilder.addItem(
                        CarListConstraints.buildPlaceRow(
                            place = place,
                            title = place.title,
                            currentLocation = snap.currentLocation,
                            useMetric = snap.useMetricUnits,
                            kindLabel = null,
                            onClick = { onDestinationPicked(place) }
                        )
                    )
                }
                builder.setItemList(listBuilder.build())
            }

            return builder.build()
        }
    }
}
