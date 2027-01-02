package com.binoycherian.purefuel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val PLACE_LIMIT = 30

/** The cheapest stations around a typed or saved place. Needs no location permission. */
@Composable
internal fun PlaceScreen(
    place: GeoPlace?, saved: SavedPlaces, vehicle: Vehicle, stations: List<Station>, radiusKm: Int,
    onRadius: (Int) -> Unit, onChoose: (GeoPlace) -> Unit, onChange: () -> Unit, onBack: () -> Unit,
    onDirections: (Station) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<GeoPlace>()) }
    var message by remember { mutableStateOf<Int?>(null) }
    BackHandler { if (place != null) onChange() else onBack() }
    // Waits for a pause in typing; a new letter cancels the search.
    LaunchedEffect(query) {
        found = emptyList()
        message = null
        if (query.trim().length < 3) return@LaunchedEffect
        delay(350)
        val result = withContext(Dispatchers.IO) { runCatching { searchPlaces(query) } }
        found = result.getOrDefault(emptyList())
        message = when {
            result.isFailure -> R.string.trip_network
            found.isEmpty() -> R.string.trip_no_place
            else -> null
        }
    }
    Surface(Modifier.fillMaxSize(), color = Night) {
        LazyColumn(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 10.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (place != null) onChange() else onBack() }) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
                    }
                    Text(stringResource(R.string.place_search_title), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (place == null) {
                item {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        label = { Text(stringResource(R.string.place_search_hint)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                message?.let { item { Text(stringResource(it), color = Amber, fontSize = 13.sp) } }
                if (query.trim().length < 3) {
                    saved.home?.let { item { PlaceChoice(stringResource(R.string.place_home), it.label) { onChoose(it) } } }
                    saved.work?.let { item { PlaceChoice(stringResource(R.string.place_work), it.label) { onChoose(it) } } }
                    if (saved.recent.isNotEmpty()) {
                        item { Text(stringResource(R.string.place_recent), color = Muted, fontSize = 12.sp) }
                        items(saved.recent) { PlaceChoice(it.label) { onChoose(it) } }
                    }
                } else items(found) { PlaceChoice(it.label) { onChoose(it) } }
                item { Text(stringResource(R.string.place_search_privacy), color = Muted, fontSize = 11.sp) }
            } else {
                item { PlaceChoice(place.label, "${vehicle.name} · ${vehicle.fuel}", onChange) }
                if (vehicle.electric) {
                    item { Text(stringResource(R.string.electric_home), color = Muted, fontSize = 13.sp) }
                } else if (stations.isEmpty()) {
                    item { Text(stringResource(R.string.trip_no_prices), color = Amber, fontSize = 13.sp) }
                } else {
                    item {
                        Chips(radiusChoices.map { stringResource(R.string.radius, it) }, radiusChoices.indexOf(radiusKm)) {
                            onRadius(radiusChoices[it])
                        }
                    }
                    // Distances are from the place, not from the phone.
                    val nearby = nearbyStations(stations, place.lat, place.lon, vehicle.fuel, radiusKm, SortBy.PRICE)
                    if (nearby.isEmpty()) {
                        item { Text(stringResource(R.string.none_in_radius, vehicle.fuel, radiusKm), color = Muted, fontSize = 13.sp) }
                    } else {
                        val lowest = lowestPriceIds(nearby)
                        items(nearby.distinctBy { it.station.id }.take(PLACE_LIMIT), key = { it.station.id }) {
                            StationCard(it, onDirections, lowest = it.station.id in lowest)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceChoice(title: String, detail: String = "", onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel).clickable(onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(title, fontSize = 14.sp)
        if (detail.isNotBlank()) Text(detail, color = Muted, fontSize = 11.sp)
    }
}
