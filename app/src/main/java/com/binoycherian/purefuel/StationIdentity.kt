package com.binoycherian.purefuel

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Best-effort station identity lookup using OpenStreetMap's Overpass API.
 * Official government station coordinates and prices remain authoritative.
 * OSM names/operators are only displayed when a nearby object matches closely.
 */
internal object StationIdentity {
    private const val ENDPOINT = "https://overpass-api.de/api/interpreter"
    private const val MATCH_LIMIT_METRES = 150.0

    internal data class Place(
        val lat: Double,
        val lon: Double,
        val name: String?,
        val brand: String?,
        val operator: String?
    )

    internal fun match(stations: List<Station>, places: List<Place>): List<Station> {
        if (stations.isEmpty() || places.isEmpty()) return stations
        return stations.map { station ->
            val closest = places.asSequence()
                .map { it to distanceMetres(station.lat, station.lon, it.lat, it.lon) }
                .filter { it.second <= MATCH_LIMIT_METRES }
                .minByOrNull { it.second }?.first
            if (closest == null) station else station.copy(
                osmName = closest.name?.takeIf { it.isNotBlank() } ?: station.osmName,
                osmBrand = closest.brand?.takeIf { it.isNotBlank() } ?: station.osmBrand,
                osmOperator = closest.operator?.takeIf { it.isNotBlank() } ?: station.osmOperator
            )
        }
    }

    /** Copies the names in [known] onto the same stations in [stations], so that new prices keep them. */
    internal fun carryOver(known: List<Station>, stations: List<Station>): List<Station> {
        val named = known.filter { displayName(it) != null }.associateBy { it.id }
        if (named.isEmpty()) return stations
        return stations.map { station ->
            val old = named[station.id] ?: return@map station
            station.copy(
                osmName = old.osmName ?: station.osmName,
                osmBrand = old.osmBrand ?: station.osmBrand,
                osmOperator = old.osmOperator ?: station.osmOperator
            )
        }
    }

    /** One bounded query for the user's search area, never one request per station. */
    internal fun enrich(stations: List<Station>, latitude: Double, longitude: Double, radiusKm: Int = 50): List<Station> {
        val candidates = stations.filter { distanceMetres(latitude, longitude, it.lat, it.lon) <= radiusKm * 1000.0 }
        if (candidates.isEmpty()) return stations
        val query = """
            [out:json][timeout:20];
            (
              node(around:${radiusKm * 1000},${latitude},${longitude})[amenity=fuel];
              way(around:${radiusKm * 1000},${latitude},${longitude})[amenity=fuel];
              relation(around:${radiusKm * 1000},${latitude},${longitude})[amenity=fuel];
            );
            out center tags;
        """.trimIndent()
        val places = request(query)
        val matched = match(candidates, places).associateBy { it.id }
        return stations.map { matched[it.id] ?: it }
    }

    internal fun request(query: String): List<Place> {
        val connection = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10000
            connection.readTimeout = 25000
            connection.doOutput = true
            connection.setRequestProperty("User-Agent", "PureFuel-Android/0.2 (open-source fuel price app)")
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            val body = "data=" + URLEncoder.encode(query, "UTF-8")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            // A failure must not look like "no stations", or it would not be tried again.
            if (connection.responseCode !in 200..299) throw IOException("Overpass ${connection.responseCode}")
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            // Overpass reports timeouts with status 200 and a remark.
            if (root.optString("remark").contains("error", true)) throw IOException("Overpass query failed")
            val elements = root.optJSONArray("elements") ?: throw IOException("Overpass sent no elements")
            return (0 until elements.length()).mapNotNull { index ->
                val item = elements.optJSONObject(index) ?: return@mapNotNull null
                val tags = item.optJSONObject("tags") ?: return@mapNotNull null
                val center = item.optJSONObject("center")
                val lat = item.optDouble("lat", center?.optDouble("lat", Double.NaN) ?: Double.NaN)
                val lon = item.optDouble("lon", center?.optDouble("lon", Double.NaN) ?: Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) return@mapNotNull null
                fun tag(key: String) = tags.optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }
                val name = tag("name")
                val brand = tag("brand")
                val operator = tag("operator")
                if (name == null && brand == null && operator == null) null
                else Place(lat, lon, name, brand, operator)
            }
        } finally {
            connection.disconnect()
        }
    }

    internal fun displayName(station: Station): String? =
        station.osmBrand ?: station.osmName ?: station.osmOperator

    private fun distanceMetres(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val lat = Math.toRadians(bLat - aLat)
        val lon = Math.toRadians(bLon - aLon)
        val a = kotlin.math.sin(lat / 2) * kotlin.math.sin(lat / 2) +
            kotlin.math.cos(Math.toRadians(aLat)) * kotlin.math.cos(Math.toRadians(bLat)) *
            kotlin.math.sin(lon / 2) * kotlin.math.sin(lon / 2)
        return 6371000.0 * 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
    }
}
