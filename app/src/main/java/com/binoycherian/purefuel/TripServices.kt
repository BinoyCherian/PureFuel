package com.binoycherian.purefuel

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Address search and routing by IGN's Géoplateforme, the French public map service. No key is needed. */

internal data class GeoPlace(val label: String, val lat: Double, val lon: Double)

/** The service answered, but has no route. */
internal class NoRouteException : IOException("No route")

private const val SEARCH_URL = "https://data.geopf.fr/geocodage/search"
private const val ROUTE_URL = "https://data.geopf.fr/navigation/itineraire"
// The first is the fast one; the second is tried if it is refused.
private val ROUTE_ENGINES = listOf("bdtopo-osrm", "bdtopo-valhalla")

private fun <T> get(url: String, read: (Int, String) -> T): T {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", "PureFuel-Android/0.2 (open-source fuel price app)")
        val code = connection.responseCode
        val body = if (code in 200..299) connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } else ""
        return read(code, body)
    } finally {
        connection.disconnect()
    }
}

internal fun searchPlaces(query: String): List<GeoPlace> =
    get("$SEARCH_URL?q=${URLEncoder.encode(query.trim().take(200), "UTF-8")}&limit=5&autocomplete=1") { code, body ->
        if (code !in 200..299) throw IOException("Address search $code")
        parsePlaces(body)
    }

internal fun parsePlaces(body: String): List<GeoPlace> {
    val features = JSONObject(body).optJSONArray("features") ?: return emptyList()
    return (0 until features.length()).mapNotNull { index ->
        val feature = features.optJSONObject(index) ?: return@mapNotNull null
        val properties = feature.optJSONObject("properties") ?: return@mapNotNull null
        val point = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
        val label = properties.optString("label")
        val lon = point.optDouble(0)
        val lat = point.optDouble(1)
        if (label.isBlank() || !lat.isFinite() || !lon.isFinite()) return@mapNotNull null
        // Many towns share a name; the context says which one this is.
        val context = properties.optString("context")
        GeoPlace(if (context.isBlank()) label else "$label ($context)", lat, lon)
    }
}

internal fun fetchRoute(from: RoutePoint, to: RoutePoint): Route = requestRoute(from, to, null)

internal fun fetchRouteVia(from: RoutePoint, via: RoutePoint, to: RoutePoint): Route = requestRoute(from, to, via)

private fun requestRoute(from: RoutePoint, to: RoutePoint, via: RoutePoint?): Route {
    val through = if (via == null) "" else "&intermediates=${via.lon},${via.lat}"
    var failure: IOException = NoRouteException()
    for (engine in ROUTE_ENGINES) {
        val url = "$ROUTE_URL?resource=$engine&start=${from.lon},${from.lat}&end=${to.lon},${to.lat}" +
            "&profile=car&optimization=fastest&geometryFormat=geojson&getSteps=false" +
            "&distanceUnit=kilometer&timeUnit=minute$through"
        try {
            return get(url) { code, body ->
                when {
                    code in 200..299 -> parseRoute(body)
                    code in 400..499 && code != 429 -> throw NoRouteException()
                    else -> throw IOException("Routing $code")
                }
            }
        } catch (e: NoRouteException) {
            failure = e
        }
    }
    throw failure
}

internal fun parseRoute(body: String): Route {
    val root = JSONObject(body)
    val line = root.optJSONObject("geometry")?.optJSONArray("coordinates") ?: throw NoRouteException()
    val points = (0 until line.length()).mapNotNull { index ->
        val point = line.optJSONArray(index) ?: return@mapNotNull null
        val lon = point.optDouble(0)
        val lat = point.optDouble(1)
        if (lat.isFinite() && lon.isFinite()) RoutePoint(lat, lon) else null
    }
    val km = root.optDouble("distance")
    if (points.size < 2 || !km.isFinite() || km <= 0) throw NoRouteException()
    return Route(points, km, root.optDouble("duration", 0.0))
}
