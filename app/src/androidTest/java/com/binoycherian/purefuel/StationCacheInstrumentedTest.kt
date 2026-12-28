package com.binoycherian.purefuel

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StationCacheInstrumentedTest {
    @Test
    fun jsonCacheRoundTripsStationPricesAndAvailability() {
        val original = StationCacheSnapshot(
            stations = listOf(
                Station(
                    id = "12345",
                    address = "1 rue de l'Église",
                    city = "Évry",
                    postcode = "91000",
                    lat = 48.85,
                    lon = 2.35,
                    prices = listOf(
                        FuelPrice("Gazole", 1.729, "2026-12-28 08:00:00"),
                        FuelPrice("SP95-E10", 1.689, "2026-12-28 08:05:00")
                    ),
                    outOfStock = setOf("SP98"),
                    osmName = "Station Paris",
                    osmBrand = "Example",
                    osmOperator = "Example operator",
                    osmLat = 48.857,
                    osmLon = 2.3525
                )
            ),
            fetchedAtMillis = 1_798_450_000_000L
        )

        val decoded = StationCache.decode(StationCache.encode(original))

        assertEquals(original, decoded)
    }

    @Test
    fun stationsWithoutNamesRoundTrip() {
        val station = Station("1", "", "", "", 48.85, 2.35, emptyList(), emptySet())
        val original = StationCacheSnapshot(listOf(station), 1L)

        assertEquals(original, StationCache.decode(StationCache.encode(original)))
    }

    @Test
    fun cacheIsFreshUntilOneHourHasPassed() {
        val fetchedAt = 1_798_450_000_000L

        assertFalse(StationCache.isStale(fetchedAt, fetchedAt + StationCache.MAX_AGE_MILLIS - 1))
        assertTrue(StationCache.isStale(fetchedAt, fetchedAt + StationCache.MAX_AGE_MILLIS))
        assertTrue(StationCache.isStale(fetchedAt, fetchedAt + StationCache.MAX_AGE_MILLIS + 1))
    }

    @Test(expected = Exception::class)
    fun cacheRejectsUnsupportedSchemaVersion() {
        StationCache.decode("""{"schemaVersion":99,"fetchedAtMillis":1,"stations":[]}""")
    }
}
