package com.binoycherian.purefuel

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityUiTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule(order = 0)
    val clearSavedVehicles = object : ExternalResource() {
        override fun before() {
            context.getSharedPreferences("purefuel", Context.MODE_PRIVATE).edit().clear().commit()
            Terms.accept(context)
        }
    }

    // An explicit intent avoids Android resolving the Activity under the test package.
    private val activityRule = ActivityScenarioRule<MainActivity>(Intent(context, MainActivity::class.java))

    @get:Rule(order = 1)
    val compose = AndroidComposeTestRule(activityRule) { rule ->
        var activity: MainActivity? = null
        rule.scenario.onActivity { activity = it }
        checkNotNull(activity)
    }

    /** In the open vehicle dialog, where Gazole starts selected. */
    private fun pickFuel(fuel: String) {
        compose.onNodeWithText("Gazole").performScrollTo().assertIsSelected()
        compose.onNodeWithText(fuel).performScrollTo().performClick()
        compose.onNodeWithText(fuel).assertIsSelected()
        compose.onNodeWithText("Gazole").assertIsNotSelected()
    }

    private fun addE85Vehicle() {
        compose.onNodeWithText("+ Vehicle").performClick()
        compose.onNodeWithText("Name (e.g. Family car)").performTextInput("Work van")
        pickFuel("E85")
        compose.onNodeWithText("Add").performClick()
    }

    private fun rotate(orientation: Int, expected: Int) {
        compose.activityRule.scenario.onActivity { it.requestedOrientation = orientation }
        compose.waitUntil(10_000) {
            var current = 0
            compose.activityRule.scenario.onActivity { current = it.resources.configuration.orientation }
            current == expected
        }
        compose.waitForIdle()
    }

    @Test
    fun consumptionAndFillAreSavedWithTheVehicle() {
        compose.onNodeWithText("+ Vehicle").performClick()
        compose.onNodeWithText("Name (e.g. Family car)").performTextInput("Van")
        compose.onNodeWithText("Consumption (L/100 km)").performScrollTo().performTextInput("7,5")
        compose.onNodeWithText("Usual fill (litres)").performScrollTo().performTextInput("60")
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()

        val preferences = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("purefuel", Context.MODE_PRIVATE)
        val saved = VehicleStore(preferences).load().current
        assertEquals(7.5, saved.consumption!!, 0.0001)
        assertEquals(60.0, saved.fillLitres!!, 0.0001)
    }

    @Test
    fun switchingVehiclesChangesTheFuel() {
        addE85Vehicle()
        compose.onNodeWithText("Car · E85").assertIsDisplayed()

        compose.onNodeWithText("My car").performClick()
        compose.onNodeWithText("Car · Gazole").assertIsDisplayed()

        compose.onNodeWithText("Work van").performClick()
        compose.onNodeWithText("Car · E85").assertIsDisplayed()
    }

    @Test
    fun selectedVehicleSurvivesRecreation() {
        addE85Vehicle()
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        compose.onNodeWithText("Car · E85").assertIsDisplayed()
    }

    @Test
    fun removingAVehicleKeepsAtLeastOne() {
        compose.onNodeWithText("Remove").assertDoesNotExist()
        addE85Vehicle()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("REMOVE").performClick()
        compose.onNodeWithText("Car · Gazole").assertIsDisplayed()
        compose.onNodeWithText("Work van").assertDoesNotExist()
        compose.onNodeWithText("Remove").assertDoesNotExist()
    }

    @Test
    fun vehicleWithoutANameCannotBeAdded() {
        compose.onNodeWithText("+ Vehicle").performClick()
        compose.onNodeWithText("Add").assertIsNotEnabled()
    }

    @Test
    fun landscapeKeepsTheSelectedVehicleAndControls() {
        addE85Vehicle()
        rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)

        compose.onNodeWithText("Car · E85").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("FIND NEARBY FUEL").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("My car").performScrollTo().performClick()
        compose.onNodeWithText("Car · Gazole").performScrollTo().assertIsDisplayed()

        rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
        compose.onNodeWithText("Car · Gazole").assertIsDisplayed()
    }

    @Test
    fun editingAVehicleChangesItsFuel() {
        compose.onNodeWithText("Edit").performClick()
        pickFuel("SP98")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Car · SP98").assertIsDisplayed()
    }

    @Test
    fun aboutSurvivesRecreation() {
        compose.onNodeWithContentDescription("About").performClick()
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        compose.onNodeWithText("No ads. Ever.").assertExists()
    }

    @Test
    fun corruptSavedVehiclesFallBackAndSelectionIsClamped() {
        val preferences = context.getSharedPreferences("purefuel", Context.MODE_PRIVATE)
        preferences.edit().putString("vehicles", "broken").commit()
        assertEquals(Garage(), VehicleStore(preferences).load())
        VehicleStore(preferences).save(Garage())
        preferences.edit().putInt("selected", 9).commit()
        assertEquals(0, VehicleStore(preferences).load().selected)
    }

    @Test
    fun aboutOpensAndCloses() {
        compose.onNodeWithContentDescription("About").performClick()
        compose.onNodeWithText("No ads. Ever.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Privacy policy").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("FIND NEARBY FUEL").assertIsDisplayed()
    }
}
