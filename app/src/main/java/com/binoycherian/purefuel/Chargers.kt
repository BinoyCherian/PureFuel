package com.binoycherian.purefuel

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

/** Public charging points from the national IRVE file, queried through ODRÉ's open API. No key is needed. */

/** The value saved as a vehicle's fuel. */
internal const val ELECTRIC = "Electric"
internal const val PLUG_CCS = "CCS"
internal const val PLUG_CHADEMO = "CHAdeMO"

internal data class Charger(
    val name: String, val address: String, val lat: Double, val lon: Double, val kw: Double, val plugs: Set<String>
)

internal data class AlongCharger(val charger: Charger, override val alongKm: Double, override val offKm: Double) : Reachable

private const val URL_RECORDS = "https://odre.opendatasoft.com/api/explore/v2.1/catalog/datasets/bornes-irve/records"
private const val FAST_KW = 50.0
private const val MERGE_KM = 0.075
private const val BOX_KM = 30.0
private const val BOXES_PER_QUERY = 10
private const val GROUP = "id_station_itinerance,nom_station,adresse_station,nom_enseigne," +
    "consolidated_latitude,consolidated_longitude,prise_type_combo_ccs,prise_type_chademo"

/** The most power first, up to what the car takes, then the one furthest on. */
internal fun fastestFirst(carKw: Double?) =
    compareBy<AlongCharger>({ -minOf(it.charger.kw, carKw ?: 150.0) }, { -it.alongKm })

/** Charging rarely holds the peak power; 70 % of it is a fair average. */
internal fun chargeMinutes(kwh: Double, chargerKw: Double, carKw: Double?): Int =
    (kwh / (minOf(chargerKw, carKw ?: 100.0) * 0.7) * 60).roundToInt()

internal fun chargersAlongRoute(chargers: List<Charger>, plug: String, route: Route): List<AlongCharger> {
    if (route.points.size < 2) return emptyList()
    val index = RouteIndex(route)
    return chargers.filter { plug in it.plugs }.mapNotNull { charger ->
        val at = index.locate(charger.lat, charger.lon) ?: return@mapNotNull null
        AlongCharger(charger, at.alongKm, at.offKm)
    }.sortedBy { it.alongKm }
}

/** Filters for boxes that together cover the route. */
internal fun routeBoxes(points: List<RoutePoint>): List<String> {
    val boxes = mutableListOf<String>()
    var first = 0
    var travelled = 0.0
    for (i in 1 until points.size) {
        travelled += distanceKm(points[i - 1].lat, points[i - 1].lon, points[i].lat, points[i].lon)
        if (travelled < BOX_KM && i != points.lastIndex) continue
        val part = points.subList(first, i + 1)
        val dLat = MAX_OFF_ROUTE_KM / 111.0
        val dLon = dLat / cos(Math.toRadians(part.first().lat))
        boxes.add(
            String.format(
                Locale.US,
                "(consolidated_latitude>%.4f and consolidated_latitude<%.4f and " +
                    "consolidated_longitude>%.4f and consolidated_longitude<%.4f)",
                part.minOf { it.lat } - dLat, part.maxOf { it.lat } + dLat,
                part.minOf { it.lon } - dLon, part.maxOf { it.lon } + dLon
            )
        )
        first = i
        travelled = 0.0
    }
    return boxes
}

internal fun fetchChargers(route: Route): List<Charger> = mergeChargers(
    routeBoxes(route.points).chunked(BOXES_PER_QUERY).flatMap { boxes ->
        val where = "(${boxes.joinToString(" or ")}) and puissance_nominale>=${FAST_KW.toInt()} " +
            "and condition_acces!=\"Accès réservé\""
        fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
        val connection = URL(
            "$URL_RECORDS?where=${encode(where)}&select=${encode("max(puissance_nominale) as pmax")}" +
                "&group_by=${encode(GROUP)}&limit=20000"
        ).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10000
            connection.readTimeout = 30000
            connection.setRequestProperty("User-Agent", "PureFuel-Android/0.2 (open-source fuel price app)")
            if (connection.responseCode !in 200..299) throw IOException("Chargers ${connection.responseCode}")
            parseChargers(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
)

internal fun parseChargers(body: String): List<Charger> {
    val results = JSONObject(body).optJSONArray("results") ?: throw IOException("No charger results")
    return (0 until results.length()).mapNotNull { index ->
        val row = results.optJSONObject(index) ?: return@mapNotNull null
        fun text(key: String) = row.optString(key).trim().takeIf { it != "null" }.orEmpty()
        fun yes(key: String) = text(key).lowercase(Locale.US) in setOf("true", "1", "oui", "yes", "vrai")
        val lat = row.optDouble("consolidated_latitude")
        val lon = row.optDouble("consolidated_longitude")
        var kw = row.optDouble("pmax")
        // Some operators declare watts.
        if (kw > 1000) kw /= 1000
        if (!lat.isFinite() || !lon.isFinite() || !kw.isFinite() || kw < FAST_KW || kw > 1000) return@mapNotNull null
        val plugs = setOfNotNull(
            PLUG_CCS.takeIf { yes("prise_type_combo_ccs") }, PLUG_CHADEMO.takeIf { yes("prise_type_chademo") }
        )
        Charger(text("nom_enseigne").ifEmpty { text("nom_station") }, text("adresse_station"), lat, lon, kw, plugs)
    }
}

/** The file often lists one place twice, from the operator and from a platform. */
internal fun mergeChargers(chargers: List<Charger>): List<Charger> {
    val cells = HashMap<Pair<Int, Int>, MutableList<Int>>()
    val merged = mutableListOf<Charger>()
    for (charger in chargers) {
        val row = (charger.lat * 1000).roundToInt()
        val column = (charger.lon * 700).roundToInt()
        val same = (-1..1).asSequence()
            .flatMap { i -> (-1..1).asSequence().flatMap { j -> cells[row + i to column + j].orEmpty().asSequence() } }
            .firstOrNull { distanceKm(merged[it].lat, merged[it].lon, charger.lat, charger.lon) <= MERGE_KM }
        if (same == null) {
            cells.getOrPut(row to column) { mutableListOf() }.add(merged.size)
            merged.add(charger)
        } else {
            val old = merged[same]
            merged[same] = old.copy(kw = maxOf(old.kw, charger.kw), plugs = old.plugs + charger.plugs)
        }
    }
    return merged
}
