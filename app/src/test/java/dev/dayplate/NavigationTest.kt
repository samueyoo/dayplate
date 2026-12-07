package dev.dayplate

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], qualifiers = "w393dp-h851dp")
class NavigationTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun navigateAndRecordWeight() {
        ui.onNodeWithText("Log food").assertExists()
        ui.onNodeWithText("Foods", ignoreCase = false).performClick()
        ui.onNodeWithText("Search foods and meals").assertExists()
        ui.onNodeWithText("Manual food").performClick()
        ui.onNodeWithText("Close").performClick()
        ui.onNodeWithText("Pantry", ignoreCase = false).performClick()
        ui.onNodeWithText("In stock only").assertExists()
        ui.onNodeWithText("Meals", ignoreCase = false).performClick()
        ui.onNodeWithText("Generate").assertExists()
        ui.onNodeWithText("Weight", ignoreCase = false).performClick()
        ui.onNodeWithText("Log weight").performClick()
        ui.onNodeWithText("Weight (lb)").performTextInput("165.5")
        ui.onNodeWithText("Notes").performTextInput("Morning reading")
        ui.onNodeWithText("Save measurement").performScrollTo().performClick()
        ui.waitUntil(15000) {
            ui.onAllNodesWithText("Morning reading", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }
}
