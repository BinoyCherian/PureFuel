package com.binoycherian.purefuel

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

private const val FEED_URL = "https://donnees.roulez-eco.fr/opendata/instantane"

class MainActivity : ComponentActivity() {
    private lateinit var finder: LocationFinder
    private var location by mutableStateOf<Location?>(null)
    private var stations by mutableStateOf<List<Station>>(emptyList())
    private var loading by mutableStateOf(false)
    private var status by mutableStateOf("Official prices across France.")
    private var selectedVehicle by mutableIntStateOf(0)
    private var vehicles by mutableStateOf(listOf(Vehicle("My car", "Car", "Gazole")))
    private var sortBy by mutableStateOf(SortBy.PRICE)
    private var radiusKm by mutableIntStateOf(10)
    private var showAddVehicle by mutableStateOf(false)
    private var showAbout by mutableStateOf(false)

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) refresh()
        else status = "Allow location access to find nearby stations."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finder = LocationFinder(getSystemService(LOCATION_SERVICE) as LocationManager)
        loadVehicles()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Night, surface = Panel, primary = Green,
                onBackground = Color(0xFFF2F7F4), onSurface = Color(0xFFF2F7F4)
            )) {
                BackHandler(enabled = showAbout) { showAbout = false }
                val vehicle = vehicles.getOrNull(selectedVehicle) ?: vehicles.first()
                val here = location
                val nearby = remember(stations, here, vehicle.fuel, radiusKm, sortBy) {
                    if (here == null) emptyList()
                    else nearbyStations(stations, here.latitude, here.longitude, vehicle.fuel, radiusKm, sortBy)
                }
                if (showAbout) AboutScreen(onBack = { showAbout = false })
                else HomeScreen(
                    vehicles = vehicles,
                    selected = selectedVehicle,
                    nearby = nearby,
                    hasStations = stations.isNotEmpty(),
                    loading = loading,
                    status = status,
                    sortBy = sortBy,
                    radiusKm = radiusKm,
                    onSelect = { selectedVehicle = it; saveVehicles() },
                    onAddVehicle = { showAddVehicle = true },
                    onRemoveVehicle = { removeSelectedVehicle() },
                    onSort = { sortBy = it },
                    onRadius = { radiusKm = it },
                    onRefresh = { requestLocation() },
                    onOpenMap = { openMap(it) },
                    onOpenAbout = { showAbout = true }
                )
                if (showAddVehicle) AddVehicleDialog(
                    onDismiss = { showAddVehicle = false },
                    onAdd = {
                        vehicles = vehicles + it
                        selectedVehicle = vehicles.lastIndex
                        saveVehicles()
                        showAddVehicle = false
                    }
                )
            }
        }
    }

    override fun onStop() {
        // Location is never read while the app is out of sight.
        if (finder.searching) {
            finder.cancel()
            loading = false
            status = "Search paused. Tap to try again."
        }
        super.onStop()
    }

    private fun granted(permission: String) =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun requestLocation() {
        if (granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            refresh()
        } else permissions.launch(arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ))
    }

    private var request = 0

    private fun refresh() {
        val current = ++request
        loading = true
        status = "Getting your location…"
        finder.find(granted(Manifest.permission.ACCESS_FINE_LOCATION)) { found ->
            if (found == null) {
                loading = false
                status = "Location is unavailable. Check that location services are enabled."
            } else {
                location = found
                downloadStations(current)
            }
        }
    }

    private fun downloadStations(current: Int) {
        status = "Downloading current station prices…"
        thread {
            val result = runCatching { fetchStations() }
            runOnUiThread {
                // A newer search replaces this one.
                if (current != request) return@runOnUiThread
                loading = false
                result.onSuccess {
                    stations = it
                    status = "${it.size} stations loaded · official instant feed"
                }.onFailure {
                    status = "Could not load official prices: ${it.message ?: "network error"}. Try again."
                }
            }
        }
    }

    private fun fetchStations(): List<Station> {
        val connection = URL(FEED_URL).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20000
            connection.readTimeout = 45000
            connection.setRequestProperty("User-Agent", "PureFuel-Android/0.1")
            if (connection.responseCode !in 200..299) error("Government data service returned HTTP ${connection.responseCode}")
            val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("Europe/Paris") }
                .format(Date())
            return ZipInputStream(connection.inputStream).use { zip ->
                var entry = zip.nextEntry
                while (entry != null && !entry.name.endsWith(".xml", true)) entry = zip.nextEntry
                if (entry == null) error("No XML file was found in the official ZIP feed")
                parseStations(zip, now)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun openMap(station: Station) {
        val point = "${station.lat},${station.lon}"
        val uri = Uri.parse("geo:$point?q=$point(${Uri.encode(station.city)})")
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { Toast.makeText(this, "No map app is installed", Toast.LENGTH_LONG).show() }
    }

    private fun loadVehicles() {
        val preferences = getSharedPreferences("purefuel", MODE_PRIVATE)
        val raw = preferences.getString("vehicles", null) ?: return
        runCatching {
            val array = JSONArray(raw)
            val loaded = (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                Vehicle(o.getString("name"), o.getString("type"), o.getString("fuel"))
            }
            if (loaded.isNotEmpty()) vehicles = loaded
            selectedVehicle = preferences.getInt("selected", 0).coerceIn(0, vehicles.lastIndex)
        }
    }

    private fun saveVehicles() {
        val array = JSONArray()
        vehicles.forEach { array.put(JSONObject().put("name", it.name).put("type", it.type).put("fuel", it.fuel)) }
        getSharedPreferences("purefuel", MODE_PRIVATE).edit()
            .putString("vehicles", array.toString()).putInt("selected", selectedVehicle).apply()
    }

    private fun removeSelectedVehicle() {
        if (vehicles.size <= 1) return
        vehicles = vehicles.filterIndexed { index, _ -> index != selectedVehicle }
        selectedVehicle = selectedVehicle.coerceAtMost(vehicles.lastIndex)
        saveVehicles()
    }
}
