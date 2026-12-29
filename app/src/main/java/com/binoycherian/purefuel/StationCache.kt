package com.binoycherian.purefuel

import android.util.JsonReader
import android.util.JsonWriter
import java.io.File
import java.io.Reader
import java.io.StringReader
import java.io.StringWriter
import java.io.Writer
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal object StationCache {
    const val SCHEMA_VERSION = 1
    // The official feed changes every 10 minutes; an hour saves data and stays current.
    const val MAX_AGE_MILLIS = 60L * 60L * 1000L

    fun encode(snapshot: StationCacheSnapshot): String = StringWriter().also { write(snapshot, it) }.toString()

    fun decode(raw: String): StationCacheSnapshot = read(StringReader(raw))

    /** Writes one station at a time: the whole file is several megabytes. */
    fun write(snapshot: StationCacheSnapshot, output: Writer) {
        val json = JsonWriter(output)
        json.beginObject()
        json.name("schemaVersion").value(SCHEMA_VERSION.toLong())
        json.name("fetchedAtMillis").value(snapshot.fetchedAtMillis)
        json.name("stations").beginArray()
        snapshot.stations.forEach { json.station(it) }
        json.endArray()
        json.endObject()
        json.flush()
    }

    private fun JsonWriter.station(station: Station) {
        beginObject()
        name("id").value(station.id)
        name("address").value(station.address)
        name("city").value(station.city)
        name("postcode").value(station.postcode)
        name("lat").value(station.lat)
        name("lon").value(station.lon)
        name("prices").beginArray()
        station.prices.forEach {
            beginObject()
            name("fuel").value(it.fuel)
            name("value").value(it.value)
            name("updated").value(it.updated)
            endObject()
        }
        endArray()
        name("outOfStock").beginArray()
        station.outOfStock.forEach { value(it) }
        endArray()
        station.osmName?.let { name("osmName").value(it) }
        station.osmBrand?.let { name("osmBrand").value(it) }
        station.osmOperator?.let { name("osmOperator").value(it) }
        station.osmLat?.let { name("osmLat").value(it) }
        station.osmLon?.let { name("osmLon").value(it) }
        if (station.motorway) name("motorway").value(true)
        endObject()
    }

    fun read(input: Reader): StationCacheSnapshot {
        val json = JsonReader(input)
        var version: Int? = null
        var fetchedAt: Long? = null
        var stations: List<Station>? = null
        json.fields { name ->
            when (name) {
                "schemaVersion" -> version = json.nextInt()
                "fetchedAtMillis" -> fetchedAt = json.nextLong()
                "stations" -> stations = json.list { json.station() }
                else -> json.skipValue()
            }
        }
        require(version == SCHEMA_VERSION) { "Unsupported cache version" }
        val found = requireNotNull(stations)
        require(found.isNotEmpty()) { "Cache contains no stations" }
        return StationCacheSnapshot(found, requireNotNull(fetchedAt))
    }

    private fun JsonReader.fields(read: (String) -> Unit) {
        beginObject()
        while (hasNext()) read(nextName())
        endObject()
    }

    private fun <T> JsonReader.list(read: () -> T): List<T> {
        val result = mutableListOf<T>()
        beginArray()
        while (hasNext()) result.add(read())
        endArray()
        return result
    }

    private fun JsonReader.station(): Station {
        var id: String? = null
        var address = ""
        var city = ""
        var postcode = ""
        var lat = Double.NaN
        var lon = Double.NaN
        var prices: List<FuelPrice>? = null
        var stock: List<String>? = null
        var osmName: String? = null
        var osmBrand: String? = null
        var osmOperator: String? = null
        var osmLat: Double? = null
        var osmLon: Double? = null
        var motorway = false
        fields { name ->
            when (name) {
                "id" -> id = nextString()
                "address" -> address = nextString()
                "city" -> city = nextString()
                "postcode" -> postcode = nextString()
                "lat" -> lat = nextDouble()
                "lon" -> lon = nextDouble()
                "prices" -> prices = list { price() }
                "outOfStock" -> stock = list { nextString() }
                "osmName" -> osmName = nextString().takeIf { it.isNotBlank() }
                "osmBrand" -> osmBrand = nextString().takeIf { it.isNotBlank() }
                "osmOperator" -> osmOperator = nextString().takeIf { it.isNotBlank() }
                "osmLat" -> osmLat = nextDouble()
                "osmLon" -> osmLon = nextDouble()
                "motorway" -> motorway = nextBoolean()
                else -> skipValue()
            }
        }
        require(lat.isFinite() && lat in -90.0..90.0 && lat != 0.0)
        require(lon.isFinite() && lon in -180.0..180.0 && lon != 0.0)
        return Station(
            requireNotNull(id), address, city, postcode, lat, lon, requireNotNull(prices),
            requireNotNull(stock).toSet(), osmName, osmBrand, osmOperator, osmLat, osmLon, motorway
        )
    }

    private fun JsonReader.price(): FuelPrice {
        var fuel: String? = null
        var value = Double.NaN
        var updated = ""
        fields { name ->
            when (name) {
                "fuel" -> fuel = nextString()
                "value" -> value = nextDouble()
                "updated" -> updated = nextString()
                else -> skipValue()
            }
        }
        require(value.isFinite() && value > 0.0)
        return FuelPrice(requireNotNull(fuel), value, updated)
    }

    fun isStale(fetchedAtMillis: Long, nowMillis: Long): Boolean =
        fetchedAtMillis <= 0L || nowMillis - fetchedAtMillis >= MAX_AGE_MILLIS ||
            fetchedAtMillis > nowMillis + 5L * 60L * 1000L
}

internal class FileSnapshotStore(private val directory: File) : SnapshotStore {
    private val file = File(directory, "stations-cache.json")

    /** A damaged file is deleted, so that the next download replaces it. */
    override fun load(): StationCacheSnapshot? = runCatching {
        if (file.exists()) file.bufferedReader(Charsets.UTF_8).use { StationCache.read(it) } else null
    }.getOrElse {
        file.delete()
        null
    }

    override fun save(snapshot: StationCacheSnapshot) {
        val temporary = File(directory, "stations-cache.json.tmp")
        temporary.bufferedWriter(Charsets.UTF_8).use { StationCache.write(snapshot, it) }
        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}
