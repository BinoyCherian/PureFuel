package com.binoycherian.purefuel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

private const val NOW = "2026-12-28T12:00:00"

class StationsTest {
    private fun station(
        id: String,
        extra: String = "",
        price: String = "1.700",
        latitude: String = "4885000",
        longitude: String = "235000"
    ) = """
        <pdv id="$id" latitude="$latitude" longitude="$longitude" cp="75001">
          <adresse>1 rue de l'Église</adresse><ville>Évry</ville>
          <prix nom="Gazole" valeur="$price" maj="2026-12-28 08:00:00"/>
          $extra
        </pdv>
    """

    private fun parse(vararg stations: String) = parseStations(
        """<?xml version="1.0" encoding="ISO-8859-1"?><pdv_liste>${stations.joinToString("")}</pdv_liste>"""
            .toByteArray(Charsets.ISO_8859_1).inputStream(),
        NOW
    )

    @Test fun bestValueCountsTheDriveThereAndBack() {
        // The far station is 3 cents cheaper but about 11 km away.
        val stations = parse(
            station("near", price = "1.730"),
            station("far", price = "1.700", latitude = "4895000")
        )
        fun order(fillLitres: Double?) = nearbyStations(
            stations, 48.85, 2.35, "Gazole", 20, SortBy.COST, 6.0, fillLitres
        ).map { it.station.id }

        assertEquals(listOf("near", "far"), order(40.0))
        assertEquals(listOf("far", "near"), order(200.0))
        // Without both figures there is no cost, so the price decides.
        assertEquals(listOf("far", "near"), order(null))
    }

    @Test fun neverReadsExternalEntities() {
        val secret = java.io.File.createTempFile("secret", ".txt").apply { writeText("SECRET"); deleteOnExit() }
        val xml = """<?xml version="1.0"?><!DOCTYPE pdv_liste [<!ENTITY x SYSTEM "${secret.toURI()}">]>
            <pdv_liste><pdv id="1" latitude="4885000" longitude="235000"><ville>&x;</ville></pdv></pdv_liste>"""
        val result = runCatching { parseStations(xml.byteInputStream(), NOW) }
        // Rejecting the document and leaving the entity empty are both safe.
        assertTrue(result.getOrNull().orEmpty().none { "SECRET" in it.city })
    }

    @Test fun readsAccentsAndCoordinates() {
        val station = parse(station("1")).single()
        assertEquals("Évry", station.city)
        assertEquals("1 rue de l'Église", station.address)
        assertEquals(48.85, station.lat, 0.00001)
        assertEquals(2.35, station.lon, 0.00001)
    }

    @Test fun rejectsMissingIdsAndOutOfRangeCoordinates() {
        val stations = parse(
            station(""),
            station("bad-latitude", latitude = "9100000"),
            station("bad-longitude", longitude = "18100000"),
            station("valid")
        )
        assertEquals(listOf("valid"), stations.map { it.id })
    }

    @Test fun ignoresMalformedZeroAndInfinitePrices() {
        val stations = parse(
            station("bad", price = "not-a-number"),
            station("zero", price = "0"),
            station("infinite", price = "Infinity")
        )
        assertTrue(stations.all { it.prices.isEmpty() })
    }

    @Test fun normalizesSupportedFuelNames() {
        assertEquals("Gazole", normalizeFuel("Diesel"))
        assertEquals("Gazole", normalizeFuel("Gazole (B7)"))
        assertEquals("SP95-E10", normalizeFuel("E10"))
        assertEquals("SP95-E10", normalizeFuel("SP95-E10"))
        assertEquals("SP95", normalizeFuel("SP95"))
        assertEquals("SP98", normalizeFuel("SP98"))
        assertEquals("E85", normalizeFuel("E85"))
        assertEquals("GPLc", normalizeFuel("GPL"))
        assertEquals("GPLc", normalizeFuel("GPLc"))
    }

    @Test fun onlyCurrentClosuresHideAStation() {
        val ids = parse(
            station("empty", "<fermeture/>"),
            station("over", """<fermeture type="T" debut="2026-01-01T00:00:00" fin="2026-02-01T00:00:00"/>"""),
            station("temporary", """<fermeture type="T" debut="2026-12-01T00:00:00" fin=""/>"""),
            station("definitive", """<fermeture type="D" debut="2025-01-01T00:00:00" fin=""/>""")
        ).map { it.id }
        assertEquals(listOf("empty", "over"), ids)
    }

    @Test fun endedShortageIsIgnored() {
        val stations = parse(
            station("1", """<rupture nom="Gazole" debut="2026-01-01T00:00:00" fin="2026-01-02T00:00:00"/>"""),
            station("2", """<rupture nom="Gazole" debut="2026-12-27T00:00:00" fin=""/>""")
        )
        assertEquals(emptySet<String>(), stations[0].outOfStock)
        assertEquals(setOf("Gazole"), stations[1].outOfStock)
    }

    @Test fun activeShortageIsExcludedFromNearbyResults() {
        val station = parse(
            station("available"),
            station("out-of-stock", """<rupture nom="Gazole" debut="2026-12-27T00:00:00" fin=""/>""")
        )
        val results = nearbyStations(station, 48.85, 2.35, "Gazole", 10, SortBy.PRICE)
        assertEquals(listOf("available"), results.map { it.station.id })
    }

    @Test fun sortsByPriceOrDistanceWithinRadius() {
        val stations = parse(
            station("near", price = "1.900"),
            station("cheap", price = "1.600", latitude = "4890000"),
            station("far", price = "1.000", latitude = "4985000")
        )
        fun ids(sort: SortBy) = nearbyStations(stations, 48.85, 2.35, "Gazole", 10, sort).map { it.station.id }
        assertEquals(listOf("cheap", "near"), ids(SortBy.PRICE))
        assertEquals(listOf("near", "cheap"), ids(SortBy.DISTANCE))
    }

    @Test fun oldPricesNeverRankAsCheapest() {
        val stations = parse(
            station("recent", price = "1.800"),
            station("old", price = "1.500").replace("2026-12-28 08:00:00", "2026-12-01 08:00:00")
        )
        val now = LocalDateTime.of(2026, 12, 28, 12, 0)
        val found = nearbyStations(stations, 48.85, 2.35, "Gazole", 10, SortBy.PRICE, now = now)
        assertEquals(listOf("recent", "old"), found.map { it.station.id })
        assertEquals(setOf("recent"), lowestPriceIds(found, now))
        // With nothing recent, the cheapest old price is still marked.
        assertEquals(setOf("old"), lowestPriceIds(found.drop(1), now))
    }

    @Test fun futureClosureAndShortageAreIgnored() {
        val station = parse(station("1",
            """<fermeture type="T" debut="2027-01-01T00:00:00" fin=""/>
               <rupture nom="Gazole" debut="2027-01-01T00:00:00" fin=""/>""")).single()
        assertEquals(emptySet<String>(), station.outOfStock)
    }

    @Test fun selectedFuelSkipsMissingAndOutOfStock() {
        val stations = parse(
            station("ok"),
            station("out", """<rupture nom="Gazole" debut="2026-12-01T00:00:00" fin=""/>"""),
            station("other").replace("Gazole", "SP98")
        )
        fun ids(fuel: String) = nearbyStations(stations, 48.85, 2.35, fuel, 10, SortBy.PRICE).map { it.station.id }
        assertEquals(listOf("ok"), ids("Gazole"))
        assertEquals(listOf("other"), ids("SP98"))
    }

    @Test fun cheapestIsNotLostBeyondThirtyStations() {
        val near = (1..35).map { station("n$it", price = "1.900") }
        val cheap = station("cheap", price = "1.500", latitude = "4890000")
        val found = nearbyStations(parse(*(near + cheap).toTypedArray()), 48.85, 2.35, "Gazole", 10, SortBy.DISTANCE)
        assertEquals(36, found.size)
        assertEquals(1.5, found.minOf { it.price.value }, 0.0001)
    }

    @Test fun equalPricesSortByDistance() {
        val stations = parse(station("far", latitude = "4890000"), station("near"))
        val ids = nearbyStations(stations, 48.85, 2.35, "Gazole", 10, SortBy.PRICE).map { it.station.id }
        assertEquals(listOf("near", "far"), ids)
    }

    @Test fun priceAgeAndDateAreReadable() {
        val now = LocalDateTime.of(2026, 12, 28, 12, 0)
        assertEquals(10L, priceAgeDays("2026-12-18 08:00:00", now))
        assertEquals(null, priceAgeDays("unknown", now))
        assertEquals("unknown", formatUpdated("unknown"))
    }

    @Test fun mapLinkEncodesCityAndAvoidsExponents() {
        val station = parse(station("1")).single().copy(lon = 0.00001, city = "Saint Lô (A)")
        assertEquals("geo:48.850000,0.000010?q=48.850000,0.000010(Saint%20L%C3%B4%20%28A%29)", mapUri(station))
    }

    @Test fun mapDataHasOnePointPerStation() {
        val json = stationsGeoJson(nearbyStations(parse(station("1")), 48.85, 2.35, "Gazole", 10, SortBy.PRICE))
        assertTrue(json.contains(""""id":"1""""))
        assertTrue(json.contains(""""coordinates":[2.35,48.85]"""))
    }

    @Test fun searchedAreaIsCheapestFirstWithDistancesFromTheUser() {
        fun station(id: String, lat: Double, price: Double) = Station(
            id, "", "", "", lat, 4.85, listOf(FuelPrice("Gazole", price, "")), emptySet()
        )
        val all = listOf(station("home", 48.85, 1.5), station("dear", 45.75, 1.8), station("cheap", 45.76, 1.6))
        val found = stationsInArea(all, 45.75, 4.85, 48.85, 4.85, "Gazole", 10)
        assertEquals(listOf("cheap", "dear"), found.map { it.station.id })
        assertEquals(distanceKm(48.85, 4.85, 45.76, 4.85), found.first().km, 0.001)
    }

    @Test fun aSmallMoveOfTheMapOffersNoSearch() {
        assertFalse(movedAway(48.85, 2.35, 48.86, 2.35, 10))
        assertTrue(movedAway(48.85, 2.35, 48.90, 2.35, 10))
    }
}
