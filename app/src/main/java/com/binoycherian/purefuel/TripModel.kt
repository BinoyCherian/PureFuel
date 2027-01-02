package com.binoycherian.purefuel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.Executor

internal enum class TripProblem { NONE, NO_PLACE, NO_ROUTE, NETWORK }

internal enum class TripEnd { FROM, TO }

internal data class TripState(
    val from: String = "",
    val to: String = "",
    /** Null with an empty [from] means the user's position. */
    val fromPlace: GeoPlace? = null,
    val toPlace: GeoPlace? = null,
    val choosing: TripEnd? = null,
    /** The end whose search screen is open. */
    val searching: TripEnd? = null,
    /** Set while the next place chosen is to be kept as Home or Work. */
    val saving: Shortcut? = null,
    /** What the searched end held before, put back if the search is left without a choice. */
    val before: Pair<String, GeoPlace?>? = null,
    val choices: List<GeoPlace> = emptyList(),
    /** How full the tank is at the start. */
    val startShare: Float = 0.5f,
    val motorwayOnly: Boolean = false,
    val busy: Boolean = false,
    val problem: TripProblem = TripProblem.NONE,
    val route: Route? = null
)

/** The trip being planned. Call from the main thread. */
/** A suggested stop whose detour is to be measured. */
internal data class StopCheck(val id: String, val alongKm: Double, val point: RoutePoint)

private const val MAX_CHECKS = 30

internal class TripModel(
    private val background: Executor,
    private val main: Executor,
    private val search: (String) -> List<GeoPlace> = ::searchPlaces,
    private val routing: (RoutePoint, RoutePoint) -> Route = ::fetchRoute,
    private val naming: (List<Station>) -> List<Station> = StationIdentity::nameEach,
    private val charging: (Route) -> List<Charger> = ::fetchChargers,
    private val via: (RoutePoint, RoutePoint, RoutePoint) -> Route = ::fetchRouteVia,
    saved: SavedPlaces = SavedPlaces(),
    private val keep: (SavedPlaces) -> Unit = {}
) {
    var places by mutableStateOf(saved)
        private set

    var state by mutableStateOf(TripState())
        private set

    /** Stations of the suggested stops with their OpenStreetMap names, by ID. */
    var named by mutableStateOf<Map<String, Station>>(emptyMap())
        private set
    private var asked = emptySet<String>()
    private var request = 0

    /** Chargers around [chargersFor]; null while loading or after a failure. */
    var chargers by mutableStateOf<List<Charger>?>(null)
        private set
    var chargersFailed by mutableStateOf(false)
        private set
    private var chargersFor: Route? = null

    fun loadChargers(route: Route) {
        if (chargersFor === route && !chargersFailed) return
        chargersFor = route
        chargers = null
        chargersFailed = false
        background.execute {
            val result = runCatching { charging(route) }
            main.execute {
                if (chargersFor !== route) return@execute
                chargers = result.getOrNull()
                chargersFailed = result.isFailure
            }
        }
    }

    /** Extra kilometres of the measured stops, and those that could not be measured. */
    var detours by mutableStateOf<Map<String, Double>>(emptyMap())
        private set
    var unmeasured by mutableStateOf<Set<String>>(emptySet())
        private set
    private var detoursFor: Route? = null
    private val measuring = mutableSetOf<String>()

    fun measure(route: Route, stops: List<StopCheck>) {
        if (detoursFor !== route) {
            detoursFor = route
            detours = emptyMap()
            unmeasured = emptySet()
            measuring.clear()
        }
        stops.forEach { stop ->
            if (stop.id in detours || stop.id in unmeasured || stop.id in measuring) return@forEach
            // A limit, so that an odd route cannot send requests without end.
            if (detours.size + unmeasured.size + measuring.size >= MAX_CHECKS) {
                unmeasured = unmeasured + stop.id
                return@forEach
            }
            measuring.add(stop.id)
            background.execute {
                val result = runCatching { detourKm(route, stop.alongKm, stop.point, via) }
                main.execute {
                    if (detoursFor !== route) return@execute
                    measuring.remove(stop.id)
                    result.onSuccess { detours = detours + (stop.id to it) }.onFailure {
                        // No road through it at all is as bad as a very long one.
                        if (it is NoRouteException) {
                            detours = detours + (stop.id to Double.MAX_VALUE)
                        } else {
                            unmeasured = unmeasured + stop.id
                        }
                    }
                }
            }
        }
    }

    fun onlyMotorway(only: Boolean) {
        state = state.copy(motorwayOnly = only)
    }

    fun type(end: TripEnd, text: String) {
        request++
        // On the search screen, the last suggestions stay until new ones arrive, so that the list does not jump.
        val stay = state.searching != null && text.trim().length >= 3
        state = state.copy(
            choosing = state.choosing.takeIf { stay }, choices = if (stay) state.choices else emptyList(),
            busy = false, problem = TripProblem.NONE, route = null
        ).let {
            if (end == TripEnd.FROM) it.copy(from = text, fromPlace = null) else it.copy(to = text, toPlace = null)
        }
    }

    fun find(end: TripEnd) {
        val query = (if (end == TripEnd.FROM) state.from else state.to).trim()
        // The service refuses shorter searches.
        if (query.length < 3) return
        run({ search(query) }) { places ->
            if (places.isEmpty()) state.copy(problem = TripProblem.NO_PLACE)
            else state.copy(choosing = end, choices = places)
        }
    }

    /** Proposes places while the user types. Failures stay silent: the search button reports them. */
    fun suggest(end: TripEnd) {
        val text = if (end == TripEnd.FROM) state.from else state.to
        val chosen = if (end == TripEnd.FROM) state.fromPlace else state.toPlace
        val query = text.trim()
        if (query.length < 3 || chosen != null || state.busy) return
        val current = ++request
        background.execute {
            val places = runCatching { search(query) }.getOrNull() ?: return@execute
            main.execute {
                if (current != request) return@execute
                state = state.copy(
                    choosing = if (places.isEmpty()) null else end, choices = places, problem = TripProblem.NONE
                )
            }
        }
    }

    fun open(end: TripEnd) {
        request++
        state = state.copy(
            searching = end, saving = null, choosing = null, choices = emptyList(),
            before = if (end == TripEnd.FROM) state.from to state.fromPlace else state.to to state.toPlace,
            busy = false, problem = TripProblem.NONE
        )
    }

    fun closeSearch() {
        // Answers still on their way are no longer wanted.
        request++
        val end = state.searching
        val before = state.before
        if (end != null && before != null) {
            val (text, place) = if (end == TripEnd.FROM) state.from to state.fromPlace else state.to to state.toPlace
            // Emptying the field is kept; half-typed text, or a Home or Work search left unfinished, is not.
            if (state.saving != null || (place == null && text.isNotBlank())) {
                state = if (end == TripEnd.FROM) state.copy(from = before.first, fromPlace = before.second)
                else state.copy(to = before.first, toPlace = before.second)
            }
        }
        state = state.copy(
            before = null,
            searching = null, saving = null, choosing = null, choices = emptyList(),
            busy = false, problem = TripProblem.NONE
        )
    }

    /** Starts an empty search whose result is kept as Home or Work. */
    fun setShortcut(shortcut: Shortcut) {
        val end = state.searching ?: return
        type(end, "")
        state = state.copy(saving = shortcut)
    }

    fun useMyLocation() {
        type(TripEnd.FROM, "")
        closeSearch()
    }

    /** Keeps a place looked up outside the trip planner among the recent ones. */
    fun remember(place: GeoPlace) {
        if (place != places.home && place != places.work) keepPlaces(places.used(place))
    }

    fun clearRecent() = keepPlaces(places.copy(recent = emptyList()))

    fun choose(place: GeoPlace) {
        val end = state.searching ?: state.choosing ?: return
        keepPlaces(when {
            state.saving == Shortcut.HOME -> places.copy(home = place)
            state.saving == Shortcut.WORK -> places.copy(work = place)
            place == places.home || place == places.work -> places
            else -> places.used(place)
        })
        state = if (end == TripEnd.FROM) state.copy(from = place.label, fromPlace = place, route = null)
        else state.copy(to = place.label, toPlace = place, route = null)
        state = state.copy(before = null, saving = null)
        closeSearch()
    }

    private fun keepPlaces(next: SavedPlaces) {
        places = next
        keep(next)
    }

    fun startWith(share: Float) {
        state = state.copy(startShare = share)
    }

    fun plan(here: Fix?) {
        val to = state.toPlace ?: return
        val from = state.fromPlace?.let { RoutePoint(it.lat, it.lon) }
            ?: here?.takeIf { state.from.isBlank() }?.let { RoutePoint(it.lat, it.lon) } ?: return
        run({ routing(from, RoutePoint(to.lat, to.lon)) }) { state.copy(route = it) }
    }

    fun change() {
        state = state.copy(route = null)
    }

    /** Looks up names for the stops; without them the town is shown. */
    fun name(stations: List<Station>) {
        val missing = stations.filter { StationIdentity.displayName(it) == null && it.id !in asked }
        if (missing.isEmpty()) return
        asked = asked + missing.map { it.id }
        background.execute {
            val result = runCatching { naming(missing) }
            main.execute {
                result.onSuccess { found -> named = named + found.associateBy { it.id } }
                    .onFailure { asked = asked - missing.map { it.id }.toSet() }
            }
        }
    }

    private fun <T> run(work: () -> T, done: (T) -> TripState) {
        val current = ++request
        state = state.copy(busy = true, problem = TripProblem.NONE, choosing = null, choices = emptyList())
        background.execute {
            val result = runCatching(work)
            main.execute {
                // The user has typed something else meanwhile.
                if (current != request) return@execute
                state = result.fold(
                    { done(it) },
                    { state.copy(problem = if (it is NoRouteException) TripProblem.NO_ROUTE else TripProblem.NETWORK) }
                ).copy(busy = false)
            }
        }
    }
}
