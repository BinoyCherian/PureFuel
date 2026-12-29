package com.binoycherian.purefuel

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Places kept on the phone to fill in a trip quickly. */
internal data class SavedPlaces(
    val home: GeoPlace? = null,
    val work: GeoPlace? = null,
    val recent: List<GeoPlace> = emptyList()
) {
    /** The latest first, each only once. */
    fun used(place: GeoPlace) =
        copy(recent = (listOf(place) + recent.filter { it.label != place.label }).take(MAX_RECENT))
}

internal enum class Shortcut { HOME, WORK }

private const val MAX_RECENT = 5

private fun GeoPlace.json() = JSONObject().put("label", label).put("lat", lat).put("lon", lon)

private fun place(o: JSONObject?): GeoPlace? =
    o?.let { runCatching { GeoPlace(it.getString("label"), it.getDouble("lat"), it.getDouble("lon")) }.getOrNull() }

internal class PlaceStore(private val preferences: SharedPreferences) {
    fun load(): SavedPlaces = runCatching {
        val root = JSONObject(preferences.getString("places", null)!!)
        val recent = root.optJSONArray("recent") ?: JSONArray()
        SavedPlaces(
            place(root.optJSONObject("home")), place(root.optJSONObject("work")),
            (0 until recent.length()).mapNotNull { place(recent.optJSONObject(it)) }
        )
    }.getOrDefault(SavedPlaces())

    fun save(places: SavedPlaces) {
        // put() leaves the key out when the value is null.
        val root = JSONObject().put("home", places.home?.json()).put("work", places.work?.json())
            .put("recent", JSONArray().apply { places.recent.forEach { put(it.json()) } })
        preferences.edit().putString("places", root.toString()).apply()
    }
}
