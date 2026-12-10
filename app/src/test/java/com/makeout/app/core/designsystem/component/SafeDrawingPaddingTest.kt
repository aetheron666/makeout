package com.makeout.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.union
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Inset coverage without a physical device.
 *
 * `safeDrawing` is the union of status bar, navigation bar, cutout and IME. We
 * feed synthetic unions through the same modifier the screens use and assert
 * the content is inset by exactly those values once — the v0.3.1 defect was a
 * fixed spacer plus a top inset, which double-padded or overlapped depending on
 * the device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class SafeDrawingPaddingTest {

    @get:Rule
    val compose = createComposeRule()

    private fun contentBounds(insets: WindowInsets): Pair<Rect, Rect> {
        var root = Rect.Zero
        var bounds = Rect.Zero
        compose.setContent {
            Box(
                Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { root = it.boundsInRoot() }
                    .safeDrawingPadding(insets)
                    .background(Color.Black),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { bounds = it.boundsInRoot() },
                )
            }
        }
        compose.waitForIdle()
        return root to bounds
    }

    private fun assertDpEquals(expected: Float, actualPx: Float) {
        assertEquals(expected, actualPx / compose.density.density, 0.5f)
    }

    @Test
    fun `all four safe-drawing edges are applied`() {
        val (root, bounds) = contentBounds(WindowInsets(12.dp, 34.dp, 56.dp, 78.dp))

        assertDpEquals(12f, bounds.left)
        assertDpEquals(34f, bounds.top)
        assertDpEquals(56f, root.width - bounds.right)
        assertDpEquals(78f, root.height - bounds.bottom)
    }

    @Test
    fun `status bar plus navigation bar union is not doubled`() {
        val insets = WindowInsets(0.dp, 24.dp, 0.dp, 0.dp)
            .union(WindowInsets(0.dp, 0.dp, 0.dp, 48.dp))

        val (root, bounds) = contentBounds(insets)

        assertDpEquals(24f, bounds.top)
        assertDpEquals(48f, root.height - bounds.bottom)
    }

    @Test
    fun `a display cutout is consumed on its own edge`() {
        val (root, bounds) = contentBounds(WindowInsets(0.dp, 0.dp, 44.dp, 0.dp))

        assertDpEquals(44f, root.width - bounds.right)
        assertDpEquals(0f, bounds.top)
        assertDpEquals(0f, root.height - bounds.bottom)
    }

    @Test
    fun `keyboard insets are applied when the ime is visible`() {
        val (root, bounds) = contentBounds(WindowInsets(0.dp, 24.dp, 0.dp, 300.dp))

        assertDpEquals(24f, bounds.top)
        assertDpEquals(300f, root.height - bounds.bottom)
    }

    @Test
    fun `nesting the same inset does not compound it`() {
        var inner = Rect.Zero
        compose.setContent {
            Box(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(WindowInsets(0.dp, 24.dp, 0.dp, 0.dp)),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .safeDrawingPadding(WindowInsets(0.dp, 24.dp, 0.dp, 0.dp))
                        .onGloballyPositioned { inner = it.boundsInRoot() },
                )
            }
        }
        compose.waitForIdle()

        // The outer modifier consumes the inset, so the inner pass adds nothing.
        assertDpEquals(24f, inner.top)
    }
}
