package com.binoycherian.purefuel

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor

internal data class Fix(val lat: Double, val lon: Double, val ageMillis: Long = 0)

internal interface Locator {
    /** Calls [onResult] once, with null when no usable position is available. */
    fun find(fine: Boolean, onResult: (Fix?) -> Unit)
    fun cancel()
    fun isEnabled(): Boolean
}

internal enum class Problem { NONE, PERMISSION_DENIED, LOCATION_OFF, NO_FIX, DOWNLOAD }

internal data class SearchState(
    val here: Fix? = null,
    val stations: List<Station> = emptyList(),
    /** When [stations] were downloaded. */
    val fetchedAtMillis: Long = 0,
    /** Waiting for the position. */
    val loading: Boolean = false,
    /** Downloading prices. */
    val updating: Boolean = false,
    val status: String = "Official prices across France.",
    val problem: Problem = Problem.NONE
)

/** An older last known position could be in another town. */
internal const val MAX_FIX_AGE_MILLIS = 2 * 60_000L

private fun saved(millis: Long) = SimpleDateFormat("d MMM, HH:mm", Locale.UK).format(Date(millis))

/**
 * Shows the saved prices at once, downloads new ones when needed and finds the position.
 * Call from the main thread.
 */
internal class SearchController(
    private val locator: Locator,
    private val fetch: () -> List<Station>,
    private val store: SnapshotStore,
    private val background: Executor,
    private val main: Executor,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onChange: (SearchState) -> Unit
) {
    var state = SearchState()
        private set
    private var request = 0

    private fun update(next: SearchState) {
        state = next
        onChange(next)
    }

    private fun fail(problem: Problem, message: String) =
        update(state.copy(loading = false, problem = problem, status = message))

    /** Loads the saved prices, and downloads new ones when they are missing or a day old. */
    fun start() {
        background.execute {
            val cached = store.load()
            main.execute {
                if (cached != null && state.stations.isEmpty()) {
                    update(state.copy(stations = cached.stations, fetchedAtMillis = cached.fetchedAtMillis,
                        status = "Saved prices · updated ${saved(cached.fetchedAtMillis)}"))
                }
                if (cached == null || StationCache.isStale(cached.fetchedAtMillis, clock())) download()
            }
        }
    }

    fun permissionDenied() =
        fail(Problem.PERMISSION_DENIED, "Allow location access to find nearby stations.")

    /** Finds the position and asks for new prices. */
    fun search(fine: Boolean) {
        val current = ++request
        download()
        if (!locator.isEnabled()) {
            fail(Problem.LOCATION_OFF, "Location is turned off on this phone.")
            return
        }
        update(state.copy(loading = true, problem = Problem.NONE, status = "Getting your location…"))
        locator.find(fine) { fix ->
            if (current != request) return@find
            if (fix == null || fix.ageMillis > MAX_FIX_AGE_MILLIS) {
                fail(Problem.NO_FIX, "Could not get your current position. Try again near a window or outside.")
            } else {
                val message = when {
                    state.stations.isEmpty() && state.updating -> "Location found. Loading fuel prices…"
                    state.stations.isEmpty() -> "Location found, but there are no prices yet. Try again."
                    else -> "Prices updated ${saved(state.fetchedAtMillis)}"
                }
                update(state.copy(here = fix, loading = false, status = message))
            }
        }
    }

    /** One download at a time. A failed one never replaces good prices. */
    private fun download() {
        if (state.updating) return
        update(state.copy(updating = true,
            status = if (state.stations.isEmpty()) "Downloading official fuel prices…" else state.status))
        background.execute {
            val result = runCatching {
                StationCacheSnapshot(fetch(), clock()).also {
                    // Prices that cannot be saved are still worth showing.
                    runCatching { store.save(it) }
                }
            }
            main.execute {
                // A location problem stays on screen; it matters more than the download.
                val locationProblem = state.problem != Problem.NONE && state.problem != Problem.DOWNLOAD
                result.onSuccess {
                    update(state.copy(
                        stations = it.stations, fetchedAtMillis = it.fetchedAtMillis, updating = false,
                        problem = if (locationProblem) state.problem else Problem.NONE,
                        status = if (locationProblem || state.loading) state.status
                        else "Official prices updated · ${it.stations.size} stations · ${saved(it.fetchedAtMillis)}"
                    ))
                }.onFailure {
                    val message = if (state.stations.isNotEmpty()) {
                        "Update failed · showing prices saved ${saved(state.fetchedAtMillis)}"
                    } else (it as? FeedException)?.message ?: "Could not download prices. Check your connection."
                    update(state.copy(
                        updating = false,
                        problem = if (locationProblem) state.problem else Problem.DOWNLOAD,
                        status = if (locationProblem) state.status else message
                    ))
                }
            }
        }
    }

    /** Stops reading the location when the app leaves the screen. A download carries on. */
    fun pause() {
        if (!state.loading) return
        request++
        locator.cancel()
        update(state.copy(loading = false, status = "Search paused. Tap to try again."))
    }
}
