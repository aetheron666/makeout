package com.makeout.app.feature.likes

import android.app.Activity
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutGradients
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.EmptyState
import com.makeout.app.core.designsystem.component.GlassButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.ProfileImage
import com.makeout.app.core.designsystem.component.SegmentedTabs
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.domain.model.LikerEntry
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.model.ViewerEntry
import androidx.compose.foundation.interaction.MutableInteractionSource

@Composable
fun LikesScreen(
    onOpenProfile: (String) -> Unit,
    onOpenHearts: () -> Unit,
    viewModel: LikesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity

    MakeOutBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                Text("Likes", style = MakeOutTypography.headlineLarge, color = MakeOutColors.TextPrimary)
                Text(
                    if (state.tab == LikesViewModel.Tab.LIKES) {
                        if (state.superLikeTotal > 0) {
                            "${state.totalLikes} people liked you · ${state.superLikeTotal} Super Like" +
                                if (state.superLikeTotal == 1) "" else "s"
                        } else {
                            "${state.totalLikes} people liked you"
                        }
                    } else {
                        "${state.views.size} people viewed you"
                    },
                    style = MakeOutTypography.bodySmall,
                    color = MakeOutColors.TextSecondary,
                )
            }

            Row(Modifier.padding(horizontal = 20.dp)) {
                SegmentedTabs(
                    options = listOf("Likes", "Visitors"),
                    selectedIndex = if (state.tab == LikesViewModel.Tab.LIKES) 0 else 1,
                    onSelect = {
                        viewModel.setTab(if (it == 0) LikesViewModel.Tab.LIKES else LikesViewModel.Tab.VIEWS)
                    },
                )
            }

            state.message?.let { message ->
                Row(
                    Modifier
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x1A18D6ED))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        message,
                        style = MakeOutTypography.labelMedium,
                        color = MakeOutColors.Cyan,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.showWalletPrompt) {
                        Text(
                            "Open wallet",
                            style = MakeOutTypography.labelMedium,
                            color = MakeOutColors.Pink,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickableNoRipple(true, remember { MutableInteractionSource() }) {
                                    viewModel.dismissWalletPrompt()
                                    onOpenHearts()
                                }
                                .padding(6.dp),
                        )
                    }
                }
            }

            state.pendingUnlock?.let { liker ->
                UnlockDialog(
                    liker = liker,
                    cost = state.unlockCost ?: 30,
                    balance = state.heartsBalance,
                    reward = state.adReward ?: 30,
                    insufficient = state.unlockInsufficient,
                    busy = state.unlocking || state.earning,
                    onConfirm = viewModel::confirmUnlock,
                    onEarn = { activity?.let(viewModel::earnHearts) },
                    onCancel = viewModel::cancelUnlock,
                )
            }

            if (state.tab == LikesViewModel.Tab.LIKES) {
                if (state.likes.isEmpty() && !state.loading) {
                    EmptyState(
                        emoji = "💘",
                        title = "No likes yet",
                        message = "Keep swiping — the right people are out there.",
                        modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(16.dp, 14.dp, 16.dp, 120.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.likes, key = { it.userId }) { liker ->
                            LikerCard(
                                liker = liker,
                                unlockCost = state.unlockCost,
                                busy = state.unlocking,
                                onLike = {
                                    viewModel.likeBack(liker.userId)
                                    onOpenProfile(liker.userId)
                                },
                                // Never spend on a tap: the confirmation dialog
                                // names the person, the cost and the balance.
                                onUnlockWithHearts = { viewModel.requestUnlock(liker) },
                                onUnlockWithAd = { activity?.let(viewModel::unlockWithAd) },
                                onPass = { viewModel.passLiker(liker.userId) },
                            )
                        }
                    }
                }

                RewardedUnlockCard(
                    text = "Reveal more people who liked you with an ad",
                    enabled = activity != null && !state.unlocking,
                    loading = state.unlocking,
                    onClick = { activity?.let(viewModel::unlockWithAd) },
                )

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${state.heartsBalance} ❤️ available" +
                            (state.unlockCost?.let { " · $it to reveal one" } ?: ""),
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.TextTertiary,
                    )
                    Text(
                        "Heart wallet",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.Pink,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickableNoRipple(true, remember { MutableInteractionSource() }, onOpenHearts)
                            .padding(4.dp),
                    )
                }
            } else {
                if (state.views.isEmpty() && !state.loading) {
                    EmptyState(
                        emoji = "👀",
                        title = "No visitors yet",
                        message = "Complete your profile with a few good photos to get noticed.",
                        modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(16.dp, 14.dp, 16.dp, 120.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.views, key = { it.userId }) { viewer ->
                            ViewerCard(viewer = viewer, onClick = {
                                if (viewer.isRevealed) onOpenProfile(viewer.userId)
                                else activity?.let(viewModel::unlockWithAd)
                            })
                        }
                    }
                }

                RewardedUnlockCard(
                    text = "Reveal more profile visitors",
                    enabled = activity != null && !state.unlocking,
                    loading = state.unlocking,
                    onClick = { activity?.let(viewModel::unlockWithAd) },
                )
            }
        }
    }
}

@Composable
private fun LikerCard(
    liker: LikerEntry,
    unlockCost: Int?,
    busy: Boolean,
    onLike: () -> Unit,
    onUnlockWithHearts: () -> Unit,
    onUnlockWithAd: () -> Unit,
    onPass: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.76f)
            .clip(RoundedCornerShape(22.dp))
            .background(MakeOutColors.Card),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                // A locked like is ~80% obscured: the shape is visible, the
                // identity is not. The server also withholds the name, age and
                // every variant except the small thumbnail.
                .then(if (!liker.isRevealed) Modifier.blur(28.dp) else Modifier),
        ) {
            ProfileImage(
                photo = liker.photo,
                variant = if (liker.isRevealed) ProfilePhoto.VARIANT_CARD else ProfilePhoto.VARIANT_THUMB,
                contentDescription = if (liker.isRevealed) liker.displayName else "Locked profile",
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(MakeOutGradients.cardScrim))

        // A distinct, prominent marker for a Super Like. It is never inferred:
        // the server marks the event, the client only renders it.
        if (liker.isSuper) {
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(MakeOutRadius.pill))
                    .background(MakeOutColors.Pink.copy(alpha = 0.92f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.Star, null, tint = MakeOutColors.White, modifier = Modifier.size(12.dp))
                Text("SUPER LIKE", style = MakeOutTypography.labelSmall, color = MakeOutColors.White)
            }
        }

        if (!liker.isRevealed) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .clickableNoRipple(!busy, remember { MutableInteractionSource() }, onUnlockWithHearts)
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.Lock, null, tint = MakeOutColors.White, modifier = Modifier.size(22.dp))
                Text("Hidden", style = MakeOutTypography.labelSmall, color = MakeOutColors.White)
                if (unlockCost != null) {
                    Text(
                        "Unlock · $unlockCost ❤️",
                        style = MakeOutTypography.labelMedium,
                        color = MakeOutColors.White,
                    )
                    Text(
                        "or watch an ad",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.White.copy(alpha = 0.8f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickableNoRipple(!busy, remember { MutableInteractionSource() }, onUnlockWithAd)
                            .padding(4.dp),
                    )
                }
            }
        } else {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(liker.displayName, style = MakeOutTypography.titleSmall, color = MakeOutColors.White)
                    liker.age?.let {
                        Text(" $it", style = MakeOutTypography.titleSmall, color = MakeOutColors.TextSecondary)
                    }
                }
                Text(
                    Formatters.relativeTime(liker.likedAt) + " ago",
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.TextTertiary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(MakeOutRadius.pill))
                            .background(Color(0xD90A0A0D))
                            .clickableNoRipple(true, remember { MutableInteractionSource() }, onPass),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Pass", style = MakeOutTypography.labelSmall, color = MakeOutColors.TextSecondary)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(MakeOutRadius.pill))
                            .background(Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)))
                            .clickableNoRipple(true, remember { MutableInteractionSource() }, onLike),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Favorite, "Like back", tint = MakeOutColors.White, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

/**
 * Confirmation before spending. It shows the still-blurred preview, the server
 * cost, the live balance, and the Earn path when the balance is short.
 */
@Composable
private fun UnlockDialog(
    liker: LikerEntry,
    cost: Int,
    balance: Int,
    reward: Int,
    insufficient: Boolean,
    busy: Boolean,
    onConfirm: () -> Unit,
    onEarn: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        containerColor = MakeOutColors.Surface,
        title = {
            Text(
                if (insufficient) "Not enough Hearts" else "Unlock this profile?",
                color = MakeOutColors.TextPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MakeOutColors.Card),
                ) {
                    ProfileImage(
                        photo = liker.photo,
                        variant = ProfilePhoto.VARIANT_THUMB,
                        contentDescription = "Locked profile",
                        modifier = Modifier.fillMaxSize().blur(28.dp),
                    )
                }
                Text(
                    if (insufficient) {
                        "Not enough Hearts. Watch a rewarded video to earn $reward Hearts."
                    } else {
                        "Unlock this profile for $cost ❤️?"
                    },
                    style = MakeOutTypography.bodyMedium,
                    color = MakeOutColors.TextSecondary,
                )
                Text(
                    "Balance: $balance ❤️",
                    style = MakeOutTypography.labelMedium,
                    color = MakeOutColors.TextTertiary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = if (insufficient) onEarn else onConfirm, enabled = !busy) {
                Text(
                    if (insufficient) "Earn $reward ❤️" else "Confirm unlock",
                    color = MakeOutColors.Pink,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !busy) {
                Text("Cancel", color = MakeOutColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun ViewerCard(viewer: ViewerEntry, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.9f)
            .clip(RoundedCornerShape(20.dp))
            .background(MakeOutColors.Card)
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (!viewer.isRevealed) Modifier.blur(18.dp) else Modifier),
        ) {
            ProfileImage(
                photo = viewer.photo,
                variant = ProfilePhoto.VARIANT_CARD,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(MakeOutGradients.cardScrim))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp),
        ) {
            Text(
                if (viewer.isRevealed) viewer.displayName else "Hidden visitor",
                style = MakeOutTypography.titleSmall,
                color = MakeOutColors.White,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Visibility, null, tint = MakeOutColors.TextTertiary, modifier = Modifier.size(11.dp))
                Text(
                    Formatters.relativeTime(viewer.viewedAt),
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.TextTertiary,
                )
            }
        }
    }
}

@Composable
private fun RewardedUnlockCard(text: String, enabled: Boolean, loading: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0x1A18D6ED))
            .clickableNoRipple(enabled, remember { MutableInteractionSource() }, onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("🎁", style = MakeOutTypography.titleMedium)
            Column(Modifier.weight(1f)) {
                Text(
                    if (loading) "Verifying reward…" else text,
                    style = MakeOutTypography.labelMedium,
                    color = MakeOutColors.Cyan,
                )
                Text(
                    "Watch a short ad — verified by our server before anything unlocks.",
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.TextTertiary,
                )
            }
        }
    }
}
