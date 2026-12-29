package com.binoycherian.purefuel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class TripPlannerTest {
    private fun station(id: String, lat: Double, lon: Double, price: Double) =
        Station(id, "", "", "", lat, lon, listOf(FuelPrice("Gazole", price, "")), emptySet())

    private fun along(id: String, km: Double, price: Double) =
        AlongStation(station(id, 45.0, 2.0, price), FuelPrice("Gazole", price, ""), km, 0.0)

    // Due north, about 111 km.
    private val route = Route(listOf(RoutePoint(45.0, 2.0), RoutePoint(45.5, 2.0), RoutePoint(46.0, 2.0)), 111.0, 80.0)

    @Test
    fun onlyStationsWithinTwoKilometresAreKeptInDrivingOrder() {
        val found = stationsAlongRoute(
            listOf(station("far", 45.5, 2.05, 1.0), station("second", 45.75, 2.01, 1.8), station("first", 45.25, 2.0, 1.9)),
            "Gazole", route
        )

        assertEquals(listOf("first", "second"), found.map { it.station.id })
        assertEquals(27.75, found[0].alongKm, 0.5)
    }

    @Test
    fun noStopWhenTheTankIsEnough() {
        val plan = planStops(listOf(along("a", 50.0, 1.5)), 200.0, 50.0, 6.0, 0.5, cheapestFirst)

        assertTrue(plan.stops.isEmpty())
        assertNull(plan.gapAfterKm)
    }

    @Test
    fun stopsAtTheCheapestStationBeforeTheReserve() {
        // 25 L in a 50 L tank at 10 L/100 km: 200 km before the 5 L reserve.
        val plan = planStops(
            listOf(along("early", 20.0, 1.0), along("cheap", 150.0, 1.6), along("dear", 190.0, 1.9)),
            400.0, 50.0, 10.0, 0.5, cheapestFirst
        )

        assertEquals(listOf("cheap"), plan.stops.map { it.at.station.id })
        assertEquals(40.0, plan.stops[0].amount, 0.001)
        assertNull(plan.gapAfterKm)
    }

    @Test
    fun aStretchWithoutStationsIsReported() {
        val plan = planStops(listOf(along("a", 150.0, 1.5)), 900.0, 50.0, 10.0, 0.5, cheapestFirst)

        assertEquals(150.0, plan.gapAfterKm!!, 0.001)
    }

    @Test
    fun nearlyEmptyUsesTheReserveToReachTheFirstStation() {
        val plan = planStops(listOf(along("near", 10.0, 1.9), along("later", 40.0, 1.0)), 300.0, 50.0, 10.0, 0.05, cheapestFirst)

        assertEquals("near", plan.stops.first().at.station.id)
        assertNull(plan.gapAfterKm)
    }

    private fun charger(name: String, km: Double, kw: Double) =
        AlongCharger(Charger(name, "", 45.0, 2.0, kw, setOf(PLUG_CCS)), km, 0.0)

    @Test
    fun electricStopsPreferPowerAndChargeToEightyPercent() {
        // 30 kWh in a 60 kWh battery at 20 kWh/100 km: 120 km before the 6 kWh reserve.
        val plan = planStops(
            listOf(charger("fast", 80.0, 150.0), charger("slow", 110.0, 50.0)),
            250.0, 60.0, 20.0, 0.5, fastestFirst(null), 0.8
        )

        assertEquals(listOf("fast"), plan.stops.map { it.at.charger.name })
        assertEquals(34.0, plan.stops[0].amount, 0.001)
    }

    @Test
    fun chargersDeclaredTwiceAreMerged() {
        val merged = mergeChargers(
            listOf(
                Charger("A", "", 45.0, 2.0, 50.0, setOf(PLUG_CCS)),
                Charger("A bis", "", 45.0002, 2.0, 150.0, setOf(PLUG_CHADEMO))
            )
        )

        assertEquals(150.0, merged.single().kw, 0.0)
        assertEquals(setOf(PLUG_CCS, PLUG_CHADEMO), merged.single().plugs)
    }

    @Test
    fun anOldPriceIsUsedOnlyWhenNothingElseIsInReach() {
        val now = LocalDateTime.of(2026, 12, 29, 9, 0)
        fun dated(id: String, km: Double, price: Double, updated: String) =
            AlongStation(station(id, 45.0, 2.0, price), FuelPrice("Gazole", price, updated), km, 0.0)
        val old = dated("old", 150.0, 1.4, "2026-11-01 08:00:00")
        val recent = dated("recent", 160.0, 1.8, "2026-12-28 08:00:00")

        val both = planFuelStops(listOf(old, recent), 400.0, 50.0, 10.0, 0.5, now)
        val onlyOld = planFuelStops(listOf(old), 400.0, 50.0, 10.0, 0.5, now)

        assertEquals(listOf("recent"), both.stops.map { it.at.station.id })
        assertEquals(listOf("old"), onlyOld.stops.map { it.at.station.id })
    }

    @Test
    fun motorwayServiceAreasOfTheOtherDirectionAreLeftOut() {
        // Driving north, east is on the right.
        val found = stationsAlongRoute(
            listOf(
                station("east", 45.25, 2.002, 1.8).copy(motorway = true),
                station("west", 45.5, 1.998, 1.5).copy(motorway = true),
                station("town", 45.75, 1.998, 1.6)
            ),
            "Gazole", route
        )

        assertEquals(listOf("east", "town"), found.map { it.station.id })
    }

    @Test
    fun theDetourIsWhatTheRoadAddsAroundTheStop() {
        val extra = detourKm(route, 50.0, RoutePoint(45.45, 2.01)) { from, _, to ->
            Route(listOf(from, to), 27.0, 0.0)
        }

        assertEquals(7.0, extra, 0.001)
    }
}
