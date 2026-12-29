package com.binoycherian.purefuel

import java.time.LocalDateTime
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal data class RoutePoint(val lat: Double, val lon: Double)

internal data class Route(val points: List<RoutePoint>, val km: Double, val minutes: Double)

/** A station near the route: [alongKm] from the start, [offKm] from the road in a straight line. */
internal data class AlongStation(
    val station: Station, val price: FuelPrice, override val alongKm: Double, override val offKm: Double
) : Reachable

/** Somewhere to stop near the route. */
internal interface Reachable {
    val alongKm: Double
    val offKm: Double
}

/** [amount] is in litres, or in kWh for an electric vehicle. */
internal data class Stop<T : Reachable>(val at: T, val amount: Double)

internal val Stop<AlongStation>.cost: Double get() = amount * at.price.value

/** [gapAfterKm] is set when nothing can be reached from that point of the route. */
internal data class TripPlan<T : Reachable>(val stops: List<Stop<T>>, val gapAfterKm: Double? = null)

/** The cheapest first, then the one furthest on. */
internal val cheapestFirst = compareBy<AlongStation>({ it.price.value }, { -it.alongKm })

internal const val MAX_OFF_ROUTE_KM = 2.0
private const val RESERVE_SHARE = 0.10
private const val SPACING_KM = 0.3
private const val CHUNK = 50
private const val SERVICE_AREA_KM = 0.6
private const val DETOUR_WINDOW_KM = 10.0
internal const val MAX_DETOUR_KM = 5.0

private class Segment(val ax: Double, val ay: Double, val bx: Double, val by: Double, val from: Double, val to: Double)

private class Chunk(val segments: List<Segment>) {
    val minX = segments.minOf { min(it.ax, it.bx) } - MAX_OFF_ROUTE_KM
    val maxX = segments.maxOf { max(it.ax, it.bx) } + MAX_OFF_ROUTE_KM
    val minY = segments.minOf { min(it.ay, it.by) } - MAX_OFF_ROUTE_KM
    val maxY = segments.maxOf { max(it.ay, it.by) } + MAX_OFF_ROUTE_KM
}

/**
 * Fuel stops on recent prices. An old price may be wrong, or the station closed, so old ones are used
 * only when the trip cannot be done without them.
 */
internal fun planFuelStops(
    candidates: List<AlongStation>, totalKm: Double, tankLitres: Double, consumption: Double, startShare: Double,
    now: LocalDateTime
): TripPlan<AlongStation> {
    fun old(at: AlongStation) = (priceAgeDays(at.price.updated, now) ?: 0L) > OLD_PRICE_DAYS
    fun plan(from: List<AlongStation>, prefer: Comparator<AlongStation>) =
        planStops(from, totalKm, tankLitres, consumption, startShare, prefer)
    val recent = plan(candidates.filterNot(::old), cheapestFirst)
    // Even then, a recent price wins over a cheaper old one.
    return if (recent.gapAfterKm == null) recent
    else plan(candidates, compareBy<AlongStation> { old(it) }.then(cheapestFirst))
}

/** The point [km] from the start of the route. */
internal fun pointAt(route: Route, km: Double): RoutePoint {
    val lengths = route.points.zipWithNext { a, b -> distanceKm(a.lat, a.lon, b.lat, b.lon) }
    var left = km * lengths.sum() / route.km
    lengths.forEachIndexed { index, length ->
        if (left <= length) {
            val a = route.points[index]
            val b = route.points[index + 1]
            val t = if (length == 0.0) 0.0 else (left / length).coerceAtLeast(0.0)
            return RoutePoint(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon))
        }
        left -= length
    }
    return route.points.last()
}

/**
 * Extra kilometres by road for going through [stop], which lies [alongKm] into the route. Only the part
 * around it is asked for. A station across the motorway or far from an exit gives a large figure.
 */
internal fun detourKm(
    route: Route, alongKm: Double, stop: RoutePoint, via: (RoutePoint, RoutePoint, RoutePoint) -> Route
): Double {
    val from = max(0.0, alongKm - DETOUR_WINDOW_KM)
    val to = min(route.km, alongKm + DETOUR_WINDOW_KM)
    val driven = via(pointAt(route, from), stop, pointAt(route, to)).km
    return max(0.0, driven - (to - from))
}

/** Finds where a point lies along the route. */
internal class RouteIndex(route: Route) {
    // A flat projection is precise enough for distances of a few kilometres.
    private val scaleX = 111.32 * cos(Math.toRadians(route.points.map { it.lat }.average()))
    private val scaleY = 111.0
    private val chunks: List<Chunk>

    init {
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
        chunks = kept.zipWithNext { (a, from), (b, to) ->
            Segment(a.lon * scaleX, a.lat * scaleY, b.lon * scaleX, b.lat * scaleY, from * stretch, to * stretch)
        }.chunked(CHUNK) { Chunk(it.toList()) }
    }

    /** [onRight] is the side of the road in the direction of travel. */
    data class Position(val alongKm: Double, val offKm: Double, val onRight: Boolean)

    /** Where the point lies, or null when further than [MAX_OFF_ROUTE_KM] from the route. */
    fun locate(lat: Double, lon: Double): Position? {
        val x = lon * scaleX
        val y = lat * scaleY
        var off = Double.MAX_VALUE
        var along = 0.0
        var right = true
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
                    right = dx * (y - s.ay) - dy * (x - s.ax) <= 0
                }
            }
        }
        return if (off > MAX_OFF_ROUTE_KM) null else Position(along, off, right)
    }
}

/** Stations selling [fuel] within [MAX_OFF_ROUTE_KM] of the route, in driving order. */
internal fun stationsAlongRoute(stations: List<Station>, fuel: String, route: Route): List<AlongStation> {
    if (route.points.size < 2) return emptyList()
    val index = RouteIndex(route)

    return stations.mapNotNull { station ->
        val price = station.prices.firstOrNull { it.fuel == fuel }
        if (price == null || fuel in station.outOfStock) return@mapNotNull null
        val at = index.locate(station.pinLat, station.pinLon) ?: return@mapNotNull null
        // France drives on the right: a service area on the left serves the other direction.
        if (station.motorway && !at.onRight && at.offKm < SERVICE_AREA_KM) return@mapNotNull null
        AlongStation(station, price, at.alongKm, at.offKm)
    }.sortedBy { it.alongKm }
}

/**
 * Stops only when the tank or battery would fall under its reserve. Each stop is the preferred place in the
 * second half of what can still be driven, and fills up to [fillShare] of the capacity.
 */
internal fun <T : Reachable> planStops(
    candidates: List<T>, totalKm: Double, capacity: Double, consumption: Double, startShare: Double,
    prefer: Comparator<in T>, fillShare: Double = 1.0
): TripPlan<T> {
    val perKm = consumption / 100
    val reserve = capacity * RESERVE_SHARE
    var position = 0.0
    var level = capacity * startShare
    val stops = mutableListOf<Stop<T>>()
    while (true) {
        val reach = (level - reserve) / perKm
        if (position + reach >= totalKm) return TripPlan(stops)
        val ahead = candidates.filter { it.alongKm > position || (stops.isEmpty() && it.alongKm >= position) }
        val reachable = ahead.filter { it.alongKm - position + it.offKm <= reach }
        val best = if (reachable.isNotEmpty()) {
            reachable.filter { it.alongKm - position >= reach / 2 }.ifEmpty { reachable }.minWith(prefer)
        } else {
            // Starting nearly empty: the first place the reserve still reaches.
            ahead.filter { stops.isEmpty() && (it.alongKm + it.offKm) * perKm <= level }
                .minByOrNull { it.alongKm + it.offKm }
                ?: return TripPlan(stops, gapAfterKm = position)
        }
        val arrival = level - (best.alongKm - position + best.offKm) * perKm
        val leaving = max(capacity * fillShare, arrival)
        stops.add(Stop(best, (leaving - arrival).coerceIn(0.0, capacity)))
        position = best.alongKm
        level = leaving - best.offKm * perKm
    }
}
