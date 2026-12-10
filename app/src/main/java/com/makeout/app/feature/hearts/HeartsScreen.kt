package com.makeout.app.feature.hearts

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.BuildConfig
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.EmptyState
import com.makeout.app.core.designsystem.component.GlassButton
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.NeonButton
import com.makeout.app.core.designsystem.component.ShimmerBox
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.core.designsystem.component.safeDrawingPadding
import com.makeout.app.domain.model.DailyRewardDay
import com.makeout.app.domain.model.DailyRewardState
import com.makeout.app.domain.model.HeartStoreProduct
import com.makeout.app.domain.model.HeartTransaction
import com.makeout.app.domain.model.HeartWallet
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.util.Locale

/**
 * Hearts & Rewards.
 *
 * Every number is the server's: the balance, the seven-day track, the rewarded
 * amount and the ledger come from Supabase. Package prices are Google Play's
 * localized `ProductDetails`, never a local table. Nothing on this screen can
 * write a balance.
 */
@Composable
fun HeartsScreen(
    onBack: () -> Unit,
    onOpenLikes: () -> Unit,
    viewModel: HeartsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = LocalMakeOutPalette.current
    val activity = LocalContext.current as? Activity
    val wallet = state.wallet
    var pendingProduct by remember { mutableStateOf<HeartStoreProduct?>(null) }

    MakeOutBackground {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Column(Modifier.weight(1f)) {
                    Text("Hearts & Rewards", style = MakeOutTypography.headlineMedium, color = palette.textPrimary)
                    Text(
                        "Earn Hearts, collect rewards and unlock more ways to connect.",
                        style = MakeOutTypography.labelSmall,
                        color = palette.textTertiary,
                    )
                }
                GlassIconButton(
                    Icons.Rounded.Refresh,
                    "Refresh Heart balance",
                    viewModel::load,
                )
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp),
            ) {
                if (wallet == null && state.loading) {
                    WalletSkeleton()
                } else {
                    // Every section owns its own read and its own failure state, so
                    // a wallet problem can never blank the rewards, store or ledger.
                    if (wallet != null) {
                        BalanceCard(
                            wallet = wallet,
                            refreshing = state.refreshing,
                            stale = state.walletError != null,
                        )
                    } else {
                        WalletErrorCard(
                            message = state.walletError ?: "Your Heart balance couldn't be loaded.",
                            onRetry = viewModel::load,
                        )
                    }

                    state.message?.let { message ->
                        Notice(
                            text = message,
                            accent = MakeOutColors.Pink,
                            onClick = viewModel::dismissMessage,
                        )
                    }
                    state.error?.let { error ->
                        Notice(
                            text = error,
                            accent = MakeOutColors.Danger,
                            onClick = viewModel::dismissError,
                        )
                    }

                    DailyRewardsSection(
                        state = state,
                        onClaim = viewModel::claimReward,
                    )

                    WatchAndEarnSection(
                        state = state,
                        enabled = activity != null &&
                            state.adPhase != AdPhase.LOADING &&
                            state.adPhase != AdPhase.VERIFYING,
                        onWatch = { activity?.let(viewModel::earnHearts) },
                    )

                    StoreSection(
                        state = state,
                        onPurchase = { product -> pendingProduct = product },
                        onRetry = viewModel::load,
                    )

                    HistorySection(
                        state = state,
                        onToggle = viewModel::toggleHistory,
                        onLoadMore = { viewModel.loadHistory(append = true) },
                        onRetry = { viewModel.loadHistory() },
                    )

                    if (wallet != null) {
                        UnlockCard(wallet = wallet, onOpenLikes = onOpenLikes)
                    }

                    Text(
                        "Hearts are a virtual reward with no cash value. They cannot be transferred, withdrawn or " +
                            "redeemed for money. Welcome rewards are granted once per MakeOut account. Rewarded " +
                            "videos and purchases are credited only after MakeOut verifies the reward with Google. " +
                            "Mutual matches and private chat never require Hearts.",
                        style = MakeOutTypography.labelSmall,
                        color = palette.textTertiary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
                    )
                    Spacer(Modifier.height(12.dp).navigationBarsPadding())
                }
            }
        }

        val product = pendingProduct
        val price = product?.let { state.offers[it.productId]?.formattedPrice }
        if (product != null && price != null) {
            PurchaseDialog(
                product = product,
                price = price,
                onDismiss = { pendingProduct = null },
                onConfirm = {
                    pendingProduct = null
                    activity?.let { viewModel.purchase(it, product.productId) }
                },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Balance
// ---------------------------------------------------------------------------
@Composable
private fun BalanceCard(wallet: HeartWallet, refreshing: Boolean, stale: Boolean = false) {
    val palette = LocalMakeOutPalette.current
    val balance by animateIntAsState(
        targetValue = wallet.balance,
        animationSpec = tween(durationMillis = 650),
        label = "heartBalance",
    )

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange))),
    ) {
        // Decorative heart, low alpha, no animation.
        Icon(
            Icons.Filled.Favorite,
            contentDescription = null,
            tint = MakeOutColors.White.copy(alpha = 0.12f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .size(112.dp),
        )
        Column(Modifier.padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "YOUR HEARTS",
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.White.copy(alpha = 0.85f),
                )
                if (refreshing) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        color = MakeOutColors.White,
                        strokeWidth = 1.5.dp,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatCount(balance),
                    style = MakeOutTypography.displayMedium,
                    color = MakeOutColors.White,
                )
                Spacer(Modifier.width(8.dp))
                Text("❤️", fontSize = 26.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                // A cached number is never presented as a fresh server read.
                if (stale) {
                    "Last known balance · refresh failed, try again"
                } else {
                    "Verified by MakeOut · updated after every reward and purchase"
                },
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.White.copy(alpha = 0.82f),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    "${formatCount(wallet.lifetimeEarned)} earned",
                    style = MakeOutTypography.labelMedium,
                    color = MakeOutColors.White.copy(alpha = 0.9f),
                )
                Text(
                    "${formatCount(wallet.lifetimeSpent)} spent",
                    style = MakeOutTypography.labelMedium,
                    color = MakeOutColors.White.copy(alpha = 0.9f),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Seven-day welcome rewards
// ---------------------------------------------------------------------------
@Composable
private fun DailyRewardsSection(
    state: HeartsViewModel.UiState,
    onClaim: (Int) -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val daily = state.daily

    SectionHeader(
        title = "Your 7-Day Welcome Rewards",
        subtitle = "Start your MakeOut journey with free Hearts.",
    )

    if (daily == null) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(4) {
                    ShimmerBox(Modifier.size(width = 96.dp, height = 148.dp), RoundedCornerShape(18.dp))
                }
            }
            state.dailyError?.let { error ->
                Text(
                    error,
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        return
    }

    val nextAvailable = rememberCountdown(daily.nextAvailableAt)
    val fraction = if (daily.days.isEmpty()) 0f else daily.claimedCount.toFloat() / daily.days.size

    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${daily.claimedCount} of ${daily.days.size} rewards claimed",
                style = MakeOutTypography.labelMedium,
                color = palette.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${daily.claimedHearts} / ${daily.totalHearts} ❤️",
                style = MakeOutTypography.labelMedium,
                color = MakeOutColors.Pink,
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(MakeOutRadius.pill))
                .background(palette.field)
                .semantics {
                    contentDescription =
                        "${daily.claimedCount} of ${daily.days.size} welcome rewards claimed"
                },
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .height(8.dp)
                    .clip(RoundedCornerShape(MakeOutRadius.pill))
                    .background(Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange))),
            )
        }

        val nextDay = daily.nextDay
        when {
            daily.completed -> Text(
                "All seven welcome rewards collected · ${daily.totalHearts} ❤️",
                style = MakeOutTypography.labelMedium,
                color = MakeOutColors.Success,
                modifier = Modifier.padding(top = 10.dp),
            )
            !daily.eligible -> Text(
                daily.reason ?: "Complete your profile to start earning welcome Hearts.",
                style = MakeOutTypography.labelMedium,
                color = palette.textSecondary,
                modifier = Modifier.padding(top = 10.dp),
            )
            nextDay != null -> Text(
                "Day ${nextDay.day} is ready · ${nextDay.hearts} ❤️",
                style = MakeOutTypography.labelMedium,
                color = MakeOutColors.Pink,
                modifier = Modifier.padding(top = 10.dp),
            )
            nextAvailable != null -> Text(
                "Next reward unlocks in $nextAvailable",
                style = MakeOutTypography.labelMedium,
                color = palette.textSecondary,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }

    Spacer(Modifier.height(10.dp))

    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(daily.days, key = { it.day }) { day ->
            RewardDayCard(
                day = day,
                claiming = state.claimingDay == day.day,
                claimEnabled = daily.eligible && state.claimingDay == null,
                onClaim = { onClaim(day.day) },
            )
        }
    }
}

@Composable
private fun RewardDayCard(
    day: DailyRewardDay,
    claiming: Boolean,
    claimEnabled: Boolean,
    onClaim: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val available = day.state == DailyRewardState.AVAILABLE
    val claimed = day.state == DailyRewardState.CLAIMED || day.state == DailyRewardState.COMPLETED

    val shape = RoundedCornerShape(18.dp)
    val border = when {
        available -> MakeOutColors.Pink
        claimed -> MakeOutColors.Success.copy(alpha = 0.45f)
        else -> palette.outline
    }
    val background = when {
        available -> MakeOutColors.Pink.copy(alpha = if (palette.dark) 0.16f else 0.08f)
        claimed -> MakeOutColors.Success.copy(alpha = if (palette.dark) 0.10f else 0.07f)
        else -> palette.card
    }

    Column(
        Modifier
            .width(108.dp)
            .height(172.dp)
            .clip(shape)
            .background(background)
            .border(if (available) 1.5.dp else 1.dp, border, shape)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "DAY ${day.day}",
            style = MakeOutTypography.labelSmall,
            color = if (available) MakeOutColors.Pink else palette.textTertiary,
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    when {
                        available -> MakeOutColors.Pink.copy(alpha = 0.16f)
                        claimed -> MakeOutColors.Success.copy(alpha = 0.16f)
                        else -> palette.field
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = when {
                    claimed -> Icons.Rounded.CheckCircle
                    available -> Icons.Filled.Favorite
                    else -> Icons.Rounded.Lock
                },
                contentDescription = null,
                tint = when {
                    available -> MakeOutColors.Pink
                    claimed -> MakeOutColors.Success
                    else -> palette.iconMuted
                },
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "+${day.hearts}",
            style = MakeOutTypography.titleMedium,
            color = if (claimed) palette.textSecondary else palette.textPrimary,
        )
        Text("Hearts", style = MakeOutTypography.labelSmall, color = palette.textTertiary)

        Spacer(Modifier.weight(1f))
        when {
            available -> NeonButton(
                text = if (claiming) "" else "Claim",
                onClick = onClaim,
                enabled = claimEnabled && !claiming,
                loading = claiming,
                height = 34.dp,
                brush = Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)),
                contentColor = MakeOutColors.White,
            )
            day.state == DailyRewardState.COMPLETED -> Text(
                "Complete",
                style = MakeOutTypography.labelMedium,
                color = MakeOutColors.Success,
                textAlign = TextAlign.Center,
            )
            claimed -> Text(
                "Collected",
                style = MakeOutTypography.labelMedium,
                color = MakeOutColors.Success,
                textAlign = TextAlign.Center,
            )
            day.state == DailyRewardState.UPCOMING -> Text(
                "Locked",
                style = MakeOutTypography.labelMedium,
                color = palette.textTertiary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Watch & earn
// ---------------------------------------------------------------------------
@Composable
private fun WatchAndEarnSection(
    state: HeartsViewModel.UiState,
    enabled: Boolean,
    onWatch: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val reward = state.wallet?.adReward ?: state.adReward ?: 0
    // The amount comes from the server's rewarded-ad configuration. When the
    // wallet is unavailable the card still renders (the server creates and can
    // refuse the session on its own); it simply cannot name the amount yet.
    if (reward <= 0 && state.walletError == null) return

    SectionHeader(
        title = "Watch & Earn",
        subtitle = if (reward > 0) {
            "Watch a short video and receive $reward Hearts."
        } else {
            "Watch a short video to earn Hearts."
        },
    )

    val limitReached = state.wallet?.adLimitReached == true || state.adPhase == AdPhase.COOLDOWN
    val phaseLabel = when {
        limitReached -> "Daily video limit reached. Come back tomorrow."
        state.adPhase == AdPhase.LOADING -> "Loading reward…"
        state.adPhase == AdPhase.VERIFYING -> "Verifying your reward…"
        state.adPhase == AdPhase.CONFIRMED -> "$reward Hearts added!"
        state.adPhase == AdPhase.UNAVAILABLE -> "Advertisement unavailable. Please try again later."
        state.adPhase == AdPhase.FAILED -> "That ad couldn't be completed, so no Hearts were awarded."
        else -> if (reward > 0) {
            "Watch the full video to earn $reward Hearts."
        } else {
            "Watch the full video to earn Hearts."
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2B1236), Color(0xFF15151B)))),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MakeOutColors.Pink.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = MakeOutColors.Pink, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (reward > 0) "+$reward ❤️" else "Rewarded video",
                        style = MakeOutTypography.titleLarge,
                        color = MakeOutColors.White,
                    )
                    Text(
                        if (reward > 0) {
                            "Rewarded video"
                        } else {
                            "Amount confirmed by the server when the ad starts"
                        },
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.White.copy(alpha = 0.65f),
                    )
                }
                if (BuildConfig.ADMOB_TEST_MODE) {
                    Text(
                        "TEST AD",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.White.copy(alpha = 0.8f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(MakeOutRadius.pill))
                            .background(MakeOutColors.White.copy(alpha = 0.12f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                phaseLabel,
                style = MakeOutTypography.bodySmall,
                color = MakeOutColors.White.copy(alpha = 0.78f),
            )

            state.wallet?.let { wallet ->
                val limit = wallet.dailyLimit
                if (limit != null) {
                    Text(
                        "${wallet.rewardsToday.coerceAtMost(limit)} of $limit videos today",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.White.copy(alpha = 0.55f),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(MakeOutRadius.pill))
                    .background(
                        if (enabled && !limitReached) MakeOutColors.White
                        else MakeOutColors.White.copy(alpha = 0.18f),
                    )
                    .clickableNoRipple(enabled && !limitReached, remember { MutableInteractionSource() }, onWatch),
                contentAlignment = Alignment.Center,
            ) {
                if (state.adPhase == AdPhase.LOADING || state.adPhase == AdPhase.VERIFYING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MakeOutColors.Pink,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(
                        if (limitReached) "Limit reached" else "Watch Ad",
                        style = MakeOutTypography.labelLarge,
                        color = if (enabled && !limitReached) MakeOutColors.Pink else MakeOutColors.White.copy(alpha = 0.65f),
                    )
                }
            }
            Text(
                "Rewards are credited only after AdMob's signed server callback verifies the completed view.",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.White.copy(alpha = 0.48f),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Store
// ---------------------------------------------------------------------------
@Composable
private fun StoreSection(
    state: HeartsViewModel.UiState,
    onPurchase: (HeartStoreProduct) -> Unit,
    onRetry: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    SectionHeader(
        title = "Get More Hearts",
        subtitle = "Choose a Heart package that works for you.",
    )

    if (state.products.isEmpty()) {
        if (state.productsError != null) {
            Column(
                Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Packages couldn't load. ${state.productsError}",
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                )
                GlassButton("Retry packages", onClick = onRetry, height = 44.dp)
            }
        } else {
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                repeat(2) {
                    ShimmerBox(Modifier.weight(1f).height(168.dp), RoundedCornerShape(20.dp))
                }
            }
        }
        return
    }

    val bestValueId = bestValueProduct(state)

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        state.products.chunked(2).forEach { rowProducts ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowProducts.forEach { product ->
                    ProductCard(
                        product = product,
                        price = state.offers[product.productId]?.formattedPrice,
                        bestValue = product.productId == bestValueId,
                        purchasing = state.purchasingProductId == product.productId,
                        enabled = state.purchasingProductId == null && state.offers[product.productId] != null,
                        modifier = Modifier.weight(1f),
                        onClick = { onPurchase(product) },
                    )
                }
                if (rowProducts.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        state.productsError?.let { error ->
            Text(
                "Package list may be out of date: $error",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.Danger,
            )
        }

        if (state.billingChecked && state.offers.isEmpty()) {
            Text(
                "Google Play hasn't returned a purchasable price for these packages. " +
                    "Prices only appear for active one-time products that are available in this " +
                    "account's Play country and installed from a Play testing track. " +
                    "Tap the refresh button above to check again.",
                style = MakeOutTypography.labelSmall,
                color = palette.textTertiary,
            )
        } else {
            Text(
                "Prices are supplied by Google Play at checkout and may include local taxes.",
                style = MakeOutTypography.labelSmall,
                color = palette.textTertiary,
            )
        }
    }
}

@Composable
private fun ProductCard(
    product: HeartStoreProduct,
    price: String?,
    bestValue: Boolean,
    purchasing: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .clip(shape)
            .background(palette.card)
            .border(
                if (bestValue) 1.5.dp else 1.dp,
                if (bestValue) MakeOutColors.Pink.copy(alpha = 0.7f) else palette.outline,
                shape,
            )
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatCount(product.hearts),
                style = MakeOutTypography.titleLarge,
                color = palette.textPrimary,
            )
            Spacer(Modifier.width(4.dp))
            Text("❤️", fontSize = 14.sp)
        }
        Text(
            "Hearts",
            style = MakeOutTypography.labelSmall,
            color = palette.textTertiary,
        )
        if (bestValue) {
            Spacer(Modifier.height(6.dp))
            Text(
                "BEST VALUE",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.Pink,
                modifier = Modifier
                    .clip(RoundedCornerShape(MakeOutRadius.pill))
                    .background(MakeOutColors.Pink.copy(alpha = 0.12f))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            price ?: "—",
            style = MakeOutTypography.titleMedium,
            color = palette.textPrimary,
        )
        Text(
            if (price == null) "Play price unavailable" else "one-time purchase",
            style = MakeOutTypography.labelSmall,
            color = palette.textTertiary,
        )
        Spacer(Modifier.height(12.dp))
        NeonButton(
            text = "Get Hearts",
            onClick = onClick,
            enabled = enabled && !purchasing,
            loading = purchasing,
            height = 40.dp,
            brush = Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)),
            contentColor = MakeOutColors.White,
        )
    }
}

/**
 * "Best value" is only shown when Play's own prices prove it: the lowest price
 * per Heart among the packages whose price is known. No invented discount.
 */
private fun bestValueProduct(state: HeartsViewModel.UiState): String? {
    val priced = state.products.mapNotNull { product ->
        val offer = state.offers[product.productId] ?: return@mapNotNull null
        if (product.hearts <= 0 || offer.priceAmountMicros <= 0) return@mapNotNull null
        product.productId to (offer.priceAmountMicros.toDouble() / product.hearts)
    }
    if (priced.size < 2) return null
    return priced.minByOrNull { it.second }?.first
}

// ---------------------------------------------------------------------------
// History
// ---------------------------------------------------------------------------
@Composable
private fun HistorySection(
    state: HeartsViewModel.UiState,
    onToggle: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val rotation by animateFloatAsState(
        targetValue = if (state.historyExpanded) 180f else 0f,
        animationSpec = tween(180),
        label = "historyChevron",
    )

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onToggle)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Transaction history", style = MakeOutTypography.titleSmall, color = palette.textPrimary)
            Text(
                if (state.historyExpanded) "Newest first" else "Tap to see every Heart movement",
                style = MakeOutTypography.labelSmall,
                color = palette.textTertiary,
            )
        }
        Icon(
            Icons.Rounded.ExpandMore,
            contentDescription = if (state.historyExpanded) "Collapse transaction history" else "Expand transaction history",
            tint = palette.iconSecondary,
            modifier = Modifier.rotate(rotation),
        )
    }

    AnimatedVisibility(visible = state.historyExpanded) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (state.historyLoading && state.history.isEmpty()) {
                repeat(3) {
                    ShimmerBox(
                        Modifier.fillMaxWidth().height(56.dp).padding(vertical = 3.dp),
                        RoundedCornerShape(14.dp),
                    )
                }
            } else if (state.history.isEmpty()) {
                if (state.historyError != null) {
                    Text(
                        "History couldn't load. ${state.historyError}",
                        style = MakeOutTypography.bodySmall,
                        color = palette.textTertiary,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    GlassButton("Retry history", onClick = onRetry, height = 44.dp)
                } else {
                    Text(
                        "No transactions yet. Collect your Day 1 welcome reward to start.",
                        style = MakeOutTypography.bodySmall,
                        color = palette.textTertiary,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            } else {
                state.history.forEach { tx -> HistoryRow(tx) }
                if (state.historyHasMore) {
                    GlassButton(
                        text = if (state.historyLoading) "Loading…" else "Load more",
                        onClick = onLoadMore,
                        enabled = !state.historyLoading,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (state.historyError != null) {
                    Text(
                        "Couldn't load the ledger. ${state.historyError}",
                        style = MakeOutTypography.labelSmall,
                        color = palette.textTertiary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    GlassButton(
                        text = "Retry history",
                        onClick = onRetry,
                        height = 44.dp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(tx: HeartTransaction) {
    val palette = LocalMakeOutPalette.current
    val whenText = tx.createdAt?.let { instant ->
        "${Formatters.dayLabel(instant)} · ${Formatters.clockTime(instant)}"
    }.orEmpty()

    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.card)
            .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                tx.description ?: labelForType(tx.type),
                style = MakeOutTypography.bodySmall,
                color = palette.textPrimary,
            )
            Text(
                whenText,
                style = MakeOutTypography.labelSmall,
                color = palette.textTertiary,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .padding(top = 3.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(MakeOutColors.Success),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    "Completed · ${labelForType(tx.type)}",
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                if (tx.amount > 0) "+${formatCount(tx.amount)} ❤️" else "${formatCount(tx.amount)} ❤️",
                style = MakeOutTypography.labelLarge,
                color = if (tx.amount > 0) MakeOutColors.Success else palette.textSecondary,
            )
            Text(
                "Balance ${formatCount(tx.balanceAfter)}",
                style = MakeOutTypography.labelSmall,
                color = palette.textTertiary,
            )
        }
    }
}

private fun labelForType(type: String): String = when (type) {
    "daily_signup_reward" -> "Welcome reward"
    "rewarded_ad_credit" -> "Rewarded video"
    "purchase_credit" -> "Purchase"
    "incoming_like_unlock" -> "Like unlock"
    "profile_boost_spend" -> "Profile boost"
    "admin_adjustment" -> "Adjustment"
    "refund" -> "Refund"
    else -> type.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

// ---------------------------------------------------------------------------
// Unlock shortcut
// ---------------------------------------------------------------------------
@Composable
private fun UnlockCard(wallet: HeartWallet, onOpenLikes: () -> Unit) {
    val palette = LocalMakeOutPalette.current
    val unlock = wallet.feature("unlock_like") ?: return
    if (!unlock.enabled) return

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.card)
            .border(1.dp, palette.outline, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Reveal someone who liked you",
                style = MakeOutTypography.bodyMedium,
                color = palette.textPrimary,
            )
            Text(
                "One genuine incoming like · never charged twice",
                style = MakeOutTypography.labelSmall,
                color = palette.textTertiary,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text("${unlock.cost} ❤️", style = MakeOutTypography.titleSmall, color = MakeOutColors.Pink)
        Spacer(Modifier.width(8.dp))
        GlassButton("Open", onClick = onOpenLikes)
    }
}

// ---------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------
@Composable
private fun SectionHeader(title: String, subtitle: String) {
    val palette = LocalMakeOutPalette.current
    Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(title, style = MakeOutTypography.titleMedium, color = palette.textPrimary)
        Text(subtitle, style = MakeOutTypography.labelSmall, color = palette.textTertiary)
    }
}

@Composable
private fun Notice(text: String, accent: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.12f))
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick)
            .padding(12.dp),
    ) {
        Text(text, style = MakeOutTypography.labelMedium, color = accent)
    }
}

@Composable
private fun WalletSkeleton() {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ShimmerBox(Modifier.fillMaxWidth().height(150.dp), RoundedCornerShape(26.dp))
        ShimmerBox(Modifier.fillMaxWidth().height(20.dp).padding(end = 80.dp), RoundedCornerShape(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { ShimmerBox(Modifier.size(width = 104.dp, height = 156.dp), RoundedCornerShape(18.dp)) }
        }
        ShimmerBox(Modifier.fillMaxWidth().height(140.dp), RoundedCornerShape(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ShimmerBox(Modifier.weight(1f).height(160.dp), RoundedCornerShape(20.dp))
            ShimmerBox(Modifier.weight(1f).height(160.dp), RoundedCornerShape(20.dp))
        }
    }
}

/**
 * Inline wallet failure: it replaces only the balance card. The reward track,
 * the rewarded ad, the packages and the ledger keep whatever they loaded.
 */
@Composable
private fun WalletErrorCard(message: String, onRetry: () -> Unit) {
    val palette = LocalMakeOutPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(palette.card)
            .border(1.dp, palette.outline, RoundedCornerShape(26.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("❤️", fontSize = 28.sp)
        Text(
            "Your Heart balance couldn't load",
            style = MakeOutTypography.titleSmall,
            color = palette.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            message,
            style = MakeOutTypography.labelSmall,
            color = palette.textTertiary,
            textAlign = TextAlign.Center,
        )
        Text(
            "Rewards, packages and history below stay available.",
            style = MakeOutTypography.labelSmall,
            color = palette.textTertiary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        GlassButton("Try again", onClick = onRetry, height = 44.dp)
    }
}

@Composable
private fun PurchaseDialog(
    product: HeartStoreProduct,
    price: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.cardElevated)
                .border(1.dp, palette.outline, RoundedCornerShape(24.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Confirm purchase", style = MakeOutTypography.titleMedium, color = palette.textPrimary)
            Text(
                "${formatCount(product.hearts)} Hearts",
                style = MakeOutTypography.headlineMedium,
                color = MakeOutColors.Pink,
            )
            Text(
                "Google Play will charge $price. Hearts are added only after MakeOut verifies the purchase.",
                style = MakeOutTypography.bodySmall,
                color = palette.textSecondary,
            )
            Spacer(Modifier.height(4.dp))
            NeonButton(
                text = "Continue to Google Play",
                onClick = onConfirm,
                brush = Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)),
                contentColor = MakeOutColors.White,
            )
            GlassButton("Not now", onClick = onDismiss)
        }
    }
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------
@Composable
private fun rememberCountdown(target: Instant?): String? {
    if (target == null) return null
    var now by remember(target) { mutableStateOf(Instant.now()) }
    LaunchedEffect(target) {
        while (true) {
            now = Instant.now()
            delay(30_000)
        }
    }
    val seconds = Duration.between(now, target).seconds
    if (seconds <= 0) return null
    return when {
        seconds >= 86_400 -> "${seconds / 86_400}d ${(seconds % 86_400) / 3_600}h"
        seconds >= 3_600 -> "${seconds / 3_600}h ${(seconds % 3_600) / 60}m"
        else -> "${(seconds / 60).coerceAtLeast(1)}m"
    }
}

private fun formatCount(value: Int): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)
