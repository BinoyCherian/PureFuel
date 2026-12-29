package com.binoycherian.purefuel

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private val levels = listOf(0.1f to R.string.trip_level_low, 0.25f to R.string.trip_level_quarter,
    0.5f to R.string.trip_level_half, 0.75f to R.string.trip_level_three_quarters, 1f to R.string.trip_level_full)

@Composable
internal fun TripScreen(
    trip: TripModel, vehicle: Vehicle, stations: List<Station>, here: Fix?, locating: Boolean,
    onBack: () -> Unit, onLocate: () -> Unit, onEditVehicle: () -> Unit, onDirections: (Station) -> Unit
) {
    val state = trip.state
    Surface(Modifier.fillMaxSize(), color = Night) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.offset(x = (-12).dp)) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
                }
                Text(stringResource(R.string.trip_title), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            val route = state.route
            if (route == null) TripForm(trip, vehicle, here, locating, onLocate, onEditVehicle)
            else if (vehicle.electric) ElectricResult(trip, route, vehicle, onDirections)
            else TripResult(trip, route, vehicle, stations, onDirections)
        }
    }
}

@Composable
private fun TripForm(
    trip: TripModel, vehicle: Vehicle, here: Fix?, locating: Boolean, onLocate: () -> Unit, onEditVehicle: () -> Unit
) {
    val state = trip.state
    // Planning from the user's position waits for a new one: the last may be hours old.
    var waiting by remember { mutableStateOf(false) }
    var before by remember { mutableStateOf<Fix?>(null) }
    var noFix by remember { mutableStateOf(false) }
    LaunchedEffect(waiting, locating) {
        if (!waiting || locating) return@LaunchedEffect
        waiting = false
        // A failed search leaves the old position in place.
        if (here !== before) trip.plan(here) else noFix = true
    }
    PlaceField(trip, TripEnd.FROM, state.from, stringResource(R.string.trip_from))
    if (state.from.isBlank()) {
        if (here != null) Text(stringResource(R.string.trip_from_here), color = Muted, fontSize = 12.sp)
        else OutlinedButton(onClick = onLocate) { Text(stringResource(R.string.trip_use_location)) }
    }
    PlaceField(trip, TripEnd.TO, state.to, stringResource(R.string.trip_to))

    Text(stringResource(if (vehicle.electric) R.string.trip_battery_level else R.string.trip_fuel_level), color = Muted, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        levels.forEach { (share, label) ->
            FilterChip(
                selected = state.startShare == share, onClick = { trip.startWith(share) },
                label = { Text(stringResource(label)) }, border = null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Panel, selectedContainerColor = Accent, selectedLabelColor = Night
                )
            )
        }
    }

    if (!vehicle.electric) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false to R.string.trip_any_station, true to R.string.trip_motorway_only).forEach { (only, label) ->
                FilterChip(
                    selected = state.motorwayOnly == only, onClick = { trip.onlyMotorway(only) },
                    label = { Text(stringResource(label)) }, border = null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Panel, selectedContainerColor = Accent, selectedLabelColor = Night
                    )
                )
            }
        }
    }

    val ready = vehicle.consumption != null && vehicle.tankLitres != null
    if (!ready) {
        Text(stringResource(needsFigures(vehicle), vehicle.name), color = Amber, fontSize = 13.sp)
        OutlinedButton(onClick = onEditVehicle) { Text(stringResource(R.string.edit_vehicle_title)) }
    }
    Problems(state)
    if (waiting) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
    if (noFix && state.from.isBlank()) Text(stringResource(R.string.trip_no_fix), color = Amber, fontSize = 13.sp)
    val hasStart = state.fromPlace != null || (state.from.isBlank() && here != null)
    Button(
        onClick = {
            noFix = false
            if (state.fromPlace != null) trip.plan(here)
            else {
                before = here
                waiting = true
                onLocate()
            }
        },
        enabled = ready && hasStart && state.toPlace != null && !state.busy && !waiting,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Night)
    ) { Text(stringResource(R.string.trip_plan), fontWeight = FontWeight.Bold) }
    Text(stringResource(if (vehicle.electric) R.string.trip_privacy_ev else R.string.trip_privacy), color = Muted, fontSize = 10.sp)
}

private const val SUGGEST_DELAY_MS = 350L

@Composable
private fun PlaceField(trip: TripModel, end: TripEnd, text: String, label: String) {
    val state = trip.state
    var focused by remember { mutableStateOf(false) }
    // Waits for a pause in typing; a new letter cancels the wait.
    LaunchedEffect(text, focused) {
        if (!focused) return@LaunchedEffect
        delay(SUGGEST_DELAY_MS)
        trip.suggest(end)
    }
    OutlinedTextField(
        value = text, onValueChange = { trip.type(end, it) }, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { trip.find(end) }),
        trailingIcon = {
            TextButton(onClick = { trip.find(end) }, enabled = text.trim().length >= 3 && !state.busy) {
                Text(stringResource(R.string.trip_search))
            }
        }
    )
    if (state.choosing == end) state.choices.forEach { place ->
        TextButton(onClick = { trip.choose(place) }, modifier = Modifier.fillMaxWidth()) {
            Text(place.label, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Problems(state: TripState) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
    val message = when (state.problem) {
        TripProblem.NONE -> return
        TripProblem.NO_PLACE -> R.string.trip_no_place
        TripProblem.NO_ROUTE -> R.string.trip_no_route
        TripProblem.NETWORK -> R.string.trip_network
    }
    Text(stringResource(message), color = Amber, fontSize = 13.sp)
}

@Composable
private fun TripResult(
    trip: TripModel, route: Route, vehicle: Vehicle, stations: List<Station>, onDirections: (Station) -> Unit
) {
    val tank = vehicle.tankLitres
    val consumption = vehicle.consumption
    val share = trip.state.startShare.toDouble()
    val motorwayOnly = trip.state.motorwayOnly
    val nearby = remember(route, stations, vehicle.fuel, motorwayOnly) {
        stationsAlongRoute(stations, vehicle.fuel, route).filter { !motorwayOnly || it.station.motorway }
    }
    val detours = trip.detours
    val plan = remember(route, nearby, vehicle, share, detours) {
        if (tank == null || consumption == null) null
        else planFuelStops(
            nearby.filter { (detours[it.station.id] ?: 0.0) <= MAX_DETOUR_KM },
            route.km, tank, consumption, share, franceNow()
        )
    }
    val stops = plan?.stops.orEmpty()
    LaunchedEffect(route, stops) {
        trip.measure(route, stops.map {
            StopCheck(it.at.station.id, it.at.alongKm, RoutePoint(it.at.station.pinLat, it.at.station.pinLon))
        })
    }
    LaunchedEffect(stops) { trip.name(stops.map { it.at.station }) }
    val shown = stops.map { it to (trip.named[it.at.station.id] ?: it.at.station) }
    val items = remember(shown) {
        shown.map { (stop, station) -> NearbyStation(station, stop.at.price, stop.at.alongKm) }
    }
    RouteSummary(trip, route, items)

    when {
        plan == null -> Text(stringResource(needsFigures(vehicle), vehicle.name), color = Amber, fontSize = 13.sp)
        stations.isEmpty() -> Text(stringResource(R.string.trip_no_prices), color = Amber, fontSize = 13.sp)
        else -> {
            if (stops.isEmpty() && plan.gapAfterKm == null) Text(stringResource(R.string.trip_no_stop), fontSize = 15.sp)
            else if (stops.isNotEmpty()) Text(
                stringResource(R.string.trip_total, String.format(Locale.FRANCE, "%.2f €", stops.sumOf { it.cost })),
                fontSize = 13.sp
            )
            shown.forEachIndexed { index, (stop, station) ->
                Text(
                    stringResource(R.string.trip_stop, index + 1, stop.at.alongKm.roundToInt(),
                        String.format(Locale.FRANCE, "%.1f", stop.at.offKm), stop.amount.roundToInt()),
                    color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                )
                DetourNote(trip, station.id, station.motorway)
                StationCard(NearbyStation(station, stop.at.price, stop.at.alongKm), onDirections)
            }
            plan.gapAfterKm?.let {
                Text(if (stops.isEmpty()) stringResource(R.string.trip_gap, vehicle.fuel, it.roundToInt())
                    else stringResource(R.string.trip_gap_later, vehicle.fuel, it.roundToInt()), color = Amber, fontSize = 13.sp)
            }
        }
    }
}

private fun chargerId(charger: Charger) = "${charger.lat},${charger.lon}"

/** How far the stop really is by road. */
@Composable
private fun DetourNote(trip: TripModel, id: String, motorway: Boolean) {
    val extra = trip.detours[id]
    val detour = when {
        extra != null -> stringResource(R.string.trip_detour, String.format(Locale.FRANCE, "%.1f", extra))
        id in trip.unmeasured -> stringResource(R.string.trip_detour_unknown)
        else -> stringResource(R.string.trip_detour_checking)
    }
    Text(
        if (motorway) "${stringResource(R.string.trip_motorway)} · $detour" else detour,
        color = if (id in trip.unmeasured) Amber else Muted, fontSize = 11.sp
    )
}

private fun needsFigures(vehicle: Vehicle) =
    if (vehicle.electric) R.string.trip_needs_figures_ev else R.string.trip_needs_figures

/** The map, the trip's length and the way back to the form. */
@Composable
private fun RouteSummary(trip: TripModel, route: Route, items: List<NearbyStation>) {
    val start = route.points.first()
    Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(20.dp)).background(Panel)) {
        StationMap(Fix(start.lat, start.lon), items, Modifier.fillMaxSize(), route.points) {}
    }
    Attribution()
    Text(trip.state.to, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    val minutes = route.minutes.roundToInt()
    Text(
        stringResource(R.string.trip_summary, route.km.roundToInt(), minutes / 60, minutes % 60),
        color = Muted, fontSize = 13.sp
    )
    OutlinedButton(onClick = { trip.change() }) { Text(stringResource(R.string.trip_change)) }
}

@Composable
private fun ElectricResult(trip: TripModel, route: Route, vehicle: Vehicle, onDirections: (Station) -> Unit) {
    LaunchedEffect(route) { trip.loadChargers(route) }
    val chargers = trip.chargers
    val battery = vehicle.tankLitres
    val consumption = vehicle.consumption
    val share = trip.state.startShare.toDouble()
    val detours = trip.detours
    val nearby = remember(route, chargers, vehicle.plug) {
        chargers?.let { chargersAlongRoute(it, vehicle.plug ?: PLUG_CCS, route) }
    }
    val plan = remember(route, nearby, vehicle, share, detours) {
        if (nearby == null || battery == null || consumption == null) null
        else planStops(
            nearby.filter { (detours[chargerId(it.charger)] ?: 0.0) <= MAX_DETOUR_KM },
            route.km, battery, consumption, share, fastestFirst(vehicle.chargeKw), 0.8
        )
    }
    val stops = plan?.stops.orEmpty()
    LaunchedEffect(route, stops) {
        trip.measure(route, stops.map {
            val charger = it.at.charger
            StopCheck(chargerId(charger), it.at.alongKm, RoutePoint(charger.lat, charger.lon))
        })
    }
    val fallback = stringResource(R.string.charger_fallback)
    val items = remember(stops) {
        stops.mapIndexed { index, stop ->
            val charger = stop.at.charger
            val place = Station(
                "ev$index", charger.address, "", "", charger.lat, charger.lon, emptyList(), emptySet(),
                osmName = charger.name.ifBlank { fallback }
            )
            NearbyStation(place, FuelPrice(ELECTRIC, 0.0, ""), stop.at.alongKm, label = "${charger.kw.roundToInt()} kW")
        }
    }

    RouteSummary(trip, route, items)

    if (battery == null || consumption == null) {
        Text(stringResource(needsFigures(vehicle), vehicle.name), color = Amber, fontSize = 13.sp)
    } else if (trip.chargersFailed) {
        Text(stringResource(R.string.charger_network), color = Amber, fontSize = 13.sp)
        OutlinedButton(onClick = { trip.loadChargers(route) }) { Text(stringResource(R.string.charger_retry)) }
    } else if (plan == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
    } else {
        if (stops.isEmpty() && plan.gapAfterKm == null) {
            Text(stringResource(R.string.trip_no_charge), fontSize = 15.sp)
        }
        stops.forEachIndexed { index, stop ->
            val charger = stop.at.charger
            val station = items[index].station
            Text(
                stringResource(R.string.trip_charge_stop, index + 1, stop.at.alongKm.roundToInt(),
                    String.format(Locale.FRANCE, "%.1f", stop.at.offKm), stop.amount.roundToInt(),
                    chargeMinutes(stop.amount, charger.kw, vehicle.chargeKw)),
                color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
            DetourNote(trip, chargerId(charger), motorway = false)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(14.dp)) {
                Text(station.osmName ?: fallback, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (charger.address.isNotBlank()) Text(charger.address, color = Muted, fontSize = 11.sp)
                Text("${charger.kw.roundToInt()} kW · ${charger.plugs.joinToString()}", color = Muted, fontSize = 12.sp)
                TextButton(onClick = { onDirections(station) }) { Text(stringResource(R.string.directions), color = Accent) }
            }
        }
        plan.gapAfterKm?.let {
            Text(stringResource(R.string.trip_charge_gap, it.roundToInt()), color = Amber, fontSize = 13.sp)
        }
        Text(stringResource(R.string.charger_note), color = Muted, fontSize = 10.sp)
    }
}
