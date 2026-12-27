package com.binoycherian.purefuel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
