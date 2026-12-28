package com.binoycherian.purefuel

internal data class StationCacheSnapshot(
    val stations: List<Station>,
    val fetchedAtMillis: Long
)

/** Where the last good download is kept. */
internal interface SnapshotStore {
    fun load(): StationCacheSnapshot?
    fun save(snapshot: StationCacheSnapshot)
}
