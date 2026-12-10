@file:OptIn(ExperimentalLayoutApi::class)

package com.makeout.app.feature.discovery

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutGradients
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.ActivityPill
import com.makeout.app.core.designsystem.component.PhotoPager
import com.makeout.app.core.designsystem.component.VerifiedBadge
import com.makeout.app.core.designsystem.rememberMotion
import com.makeout.app.domain.model.DiscoveryProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class SwipeDirection { LEFT, RIGHT }

/**
 * Owns the horizontal drag offset so the gesture and the accessibility actions
 * drive the same animation. [committed] is the request lock: once a card is
 * committed to an exit, further drags are ignored until the next card settles,
 * so one gesture can never dispatch two likes.
 *
 * There is deliberately no vertical axis. The hero card lives inside the
 * profile's vertical scroll, and Super Like is a double tap on the photograph,
 * so an upward drag must belong to the page and never to this card.
 */
class SwipeDeckState(private val scope: CoroutineScope, private val motionEnabled: Boolean) {
    val offsetX = Animatable(0f)
    var cardWidthPx: Float = 1080f
    var committed: Boolean = false
        private set

    val rotation: Float get() = offsetX.value / 62f

    val likeAlpha: Float get() = (offsetX.value / (cardWidthPx * 0.30f)).coerceIn(0f, 1f)
    val passAlpha: Float get() = (-offsetX.value / (cardWidthPx * 0.30f)).coerceIn(0f, 1f)

    fun dragBy(dx: Float) {
        if (committed) return
        scope.launch { offsetX.snapTo(offsetX.value + dx) }
    }

    /** Commits only past a real threshold; anything smaller springs back. */
    fun settle(onSwiped: (SwipeDirection) -> Unit) {
        if (committed) return
        val x = offsetX.value
        if (abs(x) <= cardWidthPx * 0.26f) {
            scope.launch { animateBack() }
            return
        }
        val direction = if (x > 0) SwipeDirection.RIGHT else SwipeDirection.LEFT
        scope.launch {
            committed = true
            flyOut(direction)
            onSwiped(direction)
            reset()
            committed = false
        }
    }

    /** A cancelled gesture never dispatches anything; it just returns home. */
    fun cancel() {
        if (committed) return
        scope.launch { animateBack() }
    }

    fun swipe(direction: SwipeDirection, onSwiped: () -> Unit) {
        if (committed) return
        scope.launch {
            committed = true
            flyOut(direction)
            onSwiped()
            reset()
            committed = false
        }
    }

    private suspend fun flyOut(direction: SwipeDirection) {
        val duration = if (motionEnabled) 240 else 1
        val target = if (direction == SwipeDirection.RIGHT) cardWidthPx * 1.6f else -cardWidthPx * 1.6f
        offsetX.animateTo(target, tween(duration))
    }

    private suspend fun animateBack() {
        offsetX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
    }

    suspend fun reset() {
        offsetX.snapTo(0f)
    }
}

@Composable
fun rememberSwipeDeckState(): SwipeDeckState {
    val scope = rememberCoroutineScope()
    val motion = rememberMotion()
    return remember { SwipeDeckState(scope, motion.enabled) }
}

/**
 * Photo-first hero card.
 *
 * The photograph fills the card; activity, name/age/verification, profession,
 * city, distance and three chips sit on the bottom gradient. There are no like
 * or pass buttons: a horizontal drag past the threshold is the only action, and
 * a tap on the left/right half advances the photograph. Vertical drags belong to
 * the enclosing page scroll, so the detail sections below reveal naturally.
 */
@Composable
fun SwipeProfileCard(
    profile: DiscoveryProfile?,
    nextProfile: DiscoveryProfile?,
    deckState: SwipeDeckState,
    showDistance: Boolean,
    onPass: () -> Unit,
    onLike: () -> Unit,
    onSuperLike: () -> Unit,
    onOpenDetail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMakeOutPalette.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Depth cue without downloading a second full asset.
        if (nextProfile != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 0.95f
                        scaleY = 0.95f
                        translationY = 14f
                        alpha = 0.8f
                    }
                    .clip(RoundedCornerShape(28.dp))
                    .background(palette.cardElevated),
            ) {
                PhotoPager(
                    photos = nextProfile.photos,
                    modifier = Modifier.fillMaxSize(),
                    showIndicators = false,
                    overlay = { Box(Modifier.fillMaxSize().background(Color(0x99000000))) },
                )
            }
        }

        if (profile == null) return@Box

        LaunchedEffect(profile.id) {
            deckState.cardWidthPx = with(density) { 360.dp.toPx() }
            deckState.reset()
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = deckState.offsetX.value
                    rotationZ = deckState.rotation
                }
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction("Super Like") {
                            onSuperLike()
                            true
                        },
                        CustomAccessibilityAction("Like") {
                            onLike()
                            true
                        },
                        CustomAccessibilityAction("Pass") {
                            onPass()
                            true
                        },
                    )
                }
                .pointerInput(profile.id) {
                    // Horizontal-only arbitration. This detector never claims a
                    // vertical drag, so an upward drag scrolls the profile
                    // information instead of leaving the card and sending a
                    // Super Like. The horizontal threshold below is unchanged.
                    detectHorizontalDragGestures(
                        onDragStart = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            deckState.dragBy(dragAmount)
                        },
                        onDragEnd = {
                            deckState.settle { direction ->
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                when (direction) {
                                    SwipeDirection.RIGHT -> onLike()
                                    SwipeDirection.LEFT -> onPass()
                                }
                            }
                        },
                        onDragCancel = { deckState.cancel() },
                    )
                }
                .clip(RoundedCornerShape(28.dp))
                .background(palette.card),
        ) {
            PhotoPager(
                photos = profile.photos,
                modifier = Modifier.fillMaxSize(),
                tapToAdvance = true,
                onSinglePhotoTap = onOpenDetail,
                // Double tap on the photograph is the Super Like gesture and
                // the only one: a deliberate two-tap, recognised by the pager's
                // own tap detector so buttons and chips can never trigger it.
                onDoubleTap = onSuperLike,
                userScrollEnabled = false,
                overlay = {
                    Box(Modifier.fillMaxSize().background(MakeOutGradients.cardScrim))
                    HeroInfo(
                        profile = profile,
                        showDistance = showDistance,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                },
            )

            // Gesture feedback stamps
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(24.dp)
                    .graphicsLayer {
                        rotationZ = -14f
                        alpha = deckState.likeAlpha
                    },
            ) {
                StampLabel("LIKE", MakeOutColors.Cyan)
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(24.dp)
                    .graphicsLayer {
                        rotationZ = 14f
                        alpha = deckState.passAlpha
                    },
            ) {
                StampLabel("NOPE", Color(0xFFFF7A6B))
            }

            LikeBurst(
                visible = deckState.likeAlpha > 0.35f,
                modifier = Modifier.align(Alignment.Center),
            )
            PassBurst(
                visible = deckState.passAlpha > 0.35f,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/** Bottom-of-photograph summary, matching the supplied reference hierarchy. */
@Composable
private fun HeroInfo(
    profile: DiscoveryProfile,
    showDistance: Boolean,
    modifier: Modifier = Modifier,
) {
    val distance = profile.distanceKm
    val chips = remember(profile, showDistance) {
        buildList {
            if (profile.sharedInterestCount > 0) {
                add("🤝" to "${profile.sharedInterestCount} in common")
            }
            profile.profession?.takeIf { it.isNotBlank() }?.let {
                add("💼" to Formatters.truncate(it, 24))
            }
            if (showDistance && distance != null) {
                Formatters.distance(distance).let { add("➤" to it) }
            } else {
                profile.city?.substringBefore(",")?.trim()?.takeIf { it.isNotBlank() }?.let {
                    add("📍" to it)
                }
            }
            profile.interests.forEach { interest ->
                if (size < 3) add(interest.emoji to interest.name)
            }
        }.distinctBy { it.second }.take(3)
    }

    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        ActivityPill(lastActiveAt = profile.lastActiveAt, onDarkSurface = true)

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                text = profile.age?.let { "${profile.displayName}, $it" } ?: profile.displayName,
                style = MakeOutTypography.headlineLarge.copy(fontSize = 28.sp, lineHeight = 33.sp),
                color = MakeOutColors.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            VerifiedBadge(isVerified = profile.isVerified, size = 20.dp)
        }

        if (profile.isDemo) {
            Text(
                "Sample profile - not a real member",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.Cyan,
            )
        }

        profile.profession?.takeIf { it.isNotBlank() }?.let { profession ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("🎨", style = MakeOutTypography.labelSmall)
                Text(
                    profession,
                    style = MakeOutTypography.bodySmall,
                    color = MakeOutColors.White.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        profile.city?.takeIf { it.isNotBlank() }?.let { city ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("📍", style = MakeOutTypography.labelSmall)
                Text(
                    city,
                    style = MakeOutTypography.bodySmall,
                    color = MakeOutColors.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (showDistance) {
            Formatters.distanceAway(distance)?.let { label ->
                Text(
                    label,
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.White.copy(alpha = 0.70f),
                    modifier = Modifier.padding(start = 20.dp),
                )
            }
        }

        if (chips.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 5.dp),
            ) {
                chips.forEach { (emoji, label) ->
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(MakeOutRadius.pill))
                            .background(Color(0x26FFFFFF))
                            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(MakeOutRadius.pill))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(emoji, style = MakeOutTypography.labelSmall)
                        Text(
                            label,
                            style = MakeOutTypography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                            color = MakeOutColors.White,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Like feedback: small → fade in → scale up with a springy bounce → settle. */
@Composable
private fun LikeBurst(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(110)) + scaleIn(
            initialScale = 0.55f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
        ),
        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f, animationSpec = tween(140)),
    ) {
        Box(
            Modifier
                .size(118.dp)
                .clip(CircleShape)
                .background(MakeOutColors.Pink.copy(alpha = 0.20f))
                .border(1.dp, MakeOutColors.Pink.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Favorite,
                contentDescription = "Like",
                tint = MakeOutColors.Pink,
                modifier = Modifier.size(62.dp),
            )
        }
    }
}

/**
 * Super Like feedback: a star-heart in the brand pink, springier than Like.
 * Rendered as an overlay by Discovery so it survives the card being consumed.
 */
@Composable
fun SuperLikeBurst(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(100)) + scaleIn(
            initialScale = 0.45f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow,
            ),
        ),
        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.8f, animationSpec = tween(140)),
    ) {
        Box(
            Modifier
                .size(136.dp)
                .clip(CircleShape)
                .background(MakeOutColors.Pink.copy(alpha = 0.22f))
                .border(2.dp, MakeOutColors.Pink.copy(alpha = 0.75f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Star,
                contentDescription = "Super Like",
                tint = MakeOutColors.Pink,
                modifier = Modifier.size(70.dp),
            )
        }
    }
}

/** Pass feedback: same spring cadence, muted coral cross. */
@Composable
private fun PassBurst(visible: Boolean, modifier: Modifier = Modifier) {
    val passTint = Color(0xFFFF7A6B)
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(110)) + scaleIn(
            initialScale = 0.55f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
        ),
        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f, animationSpec = tween(140)),
    ) {
        Box(
            Modifier
                .size(104.dp)
                .clip(CircleShape)
                .background(passTint.copy(alpha = 0.16f))
                .border(1.dp, passTint.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = "Pass",
                tint = passTint,
                modifier = Modifier.size(52.dp),
            )
        }
    }
}

@Composable
private fun StampLabel(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .border(3.dp, color, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text, style = MakeOutTypography.titleLarge, color = color)
    }
}
