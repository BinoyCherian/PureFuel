package com.binoycherian.purefuel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.util.concurrent.Executor
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SearchControllerTest {
    private class FakeLocator : Locator {
        var enabled = true
        var cancelled = false
        var callback: ((Fix?) -> Unit)? = null
        override fun find(fine: Boolean, onResult: (Fix?) -> Unit) { callback = onResult }
        override fun cancel() { cancelled = true }
        override fun isEnabled() = enabled
    }

    private class FakeStore : SnapshotStore {
        var saved: StationCacheSnapshot? = null
        override fun load() = saved
        override fun save(snapshot: StationCacheSnapshot) { saved = snapshot }
    }

    private val locator = FakeLocator()
    private val store = FakeStore()
    private val tasks = mutableListOf<Runnable>()
    private val station = Station("1", "a", "b", "75001", 48.85, 2.35, emptyList(), emptySet())
    private val old = station.copy(id = "old")
    private var result: () -> List<Station> = { listOf(station) }
    private var now = 1_798_450_000_000L
    private val controller = SearchController(
        locator, { result() }, store, Executor { tasks.add(it) }, Executor { it.run() }, { now }
    ) {}

    private fun finish() = tasks.removeAt(0).run()

    @Test fun successfulSearchShowsAndSavesStations() {
        controller.search(true)
        locator.callback!!(Fix(48.0, 2.0))
        finish()
        assertEquals(listOf(station), controller.state.stations)
        assertEquals(listOf(station), store.saved!!.stations)
        assertEquals(48.0, controller.state.here!!.lat, 0.0)
        assertEquals(false, controller.state.loading)
        assertEquals(false, controller.state.updating)
    }

    @Test fun freshSavedPricesAreShownWithoutDownloading() {
        store.saved = StationCacheSnapshot(listOf(old), now - 1000)
        controller.start()
        finish()
        assertEquals(listOf(old), controller.state.stations)
        assertTrue(tasks.isEmpty())
    }

    @Test fun closingDuringCacheLoadDoesNotStartDownloadOnTerminatedExecutor() {
        val pending = mutableListOf<Runnable>()
        var rejectNewTasks = false
        val guardedController = SearchController(
            locator, { result() }, store,
            Executor {
                if (rejectNewTasks) throw java.util.concurrent.RejectedExecutionException()
                pending.add(it)
            },
            Executor { it.run() }, { now }
        ) {}

        guardedController.start()
        assertEquals(1, pending.size)

        // Simulate ViewModel.onCleared() shutting down its worker before the
        // cache-load result is delivered back to the main thread.
        rejectNewTasks = true
        guardedController.close()
        pending.removeAt(0).run()

        assertTrue(pending.isEmpty())
        assertTrue(guardedController.state.stations.isEmpty())
    }

    @Test fun dayOldPricesAreShownThenReplaced() {
        store.saved = StationCacheSnapshot(listOf(old), now - StationCache.MAX_AGE_MILLIS)
        controller.start()
        finish()
        assertEquals(listOf(old), controller.state.stations)
        finish()
        assertEquals(listOf(station), controller.state.stations)
    }

    @Test fun newPricesAndStatusUpdatesKeepStationNames() {
        store.saved = StationCacheSnapshot(listOf(station), now - StationCache.MAX_AGE_MILLIS)
        controller.start()
        finish()
        controller.identify(listOf(station.copy(osmBrand = "Brand")))
        finish()
        assertEquals("Brand", controller.state.stations.single().osmBrand)
        controller.permissionDenied()
        assertEquals("Brand", controller.state.stations.single().osmBrand)
        while (tasks.isNotEmpty()) finish()
        assertEquals("Brand", store.saved!!.stations.single().osmBrand)
    }

    @Test fun oldOrMissingPositionIsRejected() {
        for (fix in listOf(null, Fix(48.0, 2.0, MAX_FIX_AGE_MILLIS + 1))) {
            controller.search(true)
            locator.callback!!(fix)
            assertEquals(Problem.NO_FIX, controller.state.problem)
            assertNull(controller.state.here)
        }
    }

    @Test fun locationProblemsSurviveTheDownload() {
        locator.enabled = false
        controller.search(true)
        finish()
        assertEquals(Problem.LOCATION_OFF, controller.state.problem)
        controller.permissionDenied()
        assertEquals(Problem.PERMISSION_DENIED, controller.state.problem)
    }

    @Test fun failedDownloadKeepsSavedPrices() {
        store.saved = StationCacheSnapshot(listOf(old), now)
        controller.start(); finish()
        val savedAt = now
        now += StationCache.MAX_AGE_MILLIS
        result = { throw FeedException(Status.Unavailable(503)) }
        controller.search(true); finish()
        assertEquals(listOf(old), controller.state.stations)
        assertEquals(listOf(old), store.saved!!.stations)
        assertEquals(Problem.DOWNLOAD, controller.state.problem)
        assertEquals(Status.UpdateFailed(savedAt), controller.state.status)
    }

    @Test fun recentPricesAreNotDownloadedAgain() {
        store.saved = StationCacheSnapshot(listOf(old), now)
        controller.start(); finish()
        now += StationCache.MAX_AGE_MILLIS - 1
        controller.search(true)
        assertTrue(tasks.isEmpty())
        now += 1
        controller.search(true)
        assertEquals(1, tasks.size)
    }

    @Test fun onlyOneDownloadRunsAtATime() {
        controller.search(true)
        controller.search(true)
        assertEquals(1, tasks.size)
    }

    @Test fun pauseCancelsLocationButNotTheDownload() {
        controller.search(true)
        val late = locator.callback!!
        controller.pause()
        late(Fix(48.0, 2.0))
        finish()
        assertTrue(locator.cancelled)
        assertNull(controller.state.here)
        assertEquals(listOf(station), controller.state.stations)
    }

    private fun zip(name: String, content: String): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { it.putNextEntry(ZipEntry(name)); it.write(content.toByteArray()); it.closeEntry() }
        return ByteArrayInputStream(bytes.toByteArray())
    }

    @Test fun unusableDownloadsAreErrors() {
        val now = LocalDateTime.of(2026, 12, 28, 12, 0)
        assertThrows(FeedException::class.java) { readFeedZip(zip("note.txt", "x"), now) }
        assertThrows(FeedException::class.java) { readFeedZip(zip("a.xml", "<pdv_liste/>"), now) }
        assertThrows(FeedException::class.java) { checkStatus(503) }
    }
}
