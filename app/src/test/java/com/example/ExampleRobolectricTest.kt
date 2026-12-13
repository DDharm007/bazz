package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.visualization.EarbudModelAsset
import com.example.visualization.ModelLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app identity and GLB 3D model assets are bundled with valid glTF headers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Bazz", context.getString(R.string.app_name))

        listOf(
            EarbudModelAsset.ONEPLUS_NORD_BUDS_3R,
            EarbudModelAsset.OPPO_ENCO_AIR5
        ).forEach { model ->
            assertTrue("Missing asset ${model.assetPath}", ModelLoader.assetExists(context, model))
            val buffer = ModelLoader.loadGlbBuffer(context, model)
            assertNotNull(buffer)
            // glTF 2.0 binary magic header: 'glTF' = 0x46546C67 (little-endian)
            assertEquals(0x46546C67, buffer!!.int)
            assertEquals(2, buffer.int) // glTF version 2
        }
    }

    @Test
    fun `CUJ navigation across Home, Sound Studio ANC capability check, Locate, and Settings`() {
        val app = ApplicationProvider.getApplicationContext<BazzApplication>()
        val vm = BazzViewModel(app)

        composeTestRule.setContent {
            BazzAppShell(viewModel = vm, startRoute = BazzRoutes.HOME)
        }
        composeTestRule.waitForIdle()

        // Home Dashboard displays 3D viewport
        composeTestRule.onNodeWithTag("home_dashboard_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("device_3d_viewport").assertIsDisplayed()

        // OnePlus Nord Buds 3R selected by default -> navigate to Sound Studio -> ANC hidden
        composeTestRule.onNodeWithTag("nav_${BazzRoutes.SOUND}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sound_studio_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("anc_control_section").assertDoesNotExist()

        // Switch back to Home, select OPPO Enco Air5 -> Sound Studio -> ANC visible
        composeTestRule.onNodeWithTag("nav_${BazzRoutes.HOME}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("switch_model_OPPO_ENCO_AIR5").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_${BazzRoutes.SOUND}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("anc_control_section").assertIsDisplayed()

        // Navigate to Locate and Settings
        composeTestRule.onNodeWithTag("nav_${BazzRoutes.LOCATE}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("locate_screen").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_${BazzRoutes.SETTINGS}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    }
}
