package com.binoycherian.purefuel

import android.content.res.Configuration
import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import java.util.concurrent.Executors

internal enum class Page { HOME, MAP, ABOUT, TRIP, PLACE }

// The default 24 sp line height spreads out the small text on the cards.
private val compactTypography = Typography().let {
    it.copy(bodyLarge = it.bodyLarge.copy(lineHeight = TextUnit.Unspecified, letterSpacing = 0.sp))
}

/** Keeps results and choices when Android recreates the screen. */
internal class PureFuelModel(application: Application) : AndroidViewModel(application) {
    private val store = VehicleStore(
        application.getSharedPreferences("purefuel", Context.MODE_PRIVATE),
        Garage().let { it.replaceCurrent(it.current.copy(name = AppLanguage.wrap(application).getString(R.string.default_vehicle))) }
    )
    private val worker = Executors.newSingleThreadExecutor()
    // Separate, so that a slow name lookup never delays prices.
    private val identityWorker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val preferences = application.getSharedPreferences("purefuel", Context.MODE_PRIVATE)
    private var identityLookupInFlight = false
    private val tripWorker = Executors.newSingleThreadExecutor()
    private val placeStore = PlaceStore(preferences)
    val trip = TripModel(tripWorker, { handler.post(it) }, saved = placeStore.load(), keep = placeStore::save)

    var search by mutableStateOf(SearchState())
        private set
    var garage by mutableStateOf(store.load())
        private set
    private val sortState = mutableStateOf(
        SortBy.entries.getOrElse(preferences.getInt("sort", 0)) { SortBy.PRICE }
    )
    var sortBy: SortBy
        get() = sortState.value
        set(value) { sortState.value = value; preferences.edit().putInt("sort", value.ordinal).apply() }
    private val radiusState = mutableIntStateOf(preferences.getInt("radius", 10))
    var radiusKm: Int
        get() = radiusState.intValue
        set(value) { radiusState.intValue = value; preferences.edit().putInt("radius", value).apply() }
    var page by mutableStateOf(Page.HOME)
    /** The place whose stations are shown; null while one is being typed. */
    var searchedPlace by mutableStateOf<GeoPlace?>(null)

    val controller = SearchController(
        LocationFinder(application.getSystemService(Context.LOCATION_SERVICE) as LocationManager),
        ::fetchStations, FileSnapshotStore(application.filesDir), worker, { handler.post(it) }
    ) { search = it }

    init {
        controller.start()
    }

    fun change(next: Garage) {
        garage = next
        store.save(next)
    }

    fun enrichIdentities(fix: Fix?, stations: List<Station>) {
        if (fix == null || stations.isEmpty()) return
        val lat = kotlin.math.round(fix.lat * 100.0) / 100.0
        val lon = kotlin.math.round(fix.lon * 100.0) / 100.0
        val key = "${lat},${lon}"
        val now = System.currentTimeMillis()
        if (identityLookupInFlight) return
        val previous = preferences.getString("identity_lookup_key_v2", null)
            ?.split(",")?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 }
        val named = stations.any { StationIdentity.displayName(it) != null }
        if (previous != null && !StationIdentity.needsLookup(
                previous[0], previous[1], preferences.getLong("identity_lookup_at_v2", 0L), lat, lon, now, named
            )) return
        identityLookupInFlight = true
        identityWorker.execute {
            // Wider than the largest search radius, so that moving a little needs no new lookup.
            val result = runCatching { StationIdentity.enrich(stations, lat, lon, 60) }
            handler.post {
                identityLookupInFlight = false
                // After onCleared, nothing can be saved.
                if (worker.isShutdown) return@post
                result.onSuccess { enriched ->
                    preferences.edit().putString("identity_lookup_key_v2", key).putLong("identity_lookup_at_v2", now).apply()
                    if (enriched != stations) controller.identify(enriched)
                }
            }
        }
    }

    override fun onCleared() {
        controller.close()
        worker.shutdown()
        identityWorker.shutdown()
        tripWorker.shutdown()
    }
}

class MainActivity : ComponentActivity() {
    private val model: PureFuelModel by viewModels()

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) requestSearch() else model.controller.permissionDenied()
    }

    override fun attachBaseContext(base: Context) {
        Appearance.load(base)
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Before Android 13, a rotation puts dates and numbers back to the phone's language.
        AppLanguage.wrap(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Appearance.applyTo(this)
        setContent {
            MaterialTheme(colorScheme = (if (Appearance.dark) darkColorScheme() else lightColorScheme()).copy(
                background = Night, surface = Panel, primary = Accent,
                onBackground = Ink, onSurface = Ink
            ), typography = compactTypography) { TermsGate { App() } }
        }
    }

    @Composable
    private fun App() {
        val search = model.search
        val vehicle = model.garage.current
        val here = search.here
        LaunchedEffect(here, search.stations, search.fetchedAtMillis) {
            model.enrichIdentities(here, search.stations)
        }
        // "Best value" needs both figures, so another vehicle may not offer it.
        val canCompareCost = vehicle.consumption != null && vehicle.fillLitres != null
        val sortBy = if (model.sortBy == SortBy.COST && !canCompareCost) SortBy.PRICE else model.sortBy
        val nearby = remember(search.stations, here, vehicle, model.radiusKm, sortBy) {
            if (here == null) emptyList()
            else nearbyStations(search.stations, here.lat, here.lon, vehicle.fuel, model.radiusKm, sortBy,
                vehicle.consumption, vehicle.fillLitres)
        }
        val outsideFrance = remember(search.stations, here) {
            here != null && search.stations.isNotEmpty() &&
                search.stations.none {
                    !tooFarNorthOrSouth(here.lat, it.lat, 100) && distanceKm(here.lat, here.lon, it.lat, it.lon) < 100
                }
        }
        // Null: closed. False: adding. True: editing the selected vehicle.
        var editing by rememberSaveable { mutableStateOf<Boolean?>(null) }
        var removing by rememberSaveable { mutableStateOf(false) }

        // Kept here so that the list is where you left it after the map or About.
        val listState = rememberLazyListState()

        BackHandler(enabled = model.page != Page.HOME) { model.page = Page.HOME }
        val mapHost = rememberMapHost()
        CompositionLocalProvider(LocalMapHost provides mapHost) {
            when (model.page) {
                Page.ABOUT -> AboutScreen(onBack = { model.page = Page.HOME })
                Page.TRIP -> TripScreen(
                    trip = model.trip, vehicle = vehicle, stations = search.stations, here = here,
                    locating = search.loading, problem = search.problem, status = statusText(search.status),
                    onFixProblem = { openSettings(search.problem) }, onBack = { model.page = Page.HOME }, onLocate = { requestSearch() },
                    onEditVehicle = { editing = true }, onDirections = { openMap(it) }
                )
                Page.PLACE -> PlaceScreen(
                    place = model.searchedPlace, saved = model.trip.places, vehicle = vehicle,
                    stations = search.stations, radiusKm = model.radiusKm,
                    onRadius = { model.radiusKm = it },
                    onChoose = { model.trip.remember(it); model.searchedPlace = it },
                    onChange = { model.searchedPlace = null },
                    onBack = { model.page = Page.HOME }, onDirections = { openMap(it) }
                )
                Page.MAP -> MapScreen(
                    here = here, items = nearby, fuel = vehicle.fuel,
                    onBack = { model.page = Page.HOME }, onDirections = { openMap(it) },
                    stations = search.stations, radiusKm = model.radiusKm
                )
                Page.HOME -> HomeScreen(
                    vehicles = model.garage.vehicles,
                    selected = model.garage.selected,
                    nearby = nearby,
                    here = here,
                    hasStations = here != null && search.stations.isNotEmpty(),
                    outsideFrance = outsideFrance,
                    loading = search.loading,
                    updating = search.updating,
                    status = statusText(search.status),
                    problem = search.problem,
                    sortBy = sortBy,
                    radiusKm = model.radiusKm,
                    onSelect = { model.change(model.garage.select(it)) },
                    onAddVehicle = { editing = false },
                    onEditVehicle = { editing = true },
                    onRemoveVehicle = { removing = true },
                    onSort = { model.sortBy = it },
                    onRadius = { model.radiusKm = it },
                    onRefresh = { requestSearch() },
                    onFixProblem = { openSettings(search.problem) },
                    onShowMap = { model.page = Page.MAP },
                    onOpenMap = { openMap(it) },
                    onOpenAbout = { model.page = Page.ABOUT },
                    listState = listState,
                    onPlanTrip = { model.page = Page.TRIP },
                    onSearchPlace = { model.searchedPlace = null; model.page = Page.PLACE }
                )
            }
        }
        editing?.let { edit ->
            VehicleDialog(
                initial = vehicle.takeIf { edit },
                onDismiss = { editing = null },
                onSave = {
                    model.change(if (edit) model.garage.replaceCurrent(it) else model.garage.add(it))
                    editing = null
                }
            )
        }
        if (removing) ConfirmRemove(
            name = vehicle.name,
            onConfirm = { model.change(model.garage.removeCurrent()); removing = false },
            onCancel = { removing = false }
        )
    }

    override fun onStop() {
        // Location is never read while the app is out of sight.
        // Before acceptance the model is not created, so that nothing is downloaded.
        if (!isChangingConfigurations && Terms.accepted(this)) model.controller.pause()
        super.onStop()
    }

    private fun granted(permission: String) =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun requestSearch() {
        val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (fine || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) model.controller.search(fine)
        else permissions.launch(arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ))
    }

    private fun openSettings(problem: Problem) {
        val intent = if (problem == Problem.PERMISSION_DENIED) {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        } else Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        runCatching { startActivity(intent) }
    }

    private fun openMap(station: Station) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mapUri(station)))) }
            .onFailure { Toast.makeText(this, R.string.no_map_app, Toast.LENGTH_LONG).show() }
    }
}
