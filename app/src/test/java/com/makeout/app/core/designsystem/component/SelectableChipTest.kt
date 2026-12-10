package com.makeout.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.MakeOutTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class SelectableChipTest {

    @get:Rule
    val compose = createComposeRule()

    private fun renderChip(darkTheme: Boolean, onClick: () -> Unit): MutableChipState {
        val chip = MutableChipState()
        compose.setContent {
            MakeOutTheme(darkTheme = darkTheme) {
                Column(Modifier.fillMaxSize().background(Color.Black).padding(16.dp)) {
                    SelectableChip(
                        label = "Coffee",
                        selected = chip.selected,
                        onClick = {
                            chip.selected = !chip.selected
                            onClick()
                        },
                    )
                }
            }
        }
        return chip
    }

    private class MutableChipState {
        var selected by mutableStateOf(false)
    }

    @Test
    fun `chip toggles its selected state on tap`() {
        val chip = renderChip(darkTheme = true) {}
        val node = compose.onNodeWithText("Coffee")

        node.assertIsNotSelected()
        node.performClick()
        compose.waitForIdle()
        node.assertIsSelected()
        node.performClick()
        compose.waitForIdle()
        node.assertIsNotSelected()
        assertEquals(false, chip.selected)
    }

    @Test
    fun `chip meets the 48dp minimum touch target`() {
        renderChip(darkTheme = true) {}

        compose.onNodeWithText("Coffee").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `chip is selectable in light theme too`() {
        renderChip(darkTheme = false) {}

        compose.onNodeWithText("Coffee").assertIsNotSelected().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Coffee").assertIsSelected()
    }
}
