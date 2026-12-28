package com.binoycherian.purefuel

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
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import java.util.concurrent.Executors

internal enum class Page { HOME, MAP, ABOUT }

/** Keeps results and choices when Android recreates the screen. */
internal class PureFuelModel(application: Application) : AndroidViewModel(application) {
    private val store = VehicleStore(
        application.getSharedPreferences("purefuel", Context.MODE_PRIVATE),
        Garage().let { it.replaceCurrent(it.current.copy(name = application.getString(R.string.default_vehicle))) }
    )
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    var search by mutableStateOf(SearchState())
        private set
    var garage by mutableStateOf(store.load())
        private set
    var sortBy by mutableStateOf(SortBy.PRICE)
    var radiusKm by mutableIntStateOf(10)
    var page by mutableStateOf(Page.HOME)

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

    override fun onCleared() {
        controller.pause()
        worker.shutdown()
    }
}

class MainActivity : ComponentActivity() {
    private val model: PureFuelModel by viewModels()

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) requestSearch() else model.controller.permissionDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Night, surface = Panel, primary = Green,
                onBackground = Color(0xFFF2F7F4), onSurface = Color(0xFFF2F7F4)
            )) { App() }
        }
    }

    @Composable
    private fun App() {
        val search = model.search
        val vehicle = model.garage.current
        val here = search.here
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
                search.stations.none { distanceKm(here.lat, here.lon, it.lat, it.lon) < 100 }
        }
        // Null: closed. False: adding. True: editing the selected vehicle.
        var editing by rememberSaveable { mutableStateOf<Boolean?>(null) }
        var removing by rememberSaveable { mutableStateOf(false) }

        // Kept here so that the list is where you left it after the map or About.
        val listState = rememberLazyListState()

        BackHandler(enabled = model.page != Page.HOME) { model.page = Page.HOME }
        when (model.page) {
            Page.ABOUT -> AboutScreen(onBack = { model.page = Page.HOME })
            Page.MAP -> MapScreen(
                here = here, items = nearby, fuel = vehicle.fuel,
                onBack = { model.page = Page.HOME }, onDirections = { openMap(it) }
            )
            Page.HOME -> HomeScreen(
                vehicles = model.garage.vehicles,
                selected = model.garage.selected,
                nearby = nearby,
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
                listState = listState
            )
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
        if (!isChangingConfigurations) model.controller.pause()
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
