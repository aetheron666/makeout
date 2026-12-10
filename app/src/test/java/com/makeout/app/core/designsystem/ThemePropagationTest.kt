package com.makeout.app.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import com.makeout.app.core.designsystem.component.makeOutTextFieldColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v0.3.3 theme-propagation guard.
 *
 * The release bug was not a missing theme switch: it was components holding
 * hardcoded dark tokens, so the scaffold turned white while cards, fields,
 * switches and placeholders stayed black. These tests assert the semantic
 * tokens themselves (not one screenshot), which is the level the defect lived
 * at, plus that the shared text-field palette actually follows the theme.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemePropagationTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `every surface token is light in the light theme and dark in the dark theme`() {
        val surfaces = mapOf(
            "background" to (MakeOutLightPalette.background to MakeOutDarkPalette.background),
            "surface" to (MakeOutLightPalette.surface to MakeOutDarkPalette.surface),
            "card" to (MakeOutLightPalette.card to MakeOutDarkPalette.card),
            "cardElevated" to (MakeOutLightPalette.cardElevated to MakeOutDarkPalette.cardElevated),
            "field" to (MakeOutLightPalette.field to MakeOutDarkPalette.field),
            "chipBackground" to (MakeOutLightPalette.chipBackground to MakeOutDarkPalette.chipBackground),
            "switchOffTrack" to (MakeOutLightPalette.switchOffTrack to MakeOutDarkPalette.switchOffTrack),
            "shimmerBase" to (MakeOutLightPalette.shimmerBase to MakeOutDarkPalette.shimmerBase),
            "shimmerHighlight" to (MakeOutLightPalette.shimmerHighlight to MakeOutDarkPalette.shimmerHighlight),
            "placeholderStart" to (MakeOutLightPalette.placeholderStart to MakeOutDarkPalette.placeholderStart),
            "placeholderEnd" to (MakeOutLightPalette.placeholderEnd to MakeOutDarkPalette.placeholderEnd),
            "avatarStart" to (MakeOutLightPalette.avatarStart to MakeOutDarkPalette.avatarStart),
            "avatarEnd" to (MakeOutLightPalette.avatarEnd to MakeOutDarkPalette.avatarEnd),
            "navContainer" to (MakeOutLightPalette.navContainer to MakeOutDarkPalette.navContainer),
        )

        surfaces.forEach { (name, pair) ->
            val (light, dark) = pair
            assertTrue("$name must be a light surface in light mode", light.luminance() > 0.5f)
            assertTrue("$name must stay dark in dark mode", dark.luminance() < 0.2f)
            assertNotEquals("$name must actually change with the theme", light, dark)
        }
    }

    @Test
    fun `text tokens invert between themes`() {
        assertTrue(MakeOutLightPalette.textPrimary.luminance() < 0.2f)
        assertTrue(MakeOutLightPalette.textSecondary.luminance() < 0.5f)
        assertTrue(MakeOutDarkPalette.textPrimary.luminance() > 0.5f)
        assertTrue(MakeOutDarkPalette.textSecondary.luminance() > 0.3f)
    }

    @Test
    fun `brand accents are identical in both themes`() {
        assertEquals(Color(0xFFFF2994), MakeOutColors.Pink)
        assertEquals(Color(0xFFFF741F), MakeOutColors.Orange)
        // The active navigation accent is the brand pink in both schemes.
        assertEquals(MakeOutLightPalette.navActive, MakeOutDarkPalette.navActive)
        assertEquals(MakeOutColors.Pink, MakeOutLightPalette.navActive)
    }

    @Test
    fun `text field container follows the active theme`() {
        var light: Color? = null
        var dark: Color? = null

        compose.setContent {
            MakeOutTheme(darkTheme = false) {
                light = makeOutTextFieldColors().focusedContainerColor
            }
            MakeOutTheme(darkTheme = true) {
                dark = makeOutTextFieldColors().focusedContainerColor
            }
        }
        compose.waitForIdle()

        val lightContainer = requireNotNull(light) { "light field colour was not read" }
        val darkContainer = requireNotNull(dark) { "dark field colour was not read" }

        assertTrue(
            "light-mode inputs must be a light container, was $lightContainer",
            lightContainer.luminance() > 0.8f,
        )
        assertTrue(
            "dark-mode inputs must be a dark container, was $darkContainer",
            darkContainer.luminance() < 0.2f,
        )
        assertNotEquals(lightContainer, darkContainer)
    }

    @Test
    fun `theme mode round trips through storage values and defaults to light`() {
        AppThemeMode.entries.forEach { mode ->
            assertEquals(mode, AppThemeMode.fromStorage(mode.storageValue))
        }
        // White is the product default for a new installation. An explicit saved
        // preference — including Dark or System from an earlier release — still
        // wins, because only an absent/unknown value falls back.
        assertEquals(AppThemeMode.LIGHT, AppThemeMode.fromStorage(null))
        assertEquals(AppThemeMode.LIGHT, AppThemeMode.fromStorage("not-a-mode"))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromStorage("dark"))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromStorage("system"))
        assertFalse(AppThemeMode.LIGHT.isDark!!)
        assertTrue(AppThemeMode.DARK.isDark!!)
        assertEquals(null, AppThemeMode.SYSTEM.isDark)
    }
}
