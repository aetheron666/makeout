package com.makeout.app.feature.search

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.makeout.app.core.designsystem.component.MakeOutTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.EmptyState
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.ProfileImage
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.core.designsystem.component.makeOutTextFieldColors
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.MediaVariant
import com.makeout.app.domain.model.RequestState
import com.makeout.app.domain.model.SearchResult
import kotlinx.coroutines.delay

/**
 * Discover → Search.
 *
 * Search is deliberately separate from the discovery deck: it never replaces
 * the filters, and Send Request reuses the canonical like path so a request here
 * can match exactly like a swipe.
 */
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = LocalMakeOutPalette.current
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    // Page in more results as the member approaches the end of the list.
    LaunchedEffect(listState, state.results.size, state.nextCursor) {
        val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@LaunchedEffect
        if (last >= state.results.size - 3) viewModel.loadMore()
    }

    // Debug-only stage 4 of the search trace: what the UI actually has to draw.
    LaunchedEffect(state.traceId, state.loading, state.searched, state.results.size, state.error) {
        SearchDiagnostics.event(
            stage = "ui",
            requestId = state.traceId ?: "none",
            fields = arrayOf(
                "loading" to state.loading,
                "searched" to state.searched,
                "cards" to state.results.size,
                "emptyState" to state.showEmpty,
                "error" to (state.error != null),
            ),
        )
    }

    MakeOutBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Spacer(Modifier.width(10.dp))
                SearchField(
                    value = state.query,
                    modifier = Modifier.weight(1f),
                    focusRequester = focus,
                    onValueChange = viewModel::onQueryChange,
                    onClear = viewModel::clear,
                    onSubmit = { keyboard?.hide() },
                )
            }

            // The server accepted the request; say so here, because the card's
            // chip alone is easy to miss after the list scrolls.
            state.sentMessage?.let { message ->
                LaunchedEffect(message) {
                    delay(3200)
                    viewModel.dismissSentMessage()
                }
                Row(
                    Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x1A18D6ED))
                        .clickableNoRipple(true, remember { MutableInteractionSource() }, viewModel::dismissSentMessage)
                        .padding(12.dp),
                ) {
                    Text(message, style = MakeOutTypography.labelMedium, color = MakeOutColors.Cyan)
                }
            }

            when {
                state.error != null -> Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                ) {
                    Text(
                        state.error.orEmpty(),
                        style = MakeOutTypography.bodyMedium,
                        color = MakeOutColors.Danger,
                    )
                }

                state.loading -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MakeOutColors.Pink, strokeWidth = 2.dp)
                }

                state.query.trim().isEmpty() -> SearchHint()

                state.tooShort -> SearchHint(
                    text = "Type at least ${SearchViewModel.MIN_QUERY} characters to search.",
                )

                state.showEmpty -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    EmptyState(
                        emoji = "🔍",
                        title = "No matches",
                        message = "Try a name, a city, a profession or an interest.",
                    )
                }

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 40.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(state.results, key = { _, entry -> entry.profile.id }) { _, entry ->
                        SearchResultCard(
                            result = entry,
                            sending = entry.profile.id in state.sending,
                            onOpen = { onOpenProfile(entry.profile.id) },
                            onSendRequest = { viewModel.sendRequest(entry.profile.id) },
                        )
                    }
                    if (state.loadingMore) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MakeOutColors.Pink,
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHint(
    text: String = "Search by name, city, profession or interest. Only makeout members who are visible in discovery appear here.",
) {
    val palette = LocalMakeOutPalette.current
    Text(
        text,
        style = MakeOutTypography.bodySmall,
        color = palette.textTertiary,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
    )
}

@Composable
private fun SearchField(
    value: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    MakeOutTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        placeholder = {
            Text("Search people", style = MakeOutTypography.bodyMedium, color = palette.textTertiary)
        },
        textStyle = MakeOutTypography.bodyMedium,
        leadingIcon = {
            Icon(Icons.Rounded.Search, null, tint = palette.iconSecondary, modifier = Modifier.size(19.dp))
        },
        trailingIcon = {
            if (value.isNotEmpty()) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Clear search",
                    tint = palette.iconSecondary,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickableNoRipple(true, remember { MutableInteractionSource() }, onClear)
                        .padding(5.dp),
                )
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        shape = RoundedCornerShape(MakeOutRadius.pill),
        colors = makeOutTextFieldColors(),
        modifier = modifier.focusRequester(focusRequester),
    )
}

@Composable
private fun SearchResultCard(
    result: SearchResult,
    sending: Boolean,
    onOpen: () -> Unit,
    onSendRequest: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val profile = result.profile

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.card)
            .border(1.dp, palette.outline, RoundedCornerShape(18.dp))
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onOpen)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProfileImage(
            photo = profile.primaryPhoto,
            variant = MediaVariant.THUMB.key,
            contentDescription = "${profile.displayName}'s photo",
            cornerRadius = 12.dp,
            modifier = Modifier.size(width = 64.dp, height = 80.dp),
        )

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = profile.age?.let { "${profile.displayName}, $it" } ?: profile.displayName,
                style = MakeOutTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (profile.isDemo) {
                Text(
                    "Sample profile - not a real member",
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.Cyan,
                )
            }
            profile.city?.takeIf { it.isNotBlank() }?.let { city ->
                Text(city, style = MakeOutTypography.labelSmall, color = palette.textSecondary)
            }
            profile.profession?.takeIf { it.isNotBlank() }?.let { profession ->
                Text(
                    profession,
                    style = MakeOutTypography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (profile.interests.isNotEmpty()) {
                Text(
                    profile.interests.take(3).joinToString("  ") { "${it.emoji} ${it.name}" },
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            profile.distanceKm?.let { km ->
                Text(
                    Formatters.distance(km),
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                )
            }
        }

        RequestAction(
            state = result.requestState,
            sending = sending,
            onSendRequest = onSendRequest,
        )
    }
}

@Composable
private fun RequestAction(
    state: RequestState,
    sending: Boolean,
    onSendRequest: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val actionable = state == RequestState.NONE || state == RequestState.INCOMING

    Box(
        Modifier
            .clip(RoundedCornerShape(MakeOutRadius.pill))
            .background(
                if (actionable) MakeOutColors.Pink else palette.chipBackground,
            )
            .clickableNoRipple(actionable && !sending, remember { MutableInteractionSource() }, onSendRequest)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (sending) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = MakeOutColors.White,
                strokeWidth = 2.dp,
            )
        } else {
            Text(
                text = when (state) {
                    RequestState.NONE -> "Send Request"
                    RequestState.LIKED -> "Request Sent"
                    RequestState.INCOMING -> "Liked You"
                    RequestState.MATCHED -> "Matched"
                },
                style = MakeOutTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (actionable) MakeOutColors.White else palette.textSecondary,
            )
        }
    }
}

/** Kept for previews and for future result types. */
@Suppress("unused")
private fun DiscoveryProfile.searchSubtitle(): String =
    listOfNotNull(city, profession).joinToString(" · ")
