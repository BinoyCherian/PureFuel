package com.binoycherian.purefuel

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal object StationCache {
    const val SCHEMA_VERSION = 1
    // The official feed changes every 10 minutes; an hour saves data and stays current.
    const val MAX_AGE_MILLIS = 60L * 60L * 1000L

    fun encode(snapshot: StationCacheSnapshot): String {
        val stationArray = JSONArray()
        snapshot.stations.forEach { station ->
            val prices = JSONArray()
            station.prices.forEach { price ->
                prices.put(JSONObject()
                    .put("fuel", price.fuel)
                    .put("value", price.value)
                    .put("updated", price.updated))
            }
            val stock = JSONArray()
            station.outOfStock.forEach { stock.put(it) }
            stationArray.put(JSONObject()
                .put("id", station.id)
                .put("address", station.address)
                .put("city", station.city)
                .put("postcode", station.postcode)
                .put("lat", station.lat)
                .put("lon", station.lon)
                .put("prices", prices)
                .put("outOfStock", stock)
                .put("osmName", station.osmName)
                .put("osmBrand", station.osmBrand)
                .put("osmOperator", station.osmOperator))
        }
        return JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("fetchedAtMillis", snapshot.fetchedAtMillis)
            .put("stations", stationArray)
            .toString()
    }

    fun decode(raw: String): StationCacheSnapshot {
        val root = JSONObject(raw)
        require(root.getInt("schemaVersion") == SCHEMA_VERSION) { "Unsupported cache version" }
        val fetchedAt = root.getLong("fetchedAtMillis")
        val array = root.getJSONArray("stations")
        val stations = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val lat = item.getDouble("lat")
            val lon = item.getDouble("lon")
            require(lat.isFinite() && lat in -90.0..90.0 && lat != 0.0)
            require(lon.isFinite() && lon in -180.0..180.0 && lon != 0.0)
            val pricesJson = item.getJSONArray("prices")
            val prices = (0 until pricesJson.length()).map { priceIndex ->
                val price = pricesJson.getJSONObject(priceIndex)
                val value = price.getDouble("value")
                require(value.isFinite() && value > 0.0)
                FuelPrice(
                    price.getString("fuel"),
                    value,
                    price.optString("updated")
                )
            }
            val stockJson = item.getJSONArray("outOfStock")
            val stock = (0 until stockJson.length()).map { stockJson.getString(it) }.toSet()
            Station(
                item.getString("id"),
                item.optString("address"),
                item.optString("city"),
                item.optString("postcode"),
                lat,
                lon,
                prices,
                stock,
                item.optString("osmName").takeIf { it.isNotBlank() },
                item.optString("osmBrand").takeIf { it.isNotBlank() },
                item.optString("osmOperator").takeIf { it.isNotBlank() }
            )
        }
        require(stations.isNotEmpty()) { "Cache contains no stations" }
        return StationCacheSnapshot(stations, fetchedAt)
    }

    fun isStale(fetchedAtMillis: Long, nowMillis: Long): Boolean =
        fetchedAtMillis <= 0L || nowMillis - fetchedAtMillis >= MAX_AGE_MILLIS ||
            fetchedAtMillis > nowMillis + 5L * 60L * 1000L
}

internal class FileSnapshotStore(private val directory: File) : SnapshotStore {
    private val file = File(directory, "stations-cache.json")

    /** A damaged file is deleted, so that the next download replaces it. */
    override fun load(): StationCacheSnapshot? = runCatching {
        if (file.exists()) StationCache.decode(file.readText()) else null
    }.getOrElse {
        file.delete()
        null
    }

    override fun save(snapshot: StationCacheSnapshot) {
        val temporary = File(directory, "stations-cache.json.tmp")
        temporary.writeText(StationCache.encode(snapshot), Charsets.UTF_8)
        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}
