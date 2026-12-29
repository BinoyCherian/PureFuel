package com.binoycherian.purefuel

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
    val status: Status = Status.Intro,
    val problem: Problem = Problem.NONE
)

/** An older last known position could be in another town. */
internal const val MAX_FIX_AGE_MILLIS = 2 * 60_000L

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
    @Volatile private var closed = false

    private fun update(next: SearchState) {
        if (closed) return
        state = next
        onChange(next)
    }

    private fun fail(problem: Problem, message: Status) =
        update(state.copy(loading = false, problem = problem, status = message))

    /** Loads the saved prices, and downloads new ones when they are missing or an hour old. */
    fun start() {
        if (closed) return
        background.execute {
            val cached = store.load()
            main.execute startResult@{
                if (closed) return@startResult
                if (cached != null && state.stations.isEmpty()) {
                    update(state.copy(stations = cached.stations, fetchedAtMillis = cached.fetchedAtMillis,
                        status = Status.Saved(cached.fetchedAtMillis)))
                }
                if (cached == null || StationCache.isStale(cached.fetchedAtMillis, clock())) download()
            }
        }
    }

    /** Adds station names found after the prices arrived. */
    fun identify(named: List<Station>) {
        if (closed) return
        update(state.copy(stations = StationIdentity.carryOver(named, state.stations)))
        // A download in progress saves them when it ends.
        if (!state.updating) saveNames()
    }

    private fun saveNames() {
        if (closed) return
        if (state.stations.none { StationIdentity.displayName(it) != null }) return
        val snapshot = StationCacheSnapshot(state.stations, state.fetchedAtMillis)
        background.execute { runCatching { store.save(snapshot) } }
    }

    fun permissionDenied() =
        fail(Problem.PERMISSION_DENIED, Status.PermissionDenied)

    /** Finds the position, and downloads prices only when the saved ones are too old. */
    fun search(fine: Boolean) {
        if (closed) return
        val current = ++request
        if (state.stations.isEmpty() || StationCache.isStale(state.fetchedAtMillis, clock())) download()
        if (!locator.isEnabled()) {
            fail(Problem.LOCATION_OFF, Status.LocationOff)
            return
        }
        update(state.copy(loading = true, problem = Problem.NONE, status = Status.Locating))
        locator.find(fine) { fix ->
            if (current != request) return@find
            if (fix == null || fix.ageMillis > MAX_FIX_AGE_MILLIS) {
                fail(Problem.NO_FIX, Status.NoFix)
            } else {
                val message = when {
                    state.stations.isEmpty() && state.updating -> Status.LoadingPrices
                    state.stations.isEmpty() -> Status.NoPrices
                    else -> Status.PricesUpdated(state.fetchedAtMillis)
                }
                update(state.copy(here = fix, loading = false, status = message))
            }
        }
    }

    /** One download at a time. A failed one never replaces good prices. */
    private fun download() {
        if (closed || state.updating) return
        update(state.copy(updating = true,
            status = if (state.stations.isEmpty()) Status.Downloading else state.status))
        val known = state.stations
        background.execute {
            val result = runCatching {
                StationCacheSnapshot(StationIdentity.carryOver(known, fetch()), clock()).also {
                    // Prices that cannot be saved are still worth showing.
                    runCatching { store.save(it) }
                }
            }
            main.execute downloadResult@{
                if (closed) return@downloadResult
                // A location problem stays on screen; it matters more than the download.
                val locationProblem = state.problem != Problem.NONE && state.problem != Problem.DOWNLOAD
                result.onSuccess {
                    update(state.copy(
                        stations = StationIdentity.carryOver(state.stations, it.stations), fetchedAtMillis = it.fetchedAtMillis, updating = false,
                        problem = if (locationProblem) state.problem else Problem.NONE,
                        status = if (locationProblem || state.loading) state.status
                        else Status.Downloaded(it.stations.size, it.fetchedAtMillis)
                    ))
                    // Only when names arrived while the download ran.
                    if (state.stations != it.stations) saveNames()
                }.onFailure {
                    val message = if (state.stations.isNotEmpty()) {
                        Status.UpdateFailed(state.fetchedAtMillis)
                    } else (it as? FeedException)?.status ?: Status.DownloadFailed
                    update(state.copy(
                        updating = false,
                        problem = if (locationProblem) state.problem else Problem.DOWNLOAD,
                        status = if (locationProblem) state.status else message
                    ))
                    saveNames()
                }
            }
        }
    }

    /** Prevents queued work from restarting downloads after the owning ViewModel is cleared. */
    fun close() {
        if (closed) return
        closed = true
        request++
        if (state.loading) locator.cancel()
    }

    /** Stops reading the location when the app leaves the screen. A download carries on. */
    fun pause() {
        if (!state.loading) return
        request++
        locator.cancel()
        update(state.copy(loading = false, status = Status.Paused))
    }
}
