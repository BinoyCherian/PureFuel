package com.binoycherian.purefuel

import androidx.compose.foundation.selection.toggleable
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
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
import kotlin.math.roundToInt

/** Text on [Night] and [Panel]. */
internal val Ink get() = if (Appearance.dark) Color.White else Color(0xFF101814)
internal val Night get() = if (Appearance.dark) Color(0xFF080C0A) else Color(0xFFE9EEEB)
internal val Panel get() = if (Appearance.dark) Color(0xFF121A16) else Color(0xFFFFFFFF)
internal val Accent get() = if (Appearance.dark) Color(0xFFFFD23F) else Color(0xFF7A5900)
internal val Muted get() = if (Appearance.dark) Color(0xFF91A198) else Color(0xFF4F5E56)
internal val Amber get() = if (Appearance.dark) Color(0xFFFF8A4C) else Color(0xFFA8430F)

/** Light cards and chips are nearly the same shade as what is behind them, so they get an edge. */
private val LightOutline = Color(0xFF718078)
internal val LightBorder get() = if (Appearance.dark) null else BorderStroke(1.dp, LightOutline)

private const val LIST_LIMIT = 30

private val fuelTypes = listOf("Gazole", "SP95-E10", "SP98", "SP95", "E85", "GPLc", ELECTRIC)
private val vehicleTypes = listOf("Car", "Motorcycle", "Van", "Truck", "Camper")
internal val radiusChoices = listOf(5, 10, 20, 50)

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

@Composable
internal fun fuelName(fuel: String): String = if (fuel == ELECTRIC) stringResource(R.string.fuel_electric) else fuel

private fun price(value: Double) = String.format(Locale.FRANCE, "%.3f €", value)
private fun money(value: Double) = String.format(Locale.FRANCE, "%.2f €", value)

/** Accepts a French decimal comma. Null when blank or outside [range]. */
internal fun parseFigure(text: String, range: ClosedFloatingPointRange<Double>): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in range }

private fun figure(value: Double?) = value?.toString()?.removeSuffix(".0").orEmpty()

private fun distance(km: Double) = String.format(Locale.FRANCE, "%.1f km", km)

@Composable
internal fun HomeScreen(
    vehicles: List<Vehicle>, selected: Int, nearby: List<NearbyStation>, here: Fix?, hasStations: Boolean,
    outsideFrance: Boolean, loading: Boolean, updating: Boolean, status: String, problem: Problem, sortBy: SortBy, radiusKm: Int,
    onSelect: (Int) -> Unit, onAddVehicle: () -> Unit, onEditVehicle: () -> Unit, onRemoveVehicle: () -> Unit,
    onSort: (SortBy) -> Unit, onRadius: (Int) -> Unit, onRefresh: () -> Unit, onFixProblem: () -> Unit,
    onShowMap: () -> Unit, onOpenMap: (Station) -> Unit, onOpenAbout: () -> Unit,
    listState: LazyListState = rememberLazyListState(), onPlanTrip: () -> Unit = {},
    onSearchPlace: () -> Unit = {}
) {
    val vehicle = vehicles.getOrNull(selected) ?: vehicles.first()
    @Composable
    fun Header() {
        val aboutLabel = stringResource(R.string.about)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpenAbout)
                    .semantics { contentDescription = aboutLabel }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("PURE", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
                    Text("FUEL", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
                }
            }
            TextButton(onClick = onOpenAbout) { Text(stringResource(R.string.about), color = Muted) }
            Button(
                onClick = onAddVehicle,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                border = LightBorder,
                colors = ButtonDefaults.buttonColors(containerColor = Panel, contentColor = Accent)
            ) { Text(stringResource(R.string.add_vehicle_button), fontWeight = FontWeight.SemiBold) }
        }
    }

    @Composable
    fun Garage() {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.home_vehicle_label), color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Spacer(Modifier.weight(1f))
                if (vehicles.size > 1) TextButton(onClick = onRemoveVehicle, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                    Text(stringResource(R.string.remove), color = Muted, fontSize = 12.sp)
                }
            }
            // The selected card carries Edit, so it must not start off the side.
            val scroll = rememberScrollState()
            var selectedLeft by remember { mutableIntStateOf(0) }
            LaunchedEffect(selected, selectedLeft) { scroll.animateScrollTo(selectedLeft) }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(scroll),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                vehicles.forEachIndexed { index, item ->
                    val active = index == selected
                    Surface(
                        modifier = Modifier.onPlaced { if (active) selectedLeft = it.positionInParent().x.roundToInt() },
                        onClick = { onSelect(index) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) Accent.copy(alpha = 0.13f) else Panel,
                        border = if (active) BorderStroke(1.5.dp, Accent)
                            else LightBorder ?: BorderStroke(1.dp, Muted.copy(alpha = 0.22f))
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.widthIn(min = 116.dp).padding(horizontal = 13.dp, vertical = 9.dp)) {
                                Text(item.name, color = if (active) Accent else Ink,
                                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text("${typeName(item.type)} · ${fuelName(item.fuel)}", color = Muted, fontSize = 10.sp, maxLines = 1)
                            }
                            if (active) TextButton(onClick = onEditVehicle, contentPadding = PaddingValues(horizontal = 12.dp)) {
                                Text(stringResource(R.string.edit), color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = onSearchPlace,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Panel, contentColor = Accent)
            ) { Text(stringResource(R.string.place_search_title), fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
        }
    }

    @Composable
    fun SearchAction() {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!hasStations) {
                // Without a list, this is the only place that says why nothing was found.
                if (problem != Problem.NONE) Text(status, color = Amber, fontSize = 12.sp)
                Button(
                    onClick = onRefresh, enabled = !loading,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Night)
                ) {
                    Text(
                        if (loading) stringResource(R.string.searching) else stringResource(R.string.find_fuel),
                        fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(status, color = if (problem == Problem.NONE) Muted else Amber,
                            fontSize = 12.sp, maxLines = 2)
                    }
                    OutlinedButton(
                        onClick = onRefresh, enabled = !loading,
                        shape = RoundedCornerShape(13.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent)
                    ) {
                        Text(if (loading) stringResource(R.string.home_updating) else stringResource(R.string.home_refresh_button), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
            }
            if (loading || updating) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("progress"), color = Accent)
            if (problem == Problem.PERMISSION_DENIED || problem == Problem.LOCATION_OFF) {
                OutlinedButton(onClick = onFixProblem, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                    Text(stringResource(R.string.open_settings), color = Amber)
                }
            }
        }
    }

    fun androidx.compose.foundation.lazy.LazyListScope.Results(compact: Boolean = false) {
        if (!hasStations) return
        if (outsideFrance) {
            item(key = "outside-france") {
                Text(stringResource(R.string.outside_france), color = Amber, fontSize = 13.sp)
            }
            return
        }

        if (vehicle.electric) {
            item(key = "electric") {
                Text(stringResource(R.string.electric_home), color = Muted, fontSize = 13.sp)
            }
            return
        }

        item(key = "results-heading") {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.home_nearby_stations),
                    color = Ink,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
                Text(stringResource(R.string.home_found_count, nearby.size), color = Muted, fontSize = 11.sp)
            }
        }

        val canCompareCost = vehicle.consumption != null && vehicle.fillLitres != null
        item(key = "sort-options") {
            val sorts = listOfNotNull(
                stringResource(R.string.sort_cheapest),
                stringResource(R.string.sort_closest),
                stringResource(R.string.sort_best).takeIf { canCompareCost }
            )
            Chips(sorts, sortBy.ordinal) { onSort(SortBy.entries[it]) }
        }
        item(key = "radius-options") {
            Chips(radiusChoices.map { stringResource(R.string.radius, it) }, radiusChoices.indexOf(radiusKm)) {
                onRadius(radiusChoices[it])
            }
        }
        if (!canCompareCost) {
            item(key = "cost-hint") {
                Text(stringResource(R.string.add_figures_hint), color = Muted, fontSize = 11.sp)
            }
        }

        if (nearby.isEmpty()) {
            item(key = "empty-results") {
                Text(stringResource(R.string.none_in_radius, vehicle.fuel, radiusKm), color = Muted, fontSize = 13.sp)
            }
        } else {
            val lowest = lowestPriceIds(nearby)
            // A repeated ID would crash the list.
            items(nearby.distinctBy { it.station.id }.take(LIST_LIMIT), key = { "station-${it.station.id}" }) { station ->
                StationCard(station, onOpenMap, lowest = station.station.id in lowest, compact = compact)
            }
            if (nearby.size > LIST_LIMIT) {
                item(key = "results-limit") {
                    Text(
                        stringResource(R.string.showing_some, LIST_LIMIT, nearby.size),
                        color = Muted,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }

    @Composable
    fun Footer() {
        Text(
            stringResource(R.string.footer),
            color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp)
        )
    }

    Surface(Modifier.fillMaxSize(), color = Night) {
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            if (maxWidth > maxHeight) {
                // On a phone held sideways, a map above the list would leave the list no room.
                val mapAboveList = maxHeight >= 480.dp
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(
                        Modifier.weight(if (mapAboveList) 0.85f else 1.15f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Header(); Garage(); SearchAction()
                        if (!mapAboveList) MapPreview(here, nearby, onShowMap, onPlanTrip, mapHeight = 150, electric = vehicle.electric)
                    }
                    Column(Modifier.weight(if (mapAboveList) 1.15f else 0.85f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (mapAboveList) MapPreview(here, nearby, onShowMap, onPlanTrip, mapHeight = 190, electric = vehicle.electric)
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth().testTag("results"),
                            state = listState, verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Results(compact = !mapAboveList)
                            item(key = "footer") { Footer() }
                        }
                    }
                }
            } else {
                val portraitMapHeight = (maxHeight.value * 0.22f).toInt().coerceIn(120, 196)
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Header()
                    Garage()
                    SearchAction()
                    // The map stays pinned while the station list below it scrolls.
                    MapPreview(here, nearby, onShowMap, onPlanTrip, mapHeight = portraitMapHeight, electric = vehicle.electric)
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth().testTag("results"),
                        state = listState, verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Results()
                        item(key = "footer") { Footer() }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Chips(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { index, label ->
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                label = { Text(label) },
                shape = RoundedCornerShape(24.dp),
                border = LightBorder,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Panel, labelColor = Ink,
                    selectedContainerColor = Accent, selectedLabelColor = Night
                )
            )
        }
    }
}

@Composable
internal fun StationCard(item: NearbyStation, onOpenMap: (Station) -> Unit, lowest: Boolean = false, compact: Boolean = false) {
    val station = item.station
    val age = priceAgeDays(item.price.updated, franceNow())
    val largeText = LocalDensity.current.fontScale > 1.3f
    val identity = StationIdentity.displayName(station)
    val title = identity ?: station.city.ifBlank { stringResource(R.string.station_fallback) }
    val address = listOf(station.address, station.postcode, station.city)
        .filter { it.isNotBlank() }.distinct().joinToString(" · ")

    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel)
            .border(1.5.dp, if (lowest) Accent else if (Appearance.dark) Color.Transparent else LightOutline,
                RoundedCornerShape(18.dp))
            .clickable(onClickLabel = stringResource(R.string.get_directions), role = Role.Button) { onOpenMap(station) }
            .padding(if (compact) 11.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The narrow landscape column gives the icon's room to the address.
        if (!compact) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(Night),
                contentAlignment = Alignment.Center
            ) {
                Icon(painterResource(R.drawable.ic_fuel_station), contentDescription = stringResource(R.string.station_icon_description),
                    tint = Accent, modifier = Modifier.size(24.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (lowest) Text(stringResource(R.string.lowest_price), color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            if (address.isNotBlank()) Text(address, color = Muted, fontSize = 11.sp, maxLines = 2)
            Text(stringResource(R.string.updated_at, formatUpdated(item.price.updated)), color = Muted, fontSize = 11.sp)
            if (age != null && age > OLD_PRICE_DAYS) Text(pluralStringResource(R.plurals.old_price, age.toInt(), age.toInt()), color = Amber, fontSize = 11.sp)
            item.cost?.let { Text(stringResource(R.string.cost_with_drive, money(it)), color = Muted, fontSize = 11.sp) }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(price(item.price.value), color = Accent, fontSize = if (largeText) 19.sp else 22.sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text(distance(item.km), color = Ink.copy(alpha = 0.82f), fontSize = 11.sp)
            Text(stringResource(R.string.directions), color = Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    var choosingLanguage by rememberSaveable { mutableStateOf(false) }
    val language = AppLanguage.current(context)
    if (choosingLanguage) LanguageDialog(
        current = language,
        onChoose = { tag ->
            choosingLanguage = false
            context.findActivity()?.let { AppLanguage.choose(it, tag) }
        },
        onDismiss = { choosingLanguage = false }
    )
    var readingTerms by rememberSaveable { mutableStateOf(false) }
    if (readingTerms) {
        TermsScreen(onBack = { readingTerms = false })
        return
    }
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
                                withStyle(SpanStyle(color = Accent, fontWeight = FontWeight.Bold)) { append("FUEL") }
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
                            DarkModeRow()
                            HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Muted.copy(alpha = 0.18f))
                            AboutLink(R.drawable.ic_language, stringResource(R.string.language),
                                detail = language?.let { languageName(it) } ?: stringResource(R.string.system_default),
                                external = false) { choosingLanguage = true }
                            HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Muted.copy(alpha = 0.18f))
                            AboutLink(R.drawable.ic_info, stringResource(R.string.terms_of_use), external = false) { readingTerms = true }
                            HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Muted.copy(alpha = 0.18f))
                            AboutLink(R.drawable.ic_privacy, stringResource(R.string.privacy_policy)) {
                                open(Intent.ACTION_VIEW, "https://github.com/BinoyCherian/privacy-policies/blob/main/purefuel/privacy-policy.md")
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
private fun DarkModeRow() {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = Appearance.dark, role = Role.Switch) { on ->
                context.findActivity()?.let { Appearance.choose(it, on) }
            }
            .heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(painterResource(R.drawable.ic_theme), contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.dark_mode), fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(checked = Appearance.dark, onCheckedChange = null)
    }
}

@Composable
private fun AboutLink(icon: Int, title: String, detail: String? = null, external: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            if (detail != null) Text(detail, color = Muted, fontSize = 12.sp)
        }
        if (external) Icon(painterResource(R.drawable.ic_open), contentDescription = null, tint = Muted, modifier = Modifier.size(18.dp))
    }
}

/** Typical figures to start from: litres, or kWh for an electric vehicle. */
private class Preset(
    val label: Int, val type: String,
    val litres: String, val tank: String, val kwh: String, val battery: String
)

private val presets = listOf(
    Preset(R.string.preset_small, "Car", "5", "45", "15", "45"),
    Preset(R.string.preset_family, "Car", "5.5", "55", "17", "60"),
    Preset(R.string.preset_suv, "Car", "6.5", "60", "19", "75"),
    Preset(R.string.type_van, "Van", "8", "70", "25", "75")
)

@Composable
private fun Chip(selected: Boolean, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) }, modifier = modifier, border = LightBorder,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Night, selectedContainerColor = Accent, selectedLabelColor = Night
        )
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VehicleDialog(initial: Vehicle?, onDismiss: () -> Unit, onSave: (Vehicle) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var type by rememberSaveable { mutableStateOf(initial?.type ?: vehicleTypes.first()) }
    var fuel by rememberSaveable { mutableStateOf(initial?.fuel ?: fuelTypes.first()) }
    var consumption by rememberSaveable { mutableStateOf(figure(initial?.consumption)) }
    var fill by rememberSaveable { mutableStateOf(figure(initial?.fillLitres)) }
    var tank by rememberSaveable { mutableStateOf(figure(initial?.tankLitres)) }
    val litresPer100 = parseFigure(consumption, 1.0..80.0)
    val litres = parseFigure(fill, 1.0..1500.0)
    // Both are optional, but what is typed must make sense.
    val badConsumption = consumption.isNotBlank() && litresPer100 == null
    val badFill = fill.isNotBlank() && litres == null
    val tankLitres = parseFigure(tank, 2.0..1500.0)
    val badTank = tank.isNotBlank() && tankLitres == null
    var plug by rememberSaveable { mutableStateOf(initial?.plug ?: PLUG_CCS) }
    var charge by rememberSaveable { mutableStateOf(figure(initial?.chargeKw)) }
    val electric = fuel == ELECTRIC
    var preset by rememberSaveable { mutableStateOf(-1) }
    fun apply(index: Int, forElectric: Boolean) {
        val chosen = presets.getOrNull(index) ?: return
        type = chosen.type
        consumption = if (forElectric) chosen.kwh else chosen.litres
        tank = if (forElectric) chosen.battery else chosen.tank
    }
    val chargeKw = parseFigure(charge, 3.0..500.0)
    val badCharge = electric && charge.isNotBlank() && chargeKw == null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(stringResource(if (initial == null) R.string.add_vehicle_title else R.string.edit_vehicle_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.vehicle_name)) }, singleLine = true)
                if (initial == null) {
                    Text(stringResource(R.string.preset_title), color = Muted, fontSize = 12.sp)
                    presets.indices.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { index ->
                                Chip(preset == index, stringResource(presets[index].label), Modifier.weight(1f)) {
                                    preset = index
                                    apply(index, electric)
                                }
                            }
                        }
                    }
                    if (preset >= 0) Text(stringResource(R.string.preset_hint), color = Muted, fontSize = 11.sp)
                }
                Choice(stringResource(R.string.vehicle_type), type, vehicleTypes, { typeName(it) }) { type = it }
                Text(stringResource(R.string.fuel), color = Muted, fontSize = 12.sp)
                // Wraps, so that no fuel is hidden off the side.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    fuelTypes.forEach { option ->
                        Chip(fuel == option, fuelName(option)) {
                            // Litres and kWh are not interchangeable.
                            val changed = (option == ELECTRIC) != electric
                            fuel = option
                            if (changed) {
                                consumption = ""; fill = ""; tank = ""
                                apply(preset, option == ELECTRIC)
                            }
                        }
                    }
                }
                FigureField(stringResource(if (electric) R.string.consumption_ev else R.string.consumption), consumption, badConsumption) { consumption = it }
                if (!electric) FigureField(stringResource(R.string.usual_fill), fill, badFill) { fill = it }
                FigureField(stringResource(if (electric) R.string.battery_size else R.string.tank_size), tank, badTank) { tank = it }
                if (electric) {
                    Choice(stringResource(R.string.plug), plug, listOf(PLUG_CCS, PLUG_CHADEMO)) { plug = it }
                    FigureField(stringResource(R.string.charge_power), charge, badCharge) { charge = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !badConsumption && !badFill && !badTank && !badCharge,
                onClick = { onSave(Vehicle(name.trim(), type, fuel, litresPer100, litres.takeIf { !electric }, tankLitres,
                    plug.takeIf { electric }, chargeKw.takeIf { electric })) }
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
