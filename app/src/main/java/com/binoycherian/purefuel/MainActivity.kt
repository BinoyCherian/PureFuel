package com.binoycherian.purefuel

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.util.Xml
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread
import kotlin.math.*

private val Night = Color(0xFF080C0A)
private val Panel = Color(0xFF121A16)
private val Green = Color(0xFF69E6A4)
private val Muted = Color(0xFF91A198)
private val fuelTypes = listOf("Gazole", "SP95-E10", "SP98", "SP95", "E85", "GPLc")
private val vehicleTypes = listOf("Car", "Motorcycle", "Van", "Truck", "Camper")

private data class FuelPrice(val fuel: String, val value: Double, val updated: String)
private data class Station(
    val id: String, val address: String, val city: String, val postcode: String,
    val lat: Double, val lon: Double, val prices: List<FuelPrice>, val outOfStock: Set<String>
)
private data class Vehicle(val name: String, val type: String, val fuel: String)

class MainActivity : ComponentActivity() {
    private var location by mutableStateOf<Location?>(null)
    private var stations by mutableStateOf<List<Station>>(emptyList())
    private var loading by mutableStateOf(false)
    private var status by mutableStateOf("Find nearby stations using official French government prices.")
    private var selectedVehicle by mutableIntStateOf(0)
    private var vehicles by mutableStateOf(listOf(Vehicle("My car", "Car", "Gazole")))
    private var showAddVehicle by mutableStateOf(false)

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true) findLocationAndStations()
        else status = "Allow location access to find nearby stations."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadVehicles()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Night, surface = Panel, primary = Green,
                onBackground = Color(0xFFF2F7F4), onSurface = Color(0xFFF2F7F4)
            )) {
                val vehicle = vehicles.getOrNull(selectedVehicle) ?: vehicles.first()
                val fuel = vehicle.fuel
                val nearby = remember(stations, location, fuel) {
                    val here = location
                    if (here == null) emptyList() else stations.mapNotNull { station ->
                        val price = station.prices.firstOrNull { it.fuel.equals(fuel, true) }
                        if (price == null || fuel in station.outOfStock) null
                        else station to distanceKm(here.latitude, here.longitude, station.lat, station.lon)
                    }.sortedBy { it.second }.take(30)
                }
                Surface(Modifier.fillMaxSize(), color = Night) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 22.dp)) {
                        Text("PURE", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("FUEL", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(24.dp))
                        Text("Cheaper fuel, nearby.", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text("Official prices across France.", color = Muted, fontSize = 14.sp)
                        Spacer(Modifier.height(22.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("YOUR VEHICLES", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { showAddVehicle = true }) { Text("+ Add vehicle", color = Green) }
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            vehicles.forEachIndexed { index, item ->
                                FilterChip(
                                    selected = index == selectedVehicle,
                                    onClick = { selectedVehicle = index; saveVehicles() },
                                    label = { Text(item.name) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Green,
                                        selectedLabelColor = Night,
                                        labelColor = Color.White
                                    )
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${vehicle.type} · ${vehicle.fuel}", color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Showing prices for the selected vehicle", color = Muted, fontSize = 11.sp)
                            }
                            if (vehicles.size > 1) TextButton(onClick = { removeSelectedVehicle() }) { Text("Remove", color = Muted) }
                        }
                        Spacer(Modifier.height(18.dp))
                        Button(
                            onClick = { requestLocation() },
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night)
                        ) {
                            Text(if (loading) "Finding stations…" else if (stations.isEmpty()) "Find nearby fuel" else "Refresh prices", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(status, color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(14.dp))
                        if (nearby.isNotEmpty()) {
                            Text("NEARBY ${vehicle.fuel.uppercase()} PRICES", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                items(nearby, key = { it.first.id }) { (station, km) ->
                                    val price = station.prices.first { it.fuel.equals(fuel, true) }
                                    Column(
                                        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(15.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(station.city.ifBlank { station.address }, color = Color.White, fontWeight = FontWeight.SemiBold)
                                                Text(listOf(station.address, station.postcode).filter { it.isNotBlank() }.joinToString(" · "), color = Muted, fontSize = 11.sp)
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(String.format(Locale.FRANCE, "%.3f €", price.value), color = Green, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                                Text(String.format(Locale.FRANCE, "%.1f km", km), color = Muted, fontSize = 11.sp)
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("Updated ${price.updated}", color = Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                            TextButton(onClick = { openMap(station) }) { Text("View on map", color = Green) }
                                        }
                                    }
                                }
                            }
                        } else if (stations.isNotEmpty() && !loading) {
                            Text("No stations with this fuel type were found in the downloaded data.", color = Muted, fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("No ads. No accounts. No tracking.", color = Muted, fontSize = 11.sp)
                        Text("Source: French government open data · prix-carburants.gouv.fr", color = Muted, fontSize = 10.sp)
                    }
                }
                if (showAddVehicle) AddVehicleDialog(
                    onDismiss = { showAddVehicle = false },
                    onAdd = { v ->
                        vehicles = vehicles + v
                        selectedVehicle = vehicles.lastIndex
                        saveVehicles()
                        showAddVehicle = false
                    }
                )
            }
        }
    }

    private fun requestLocation() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        else findLocationAndStations()
    }

    @Suppress("MissingPermission")
    private fun findLocationAndStations() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val provider = if (fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
        try {
            val last = manager.getLastKnownLocation(provider)
            if (last != null) location = last
            loading = true
            status = "Getting your location and downloading current station prices…"
            manager.requestSingleUpdate(provider, object : LocationListener {
                override fun onLocationChanged(loc: Location) {
                    location = loc
                    downloadStations()
                }
                @Deprecated("Deprecated by Android")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }, mainLooper)
            if (last != null) downloadStations()
        } catch (_: Exception) {
            loading = false
            status = "Location is unavailable. Check that location services are enabled."
        }
    }

    private fun downloadStations() {
        if (stations.isNotEmpty() && loading) {
            // A new explicit refresh still downloads the feed; the previous location remains usable.
        }
        thread {
            try {
                val connection = URL("https://donnees.roulez-eco.fr/opendata/instantane").openConnection() as HttpURLConnection
                connection.connectTimeout = 20000
                connection.readTimeout = 45000
                connection.setRequestProperty("User-Agent", "PureFuel-Android/0.1")
                connection.connect()
                if (connection.responseCode !in 200..299) error("Government data service returned HTTP ${connection.responseCode}")
                val parsed = ZipInputStream(connection.inputStream).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null && !entry.name.endsWith(".xml", true)) entry = zip.nextEntry
                    if (entry == null) error("No XML file was found in the official ZIP feed")
                    parseStations(zip)
                }
                connection.disconnect()
                runOnUiThread {
                    stations = parsed
                    loading = false
                    status = "${parsed.size} stations loaded · official instant feed"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    loading = false
                    status = "Could not load official prices: ${e.message ?: "network error"}. Try again."
                }
            }
        }
    }

    private fun parseStations(input: java.io.InputStream): List<Station> {
        val parser = Xml.newPullParser()
        parser.setInput(input, "UTF-8")
        val result = mutableListOf<Station>()
        var id = ""; var lat = 0.0; var lon = 0.0; var cp = ""; var address = ""; var city = ""
        val prices = mutableListOf<FuelPrice>()
        val ruptures = mutableSetOf<String>()
        var insideStation = false; var closed = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name.lowercase()) {
                    "pdv" -> {
                        insideStation = true
                        id = parser.getAttributeValue(null, "id") ?: ""
                        lat = (parser.getAttributeValue(null, "latitude")?.toDoubleOrNull() ?: 0.0) / 100000.0
                        lon = (parser.getAttributeValue(null, "longitude")?.toDoubleOrNull() ?: 0.0) / 100000.0
                        cp = parser.getAttributeValue(null, "cp") ?: ""
                        address = ""; city = ""; prices.clear(); ruptures.clear(); closed = false
                    }
                    "prix" -> if (insideStation) {
                        val fuel = parser.getAttributeValue(null, "nom") ?: ""
                        val value = parser.getAttributeValue(null, "valeur")?.replace(',', '.')?.toDoubleOrNull()
                        val updated = parser.getAttributeValue(null, "maj") ?: ""
                        if (fuel.isNotBlank() && value != null && value > 0) prices.add(FuelPrice(normalizeFuel(fuel), value, updated))
                    }
                    "fermeture" -> if (insideStation) closed = true
                    "rupture" -> if (insideStation) {
                        (parser.getAttributeValue(null, "fuel") ?: parser.getAttributeValue(null, "nom"))?.let { ruptures.add(normalizeFuel(it)) }
                    }
                    "adresse" -> if (insideStation) address = parser.nextText().trim()
                    "ville" -> if (insideStation) city = parser.nextText().trim()
                }
                XmlPullParser.END_TAG -> if (parser.name.equals("pdv", true)) {
                    if (!closed && id.isNotBlank() && lat != 0.0 && lon != 0.0) result.add(
                        Station(id, address, city, cp, lat, lon, prices.toList(), ruptures.toSet())
                    )
                    insideStation = false
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun normalizeFuel(raw: String): String = when (raw.trim().lowercase()) {
        "gazole", "gazole (b7)", "diesel" -> "Gazole"
        "sp95-e10", "e10" -> "SP95-E10"
        "sp98" -> "SP98"
        "sp95" -> "SP95"
        "e85" -> "E85"
        "gplc", "gpl" -> "GPLc"
        else -> raw.trim()
    }

    private fun openMap(station: Station) {
        val uri = Uri.parse("geo:${station.lat},${station.lon}?q=${station.lat},${station.lon}(${Uri.encode(station.city)})")
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    }

    private fun distanceKm(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val earth = 6371.0
        val dLat = Math.toRadians(bLat - aLat); val dLon = Math.toRadians(bLon - aLon)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2).pow(2)
        return earth * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    private fun loadVehicles() {
        val raw = getSharedPreferences("purefuel", MODE_PRIVATE).getString("vehicles", null) ?: return
        runCatching {
            val array = org.json.JSONArray(raw)
            val loaded = (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                Vehicle(o.getString("name"), o.getString("type"), o.getString("fuel"))
            }
            if (loaded.isNotEmpty()) vehicles = loaded
            selectedVehicle = getSharedPreferences("purefuel", MODE_PRIVATE).getInt("selected", 0).coerceIn(0, vehicles.lastIndex)
        }
    }

    private fun saveVehicles() {
        val array = org.json.JSONArray()
        vehicles.forEach { v -> array.put(org.json.JSONObject().put("name", v.name).put("type", v.type).put("fuel", v.fuel)) }
        getSharedPreferences("purefuel", MODE_PRIVATE).edit().putString("vehicles", array.toString()).putInt("selected", selectedVehicle).apply()
    }

    private fun removeSelectedVehicle() {
        if (vehicles.size <= 1) return
        vehicles = vehicles.filterIndexed { index, _ -> index != selectedVehicle }
        selectedVehicle = selectedVehicle.coerceAtMost(vehicles.lastIndex)
        saveVehicles()
    }
}

@Composable
private fun AddVehicleDialog(onDismiss: () -> Unit, onAdd: (Vehicle) -> Unit) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(vehicleTypes.first()) }
    var fuel by remember { mutableStateOf(fuelTypes.first()) }
    var typeExpanded by remember { mutableStateOf(false) }
    var fuelExpanded by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text("Add a vehicle", color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name (e.g. Family car)") }, singleLine = true)
                Box {
                    OutlinedButton(onClick = { typeExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text("Vehicle type: $type") }
                    DropdownMenu(expanded = typeExpanded, onDismissRequest = { typeExpanded = false }) {
                        vehicleTypes.forEach { item -> DropdownMenuItem(text = { Text(item) }, onClick = { type = item; typeExpanded = false }) }
                    }
                }
                Box {
                    OutlinedButton(onClick = { fuelExpanded = true }, modifier = Modifier.fillMaxWidth()) { Text("Fuel: $fuel") }
                    DropdownMenu(expanded = fuelExpanded, onDismissRequest = { fuelExpanded = false }) {
                        fuelTypes.forEach { item -> DropdownMenuItem(text = { Text(item) }, onClick = { fuel = item; fuelExpanded = false }) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (name.isBlank()) return@TextButton; onAdd(Vehicle(name.trim(), type, fuel)) }) { Text("Add", color = Green) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}
