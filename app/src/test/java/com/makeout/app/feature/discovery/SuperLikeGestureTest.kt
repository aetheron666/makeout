package com.makeout.app.feature.discovery

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.MakeOutTheme
import com.makeout.app.core.designsystem.component.PhotoPager
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.ProfilePhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Super Like gesture moved from an upward swipe to a double tap. These tests
 * pin the two properties that matter: one double tap is exactly one Super Like,
 * and a vertical drag belongs to the page scroll instead of the card.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SuperLikeGestureTest {

    @get:Rule
    val compose = createComposeRule()

    private var superLikes = 0
    private var singleTaps = 0

    private fun profile() = DiscoveryProfile(
        id = "user-1",
        displayName = "Alex",
        age = 22,
        distanceKm = 3.0,
        city = "Mumbai",
        bio = "",
        photos = photos(),
        interests = emptyList(),
        heightCm = null,
        maritalStatus = null,
        zodiac = null,
        intent = DiscoveryIntent.DATING,
    )

    private fun photos() = listOf(
        ProfilePhoto(id = "p1", variants = emptyMap(), isPrimary = true),
        ProfilePhoto(id = "p2", variants = emptyMap()),
    )

    @Test
    fun `a double tap sends exactly one super like`() {
        compose.setContent {
            MakeOutTheme {
                PhotoPager(
                    photos = photos(),
                    modifier = Modifier.size(320.dp).testTag("pager"),
                    tapToAdvance = true,
                    onDoubleTap = { superLikes++ },
                )
            }
        }

        compose.onNodeWithTag("pager").performTouchInput { doubleClick() }
        compose.waitForIdle()

        assertEquals(1, superLikes)
    }

    @Test
    fun `a single tap never sends a super like`() {
        compose.setContent {
            MakeOutTheme {
                PhotoPager(
                    photos = photos(),
                    modifier = Modifier.size(320.dp).testTag("pager"),
                    tapToAdvance = true,
                    onSinglePhotoTap = { singleTaps++ },
                    onDoubleTap = { superLikes++ },
                )
            }
        }

        compose.onNodeWithTag("pager").performTouchInput { click() }
        compose.waitForIdle()

        assertEquals(0, superLikes)
    }

    @Test
    fun `a right swipe still likes the card`() {
        var likes = 0
        var passes = 0
        compose.setContent {
            MakeOutTheme {
                SwipeProfileCard(
                    profile = profile(),
                    nextProfile = null,
                    deckState = rememberSwipeDeckState(),
                    showDistance = false,
                    onPass = { passes++ },
                    onLike = { likes++ },
                    onSuperLike = { superLikes++ },
                    onOpenDetail = {},
                    modifier = Modifier.size(320.dp).testTag("card"),
                )
            }
        }

        compose.onNodeWithTag("card").performTouchInput { swipeRight() }
        compose.waitForIdle()

        assertEquals(1, likes)
        assertEquals(0, passes)
        assertEquals(0, superLikes)
    }

    @Test
    fun `an upward drag on the card never super likes`() {
        var likes = 0
        var passes = 0
        compose.setContent {
            MakeOutTheme {
                SwipeProfileCard(
                    profile = profile(),
                    nextProfile = null,
                    deckState = rememberSwipeDeckState(),
                    showDistance = false,
                    onPass = { passes++ },
                    onLike = { likes++ },
                    onSuperLike = { superLikes++ },
                    onOpenDetail = {},
                    modifier = Modifier.size(320.dp).testTag("card"),
                )
            }
        }

        compose.onNodeWithTag("card").performTouchInput { swipeUp() }
        compose.waitForIdle()

        assertEquals(0, superLikes)
        assertEquals(0, likes)
        assertEquals(0, passes)
    }

    @Test
    fun `a vertical drag scrolls the profile and never super likes`() {
        var scrollState: androidx.compose.foundation.ScrollState? = null

        compose.setContent {
            MakeOutTheme {
                val scroll = rememberScrollState()
                scrollState = scroll
                Column(
                    Modifier
                        .size(320.dp)
                        .verticalScroll(scroll)
                        .testTag("column"),
                ) {
                    PhotoPager(
                        photos = photos(),
                        modifier = Modifier.height(320.dp).testTag("pager"),
                        tapToAdvance = true,
                        onDoubleTap = { superLikes++ },
                    )
                    Box(Modifier.height(900.dp))
                }
            }
        }

        compose.onNodeWithTag("pager").performTouchInput { swipeUp() }
        compose.waitForIdle()

        assertEquals(0, superLikes)
        val offset = scrollState?.value ?: 0
        assertTrue("the page must scroll", offset > 0)
    }
}
