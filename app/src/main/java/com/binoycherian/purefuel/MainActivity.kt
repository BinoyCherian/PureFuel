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
import java.io.File
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
                    onRefresh = {
                        requestLocation()
                        refreshFuelData()
                    },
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
        loadCacheAndRefresh()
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
        loading = true
        status = "Getting your location…"
        finder.find(granted(Manifest.permission.ACCESS_FINE_LOCATION)) { found ->
            loading = false
            if (found == null) {
                status = "Location is unavailable. Check that location services are enabled."
            } else {
                location = found
                status = if (stations.isEmpty()) "Location found. Loading fuel prices…" else "Showing nearby official prices."
            }
        }
    }

    private var feedLoading = false

    /** Load the saved JSON snapshot, then refresh it when missing or older than 24 hours. */
    private fun loadCacheAndRefresh() {
        val cacheFile = File(filesDir, "stations-cache.json")
        thread {
            val cached = runCatching {
                if (cacheFile.exists()) StationCache.decode(cacheFile.readText()) else null
            }.getOrElse {
                cacheFile.delete()
                null
            }
            runOnUiThread {
                if (cached != null) {
                    stations = cached.stations
                    status = "Saved prices · updated ${formatDate(cached.fetchedAtMillis)}"
                }
                if (cached == null || StationCache.isStale(cached.fetchedAtMillis, System.currentTimeMillis())) {
                    refreshFuelData()
                }
            }
        }
    }

    /** Fetch the official feed and atomically replace the on-device JSON cache. */
    private fun refreshFuelData() {
        if (feedLoading) return
        feedLoading = true
        if (stations.isEmpty()) status = "Downloading official fuel prices…"
        val cacheFile = File(filesDir, "stations-cache.json")
        thread {
            val result = runCatching {
                val freshStations = fetchStations()
                require(freshStations.isNotEmpty()) { "The official feed contained no valid stations" }
                val snapshot = StationCacheSnapshot(freshStations, System.currentTimeMillis())
                val temporary = File(filesDir, "stations-cache.json.tmp")
                temporary.writeText(StationCache.encode(snapshot), Charsets.UTF_8)
                Files.move(temporary.toPath(), cacheFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                snapshot
            }
            runOnUiThread {
                feedLoading = false
                result.onSuccess { snapshot ->
                    stations = snapshot.stations
                    status = "Official prices updated · ${snapshot.stations.size} stations · ${formatDate(snapshot.fetchedAtMillis)}"
                }.onFailure { error ->
                    status = if (stations.isNotEmpty()) {
                        "Update failed · showing saved prices"
                    } else {
                        "Could not load official prices: ${error.message ?: "network error"}. Try again."
                    }
                }
            }
        }
    }

    private fun formatDate(timestamp: Long): String =
        SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(timestamp))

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
