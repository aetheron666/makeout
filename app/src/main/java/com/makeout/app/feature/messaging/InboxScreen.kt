package com.makeout.app.feature.messaging

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.EmptyState
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.OnlineDot
import com.makeout.app.core.designsystem.component.ProfileImage
import com.makeout.app.core.designsystem.component.UnreadBadge
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.domain.model.ConversationSummary
import com.makeout.app.domain.model.ProfilePhoto
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.grid.items

@Composable
fun InboxScreen(
    onOpenChat: (String) -> Unit,
    viewModel: InboxViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val conversations = state.filtered

    MakeOutBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Messages", style = MakeOutTypography.headlineLarge, color = MakeOutColors.TextPrimary)
                    Text(
                        if (state.totalUnread > 0) "${state.totalUnread} unread" else "You're all caught up",
                        style = MakeOutTypography.bodySmall,
                        color = MakeOutColors.TextSecondary,
                    )
                }
                Text("☰", style = MakeOutTypography.titleLarge, color = MakeOutColors.TextSecondary)
            }

            // Search
            Row(
                Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MakeOutColors.Field)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Search, null, tint = MakeOutColors.TextTertiary, modifier = Modifier.size(18.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChange,
                    textStyle = MakeOutTypography.bodyMedium.copy(color = MakeOutColors.TextPrimary),
                    cursorBrush = Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Pink)),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (state.query.isEmpty()) {
                            Text("Search", style = MakeOutTypography.bodyMedium, color = MakeOutColors.TextTertiary)
                        }
                        inner()
                    },
                )
            }

            if (state.conversations.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        StoryBubble(
                            title = "You",
                            photo = null,
                            isYou = true,
                            onClick = { },
                        )
                    }
                    items(state.conversations, key = { "story-${it.id}" }) { conversation ->
                        StoryBubble(
                            title = conversation.displayName,
                            photo = conversation.photo,
                            online = Formatters.isOnline(conversation.lastActiveAt),
                            onClick = { onOpenChat(conversation.id) },
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            ) {
                Text("Messages", style = MakeOutTypography.titleMedium, color = MakeOutColors.TextPrimary)
            }

            if (conversations.isEmpty() && !state.loading) {
                EmptyState(
                    emoji = "💬",
                    title = "No conversations yet",
                    message = "Match with someone and your chats will live here.",
                    modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(top = 6.dp, bottom = 120.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(conversations, key = { it.id }) { conversation ->
                        ConversationRow(conversation) { onOpenChat(conversation.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryBubble(
    title: String,
    photo: ProfilePhoto?,
    isYou: Boolean = false,
    online: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(72.dp)
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick),
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        if (isYou) Brush.linearGradient(listOf(MakeOutColors.AvatarStart, MakeOutColors.AvatarEnd))
                        else Brush.linearGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange, MakeOutColors.Cyan)),
                    )
                    .padding(2.5.dp),
            ) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(MakeOutColors.Card)) {
                    if (isYou) {
                        Box(
                            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(MakeOutColors.AvatarStart, MakeOutColors.AvatarEnd))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("＋", style = MakeOutTypography.titleLarge, color = MakeOutColors.TextSecondary)
                        }
                    } else {
                        ProfileImage(
                            photo = photo,
                            variant = ProfilePhoto.VARIANT_THUMB,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            if (online) {
                Box(
                    Modifier
                        .padding(end = 4.dp, bottom = 4.dp)
                        .size(13.dp)
                        .clip(CircleShape)
                        .background(MakeOutColors.Surface)
                        .padding(2.dp),
                ) {
                    OnlineDot()
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            title,
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ConversationRow(conversation: ConversationSummary, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(MakeOutColors.Card)) {
            ProfileImage(
                photo = conversation.photo,
                variant = ProfilePhoto.VARIANT_THUMB,
                modifier = Modifier.fillMaxSize(),
            )
            if (Formatters.isOnline(conversation.lastActiveAt)) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(13.dp)
                        .clip(CircleShape)
                        .background(MakeOutColors.Surface)
                        .padding(2.dp),
                ) {
                    OnlineDot()
                }
            }
        }

        Column(Modifier.weight(1f)) {
            Text(
                conversation.displayName,
                style = MakeOutTypography.titleSmall,
                color = MakeOutColors.TextPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                when {
                    conversation.isTyping -> "Typing…"
                    conversation.lastMessage.isNullOrBlank() -> "You matched — say hi 👋"
                    else -> conversation.lastMessage
                },
                style = MakeOutTypography.bodySmall,
                color = if (conversation.unreadCount > 0) MakeOutColors.TextPrimary else MakeOutColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                Formatters.relativeTime(conversation.lastMessageAt),
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.TextTertiary,
            )
            UnreadBadge(conversation.unreadCount)
        }
    }
}
