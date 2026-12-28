package com.binoycherian.purefuel

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

internal data class Vehicle(val name: String, val type: String, val fuel: String)

internal data class Garage(
    val vehicles: List<Vehicle> = listOf(Vehicle("My car", "Car", "Gazole")),
    val selected: Int = 0
) {
    val current: Vehicle get() = vehicles[selected]

    fun select(index: Int) = copy(selected = index.coerceIn(0, vehicles.lastIndex))
    fun add(vehicle: Vehicle) = Garage(vehicles + vehicle, vehicles.size)
    fun replaceCurrent(vehicle: Vehicle) =
        copy(vehicles = vehicles.mapIndexed { i, old -> if (i == selected) vehicle else old })

    fun removeCurrent(): Garage {
        if (vehicles.size <= 1) return this
        val left = vehicles.filterIndexed { i, _ -> i != selected }
        return Garage(left, selected.coerceAtMost(left.lastIndex))
    }
}

internal class VehicleStore(private val preferences: SharedPreferences) {
    /** Falls back to the default car when nothing valid is saved. */
    fun load(): Garage = runCatching {
        val array = JSONArray(preferences.getString("vehicles", null)!!)
        val vehicles = (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Vehicle(o.getString("name"), o.getString("type"), o.getString("fuel"))
        }
        require(vehicles.isNotEmpty())
        Garage(vehicles).select(preferences.getInt("selected", 0))
    }.getOrDefault(Garage())

    fun save(garage: Garage) {
        val array = JSONArray()
        garage.vehicles.forEach {
            array.put(JSONObject().put("name", it.name).put("type", it.type).put("fuel", it.fuel))
        }
        preferences.edit().putString("vehicles", array.toString()).putInt("selected", garage.selected).apply()
    }
}
