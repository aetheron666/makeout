package com.makeout.app.core.designsystem.component

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.rememberMotion
import com.makeout.app.domain.model.ProfilePhoto

/**
 * Decodes the 6x6 placeholder produced at upload time into a soft gradient.
 * This is real pixel data from the photo, so the first paint already matches the
 * final image instead of flashing a grey rectangle.
 *
 * Falls back to theme-aware neutrals: a light-theme placeholder must be a light
 * grey, never the near-black surface used by the dark theme.
 */
@Composable
fun placeholderBrush(placeholder: String?): Brush {
    val palette = LocalMakeOutPalette.current
    val fallback = listOf(palette.placeholderStart, palette.placeholderEnd)
    if (placeholder == null || !placeholder.startsWith("v1:")) {
        return Brush.linearGradient(fallback)
    }
    val colors = runCatching {
        val bytes = android.util.Base64.decode(placeholder.removePrefix("v1:"), android.util.Base64.NO_WRAP)
        if (bytes.size < 108) return@runCatching emptyList()
        listOf(0, 2, 4).map { row ->
            var r = 0; var g = 0; var b = 0
            for (col in 0 until 6) {
                val index = (row * 6 + col) * 3
                r += bytes[index].toInt() and 0xFF
                g += bytes[index + 1].toInt() and 0xFF
                b += bytes[index + 2].toInt() and 0xFF
            }
            Color(r / 6, g / 6, b / 6)
        }
    }.getOrNull().orEmpty()

    return if (colors.size == 3) {
        Brush.verticalGradient(colors)
    } else {
        Brush.linearGradient(fallback)
    }
}

/**
 * Async profile image: placeholder gradient -> crossfade -> decoded photo.
 * `variant` selects which pre-generated size to request so the discovery card
 * never downloads a 1080px asset.
 */
@Composable
fun ProfileImage(
    photo: ProfilePhoto?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    variant: String = ProfilePhoto.VARIANT_CARD,
    contentScale: ContentScale = ContentScale.Crop,
    cornerRadius: Dp = 0.dp,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    val motion = rememberMotion()
    val context = LocalContext.current
    val url = photo?.url(com.makeout.app.domain.model.MediaVariant.entries.firstOrNull { it.key == variant } ?: com.makeout.app.domain.model.MediaVariant.CARD)
        ?: photo?.variants?.values?.firstOrNull()

    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(placeholderBrush(photo?.blurHash)),
    ) {
        if (!url.isNullOrBlank()) {
            Crossfade(
                targetState = url,
                animationSpec = tween(motion.durationMillis(260)),
                label = "imageCrossfade",
            ) { target ->
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(target)
                        .crossfade(false)
                        .build(),
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        overlay?.invoke(this)
    }
}

/**
 * Photo pager with slim progress indicators.
 *
 * [tapToAdvance] adds the reference's invisible left/right navigation zones;
 * a profile with a single photograph falls through to [onSinglePhotoTap] instead
 * of showing a dead tap area.
 *
 * [onDoubleTap] is the Super Like gesture on the discovery hero. It is handled in
 * the same detector as the tap zones and never as a global click listener, so
 * buttons, chips and the profile's scrollable sections can never trigger it. A
 * double tap cancels the pending single tap, which is why photo navigation can
 * never fire from the same gesture.
 */
@Composable
fun PhotoPager(
    photos: List<ProfilePhoto>,
    modifier: Modifier = Modifier,
    onPhotoTap: (() -> Unit)? = null,
    showIndicators: Boolean = true,
    variant: String = ProfilePhoto.VARIANT_CARD,
    tapToAdvance: Boolean = false,
    onSinglePhotoTap: (() -> Unit)? = null,
    onDoubleTap: (() -> Unit)? = null,
    /** False on the discovery hero so horizontal drags reach the swipe gesture. */
    userScrollEnabled: Boolean = true,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    if (photos.isEmpty()) {
        Box(modifier.background(Brush.linearGradient(listOf(MakeOutColors.PlaceholderStart, MakeOutColors.PlaceholderEnd))))
        return
    }
    val pagerState = rememberPagerState(pageCount = { photos.size })
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    Box(modifier) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            userScrollEnabled = userScrollEnabled,
            key = { photos[it].id },
        ) { page ->
            val photo = photos[page]
            ProfileImage(
                photo = photo,
                variant = variant,
                modifier = Modifier.fillMaxSize(),
                contentDescription = photo.caption ?: "Profile photo ${page + 1}",
            )
        }

        // Invisible tap zones: left half goes back a photo, right half forward,
        // and the same detector recognises the Super Like double tap. Because
        // onDoubleTap is only supplied where the gesture is wanted, every other
        // pager keeps an immediate single tap.
        if (tapToAdvance) {
            val doubleTap = onDoubleTap
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(photos.size, doubleTap != null) {
                        detectTapGestures(
                            onDoubleTap = if (doubleTap == null) null else { _ -> doubleTap() },
                            onTap = { offset ->
                                when {
                                    photos.size > 1 -> {
                                        val forward = offset.x > size.width / 2f
                                        val target = if (forward) {
                                            pagerState.currentPage + 1
                                        } else {
                                            pagerState.currentPage - 1
                                        }
                                        scope.launch {
                                            pagerState.animateScrollToPage(
                                                target.coerceIn(0, photos.lastIndex),
                                            )
                                        }
                                    }
                                    onSinglePhotoTap != null -> onSinglePhotoTap()
                                }
                            },
                        )
                    },
            )
        }

        if (overlay != null) {
            overlay()
        }

        if (showIndicators && photos.size > 1) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                photos.forEachIndexed { index, _ ->
                    Box(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 2.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(
                                if (index == pagerState.currentPage) MakeOutColors.White
                                else Color(0x55FFFFFF),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
fun PhotoTile(photo: ProfilePhoto?, label: String? = null, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(MakeOutColors.Card)) {
        ProfileImage(
            photo = photo,
            variant = ProfilePhoto.VARIANT_THUMB,
            modifier = Modifier.fillMaxSize(),
        )
        if (label != null) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xAA000000))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Text(label, style = MakeOutTypography.labelSmall, color = MakeOutColors.White)
            }
        }
    }
}

@Composable
fun PhotoCountBadge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(CircleShape)
            .background(Color(0x66000000))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text("$count", style = MakeOutTypography.labelSmall, color = MakeOutColors.White)
    }
}

@Composable
fun CircleAvatar(photo: ProfilePhoto?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(MakeOutColors.Card),
    ) {
        if (photo != null) {
            ProfileImage(
                photo = photo,
                variant = ProfilePhoto.VARIANT_THUMB,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(MakeOutColors.Pink, MakeOutColors.Cyan))))
        }
    }
}

@Composable
fun InitialAvatar(initials: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(MakeOutColors.AvatarStart, MakeOutColors.AvatarEnd))),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, style = MakeOutTypography.titleMedium, color = MakeOutColors.TextSecondary)
    }
}
