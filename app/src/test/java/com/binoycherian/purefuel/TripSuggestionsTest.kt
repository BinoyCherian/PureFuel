package com.binoycherian.purefuel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.Executor

class TripSuggestionsTest {
    private val paris = GeoPlace("Paris", 48.85, 2.35)
    private val asked = mutableListOf<String>()
    private val direct = Executor { it.run() }
    private val trip = TripModel(direct, direct, search = { asked += it; listOf(paris) })

    @Test fun proposesPlacesFromThreeLetters() {
        trip.type(TripEnd.TO, "Pa")
        trip.suggest(TripEnd.TO)
        assertEquals(emptyList<String>(), asked)

        trip.type(TripEnd.TO, "Par")
        trip.suggest(TripEnd.TO)
        assertEquals(listOf(paris), trip.state.choices)
        assertEquals(TripEnd.TO, trip.state.choosing)
    }

    @Test fun doesNotProposeAgainOnceAPlaceIsChosen() {
        trip.type(TripEnd.TO, "Par")
        trip.suggest(TripEnd.TO)
        trip.choose(paris)
        trip.suggest(TripEnd.TO)

        assertEquals(listOf("Par"), asked)
        assertNull(trip.state.choosing)
    }
}
