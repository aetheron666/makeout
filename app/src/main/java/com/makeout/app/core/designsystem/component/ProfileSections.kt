package com.makeout.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.GenderIdentity
import com.makeout.app.domain.model.Interest
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.model.PromptAnswer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow

/**
 * Independent rounded information container.
 *
 * Sections are visually separated on purpose: the first-view summary answers
 * "who is this", and each of these answers one question at a time as the member
 * scrolls.
 */
@Composable
fun InfoSection(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.outline, shape)
            .padding(contentPadding),
    ) {
        Text(title, style = MakeOutTypography.titleMedium, color = palette.textPrimary)
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MakeOutTypography.labelSmall, color = palette.textTertiary)
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
fun AboutSection(bio: String, modifier: Modifier = Modifier) {
    InfoSection("About", modifier) {
        Text(
            text = bio.ifBlank { "They haven't written an intro yet." },
            style = MakeOutTypography.bodyMedium,
            color = LocalMakeOutPalette.current.textSecondary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InterestsSection(
    interests: List<Interest>,
    modifier: Modifier = Modifier,
    sharedInterestCount: Int = 0,
) {
    if (interests.isEmpty()) return
    val palette = LocalMakeOutPalette.current
    InfoSection(
        title = "Interests",
        modifier = modifier,
        subtitle = if (sharedInterestCount > 0) "$sharedInterestCount in common with you" else null,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            interests.groupBy { it.categoryName }.forEach { (category, items) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        category.uppercase(),
                        style = MakeOutTypography.labelSmall,
                        color = palette.textTertiary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items.forEach { interest ->
                            MetaPill(
                                text = "${interest.emoji} ${interest.name}",
                                container = palette.chipBackground,
                                contentColor = palette.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Additional photographs as a horizontal gallery. Renders nothing at all for a
 * single-photo profile — no empty container, no placeholder rail.
 */
@Composable
fun PhotoGallerySection(
    photos: List<ProfilePhoto>,
    modifier: Modifier = Modifier,
) {
    val additional = remember(photos) { photos.drop(1) }
    if (additional.isEmpty()) return
    val palette = LocalMakeOutPalette.current
    var lightboxIndex by remember { mutableStateOf<Int?>(null) }

    InfoSection(
        title = "Photos",
        modifier = modifier,
        subtitle = "${photos.size} photos",
        contentPadding = PaddingValues(vertical = 18.dp),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(additional, key = { _, photo -> photo.id }) { index, photo ->
                Box(
                    Modifier
                        .width(132.dp)
                        .aspectRatio(0.78f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.cardElevated)
                        .clickable { lightboxIndex = index + 1 },
                ) {
                    ProfileImage(
                        photo = photo,
                        variant = ProfilePhoto.VARIANT_THUMB,
                        modifier = Modifier.fillMaxSize(),
                        contentDescription = photo.caption ?: "Photo ${index + 2}",
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Tap a photo to view it full size",
            style = MakeOutTypography.labelSmall,
            color = palette.textTertiary,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
    }

    lightboxIndex?.let { start ->
        PhotoLightbox(photos = photos, startIndex = start, onDismiss = { lightboxIndex = null })
    }
}

/** Full-screen viewer; Coil reuses its disk cache, so this is not a re-download. */
@Composable
fun PhotoLightbox(
    photos: List<ProfilePhoto>,
    startIndex: Int,
    onDismiss: () -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, photos.lastIndex)) {
        photos.size
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color(0xF2050505))) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                ProfileImage(
                    photo = photos[page],
                    variant = ProfilePhoto.VARIANT_FULL,
                    modifier = Modifier.fillMaxSize().padding(vertical = 40.dp),
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(18.dp)
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color(0x66FFFFFF))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "Close", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            if (photos.size > 1) {
                Text(
                    "${pagerState.currentPage + 1} / ${photos.size}",
                    style = MakeOutTypography.labelMedium,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(24.dp)
                        .wrapContentWidth(),
                )
            }
        }
    }
}


// v0.3 discovery story cards ------------------------------------------------

/** Rounded, theme-aware card with the reference's pink uppercase heading. */
@Composable
fun StoryCard(
    title: String,
    emoji: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.outline, shape)
            .padding(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, style = MakeOutTypography.labelMedium)
            Spacer(Modifier.width(6.dp))
            Text(
                title.uppercase(),
                style = MakeOutTypography.labelMedium,
                color = MakeOutColors.Pink,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) {
                Text(trailing, style = MakeOutTypography.labelSmall, color = palette.textTertiary)
            }
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/**
 * Legacy single prompt card. Still used for the fallback payload from an older
 * backend; new profiles render [ProfilePromptCard] for each chosen prompt.
 */
@Composable
fun IdealSundaySection(text: String?, modifier: Modifier = Modifier) {
    if (text.isNullOrBlank()) return
    val palette = LocalMakeOutPalette.current
    StoryCard(title = "My Ideal Sunday", emoji = "☀", modifier = modifier) {
        Text(
            text = "\u201C$text\u201D",
            style = MakeOutTypography.bodyMedium,
            color = palette.textSecondary,
        )
    }
}

/**
 * One member-chosen prompt. The heading is that member's actual question, not a
 * fixed product string; the card keeps the established pink accent, icon and
 * rounded surface.
 */
@Composable
fun ProfilePromptCard(answer: PromptAnswer, modifier: Modifier = Modifier) {
    if (answer.answer.isBlank()) return
    val palette = LocalMakeOutPalette.current
    StoryCard(title = answer.promptText, emoji = "✎", modifier = modifier) {
        Text(
            text = "\u201C${answer.answer}\u201D",
            style = MakeOutTypography.bodyMedium,
            color = palette.textSecondary,
        )
    }
}

/** All visible prompts, in the member's own order. Nothing when there are none. */
@Composable
fun ProfilePromptsSection(prompts: List<PromptAnswer>, modifier: Modifier = Modifier) {
    if (prompts.isEmpty()) return
    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        prompts.forEach { answer -> ProfilePromptCard(answer) }
    }
}

/** Basics and interests, only from the profile payload; empty chips are skipped. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BasicsInterestsSection(profile: DiscoveryProfile, modifier: Modifier = Modifier) {
    val chips = buildList {
        profile.gender
            ?.takeIf { it != GenderIdentity.PREFER_NOT_TO_SAY }
            ?.let { add("👤" to it.label) }
        profile.heightCm?.let { add("📏" to Formatters.heightDual(it)) }
        profile.maritalStatus?.let { add(it.emoji to it.label.substringBefore(" ·")) }
        profile.zodiac?.let { add(it.emoji to it.displayName) }
        add(profile.intent.emoji to profile.intent.label)
        profile.interests.forEach { add(it.emoji to it.name) }
    }.distinctBy { it.second }
    if (chips.isEmpty()) return
    StoryCard(title = "Basics & Interests", emoji = "⚙", modifier = modifier) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            chips.forEach { (emoji, label) -> MetaPill(text = label, emoji = emoji) }
        }
    }
}

/** Relationship intent chips; the member may select more than one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RelationshipGoalsSection(goals: List<String>, modifier: Modifier = Modifier) {
    if (goals.isEmpty()) return
    StoryCard(title = "Relationship Goals", emoji = "♡", modifier = modifier) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            goals.forEach { goal -> MetaPill(text = goal, emoji = goalEmoji(goal)) }
        }
    }
}

private fun goalEmoji(goal: String): String {
    val value = goal.lowercase()
    return when {
        value.contains("monogamy") -> "🔒"
        value.contains("open to short") -> "⏳"
        value.contains("short") -> "⚡"
        value.contains("figuring") -> "🧭"
        value.contains("where it goes") -> "🌱"
        value.contains("long") -> "💗"
        else -> "♡"
    }
}

/** Photos & Moments: portrait cards with captions inside a horizontal rail. */
@Composable
fun PhotosMomentsSection(photos: List<ProfilePhoto>, modifier: Modifier = Modifier) {
    if (photos.isEmpty()) return
    val palette = LocalMakeOutPalette.current
    var lightboxIndex by remember { mutableStateOf<Int?>(null) }

    StoryCard(
        title = "Photos & Moments",
        emoji = "▣",
        modifier = modifier,
        trailing = "${photos.size} photo${if (photos.size == 1) "" else "s"}",
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(photos, key = { _, photo -> photo.id }) { index, photo ->
                Box(
                    Modifier
                        .width(176.dp)
                        .aspectRatio(0.72f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.cardElevated)
                        .clickable { lightboxIndex = index },
                ) {
                    ProfileImage(
                        photo = photo,
                        variant = ProfilePhoto.VARIANT_CARD,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        contentDescription = photo.caption ?: "Photo ${index + 1}",
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.55f to Color.Transparent,
                                    1f to Color(0xCC000000),
                                ),
                            ),
                    )
                    Column(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        photo.caption?.takeIf { it.isNotBlank() }?.let { caption ->
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(MakeOutRadius.pill))
                                    .background(Color(0x66000000))
                                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(MakeOutRadius.pill))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    caption,
                                    style = MakeOutTypography.labelSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            "${index + 1}/${photos.size}",
                            style = MakeOutTypography.labelSmall,
                            color = Color(0xB3FFFFFF),
                        )
                    }
                }
            }
        }
    }

    lightboxIndex?.let { start ->
        PhotoLightbox(photos = photos, startIndex = start, onDismiss = { lightboxIndex = null })
    }
}
