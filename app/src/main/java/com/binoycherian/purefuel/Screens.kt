package com.binoycherian.purefuel

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import java.util.Locale

internal val Night = Color(0xFF080C0A)
internal val Panel = Color(0xFF121A16)
internal val Green = Color(0xFF69E6A4)
internal val Muted = Color(0xFF91A198)
internal val Amber = Color(0xFFE6B45C)

private const val LIST_LIMIT = 30

private val fuelTypes = listOf("Gazole", "SP95-E10", "SP98", "SP95", "E85", "GPLc")
private val vehicleTypes = listOf("Car", "Motorcycle", "Van", "Truck", "Camper")
private val radiusChoices = listOf(5, 10, 20, 50)

/** Vehicle types are saved in English; only their names on screen are translated. */
@Composable
private fun typeName(type: String): String = when (type) {
    "Car" -> stringResource(R.string.type_car)
    "Motorcycle" -> stringResource(R.string.type_motorcycle)
    "Van" -> stringResource(R.string.type_van)
    "Truck" -> stringResource(R.string.type_truck)
    "Camper" -> stringResource(R.string.type_camper)
    else -> type
}

private fun price(value: Double) = String.format(Locale.FRANCE, "%.3f €", value)
private fun money(value: Double) = String.format(Locale.FRANCE, "%.2f €", value)

/** Accepts a French decimal comma. Null when blank or outside [range]. */
internal fun parseFigure(text: String, range: ClosedFloatingPointRange<Double>): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in range }

private fun figure(value: Double?) = value?.toString()?.removeSuffix(".0").orEmpty()

private fun distance(km: Double) = String.format(Locale.FRANCE, "%.1f km", km)

@Composable
internal fun HomeScreen(
    vehicles: List<Vehicle>, selected: Int, nearby: List<NearbyStation>, hasStations: Boolean,
    outsideFrance: Boolean, loading: Boolean, updating: Boolean, status: String, problem: Problem, sortBy: SortBy, radiusKm: Int,
    onSelect: (Int) -> Unit, onAddVehicle: () -> Unit, onEditVehicle: () -> Unit, onRemoveVehicle: () -> Unit,
    onSort: (SortBy) -> Unit, onRadius: (Int) -> Unit, onRefresh: () -> Unit, onFixProblem: () -> Unit,
    onShowMap: () -> Unit, onOpenMap: (Station) -> Unit, onOpenAbout: () -> Unit,
    // Shared by both orientations: the list finds its first visible item again by key.
    listState: LazyListState = rememberLazyListState()
) {
    val vehicle = vehicles.getOrNull(selected) ?: vehicles.first()
    val largeText = LocalDensity.current.fontScale > 1.3f

    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val about = stringResource(R.string.about)
            Column(Modifier.clickable(role = Role.Button, onClick = onOpenAbout).semantics { contentDescription = about }) {
                Text("PURE", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("FUEL", color = Green, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            }
            Box(
                Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(30.dp)).background(Panel)
                    .clickable(role = Role.Button, onClick = onAddVehicle).padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) { Text(stringResource(R.string.add_vehicle_button), color = Green, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        }
    }

    val garage: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            Chips(vehicles.map { it.name }, selected, onSelect)
            Text("${typeName(vehicle.type)} · ${vehicle.fuel}", color = Muted, fontSize = 13.sp)
            Row {
                TextButton(onClick = onEditVehicle) { Text(stringResource(R.string.edit), color = Muted) }
                if (vehicles.size > 1) TextButton(onClick = onRemoveVehicle) { Text(stringResource(R.string.remove), color = Muted) }
            }
        }
    }

    val action: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onRefresh, enabled = !loading,
                modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night)
            ) {
                Text(
                    stringResource(if (loading) R.string.searching else if (hasStations) R.string.refresh else R.string.find_fuel),
                    fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, textAlign = TextAlign.Center
                )
            }
            if (loading || updating) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("progress"), color = Green)
            Text(
                status, color = if (problem == Problem.NONE) Muted else Amber, fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
            )
            if (problem == Problem.PERMISSION_DENIED || problem == Problem.LOCATION_OFF) {
                OutlinedButton(onClick = onFixProblem, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    shape = RoundedCornerShape(18.dp)) { Text(stringResource(R.string.open_settings), color = Amber) }
            }
        }
    }

    fun LazyListScope.results() {
        if (!hasStations) return
        if (outsideFrance) {
            item(key = "outside") { Text(stringResource(R.string.outside_france), color = Amber, fontSize = 14.sp) }
            return
        }
        item(key = "choices") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val canCompareCost = vehicle.consumption != null && vehicle.fillLitres != null
                val best = stringResource(R.string.sort_best)
                val sorts = listOfNotNull(stringResource(R.string.sort_cheapest), stringResource(R.string.sort_closest),
                    best.takeIf { canCompareCost })
                Chips(sorts, sortBy.ordinal) { onSort(SortBy.entries[it]) }
                Chips(radiusChoices.map { stringResource(R.string.radius, it) }, radiusChoices.indexOf(radiusKm)) { onRadius(radiusChoices[it]) }
                if (!canCompareCost) Text(
                    stringResource(R.string.add_figures_hint),
                    color = Muted, fontSize = 12.sp
                )
                if (sortBy == SortBy.COST) Text(
                    stringResource(R.string.cost_hint), color = Muted, fontSize = 12.sp
                )
            }
        }
        if (nearby.isEmpty()) {
            item(key = "none") { Text(stringResource(R.string.none_in_radius, vehicle.fuel, radiusKm), color = Muted, fontSize = 13.sp) }
            return
        }
        item(key = "summary") {
            val figures = listOf(
                stringResource(R.string.stat_cheapest) to price(nearby.minOf { it.price.value }),
                stringResource(R.string.stat_closest) to distance(nearby.minOf { it.km }),
                stringResource(R.string.stat_found) to nearby.size.toString()
            )
            val panel = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(vertical = 14.dp)
            if (largeText) Column(panel, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                figures.forEach { Stat(it.first, it.second, Modifier.fillMaxWidth()) }
            } else Row(panel) {
                figures.forEach { Stat(it.first, it.second, Modifier.weight(1f)) }
            }
        }
        item(key = "map") {
            OutlinedButton(onClick = onShowMap, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                shape = RoundedCornerShape(18.dp)) { Text(stringResource(R.string.show_on_map), color = Green, fontWeight = FontWeight.Bold) }
        }
        itemsIndexed(nearby.take(LIST_LIMIT), key = { _, it -> it.station.id }) { _, it -> StationCard(it, onOpenMap) }
        if (nearby.size > LIST_LIMIT) item(key = "more") {
            Text(stringResource(R.string.showing_some, LIST_LIMIT, nearby.size), color = Muted, fontSize = 12.sp)
        }
    }

    val footer: @Composable () -> Unit = {
        Text(
            stringResource(R.string.footer),
            color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
        )
    }

    Surface(Modifier.fillMaxSize(), color = Night) {
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            if (maxWidth > maxHeight) {
                // Landscape: controls on the left, stations on the right.
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) { header(); garage(); action() }
                    LazyColumn(Modifier.weight(1f).fillMaxHeight().testTag("results"), state = listState,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        results()
                        item(key = "footer") { footer() }
                    }
                }
            } else if (!hasStations) {
                // Before the first search the main button sits within thumb reach, as in PureSpeed.
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) { header(); garage() }
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { action(); footer() }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize().testTag("results"), state = listState, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item(key = "header") { header() }
                    item(key = "garage") { garage() }
                    item(key = "action") { action() }
                    results()
                    item(key = "footer") { footer() }
                }
            }
        }
    }
}

@Composable
private fun Chips(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { index, label ->
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                label = { Text(label) },
                shape = RoundedCornerShape(24.dp),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Panel, labelColor = Color.White,
                    selectedContainerColor = Green, selectedLabelColor = Night
                )
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun StationCard(item: NearbyStation, onOpenMap: (Station) -> Unit) {
    val station = item.station
    val age = priceAgeDays(item.price.updated, franceNow())
    val largeText = LocalDensity.current.fontScale > 1.3f
    val place: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Text(station.city.ifBlank { station.address }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(listOf(station.address, station.postcode).filter { it.isNotBlank() }.joinToString(" · "),
                color = Muted, fontSize = 12.sp)
        }
    }
    val figures: @Composable (Alignment.Horizontal) -> Unit = { side ->
        Column(horizontalAlignment = side) {
            Text(price(item.price.value), color = Green, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(distance(item.km), color = Muted, fontSize = 12.sp)
        }
    }
    val getDirections = stringResource(R.string.get_directions)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel)
            .clickable(onClickLabel = getDirections, role = Role.Button) { onOpenMap(station) }.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // With large text the price goes under the name instead of squeezing it.
        if (largeText) {
            place(Modifier.fillMaxWidth())
            figures(Alignment.Start)
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            place(Modifier.weight(1f))
            figures(Alignment.End)
        }
        item.cost?.let { Text(stringResource(R.string.cost_with_drive, money(it)), fontSize = 13.sp) }
        Text(stringResource(R.string.updated_at, formatUpdated(item.price.updated)), color = Muted, fontSize = 11.sp)
        if (age != null && age > OLD_PRICE_DAYS) Text(pluralStringResource(R.plurals.old_price, age.toInt(), age.toInt()), color = Amber, fontSize = 12.sp)
        Text(stringResource(R.string.directions), color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    fun open(action: String, uri: String) {
        runCatching { context.startActivity(Intent(action, Uri.parse(uri))) }
    }
    Surface(Modifier.fillMaxSize(), color = Night) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.offset(x = (-12).dp)) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(Modifier.height(24.dp))
                        Box(
                            Modifier.size(88.dp).clip(RoundedCornerShape(24.dp)).background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(painterResource(R.drawable.ic_purefuel_foreground), contentDescription = null,
                                modifier = Modifier.requiredSize(124.dp))
                        }
                        Spacer(Modifier.height(22.dp))
                        Text(
                            buildAnnotatedString {
                                append("PURE")
                                withStyle(SpanStyle(color = Green, fontWeight = FontWeight.Bold)) { append("FUEL") }
                            },
                            fontSize = 24.sp, fontWeight = FontWeight.Light, letterSpacing = 7.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.version, version.orEmpty()), color = Muted, fontSize = 13.sp)
                        Spacer(Modifier.height(40.dp))
                        Text(stringResource(R.string.no_ads), fontSize = 20.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.no_ads_detail),
                            modifier = Modifier.widthIn(max = 280.dp),
                            color = Muted, fontSize = 14.sp, lineHeight = 22.sp, textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(40.dp))
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel)) {
                            AboutLink(R.drawable.ic_privacy, stringResource(R.string.privacy_policy)) {
                                open(Intent.ACTION_VIEW, "https://github.com/BinoyCherian/PureFuel/blob/main/docs/privacy-policy.md")
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Muted.copy(alpha = 0.18f))
                            AboutLink(R.drawable.ic_mail, stringResource(R.string.contact), detail = "binoy.cherian.pro@gmail.com") {
                                open(Intent.ACTION_SENDTO, "mailto:binoy.cherian.pro@gmail.com")
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.made_by),
                        modifier = Modifier.padding(top = 24.dp, bottom = 12.dp),
                        color = Muted, fontSize = 12.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutLink(icon: Int, title: String, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Green, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            if (detail != null) Text(detail, color = Muted, fontSize = 12.sp)
        }
        Icon(painterResource(R.drawable.ic_open), contentDescription = null, tint = Muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun VehicleDialog(initial: Vehicle?, onDismiss: () -> Unit, onSave: (Vehicle) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var type by rememberSaveable { mutableStateOf(initial?.type ?: vehicleTypes.first()) }
    var fuel by rememberSaveable { mutableStateOf(initial?.fuel ?: fuelTypes.first()) }
    var consumption by rememberSaveable { mutableStateOf(figure(initial?.consumption)) }
    var fill by rememberSaveable { mutableStateOf(figure(initial?.fillLitres)) }
    val litresPer100 = parseFigure(consumption, 1.0..80.0)
    val litres = parseFigure(fill, 1.0..1500.0)
    // Both are optional, but what is typed must make sense.
    val badConsumption = consumption.isNotBlank() && litresPer100 == null
    val badFill = fill.isNotBlank() && litres == null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(stringResource(if (initial == null) R.string.add_vehicle_title else R.string.edit_vehicle_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.vehicle_name)) }, singleLine = true)
                Choice(stringResource(R.string.vehicle_type), type, vehicleTypes, { typeName(it) }) { type = it }
                Choice(stringResource(R.string.fuel), fuel, fuelTypes) { fuel = it }
                FigureField(stringResource(R.string.consumption), consumption, badConsumption) { consumption = it }
                FigureField(stringResource(R.string.usual_fill), fill, badFill) { fill = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !badConsumption && !badFill,
                onClick = { onSave(Vehicle(name.trim(), type, fuel, litresPer100, litres)) }
            ) {
                Text(stringResource(if (initial == null) R.string.add else R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = Muted) } }
    )
}

@Composable
private fun FigureField(label: String, value: String, isError: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
}

@Composable
internal fun ConfirmRemove(name: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Panel,
        title = { Text(stringResource(R.string.remove_title)) },
        text = { Text(stringResource(R.string.remove_body, name)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.remove_confirm), color = Amber) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun Choice(
    label: String, value: String, options: List<String>,
    shown: @Composable (String) -> String = { it }, onPick: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.choice_value, label, shown(value))) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(shown(option)) }, onClick = { onPick(option); expanded = false })
            }
        }
    }
}
