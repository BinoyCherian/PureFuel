package com.binoycherian.purefuel

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Shows the results list with fixed stations, so no GPS or network is needed. */
@RunWith(AndroidJUnit4::class)
class ResultsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun station(city: String, lat: Double, price: Double) = Station(
        city, "1 road", city, "75001", lat, 2.35, listOf(FuelPrice("Gazole", price, "2026-12-28 08:00:00")), emptySet()
    )

    private val stations = listOf(
        station("Neartown", 48.851, 1.9),
        station("Cheapville", 48.86, 1.6),
        station("Faraway", 48.94, 1.5) // about 10 km north
    )

    @Before
    fun showResults() {
        compose.setContent {
            var sort by remember { mutableStateOf(SortBy.PRICE) }
            var radius by remember { mutableStateOf(5) }
            MaterialTheme {
                HomeScreen(
                    vehicles = listOf(Vehicle("My car", "Car", "Gazole")), selected = 0,
                    nearby = nearbyStations(stations, 48.85, 2.35, "Gazole", radius, sort),
                    hasStations = true, loading = false, status = "", sortBy = sort, radiusKm = radius,
                    onSelect = {}, onAddVehicle = {}, onRemoveVehicle = {},
                    onSort = { sort = it }, onRadius = { radius = it },
                    onRefresh = {}, onOpenMap = {}, onOpenAbout = {}
                )
            }
        }
    }

    private fun top(city: String) = compose.onNodeWithText(city).getUnclippedBoundsInRoot().top

    @Test
    fun sortingChangesTheOrder() {
        compose.onNodeWithText("Cheapville").assertExists()
        assertTrue(top("Cheapville") < top("Neartown"))
        compose.onNodeWithText("Closest").performClick()
        assertTrue(top("Neartown") < top("Cheapville"))
    }

    @Test
    fun widerRadiusShowsFartherStations() {
        compose.onNodeWithText("Faraway").assertDoesNotExist()
        compose.onNodeWithText("20 km").performClick()
        compose.onNodeWithText("Faraway").assertExists()
    }
}
