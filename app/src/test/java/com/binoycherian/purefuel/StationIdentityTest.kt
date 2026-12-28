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

    @Test fun onePlaceNamesOnlyTheClosestStation() {
        val near = station()
        val other = station(lat = 48.8572).copy(id = "456")
        val places = listOf(StationIdentity.Place(48.8566, 2.3522, "Name", null, null))

        val result = StationIdentity.match(listOf(other, near), places)

        assertNull(result[0].osmName)
        assertEquals("Name", result[1].osmName)
    }

    @Test fun namesAreOnlyLookedUpAgainAfterMovingOrAWeek() {
        val day = 24L * 60 * 60 * 1000
        fun needed(lat: Double, age: Long) =
            StationIdentity.needsLookup(48.85, 2.35, 0L, lat, 2.35, age, true)
        assertEquals(false, needed(48.86, day))
        assertEquals(true, needed(49.0, day))
        assertEquals(true, needed(48.85, 7 * day))
    }

    @Test
    fun matchedStationIsPinnedAtTheOpenStreetMapPosition() {
        val station = Station("1", "", "", "", 48.8566, 2.3522, emptyList(), emptySet())
        val place = StationIdentity.Place(48.8570, 2.3525, "Name", null, null)

        val result = StationIdentity.match(listOf(station), listOf(place)).single()

        assertEquals("geo:48.857000,2.352500?q=48.857000,2.352500(Name)", mapUri(result))
        assertEquals(48.8566, result.lat, 0.0)
    }
}
