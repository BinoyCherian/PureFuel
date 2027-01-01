package com.binoycherian.purefuel

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import kotlin.math.*

internal data class FuelPrice(val fuel: String, val value: Double, val updated: String)

internal data class Station(
    val id: String, val address: String, val city: String, val postcode: String,
    val lat: Double, val lon: Double, val prices: List<FuelPrice>, val outOfStock: Set<String>,
    val osmName: String? = null, val osmBrand: String? = null, val osmOperator: String? = null,
    val osmLat: Double? = null, val osmLon: Double? = null,
    /** A motorway service area, as the feed declares it. */
    val motorway: Boolean = false
) {
    // The feed's position is often beside the forecourt; OpenStreetMap's is used for the pin when matched.
    val pinLat: Double get() = osmLat ?: lat
    val pinLon: Double get() = osmLon ?: lon
}

internal data class NearbyStation(
    val station: Station, val price: FuelPrice, val km: Double,
    /** Euros for the fill plus the fuel burned driving there and back; null without the vehicle's figures. */
    val cost: Double? = null,
    /** Shown on the map instead of the price. */
    val label: String? = null
)

internal enum class SortBy { PRICE, DISTANCE, COST }

/**
 * Reads the official instant feed. The XML declares its own encoding (ISO-8859-1),
 * so it is read from bytes and never decoded with a fixed charset.
 *
 * [now] uses the feed's format, "yyyy-MM-ddTHH:mm:ss", in French local time.
 */
internal fun parseStations(input: InputStream, now: String): List<Station> {
    val result = mutableListOf<Station>()
    val handler = object : DefaultHandler() {
        private var id = ""
        private var lat = 0.0
        private var lon = 0.0
        private var postcode = ""
        private var address = ""
        private var city = ""
        private var closed = false
        private var motorway = false
        private val prices = mutableListOf<FuelPrice>()
        private val outOfStock = mutableSetOf<String>()
        private val text = StringBuilder()

        // Never fetch anything the XML points to.
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        override fun startElement(uri: String?, localName: String?, qName: String?, a: Attributes) {
            text.setLength(0)
            when (qName) {
                "pdv" -> {
                    id = a.getValue("id").orEmpty()
                    lat = (a.getValue("latitude")?.toDoubleOrNull() ?: 0.0) / 100000.0
                    lon = (a.getValue("longitude")?.toDoubleOrNull() ?: 0.0) / 100000.0
                    postcode = a.getValue("cp").orEmpty()
                    motorway = a.getValue("pop") == "A"
                    address = ""; city = ""; closed = false
                    prices.clear(); outOfStock.clear()
                }
                "prix" -> {
                    val fuel = a.getValue("nom").orEmpty()
                    val value = a.getValue("valeur")?.replace(',', '.')?.toDoubleOrNull()
                    if (fuel.isNotBlank() && value != null && value.isFinite() && value > 0) {
                        prices.add(FuelPrice(normalizeFuel(fuel), value, a.getValue("maj").orEmpty()))
                    }
                }
                // "D" is a permanent closure, "T" a temporary one. Empty tags mean nothing.
                "fermeture" -> {
                    val type = a.getValue("type").orEmpty()
                    if (type == "D" || (type == "T" && isOngoing(a.getValue("debut"), a.getValue("fin"), now))) {
                        closed = true
                    }
                }
                "rupture" -> {
                    val fuel = a.getValue("nom").orEmpty()
                    if (fuel.isNotBlank() && isOngoing(a.getValue("debut"), a.getValue("fin"), now)) {
                        outOfStock.add(normalizeFuel(fuel))
                    }
                }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (qName) {
                "adresse" -> address = text.toString().trim()
                "ville" -> city = text.toString().trim()
                "pdv" -> if (!closed && id.isNotBlank() &&
                    lat in -90.0..90.0 && lon in -180.0..180.0 &&
                    lat != 0.0 && lon != 0.0
                ) {
                    result.add(Station(id, address, city, postcode, lat, lon, prices.toList(), outOfStock.toSet(), motorway = motorway))
                }
            }
        }
    }
    val factory = SAXParserFactory.newInstance()
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
    // Android's parser does not know these two names and throws.
    try {
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    } catch (_: Exception) {
    }
    try {
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
    } catch (_: Exception) {
    }
    factory.newSAXParser().parse(withDeclaredEncoding(input), handler)
    return result
}

// Android's parser assumes UTF-8 unless told otherwise, even when the XML declares its encoding.
private fun withDeclaredEncoding(input: InputStream): InputSource {
    val buffered = input.buffered()
    buffered.mark(200)
    val head = ByteArray(200)
    var size = 0
    while (size < head.size) {
        val read = buffered.read(head, size, head.size - size)
        if (read < 0) break
        size += read
    }
    buffered.reset()
    val declared = Regex("""<\?xml[^>]*encoding=["']([A-Za-z0-9._-]+)["']""")
        .find(String(head, 0, size, Charsets.ISO_8859_1))
    return InputSource(buffered).apply { encoding = declared?.groupValues?.get(1) ?: "UTF-8" }
}

private fun isOngoing(start: String?, end: String?, now: String): Boolean {
    fun clean(value: String?) = value.orEmpty().trim().replace(' ', 'T')
    val from = clean(start)
    val to = clean(end)
    return (from.isEmpty() || from <= now) && (to.isEmpty() || to > now)
}

internal fun normalizeFuel(raw: String): String = when (raw.trim().lowercase()) {
    "gazole", "gazole (b7)", "diesel" -> "Gazole"
    "sp95-e10", "e10" -> "SP95-E10"
    "sp98" -> "SP98"
    "sp95" -> "SP95"
    "e85" -> "E85"
    "gplc", "gpl" -> "GPLc"
    else -> raw.trim()
}

internal fun nearbyStations(
    stations: List<Station>, lat: Double, lon: Double, fuel: String,
    radiusKm: Int, sortBy: SortBy, consumption: Double? = null, fillLitres: Double? = null,
    now: LocalDateTime = franceNow()
): List<NearbyStation> {
    val inRange = stations.mapNotNull { station ->
        val price = station.prices.firstOrNull { it.fuel == fuel }
        if (price == null || fuel in station.outOfStock) return@mapNotNull null
        if (tooFarNorthOrSouth(lat, station.lat, radiusKm)) return@mapNotNull null
        val km = distanceKm(lat, lon, station.lat, station.lon)
        if (km > radiusKm) return@mapNotNull null
        val cost = if (consumption == null || fillLitres == null) null
        else price.value * (fillLitres + 2 * km * consumption / 100)
        NearbyStation(station, price, km, cost)
    }
    // An old price may be wrong, so by price or cost it comes after every recent one.
    val recentFirst = compareBy<NearbyStation> { isOld(it.price.updated, now) }
    val order = when (sortBy) {
        SortBy.PRICE -> recentFirst.thenBy { it.price.value }.thenBy { it.km }
        SortBy.DISTANCE -> compareBy<NearbyStation>({ it.km }, { it.price.value })
        // Without the vehicle's figures there is no cost, so this is the price order.
        SortBy.COST -> recentFirst.thenBy { it.cost ?: it.price.value }.thenBy { it.km }
    }
    // Every match, so that summaries are right; the list itself shows only the first ones.
    return inRange.sortedWith(order)
}

/**
 * Stations within [radiusKm] of a place looked at on the map, cheapest first. Their distances are still
 * measured from the user.
 */
internal fun stationsInArea(
    stations: List<Station>, centreLat: Double, centreLon: Double, hereLat: Double, hereLon: Double,
    fuel: String, radiusKm: Int
): List<NearbyStation> =
    nearbyStations(stations, centreLat, centreLon, fuel, radiusKm, SortBy.PRICE)
        .map { it.copy(km = distanceKm(hereLat, hereLon, it.station.lat, it.station.lon)) }

/** Whether the map has moved far enough from what is shown to be worth searching again. */
internal fun movedAway(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, radiusKm: Int) =
    distanceKm(fromLat, fromLon, toLat, toLon) > radiusKm / 3.0

/** A degree of latitude is over 111 km, so this never drops a station within [km]. */
internal fun tooFarNorthOrSouth(fromLat: Double, toLat: Double, km: Int) = abs(toLat - fromLat) * 111.0 > km

internal fun distanceKm(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
    val dLat = Math.toRadians(bLat - aLat)
    val dLon = Math.toRadians(bLon - aLon)
    val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2).pow(2)
    return 6371.0 * 2 * atan2(sqrt(a), sqrt(1 - a))
}

internal const val OLD_PRICE_DAYS = 7L

private val FEED_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
private fun priceTime(updated: String): LocalDateTime? =
    runCatching { LocalDateTime.parse(updated.trim().replace('T', ' '), FEED_DATE) }.getOrNull()

internal fun formatUpdated(updated: String): String =
    priceTime(updated)?.format(DateTimeFormatter.ofPattern("d MMM · HH:mm", Locale.getDefault())) ?: updated

/** Whole days since the price was declared, or null when the date cannot be read. */
internal fun priceAgeDays(updated: String, now: LocalDateTime): Long? =
    priceTime(updated)?.let { ChronoUnit.DAYS.between(it, now) }

internal fun isOld(updated: String, now: LocalDateTime) = (priceAgeDays(updated, now) ?: 0L) > OLD_PRICE_DAYS

/** The stations to mark "Lowest price": old prices count only when there is no recent one. */
internal fun lowestPriceIds(items: List<NearbyStation>, now: LocalDateTime = franceNow()): Set<String> {
    val counted = items.filterNot { isOld(it.price.updated, now) }.ifEmpty { items }
    val lowest = counted.minOfOrNull { it.price.value } ?: return emptySet()
    return counted.filter { it.price.value == lowest }.map { it.station.id }.toSet()
}

/** A `geo:` link. Coordinates are never written in scientific notation. */
internal fun mapUri(station: Station): String {
    val point = String.format(Locale.US, "%.6f,%.6f", station.pinLat, station.pinLon)
    val label = URLEncoder.encode(
        StationIdentity.displayName(station) ?: station.city.ifBlank { station.address }, "UTF-8"
    ).replace("+", "%20")
    return "geo:$point?q=$point($label)"
}

/** The stations as GeoJSON points for the map. */
internal fun stationsGeoJson(items: List<NearbyStation>): String {
    val features = items.joinToString(",") {
        val label = it.label ?: String.format(Locale.FRANCE, "%.3f €", it.price.value)
        """{"type":"Feature","properties":{"id":"${it.station.id.filter(Char::isLetterOrDigit)}","label":"$label"},""" +
            """"geometry":{"type":"Point","coordinates":[${it.station.pinLon},${it.station.pinLat}]}}"""
    }
    return """{"type":"FeatureCollection","features":[$features]}"""
}
