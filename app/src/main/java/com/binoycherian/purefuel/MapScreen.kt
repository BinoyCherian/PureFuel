package com.binoycherian.purefuel

import android.content.Intent
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import android.view.ViewGroup
import android.content.Context
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.sources.GeoJsonSource

private val STYLE_URL get() = "https://tiles.openfreemap.org/styles/" + if (Appearance.dark) "dark" else "positron"
// Used without a connection: markers are still drawn, on a plain dark background and without labels.
private val OFFLINE_STYLE get() =
    """{"version":8,"sources":{},"layers":[{"id":"background","type":"background","paint":{"background-color":"${if (Appearance.dark) "#0d1310" else "#e8edea"}"}}]}"""

/**
 * Compact map that stays in the home results flow. The full-screen map remains available
 * for exploring and tapping markers.
 */
@Composable
internal fun MapPreview(
    here: Fix?, items: List<NearbyStation>, onExpand: () -> Unit, onPlanTrip: () -> Unit, mapHeight: Int = 220,
    electric: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().height(mapHeight.dp).clip(RoundedCornerShape(20.dp)).background(Panel)
        ) {
            if (here != null) {
                StationMap(here, items, Modifier.fillMaxSize()) { onExpand() }
                if (items.isEmpty()) {
                    Text(
                        stringResource(if (electric) R.string.map_electric else R.string.map_no_matches),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                            .background(Panel.copy(alpha = 0.94f), RoundedCornerShape(12.dp)).padding(10.dp),
                        color = Muted, fontSize = 12.sp
                    )
                }
            } else {
                Column(
                    Modifier.align(Alignment.Center).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(painterResource(R.drawable.ic_fuel_station), contentDescription = null,
                        tint = Accent, modifier = Modifier.size(30.dp))
                    Text(stringResource(R.string.map_nearby_title), color = Ink, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.map_find_hint), color = Muted, fontSize = 12.sp)
                }
            }
            FilledTonalButton(
                onClick = onPlanTrip,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                border = LightBorder,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Night.copy(alpha = 0.85f), contentColor = Accent)
            ) { Text(stringResource(R.string.trip_title), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            FilledTonalButton(
                onClick = onExpand,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                border = LightBorder,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Night.copy(alpha = 0.85f), contentColor = Accent)
            ) { Text(stringResource(R.string.map_expand), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        }
        Attribution()
    }
}

/** Stations around the user. Tap a marker for its price and directions. */
@Composable
internal fun MapScreen(
    here: Fix?, items: List<NearbyStation>, fuel: String, onBack: () -> Unit, onDirections: (Station) -> Unit,
    stations: List<Station> = emptyList(), radiusKm: Int = 10
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    // Latitude and longitude: the middle of the map, and of the area searched instead of the user's own.
    var centre by rememberSaveable { mutableStateOf<DoubleArray?>(null) }
    var area by rememberSaveable { mutableStateOf<DoubleArray?>(null) }
    var recentre by rememberSaveable { mutableIntStateOf(0) }
    val searched = area
    val shown = remember(searched, items, stations, here, fuel, radiusKm) {
        if (searched == null || here == null) items
        else stationsInArea(stations, searched[0], searched[1], here.lat, here.lon, fuel, radiusKm)
    }
    // A searched area opens on its cheapest station; nearby, a marker is tapped first.
    val selected = shown.firstOrNull { it.station.id == selectedId } ?: shown.firstOrNull().takeIf { area != null }
    val canSearch = fuel != ELECTRIC && stations.isNotEmpty() && here != null && centre?.let { at ->
        val from = area ?: doubleArrayOf(here.lat, here.lon)
        movedAway(from[0], from[1], at[0], at[1], radiusKm)
    } == true
    val currentCanSearch by rememberUpdatedState(canSearch)
    val currentOnBack by rememberUpdatedState(onBack)
    Surface(Modifier.fillMaxSize(), color = Night) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val wide = maxWidth > maxHeight
            val currentHere by rememberUpdatedState(here)
            val currentItems by rememberUpdatedState(shown)
            // Moves the same map between the two layouts, so that rotating keeps its view.
            val map = remember {
                movableContentOf<Modifier> { modifier ->
                  Box(modifier) {
                    StationMap(
                        currentHere, currentItems, Modifier.matchParentSize(), recentre = recentre,
                        onMoved = { lat, lon -> centre = doubleArrayOf(lat, lon) }
                    ) { selectedId = it }
                    IconButton(onClick = { currentOnBack() }, modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                        .size(52.dp).background(Panel, CircleShape)) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
                    }
                    if (currentCanSearch) Button(
                        onClick = { area = centre; selectedId = null },
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp, start = 72.dp, end = 72.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Night)
                    ) { Text(stringResource(R.string.map_search_area), fontWeight = FontWeight.Bold) }
                    if (area != null) FilledTonalButton(
                        onClick = { area = null; centre = null; selectedId = null; recentre++ },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Panel, contentColor = Accent)
                    ) { Text(stringResource(R.string.map_back_to_me)) }
                  }
                }
            }
            val sheet: @Composable (Modifier) -> Unit = { modifier ->
                Column(
                    modifier.background(Panel, RoundedCornerShape(24.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val electric = fuel == ELECTRIC
                    if (!electric) Text(pluralStringResource(R.plurals.station_count, shown.size, shown.size, fuelName(fuel)), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    if (electric) Text(stringResource(R.string.map_electric), fontSize = 15.sp)
                    else if (selected == null) Text(stringResource(R.string.tap_marker), fontSize = 15.sp)
                    else {
                        val lowest = area != null && selected.station.id in lowestPriceIds(shown)
                        StationCard(selected, onDirections, lowest = lowest)
                    }
                    Attribution()
                }
            }
            if (wide) Row(Modifier.fillMaxSize()) {
                map(Modifier.weight(1f).fillMaxHeight())
                sheet(Modifier.padding(8.dp).width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState()))
            } else Column(Modifier.fillMaxSize()) {
                map(Modifier.weight(1f).fillMaxWidth())
                sheet(Modifier.padding(8.dp).fillMaxWidth())
            }
        }
    }
}

/** One map view for the whole app, so that changing screen does not rebuild it. */
internal class MapHost(private val context: Context) {
    var map by mutableStateOf<MapLibreMap?>(null)
        private set
    var style by mutableStateOf<Style?>(null)
        private set

    // Set by whichever screen is showing the map.
    var onSelect: (String?) -> Unit = {}
    var onUserMove: (DoubleArray) -> Unit = {}
    var movedByUser = false

    private var created: MapView? = null
    private var release: () -> Unit = {}

    /** Created on first use: screens without a position never pay for a map. */
    fun view(): MapView = created ?: create().also { created = it }

    private fun create(): MapView {
        MapLibre.getInstance(context)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true).logoEnabled(false).attributionEnabled(false)
            .compassEnabled(false).rotateGesturesEnabled(false).tiltGesturesEnabled(false)
            // Shown until the first frame is drawn; the default is nearly white.
            .foregroundLoadColor(Night.toArgb())
        val mapView = MapView(context, options).apply { onCreate(null) }

        val lifecycle = (context as ComponentActivity).lifecycle
        var started = false
        var resumed = false
        var disposed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { mapView.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> { mapView.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> { mapView.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> { mapView.onStop(); started = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        var offline = false
        mapView.addOnDidFailLoadingMapListener {
            if (!offline) {
                offline = true
                map?.setStyle(Style.Builder().fromJson(OFFLINE_STYLE)) { addLayers(it, labels = false); style = it }
            }
        }
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val reconnect = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mapView.post {
                    val ready = map
                    if (disposed || !offline || ready == null) return@post
                    offline = false
                    ready.setStyle(Style.Builder().fromUri(STYLE_URL)) { addLayers(it, labels = true); style = it }
                }
            }
        }
        connectivity.registerDefaultNetworkCallback(reconnect)
        mapView.getMapAsync { ready ->
            if (disposed) return@getMapAsync
            map = ready
            ready.setMaxZoomPreference(17.5)
            ready.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) movedByUser = true
            }
            ready.addOnCameraIdleListener {
                val position = ready.cameraPosition
                val target = position.target
                if (movedByUser && target != null) {
                    onUserMove(doubleArrayOf(target.latitude, target.longitude, position.zoom))
                }
            }
            ready.addOnMapClickListener { point ->
                val at = ready.projection.toScreenLocation(point)
                val touch = 24 * context.resources.displayMetrics.density
                val hit = ready.queryRenderedFeatures(
                    RectF(at.x - touch, at.y - touch, at.x + touch, at.y + touch), "stations", "prices"
                ).firstOrNull()
                onSelect(hit?.getStringProperty("id"))
                true
            }
            ready.setStyle(Style.Builder().fromUri(STYLE_URL)) { addLayers(it, labels = true); style = it }
        }
        release = {
            disposed = true
            connectivity.unregisterNetworkCallback(reconnect)
            lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
        return mapView
    }

    fun destroy() {
        release()
        release = {}
        created = null
        map = null
        style = null
    }
}

internal val LocalMapHost = staticCompositionLocalOf<MapHost?> { null }

@Composable
internal fun rememberMapHost(): MapHost {
    val context = LocalContext.current
    val host = remember(context) { MapHost(context) }
    DisposableEffect(host) { onDispose { host.destroy() } }
    return host
}

@Composable
internal fun StationMap(
    here: Fix?, items: List<NearbyStation>, modifier: Modifier, route: List<RoutePoint> = emptyList(),
    /** A new value forgets where the user moved the map, and shows the items again. */
    recentre: Int = 0,
    onMoved: (Double, Double) -> Unit = { _, _ -> },
    onSelect: (String?) -> Unit
) {
    // A screen shown on its own, as in tests, gets its own map.
    val host = LocalMapHost.current ?: rememberMapHost()
    val mapView = remember(host) { host.view() }
    val select by rememberUpdatedState(onSelect)
    // Latitude, longitude and zoom, once the user has moved the map.
    var camera by rememberSaveable { mutableStateOf<DoubleArray?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val moved by rememberUpdatedState(onMoved)
    var centred by rememberSaveable { mutableIntStateOf(recentre) }

    DisposableEffect(host) {
        host.movedByUser = false
        host.onSelect = { select(it) }
        host.onUserMove = { camera = it; moved(it[0], it[1]) }
        onDispose {
            host.onSelect = {}
            host.onUserMove = {}
        }
    }

    LaunchedEffect(host.map) {
        val saved = camera ?: return@LaunchedEffect
        host.map?.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(saved[0], saved[1]), saved[2]))
    }

    // Declared before the drawing below, so that it sees the camera forgotten.
    LaunchedEffect(recentre) {
        if (recentre == centred) return@LaunchedEffect
        centred = recentre
        camera = null
        host.movedByUser = false
    }

    // The size is a key: the same view is larger or smaller on another screen.
    LaunchedEffect(host.style, items, here, size, route, recentre) {
        val loaded = host.style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        // Always set: the same map is shared, and other screens have no route.
        loaded.getSourceAs<GeoJsonSource>("route")?.setGeoJson(routeGeoJson(route))
        loaded.getSourceAs<GeoJsonSource>("stations")?.setGeoJson(stationsGeoJson(items))
        if (here != null) loaded.getSourceAs<GeoJsonSource>("here")
            ?.setGeoJson("""{"type":"Point","coordinates":[${here.lon},${here.lat}]}""")
        val ready = host.map ?: return@LaunchedEffect
        // New prices must not move a map the user has placed.
        if (camera != null || size == IntSize.Zero) return@LaunchedEffect
        val positions = items.map { LatLng(it.station.pinLat, it.station.pinLon) } +
            listOfNotNull(here?.let { LatLng(it.lat, it.lon) }) +
            route.map { LatLng(it.lat, it.lon) }
        mapView.post {
            runCatching {
                if (positions.size == 1) ready.moveCamera(CameraUpdateFactory.newLatLngZoom(positions[0], 13.0))
                else if (positions.size > 1) ready.moveCamera(CameraUpdateFactory.newLatLngBounds(
                    LatLngBounds.Builder().includes(positions).build(), minOf(size.width, size.height) / 8
                ))
            }
        }
    }

    AndroidView(
        factory = {
            // The previous screen may still hold the view.
            (mapView.parent as? ViewGroup)?.removeView(mapView)
            mapView
        },
        modifier = modifier.onSizeChanged { size = it }
    )
}

private fun addLayers(style: Style, labels: Boolean) {
    fun dot(id: String, fill: Color, ring: Color, radius: Float) {
        style.addSource(GeoJsonSource(id))
        style.addLayer(CircleLayer(id, id).withProperties(
            PropertyFactory.circleRadius(radius),
            PropertyFactory.circleColor(fill.toArgb()),
            PropertyFactory.circleStrokeWidth(3f),
            PropertyFactory.circleStrokeColor(ring.toArgb())
        ))
    }
    // Added first, so that the markers are drawn over it.
    style.addSource(GeoJsonSource("route"))
    style.addLayer(LineLayer("route", "route").withProperties(
        PropertyFactory.lineColor(Color(0xFF3A8DFF).toArgb()),
        PropertyFactory.lineWidth(4f)
    ))
    dot("stations", Accent, Night, 7f)
    dot("here", Color.White, Color(0xFF3A8DFF), 7f)
    if (labels) style.addLayer(SymbolLayer("prices", "stations").withProperties(
        PropertyFactory.textField(Expression.get("label")),
        PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
        PropertyFactory.textSize(13f),
        PropertyFactory.textOffset(arrayOf(0f, -1.4f)),
        PropertyFactory.textColor(Ink.toArgb()),
        PropertyFactory.textHaloColor(Night.toArgb()),
        PropertyFactory.textHaloWidth(2f)
    ))
}

private fun routeGeoJson(route: List<RoutePoint>): String =
    if (route.size < 2) """{"type":"FeatureCollection","features":[]}"""
    else """{"type":"LineString","coordinates":[${route.joinToString(",") { "[${it.lon},${it.lat}]" }}]}"""

@Composable
internal fun Attribution() {
    val context = LocalContext.current
    Text(
        "OpenFreeMap © OpenMapTiles · Data from OpenStreetMap",
        modifier = Modifier.clickable {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright")))
            }
        }.padding(vertical = 4.dp),
        color = Muted, fontSize = 10.sp
    )
}
