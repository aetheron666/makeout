package com.makeout.app.feature.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import com.makeout.app.ads.SponsoredCard
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.AboutSection
import com.makeout.app.core.designsystem.component.BasicsInterestsSection
import com.makeout.app.core.designsystem.component.EmptyState
import com.makeout.app.core.designsystem.component.GlassButton
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.IdealSundaySection
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.PhotosMomentsSection
import com.makeout.app.core.designsystem.component.ProfileCardSkeleton
import com.makeout.app.core.designsystem.component.ProfilePromptsSection
import com.makeout.app.core.designsystem.component.RelationshipGoalsSection
import com.makeout.app.core.designsystem.component.SegmentedTabs
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.domain.repository.FeedMode
import com.makeout.app.feature.matches.MatchCelebrationOverlay

/**
 * Discovery is one continuous vertical page: fixed header and mode selector,
 * then a photograph-first hero card, then the profile's story cards. The bottom
 * navigation stays fixed and is never covered by content because the scroll
 * column reserves its height at the end.
 *
 * There is no like/pass action row. Swiping the hero card is the only way to
 * like or pass; the Likes tab in the bottom navigation is untouched.
 */
@Composable
fun DiscoveryScreen(
    onOpenProfile: (String) -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenHearts: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DiscoveryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Reconcile the chip with the server after returning from the wallet or
    // from another screen; the balance is never assumed locally.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshHearts() }
    val deckState = rememberSwipeDeckState()
    val context = LocalContext.current
    var sponsoredDismissed by remember { mutableStateOf(false) }
    var showLocationRationale by remember { mutableStateOf(false) }

    // Super Like confirmation. It is driven by a tick rather than by the deck
    // index, because the ViewModel advances the deck immediately: the burst has
    // to outlive the card it was sent from.
    var superLikeTicks by remember { mutableIntStateOf(0) }
    var superLikeVisible by remember { mutableStateOf(false) }
    LaunchedEffect(superLikeTicks) {
        if (superLikeTicks == 0) return@LaunchedEffect
        superLikeVisible = true
        delay(720)
        superLikeVisible = false
    }

    fun superLike() {
        superLikeTicks++
        viewModel.superLike()
    }

    // Location is requested only here — when the member actually chooses
    // Nearby — and never at launch, during onboarding, or in the background.
    val locationPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.any { it }) viewModel.enableNearby() else viewModel.onLocationDenied()
    }

    fun selectMode(index: Int) {
        if (index == 0) {
            viewModel.setMode(FeedMode.FOR_YOU)
            return
        }
        when {
            viewModel.hasLocationPermission() -> viewModel.enableNearby()
            else -> showLocationRationale = true
        }
    }

    // Native ad frequency is server-controlled (application_configuration).
    val adFrequency = state.quota?.nativeAdFrequency ?: 6
    val showSponsored = state.index > 0 && state.index % adFrequency == 0 && !sponsoredDismissed
    LaunchedEffect(state.index) { sponsoredDismissed = false }

    // Preload the next two cards' thumbnails so the deck never stalls.
    LaunchedEffect(state.index, state.deck.size) {
        state.deck.drop(state.index + 1).take(2).forEach { profile ->
            profile.photos.take(2).forEach { photo ->
                photo.url(com.makeout.app.domain.model.MediaVariant.THUMB)?.let { url ->
                    SingletonImageLoader.get(context).enqueue(
                        ImageRequest.Builder(context).data(url).build(),
                    )
                }
            }
        }
    }

    LaunchedEffect(state.current?.id) {
        state.current?.let { viewModel.onCardShown(it) }
    }

    MakeOutBackground(modifier) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Narrow phones get a tighter row instead of losing a control:
                // Search and Filters are never dropped.
                val narrow = maxWidth < 380.dp
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (narrow) 12.dp else 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (narrow) 6.dp else 9.dp),
                ) {
                    // The capsule wraps its two chips; the flexible space lives
                    // outside it so the border never stretches toward the heart.
                    SegmentedTabs(
                        options = listOf("For you", "Nearby"),
                        selectedIndex = if (state.mode == FeedMode.FOR_YOU) 0 else 1,
                        onSelect = ::selectMode,
                    )
                    Spacer(Modifier.weight(1f))
                    // Hearts live on Home now: one tap opens the wallet.
                    HeartsChip(
                        balance = state.heartsBalance,
                        compact = narrow,
                        onClick = onOpenHearts,
                    )
                    // Search is its own action: it never replaces the filter button.
                    GlassIconButton(Icons.Rounded.Search, "Search people", onOpenSearch)
                    GlassIconButton(Icons.Rounded.Tune, "Filters", viewModel::openFilters)
                }
            }

            state.locationNotice?.let { notice ->
                LocationNotice(
                    message = notice,
                    onOpenSettings = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.fromParts("package", context.packageName, null),
                                ),
                            )
                        }
                    },
                    onDismiss = viewModel::dismissLocationNotice,
                )
            }

            val profile = state.current
            if (profile == null) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    when {
                        state.loading -> ProfileCardSkeleton(Modifier.fillMaxSize())
                        state.error != null -> Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            EmptyState(
                                emoji = "📡",
                                title = "Couldn't load profiles",
                                message = state.error.orEmpty(),
                            )
                            GlassButton("Try again", onClick = { viewModel.loadFeed(force = true) })
                        }
                        state.mode == FeedMode.NEARBY -> NearbyEmptyState(
                            needsLocation = state.needsLocation,
                            radiusKm = state.radiusMeters / 1000,
                            onEnableLocation = viewModel::enableNearby,
                            onRefresh = { viewModel.loadFeed(force = true) },
                            onOpenSettings = {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            android.net.Uri.fromParts("package", context.packageName, null),
                                        ),
                                    )
                                }
                            },
                            onBackToForYou = viewModel::backToForYou,
                        )
                        else -> Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            EmptyState(
                                emoji = "🌙",
                                title = "You're all caught up",
                                message = "No one matches your filters right now. Widen your distance, adjust filters, or check back soon.",
                            )
                            Spacer(Modifier.height(8.dp))
                            GlassButton(
                                text = "Refresh",
                                onClick = { viewModel.loadFeed(force = true) },
                            )
                            run {
                                Spacer(Modifier.height(10.dp))
                                GlassButton(
                                    text = "Adjust filters",
                                    onClick = viewModel::openFilters,
                                    height = 46.dp,
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    Modifier.padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    EmptyAction("Widen distance") { viewModel.increaseDistance() }
                                    EmptyAction("Explore nearby") {
                                        viewModel.setMode(FeedMode.NEARBY)
                                    }
                                    EmptyAction("Invite a friend") {
                                        val share = android.content.Intent(
                                            android.content.Intent.ACTION_SEND,
                                        ).apply {
                                            type = "text/plain"
                                            putExtra(
                                                android.content.Intent.EXTRA_TEXT,
                                                "I'm on MakeOut. Join me and find someone worth meeting: " +
                                                    "https://makeout.app",
                                            )
                                        }
                                        context.startActivity(
                                            android.content.Intent.createChooser(share, "Invite a friend"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val heroHeight = (maxHeight * 0.85f).coerceIn(430.dp, 780.dp)
                    val scroll = rememberScrollState()
                    // Each person's story starts at the photograph.
                    LaunchedEffect(profile.id) { scroll.scrollTo(0) }

                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .padding(bottom = 116.dp),
                    ) {
                        if (state.index == 0) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 22.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    "Swipe right to like · left to pass · double-tap to Super Like",
                                    style = MakeOutTypography.labelSmall,
                                    color = MakeOutColors.TextTertiary,
                                )
                            }
                        }

                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .height(heroHeight),
                        ) {
                            if (showSponsored) {
                                Column(
                                    Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    SponsoredCard(
                                        onAvailabilityChanged = { available ->
                                            if (!available) sponsoredDismissed = true
                                        },
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    GlassButton(
                                        text = "Continue browsing",
                                        onClick = { sponsoredDismissed = true },
                                    )
                                }
                            } else {
                                SwipeProfileCard(
                                    profile = profile,
                                    nextProfile = state.next,
                                    deckState = deckState,
                                    showDistance = state.mode == FeedMode.NEARBY,
                                    onPass = viewModel::pass,
                                    onLike = viewModel::like,
                                    onSuperLike = { superLike() },
                                    onOpenDetail = { onOpenProfile(profile.id) },
                                )
                            }
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(
                                    state.likesRemainingLabel
                                        ?: state.quota?.let { "${it.likesRemaining} likes left today" }
                                        ?: "",
                                    style = MakeOutTypography.labelSmall,
                                    color = MakeOutColors.TextTertiary,
                                )
                                // The entitlement is server state; it is never
                                // inferred from a device clock or local counter.
                                state.superLikeStatus?.let { status ->
                                    Text(
                                        if (status.available) {
                                            "⭐ Free Super Like available"
                                        } else {
                                            "⭐ Free Super Like used — extra ones cost 30 ❤️"
                                        },
                                        style = MakeOutTypography.labelSmall,
                                        color = if (status.available) MakeOutColors.Pink else MakeOutColors.TextTertiary,
                                    )
                                }
                            }
                            if (state.refreshing) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    CircularProgressIndicator(
                                        Modifier.height(10.dp).padding(top = 1.dp),
                                        color = MakeOutColors.Cyan,
                                        strokeWidth = 1.dp,
                                    )
                                    Text(
                                        "Finding more",
                                        style = MakeOutTypography.labelSmall,
                                        color = MakeOutColors.TextTertiary,
                                    )
                                }
                            }
                        }

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (profile.prompts.isNotEmpty()) {
                                ProfilePromptsSection(profile.prompts)
                            } else {
                                IdealSundaySection(profile.idealSunday)
                            }
                            BasicsInterestsSection(profile)
                            RelationshipGoalsSection(profile.relationshipGoals)
                            if (profile.bio.isNotBlank() && profile.bio != profile.idealSunday) {
                                AboutSection(profile.bio)
                            }
                            PhotosMomentsSection(profile.photos)

                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickableNoRipple(
                                        true,
                                        remember { MutableInteractionSource() },
                                        { onOpenProfile(profile.id) },
                                    )
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    "Open full profile",
                                    style = MakeOutTypography.labelMedium,
                                    color = MakeOutColors.TextSecondary,
                                )
                            }
                        }

                        state.message?.let { message ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 6.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x1A18D6ED))
                                    .clickableNoRipple(
                                        true,
                                        remember { MutableInteractionSource() },
                                        viewModel::dismissMessage,
                                    )
                                    .padding(12.dp),
                            ) {
                                Text(message, style = MakeOutTypography.labelMedium, color = MakeOutColors.Cyan)
                            }
                        }
                    }
                }
            }
        }

        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            SuperLikeBurst(visible = superLikeVisible)
        }

        if (showLocationRationale) {
            AlertDialog(
                onDismissRequest = { showLocationRationale = false },
                containerColor = MakeOutColors.Surface,
                title = { Text("See who's nearby", color = MakeOutColors.TextPrimary) },
                text = {
                    Text(
                        "Allow location access to discover people near you and calculate approximate " +
                            "distances within 20 km. Your exact location is never shown publicly, and " +
                            "MakeOut only reads it when you use Nearby.",
                        style = MakeOutTypography.bodyMedium,
                        color = MakeOutColors.TextSecondary,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showLocationRationale = false
                        locationPermission.launch(
                            arrayOf(
                                android.Manifest.permission.ACCESS_COARSE_LOCATION,
                                android.Manifest.permission.ACCESS_FINE_LOCATION,
                            ),
                        )
                    }) {
                        Text("Allow", color = MakeOutColors.Pink)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showLocationRationale = false
                        viewModel.dismissLocationNotice()
                    }) {
                        Text("Not now", color = MakeOutColors.TextSecondary)
                    }
                },
            )
        }

        if (state.filtersOpen) {
            DiscoveryFiltersSheet(
                initial = state.filters,
                onDismiss = viewModel::closeFilters,
                onApply = viewModel::applyFilters,
            )
        }

        state.celebration?.let { celebration ->
            MatchCelebrationOverlay(
                celebration = celebration,
                onChat = {
                    viewModel.dismissCelebration()
                    celebration.conversationId?.let(onOpenChat)
                },
                onKeepDiscovering = viewModel::dismissCelebration,
            )
        }
    }
}

/**
 * Live Heart balance in the discovery toolbar. The number is the server wallet's;
 * it is never incremented or decremented locally.
 */
@Composable
private fun HeartsChip(balance: Int?, compact: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MakeOutColors.Pink.copy(alpha = 0.14f))
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick)
            .semantics {
                contentDescription = if (balance == null) {
                    "Heart wallet"
                } else {
                    "Heart wallet, $balance Hearts"
                }
            }
            .padding(
                horizontal = if (compact) 7.dp else 9.dp,
                vertical = 7.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text("❤", fontSize = if (compact) 10.sp else 11.sp, color = MakeOutColors.Pink)
        Text(
            balance?.toString() ?: "—",
            style = MakeOutTypography.labelMedium,
            color = MakeOutColors.Pink,
            maxLines = 1,
            modifier = Modifier.widthIn(min = if (compact) 10.dp else 14.dp),
        )
    }
}

/** Honest notice when Nearby was declined or produced no fix. */
@Composable
private fun LocationNotice(
    message: String,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x1AFFC453))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            message,
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.TextSecondary,
            modifier = Modifier.weight(1f),
        )
        EmptyAction("Settings", onOpenSettings)
        EmptyAction("Dismiss", onDismiss)
    }
}

/**
 * Nearby's own empty state. It never suggests widening the radius, because the
 * radius is a fixed product rule — the only honest options are refresh, fix the
 * permission, or go back to For you.
 */
@Composable
private fun NearbyEmptyState(
    needsLocation: Boolean,
    radiusKm: Int,
    onEnableLocation: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onBackToForYou: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmptyState(
            emoji = "📍",
            title = if (needsLocation) "Location is off" else "No one nearby right now",
            message = if (needsLocation) {
                "Turn on location to see people within $radiusKm km. Your exact position is never shown to anyone."
            } else {
                "Nobody within $radiusKm km matches your filters right now. Nearby never shows people further away, so check back later or switch to For you."
            },
        )
        Spacer(Modifier.height(8.dp))
        GlassButton(
            text = if (needsLocation) "Enable location" else "Refresh",
            onClick = if (needsLocation) onEnableLocation else onRefresh,
        )
        Spacer(Modifier.height(10.dp))
        GlassButton(text = "Location settings", onClick = onOpenSettings, height = 46.dp)
        Spacer(Modifier.height(6.dp))
        EmptyAction("Return to For you", onBackToForYou)
    }
}

@Composable
private fun EmptyAction(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = MakeOutTypography.labelMedium,
        color = MakeOutColors.Cyan,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    )
}
