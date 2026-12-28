package com.binoycherian.purefuel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StationIdentityTest {
    private fun station(lat: Double = 48.8566, lon: Double = 2.3522) = Station(
        id = "123", address = "10 rue de Rivoli", city = "Paris", postcode = "75001",
        lat = lat, lon = lon,
        prices = listOf(FuelPrice("Gazole", 1.72, "2026-12-28 10:00:00")),
        outOfStock = emptySet()
    )

    @Test fun usesNearestOsmIdentityWithinMatchingRadius() {
        val original = station()
        val places = listOf(
            StationIdentity.Place(48.85665, 2.35225, "Shop name", "Example brand", "Example operator"),
            StationIdentity.Place(48.8600, 2.3600, "Unrelated station", "Wrong brand", null)
        )

        val enriched = StationIdentity.match(listOf(original), places).single()

        assertEquals("Shop name", enriched.osmName)
        assertEquals("Example brand", enriched.osmBrand)
        assertEquals("Example operator", enriched.osmOperator)
        assertEquals("Example brand", StationIdentity.displayName(enriched))
    }

    @Test fun doesNotInventIdentityWhenOsmObjectIsTooFarAway() {
        val original = station()
        val places = listOf(StationIdentity.Place(48.86, 2.36, "Other place", "Other brand", null))

        val result = StationIdentity.match(listOf(original), places).single()

        assertNull(result.osmName)
        assertNull(result.osmBrand)
        assertNull(StationIdentity.displayName(result))
    }

    @Test fun keepsOfficialStationWhenNoOsmMatches() {
        val original = station()
        assertEquals(listOf(original), StationIdentity.match(listOf(original), emptyList()))
    }

}
