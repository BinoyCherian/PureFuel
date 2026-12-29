package com.binoycherian.purefuel

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal data class RoutePoint(val lat: Double, val lon: Double)

internal data class Route(val points: List<RoutePoint>, val km: Double, val minutes: Double)

/** A station near the route: [alongKm] from the start, [offKm] from the road in a straight line. */
internal data class AlongStation(val station: Station, val price: FuelPrice, val alongKm: Double, val offKm: Double)

internal data class Stop(val at: AlongStation, val litres: Double) {
    val cost: Double get() = litres * at.price.value
}

/** [gapAfterKm] is set when no station can be reached from that point of the route. */
internal data class TripPlan(val stops: List<Stop>, val gapAfterKm: Double? = null)

internal const val MAX_OFF_ROUTE_KM = 2.0
private const val RESERVE_SHARE = 0.10
private const val SPACING_KM = 0.3
private const val CHUNK = 50

private class Segment(val ax: Double, val ay: Double, val bx: Double, val by: Double, val from: Double, val to: Double)

private class Chunk(val segments: List<Segment>) {
    val minX = segments.minOf { min(it.ax, it.bx) } - MAX_OFF_ROUTE_KM
    val maxX = segments.maxOf { max(it.ax, it.bx) } + MAX_OFF_ROUTE_KM
    val minY = segments.minOf { min(it.ay, it.by) } - MAX_OFF_ROUTE_KM
    val maxY = segments.maxOf { max(it.ay, it.by) } + MAX_OFF_ROUTE_KM
}

/** Stations selling [fuel] within [MAX_OFF_ROUTE_KM] of the route, in driving order. */
internal fun stationsAlongRoute(stations: List<Station>, fuel: String, route: Route): List<AlongStation> {
    if (route.points.size < 2) return emptyList()
    // A flat projection is precise enough for distances of a few kilometres.
    val scaleX = 111.32 * cos(Math.toRadians(route.points.map { it.lat }.average()))
    val scaleY = 111.0

    var travelled = 0.0
    var previous = route.points.first()
    val kept = mutableListOf(previous to 0.0)
    route.points.drop(1).forEachIndexed { index, point ->
        travelled += distanceKm(previous.lat, previous.lon, point.lat, point.lon)
        previous = point
        // Thousands of close points would make the search slow.
        if (travelled - kept.last().second >= SPACING_KM || index == route.points.size - 2) kept.add(point to travelled)
    }
    // The routing service's length is the better one.
    val stretch = if (travelled > 0) route.km / travelled else 1.0
    val chunks = kept.zipWithNext { (a, from), (b, to) ->
        Segment(a.lon * scaleX, a.lat * scaleY, b.lon * scaleX, b.lat * scaleY, from * stretch, to * stretch)
    }.chunked(CHUNK) { Chunk(it.toList()) }

    return stations.mapNotNull { station ->
        val price = station.prices.firstOrNull { it.fuel == fuel }
        if (price == null || fuel in station.outOfStock) return@mapNotNull null
        val x = station.pinLon * scaleX
        val y = station.pinLat * scaleY
        var off = Double.MAX_VALUE
        var along = 0.0
        for (chunk in chunks) {
            if (x < chunk.minX || x > chunk.maxX || y < chunk.minY || y > chunk.maxY) continue
            for (s in chunk.segments) {
                val dx = s.bx - s.ax
                val dy = s.by - s.ay
                val length = dx * dx + dy * dy
                val t = if (length == 0.0) 0.0 else (((x - s.ax) * dx + (y - s.ay) * dy) / length).coerceIn(0.0, 1.0)
                val distance = hypot(x - s.ax - t * dx, y - s.ay - t * dy)
                if (distance < off) {
                    off = distance
                    along = s.from + t * (s.to - s.from)
                }
            }
        }
        if (off > MAX_OFF_ROUTE_KM) null else AlongStation(station, price, along, off)
    }.sortedBy { it.alongKm }
}

/**
 * Stops only when the tank would fall under its reserve. Each stop is the cheapest station in the second
 * half of what can still be driven, and fills the tank.
 */
internal fun planStops(
    candidates: List<AlongStation>, totalKm: Double, tankLitres: Double, consumption: Double, startShare: Double
): TripPlan {
    val perKm = consumption / 100
    val reserve = tankLitres * RESERVE_SHARE
    var position = 0.0
    var fuel = tankLitres * startShare
    val stops = mutableListOf<Stop>()
    while (true) {
        val reach = (fuel - reserve) / perKm
        if (position + reach >= totalKm) return TripPlan(stops)
        val ahead = candidates.filter { it.alongKm > position || (stops.isEmpty() && it.alongKm >= position) }
        val reachable = ahead.filter { it.alongKm - position + it.offKm <= reach }
        val best = if (reachable.isNotEmpty()) {
            reachable.filter { it.alongKm - position >= reach / 2 }.ifEmpty { reachable }
                .minWith(compareBy<AlongStation>({ it.price.value }, { -it.alongKm }))
        } else {
            // Starting nearly empty: the first station the reserve still reaches.
            ahead.filter { stops.isEmpty() && (it.alongKm + it.offKm) * perKm <= fuel }
                .minByOrNull { it.alongKm + it.offKm }
                ?: return TripPlan(stops, gapAfterKm = position)
        }
        val arrival = fuel - (best.alongKm - position + best.offKm) * perKm
        stops.add(Stop(best, (tankLitres - arrival).coerceIn(0.0, tankLitres)))
        position = best.alongKm
        fuel = tankLitres - best.offKm * perKm
    }
}
