package com.binoycherian.purefuel

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TripServicesInstrumentedTest {
    @Test
    fun placesAreReadWithTheirContext() {
        val places = parsePlaces(
            """{"features":[{"geometry":{"type":"Point","coordinates":[4.83,45.76]},
               "properties":{"label":"Lyon","context":"69, Rhône"}}]}"""
        )

        assertEquals(listOf(GeoPlace("Lyon (69, Rhône)", 45.76, 4.83)), places)
    }

    @Test
    fun routeIsReadAsLatitudeAndLongitude() {
        val route = parseRoute(
            """{"distance":465.2,"duration":270.5,
               "geometry":{"type":"LineString","coordinates":[[2.35,48.85],[4.83,45.76]]}}"""
        )

        assertEquals(RoutePoint(48.85, 2.35), route.points.first())
        assertEquals(465.2, route.km, 0.001)
    }

    @Test(expected = NoRouteException::class)
    fun answerWithoutARouteIsRejected() {
        parseRoute("""{"error":{"message":"No path found"}}""")
    }
}
