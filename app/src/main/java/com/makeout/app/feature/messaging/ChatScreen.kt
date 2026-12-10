package com.makeout.app.feature.messaging

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.OnlineDot
import com.makeout.app.core.designsystem.component.ProfileImage
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.core.designsystem.component.safeDrawingPadding
import com.makeout.app.domain.model.ChatMessage
import com.makeout.app.domain.model.MessageStatus
import com.makeout.app.domain.model.ProfilePhoto
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.width

@Composable
fun ChatScreen(
    onBack: () -> Unit,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    MakeOutBackground {
        // One inset pass for status bar, cutout, navigation bar and IME. The
        // composer used to add navigation-bar padding inside this column, which
        // stacked a second nav-bar gap on top of the IME when the keyboard was
        // open.
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            // Header
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Box(Modifier.size(42.dp).clip(CircleShape).background(MakeOutColors.Card)) {
                    ProfileImage(
                        photo = state.otherPhoto,
                        variant = ProfilePhoto.VARIANT_THUMB,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(state.otherName, style = MakeOutTypography.titleMedium, color = MakeOutColors.TextPrimary)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (state.online) {
                            OnlineDot()
                            Text("Online", style = MakeOutTypography.labelSmall, color = MakeOutColors.Success)
                        } else if (state.typing) {
                            Text("Typing…", style = MakeOutTypography.labelSmall, color = MakeOutColors.Cyan)
                        } else {
                            Text("Matched on MakeOut", style = MakeOutTypography.labelSmall, color = MakeOutColors.TextTertiary)
                        }
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        MessageBubble(
                            message = message,
                            statusLabel = viewModel.messageStatusLabel(message),
                            onRetry = { message.clientId?.let(viewModel::retry) },
                        )
                    }
                    if (state.typing) {
                        item("typing") {
                            TypingBubble()
                        }
                    }
                }
            }

            state.error?.let { error ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x1AFF4D5E))
                        .clickableNoRipple(true, remember { MutableInteractionSource() }, viewModel::clearError)
                        .padding(10.dp),
                ) {
                    Text(error, style = MakeOutTypography.labelSmall, color = MakeOutColors.Danger)
                }
            }

            // Composer
            run {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MakeOutColors.Field)
                            .border(1.dp, MakeOutColors.Outline, RoundedCornerShape(18.dp))
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = state.draft,
                            onValueChange = viewModel::onDraftChange,
                            textStyle = MakeOutTypography.bodyMedium.copy(color = MakeOutColors.TextPrimary),
                            cursorBrush = Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Pink)),
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (state.draft.isEmpty()) {
                                    Text("Message…", style = MakeOutTypography.bodyMedium, color = MakeOutColors.TextTertiary)
                                }
                                inner()
                            },
                        )
                    }
                    Box(
                        Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.canSend) Brush.linearGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange))
                                else Brush.linearGradient(listOf(MakeOutColors.Field, MakeOutColors.Field)),
                            )
                            .clickableNoRipple(state.canSend, remember { MutableInteractionSource() }, viewModel::send),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Send,
                            "Send",
                            tint = if (state.canSend) MakeOutColors.White else MakeOutColors.TextTertiary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage, statusLabel: String?, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isMine) Alignment.End else Alignment.Start,
    ) {
        Box(
            Modifier
                .width(androidx.compose.ui.unit.Dp.Unspecified)
                .padding(
                    start = if (message.isMine) 60.dp else 0.dp,
                    end = if (message.isMine) 0.dp else 60.dp,
                )
                .clip(
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (message.isMine) 20.dp else 6.dp,
                        bottomEnd = if (message.isMine) 6.dp else 20.dp,
                    ),
                )
                .background(
                    if (message.isMine) {
                        Brush.linearGradient(listOf(MakeOutColors.Pink, Color(0xFFE6127C)))
                    } else {
                        Brush.linearGradient(listOf(MakeOutColors.CardElevated, MakeOutColors.Card))
                    },
                )
                .then(
                    if (message.status == MessageStatus.FAILED) {
                        Modifier.clickableNoRipple(true, remember { MutableInteractionSource() }, onRetry)
                    } else Modifier,
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                message.body,
                style = MakeOutTypography.bodyMedium,
                // Own bubbles keep white on the pink gradient; received bubbles
                // need the theme's primary ink so they stay legible in light mode.
                color = if (message.isMine) MakeOutColors.White else MakeOutColors.TextPrimary,
            )
        }
        Row(
            Modifier.padding(top = 3.dp, start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                Formatters.clockTime(message.createdAt),
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.TextTertiary,
            )
            if (statusLabel != null) {
                Text(
                    when (message.status) {
                        MessageStatus.READ -> "✓✓ $statusLabel"
                        MessageStatus.FAILED -> "⚠ $statusLabel"
                        MessageStatus.SENDING -> "🕓 $statusLabel"
                        else -> "✓ $statusLabel"
                    },
                    style = MakeOutTypography.labelSmall,
                    color = when (message.status) {
                        MessageStatus.READ -> MakeOutColors.Cyan
                        MessageStatus.FAILED -> MakeOutColors.Danger
                        else -> MakeOutColors.TextTertiary
                    },
                )
            }
        }
    }
}

@Composable
private fun TypingBubble() {
    Box(
        Modifier
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 5.dp))
            .background(MakeOutColors.CardElevated)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text("•••", style = MakeOutTypography.titleSmall, color = MakeOutColors.TextSecondary)
    }
}
