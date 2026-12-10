package com.makeout.app.feature.matches

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutGradients
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.EmptyState
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.ProfileImage
import com.makeout.app.core.designsystem.component.StatusBadge
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.domain.model.LikerEntry
import com.makeout.app.domain.model.MatchSummary
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.repository.MatchSort

/**
 * Matches is the relationship home: the requests waiting for an answer come
 * first, then the mutual matches.
 *
 * A request row is the same record the Likes tab shows (`get_profile_likes`),
 * and its Like/Pass buttons call the same `submit_swipe` path as a discovery
 * swipe, so a match is still created only by the backend's mutual-like rule.
 * Locked likes stay locked: the row shows the count and sends the member to the
 * existing Likes screen to unlock, exactly as before.
 */
@Composable
fun MatchesScreen(
    onOpenChat: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenLikes: () -> Unit,
    viewModel: MatchesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val matches = state.matches
    val requests = state.revealedRequests

    // A request can arrive while this screen is already open; the root shell
    // refreshes the badge counts on every Realtime signal and on resume.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshAll() }

    MakeOutBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Matches", style = MakeOutTypography.headlineLarge, color = MakeOutColors.TextPrimary)
                    Text(
                        buildString {
                            append("${matches.size} mutual ${if (matches.size == 1) "match" else "matches"}")
                            if (state.requestsTotal > 0) {
                                append(" · ${state.requestsTotal} ")
                                append(if (state.requestsTotal == 1) "request" else "requests")
                            }
                        },
                        style = MakeOutTypography.bodySmall,
                        color = MakeOutColors.TextSecondary,
                    )
                }
                GlassIconButton(
                    icon = Icons.Rounded.SwapVert,
                    contentDescription = "Sort",
                    onClick = {
                        viewModel.refresh(
                            if (state.sort == MatchSort.RECENT) MatchSort.ACTIVE else MatchSort.RECENT,
                        )
                    },
                )
            }

            state.message?.let { message ->
                Row(
                    Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x1A18D6ED))
                        .clickableNoRipple(true, remember { MutableInteractionSource() }, viewModel::dismissMessage)
                        .padding(12.dp),
                ) {
                    Text(message, style = MakeOutTypography.labelMedium, color = MakeOutColors.Cyan)
                }
            }

            if (matches.isEmpty() && requests.isEmpty() && state.hiddenRequestCount == 0 && !state.loading) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EmptyState(
                        emoji = "💫",
                        title = "No matches yet",
                        message = "When you and someone else both like each other, they'll show up here. " +
                            "Requests you receive appear here too.",
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (state.requestsTotal > 0) {
                        item(key = "requests", span = { GridItemSpan(maxLineSpan) }) {
                            RequestsSection(
                                requests = requests,
                                total = state.requestsTotal,
                                hiddenCount = state.hiddenRequestCount,
                                superLikeCount = state.superLikeRequests,
                                responding = state.responding,
                                onLike = viewModel::likeBack,
                                onPass = viewModel::passRequest,
                                onOpenProfile = onOpenProfile,
                                onOpenLikes = onOpenLikes,
                            )
                        }
                    }

                    items(matches, key = { it.id }) { match ->
                        MatchCard(
                            match = match,
                            onClick = { onOpenProfile(match.otherUserId) },
                            onMessage = {
                                match.conversationId?.let(onOpenChat)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RequestsSection(
    requests: List<LikerEntry>,
    total: Int,
    hiddenCount: Int,
    superLikeCount: Int,
    responding: Set<String>,
    onLike: (String) -> Unit,
    onPass: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenLikes: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MakeOutColors.Card)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Requests",
                style = MakeOutTypography.titleMedium,
                color = MakeOutColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            if (superLikeCount > 0) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(MakeOutRadius.pill))
                        .background(MakeOutColors.Pink.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.Star, null, tint = MakeOutColors.Pink, modifier = Modifier.size(12.dp))
                    Text(
                        "$superLikeCount Super ${if (superLikeCount == 1) "Like" else "Likes"}",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.Pink,
                    )
                }
            }
        }

        Text(
            if (total == 1) "1 person is waiting for your answer" else "$total people are waiting for your answer",
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.TextTertiary,
        )

        requests.forEach { request ->
            RequestRow(
                request = request,
                busy = request.userId in responding,
                onLike = { onLike(request.userId) },
                onPass = { onPass(request.userId) },
                onOpen = { onOpenProfile(request.userId) },
            )
        }

        if (hiddenCount > 0) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x1A18D6ED))
                    .clickableNoRipple(true, remember { MutableInteractionSource() }, onOpenLikes)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(width = 40.dp, height = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MakeOutColors.Surface),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        if (hiddenCount == 1) "1 hidden like" else "$hiddenCount hidden likes",
                        style = MakeOutTypography.labelMedium,
                        color = MakeOutColors.Cyan,
                    )
                    Text(
                        "Open Likes to reveal them with Hearts or an ad.",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.TextTertiary,
                    )
                }
                Text("Likes", style = MakeOutTypography.labelMedium, color = MakeOutColors.Pink)
            }
        }
    }
}

@Composable
private fun RequestRow(
    request: LikerEntry,
    busy: Boolean,
    onLike: () -> Unit,
    onPass: () -> Unit,
    onOpen: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MakeOutColors.Surface)
            .clickableNoRipple(!busy, remember { MutableInteractionSource() }, onOpen)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProfileImage(
            photo = request.photo,
            variant = ProfilePhoto.VARIANT_THUMB,
            contentDescription = "${request.displayName}'s photo",
            cornerRadius = 10.dp,
            modifier = Modifier.size(width = 46.dp, height = 56.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    request.age?.let { "${request.displayName}, $it" } ?: request.displayName,
                    style = MakeOutTypography.titleSmall,
                    color = MakeOutColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (request.isSuper) {
                    Icon(
                        Icons.Rounded.Star,
                        contentDescription = "Super Like",
                        tint = MakeOutColors.Pink,
                        modifier = Modifier.padding(start = 4.dp).size(13.dp),
                    )
                }
            }
            Text(
                request.likedAt?.let { "Liked you ${Formatters.relativeTime(it)} ago" } ?: "Liked you",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.TextTertiary,
            )
        }

        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = MakeOutColors.Pink,
                strokeWidth = 2.dp,
            )
        } else {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(MakeOutRadius.pill))
                    .background(MakeOutColors.Surface)
                    .clickableNoRipple(true, remember { MutableInteractionSource() }, onPass),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Pass ${request.displayName}",
                    tint = MakeOutColors.TextSecondary,
                    modifier = Modifier.size(17.dp),
                )
            }
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(MakeOutRadius.pill))
                    .background(Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)))
                    .clickableNoRipple(true, remember { MutableInteractionSource() }, onLike),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = "Like ${request.displayName} back",
                    tint = MakeOutColors.White,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
private fun MatchCard(
    match: MatchSummary,
    onClick: () -> Unit,
    onMessage: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.78f)
            .clip(RoundedCornerShape(22.dp))
            .background(MakeOutColors.Card)
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick),
    ) {
        ProfileImage(
            photo = match.photo,
            variant = ProfilePhoto.VARIANT_CARD,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(MakeOutGradients.cardScrim))

        if (Formatters.isOnline(match.lastActiveAt)) {
            Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                StatusBadge(text = "online", color = MakeOutColors.Success)
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    match.displayName,
                    style = MakeOutTypography.titleMedium,
                    color = MakeOutColors.White,
                )
                match.age?.let {
                    Text(
                        " $it",
                        style = MakeOutTypography.titleMedium,
                        color = MakeOutColors.TextSecondary,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(MakeOutRadius.pill))
                        .background(Color(0xD90A0A0D))
                        .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Favorite,
                        contentDescription = "Like",
                        tint = MakeOutColors.TextPrimary,
                        modifier = Modifier.height(16.dp),
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(MakeOutRadius.pill))
                        .background(Brush.horizontalGradient(listOf(MakeOutColors.Orange, MakeOutColors.Pink)))
                        .clickableNoRipple(true, remember { MutableInteractionSource() }, onMessage),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.ChatBubbleOutline,
                        contentDescription = "Message",
                        tint = MakeOutColors.White,
                        modifier = Modifier.height(17.dp),
                    )
                }
            }
        }
    }
}
