package com.binoycherian.purefuel

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollToIndex
import org.maplibre.android.maps.MapView
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Shows screens with fixed stations, so no GPS or live prices are needed. */
@RunWith(AndroidJUnit4::class)
class ResultsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun station(city: String, lat: Double, price: Double) = Station(
        city, "1 road", city, "75001", lat, 2.35, listOf(FuelPrice("Gazole", price, "2020-01-01 08:00:00")), emptySet()
    )

    private val stations = listOf(
        station("Neartown", 48.851, 1.9),
        station("Cheapville", 48.86, 1.6),
        station("Faraway", 48.94, 1.5) // about 10 km north
    )

    private var opened: Station? = null
    private var mapShown = false

    private fun show(
        width: Int = 360, height: Int = 2000, fontScale: Float = 1f, loading: Boolean = false,
        problem: Problem = Problem.NONE, data: List<Station> = stations, outsideFrance: Boolean = false
    ) {
        compose.setContent {
            var sort by remember { mutableStateOf(SortBy.PRICE) }
            var radius by remember { mutableIntStateOf(5) }
            // Half density, so that every node fits on the emulator screen and can be tapped.
            val density = LocalDensity.current.density * 0.5f
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                MaterialTheme {
                    Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).size(width.dp, height.dp)) {
                        HomeScreen(
                            vehicles = listOf(Vehicle("My car", "Car", "Gazole")), selected = 0,
                            nearby = nearbyStations(data, 48.85, 2.35, "Gazole", radius, sort), here = null,
                            hasStations = data.isNotEmpty(), outsideFrance = outsideFrance, loading = loading, updating = false,
                            status = "status", problem = problem, sortBy = sort, radiusKm = radius,
                            onSelect = {}, onAddVehicle = {}, onEditVehicle = {}, onRemoveVehicle = {},
                            onSort = { sort = it }, onRadius = { radius = it },
                            onRefresh = {}, onFixProblem = {}, onShowMap = { mapShown = true },
                            onOpenMap = { opened = it }, onOpenAbout = {}
                        )
                    }
                }
            }
        }
    }

    private fun top(city: String) = compose.onNodeWithText(city).getUnclippedBoundsInRoot().top

    @Test
    fun homeMapPlaceholderIsAlwaysVisibleBeforeLocationIsFound() {
        show(data = emptyList())
        compose.onNodeWithText("Your nearby map").assertExists()
    }

    @Test
    fun mapStaysVisibleWhileStationResultsScroll() {
        val many = (1..35).map { station("Town$it", 48.85 + it * 0.0001, 1.5 + it * 0.001) }
        show(data = many)
        compose.onNodeWithTag("results").performScrollToNode(hasText("Town25"))
        compose.onNodeWithText("Your nearby map").assertIsDisplayed()
    }

    @Test
    fun stationCardShowsOsmBrandAndFuelPumpIcon() {
        show(data = listOf(stations.first().copy(osmBrand = "TotalEnergies")))
        compose.onNodeWithText("TotalEnergies").assertExists()
        compose.onNodeWithContentDescription("Fuel station").assertExists()
    }

    @Test
    fun sortingChangesTheOrder() {
        show()
        assertTrue(top("Cheapville") < top("Neartown"))
        compose.onNodeWithText("Closest").performClick()
        assertTrue(top("Neartown") < top("Cheapville"))
    }

    @Test
    fun widerRadiusShowsFartherStations() {
        show()
        compose.onNodeWithText("Faraway").assertDoesNotExist()
        compose.onNodeWithText("20 km").performClick()
        compose.onNodeWithText("Faraway").assertExists()
    }

    @Test
    fun emptyRadiusAsksForAWiderOne() {
        show(data = listOf(stations[2]))
        compose.onNodeWithText("Try a wider radius", substring = true).assertExists()
    }

    @Test
    fun outsideFranceIsExplained() {
        show(outsideFrance = true)
        compose.onNodeWithText("only covers France", substring = true).assertExists()
    }

    @Test
    fun loadingDisablesSearch() {
        show(data = emptyList(), height = 600, loading = true)
        compose.onNodeWithText("FINDING NEARBY FUEL…").assertIsNotEnabled()
        compose.onNodeWithTag("progress").assertExists()
    }

    @Test
    fun deniedPermissionOffersSettings() {
        show(data = emptyList(), height = 600, problem = Problem.PERMISSION_DENIED)
        compose.onNodeWithText("Open settings").assertExists()
    }

    @Test
    fun problemIsExplainedBeforeAnyStationIsListed() {
        show(data = emptyList(), height = 600, problem = Problem.NO_FIX)
        compose.onNodeWithText("status").assertIsDisplayed()
    }

    @Test
    fun oldPricesAreFlagged() {
        show(data = listOf(stations[0]))
        compose.onNodeWithText("Old price:", substring = true).assertExists()
    }

    @Test
    fun tappingAStationAndTheMapButton() {
        show()
        compose.onNodeWithText("Expand map").performClick()
        compose.onNodeWithText("Neartown").performClick()
        compose.runOnIdle {
            assertTrue(mapShown)
            assertEquals("Neartown", opened?.id)
        }
    }

    @Test
    fun landscapeWithLargeTextKeepsResultsReachable() {
        show(width = 640, height = 360, fontScale = 2f)
        compose.onNodeWithTag("results").performScrollToNode(hasText("Neartown"))
        compose.onNodeWithText("Neartown").assertExists()
    }

    @Test
    fun resultsRemainReachableAcrossOrientationChanges() {
        val many = (10..39).map { station("Town$it", 48.85 + it * 0.0001, 1.5 + it * 0.001) }
        var landscape by mutableStateOf(false)
        compose.setContent {
            val density = LocalDensity.current.density * 0.5f
            CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
                MaterialTheme {
                    val size = if (landscape) Modifier.size(640.dp, 360.dp) else Modifier.size(360.dp, 600.dp)
                    Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).then(size)) {
                        HomeScreen(
                            vehicles = listOf(Vehicle("My car", "Car", "Gazole")), selected = 0,
                            nearby = nearbyStations(many, 48.85, 2.35, "Gazole", 5, SortBy.PRICE), here = null,
                            hasStations = true, outsideFrance = false, loading = false, updating = false,
                            status = "status", problem = Problem.NONE, sortBy = SortBy.PRICE, radiusKm = 5,
                            onSelect = {}, onAddVehicle = {}, onEditVehicle = {}, onRemoveVehicle = {},
                            onSort = {}, onRadius = {}, onRefresh = {}, onFixProblem = {}, onShowMap = {},
                            onOpenMap = {}, onOpenAbout = {}
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("results").performScrollToNode(hasText("Town25"))
        // Put that station at the top of the list: six items come before the first one.
        compose.onNodeWithText("Town25").assertIsDisplayed()

        compose.runOnIdle { landscape = true }
        // A width-class change may remeasure the list; verify the same item remains reachable.
        compose.onNodeWithTag("results").performScrollToNode(hasText("Town25"))
        compose.onNodeWithText("Town25").assertIsDisplayed()

        compose.runOnIdle { landscape = false }
        compose.onNodeWithTag("results").performScrollToNode(hasText("Town25"))
        compose.onNodeWithText("Town25").assertIsDisplayed()
    }

    @Test
    fun rotatingKeepsTheSameMap() {
        var landscape by mutableStateOf(false)
        lateinit var root: View
        compose.setContent {
            root = LocalView.current
            MaterialTheme {
                val size = if (landscape) Modifier.size(320.dp, 200.dp) else Modifier.size(200.dp, 320.dp)
                Box(size) { MapScreen(Fix(48.85, 2.35), emptyList(), "Gazole", onBack = {}, onDirections = {}) }
            }
        }
        fun find(view: View): MapView? = view as? MapView
            ?: (view as? ViewGroup)?.let { group ->
                (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) }
            }
        val before = compose.runOnIdle { find(root) }
        assertNotNull(before)
        compose.runOnIdle { landscape = true }
        compose.runOnIdle { assertSame(before, find(root)) }
    }

    @Test
    fun mapScreenOpensWithItsControls() {
        var back = false
        compose.setContent {
            MaterialTheme {
                MapScreen(Fix(48.85, 2.35), nearbyStations(stations, 48.85, 2.35, "Gazole", 20, SortBy.PRICE),
                    "Gazole", onBack = { back = true }, onDirections = {})
            }
        }
        compose.onNodeWithText("3 stations · Gazole").assertExists()
        compose.onNodeWithText("Tap a marker to see the station.").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnIdle { assertTrue(back) }
    }
}
