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

class SavedPlacesTest {
    private val direct = Executor { it.run() }
    private val trip = TripModel(direct, direct, search = { emptyList() })
    private val home = GeoPlace("1 Rue A (Lyon)", 45.76, 4.83)

    @Test fun keepsAChosenShortcutOutOfTheRecentPlaces() {
        trip.open(TripEnd.TO)
        trip.setShortcut(Shortcut.HOME)
        trip.choose(home)

        assertEquals(home, trip.places.home)
        assertEquals(emptyList<GeoPlace>(), trip.places.recent)
        assertEquals(home, trip.state.toPlace)
        assertNull(trip.state.searching)
    }

    @Test fun keepsTheLatestFivePlacesOnce() {
        val places = (1..6).fold(SavedPlaces()) { saved, i -> saved.used(GeoPlace("$i", 0.0, 0.0)) }
            .used(GeoPlace("4", 0.0, 0.0))

        assertEquals(listOf("4", "6", "5", "3", "2"), places.recent.map { it.label })
    }
}

class LeavingTheSearchTest {
    private val direct = Executor { it.run() }
    private val trip = TripModel(direct, direct, search = { emptyList() })
    private val paris = GeoPlace("Paris", 48.85, 2.35)

    private fun chooseParis() {
        trip.open(TripEnd.TO)
        trip.choose(paris)
        trip.open(TripEnd.TO)
    }

    @Test fun keepsTheDestinationWhenHalfTypedTextIsLeft() {
        chooseParis()
        trip.type(TripEnd.TO, "Lyo")
        trip.closeSearch()

        assertEquals(paris, trip.state.toPlace)
        assertEquals("Paris", trip.state.to)
    }

    @Test fun keepsTheDestinationWhenSettingHomeIsLeft() {
        chooseParis()
        trip.setShortcut(Shortcut.HOME)
        trip.closeSearch()

        assertEquals(paris, trip.state.toPlace)
    }

    @Test fun keepsAnEmptiedField() {
        chooseParis()
        trip.type(TripEnd.TO, "")
        trip.closeSearch()

        assertNull(trip.state.toPlace)
        assertEquals("", trip.state.to)
    }
}
