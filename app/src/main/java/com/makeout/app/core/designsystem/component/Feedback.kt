package com.makeout.app.core.designsystem.component

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.rememberMotion

/**
 * Shimmering placeholder block. Shimmer stops entirely under reduced motion so
 * the app never runs an expensive infinite animation for decoration alone.
 */
@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(16.dp),
) {
    val motion = rememberMotion()
    // Theme-aware skeleton: light grey in the light theme, never a dark block.
    val base = MakeOutColors.ShimmerBase
    val highlight = MakeOutColors.ShimmerHighlight

    val alpha = if (motion.enabled) {
        val transition = rememberInfiniteTransition(label = "shimmer")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1100),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "shimmerAlpha",
        )
        animated
    } else 0.5f

    Box(
        modifier
            .clip(shape)
            .background(if (motion.enabled) Brush.linearGradient(listOf(base, highlight, base)) else Brush.linearGradient(listOf(base, base)))
            .background(base.copy(alpha = 0.35f + 0.35f * alpha)),
    )
}

/** Full-card skeleton used while the next discovery profile pages in. */
@Composable
fun ProfileCardSkeleton(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(MakeOutColors.Card),
    ) {
        ShimmerBox(Modifier.matchParentSize(), RoundedCornerShape(28.dp))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ShimmerBox(Modifier.width(180.dp).height(26.dp))
            ShimmerBox(Modifier.width(110.dp).height(14.dp))
            ShimmerBox(Modifier.fillMaxWidth(0.8f).height(12.dp))
        }
    }
}

/** Message list skeleton. */
@Composable
fun ConversationSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(6) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ShimmerBox(Modifier.size(54.dp), RoundedCornerShape(50))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShimmerBox(Modifier.width(120.dp).height(12.dp))
                    ShimmerBox(Modifier.fillMaxWidth(0.65f).height(10.dp))
                }
                ShimmerBox(Modifier.width(34.dp).height(10.dp))
            }
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    emoji: String = "✨",
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(emoji, style = MakeOutTypography.displayMedium)
        Text(
            text = title,
            style = MakeOutTypography.titleLarge,
            color = MakeOutColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = MakeOutTypography.bodyMedium,
            color = MakeOutColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Box(Modifier.padding(top = 10.dp)) { action() }
        }
    }
}

/** Small dot used for online / typing indicators. */
@Composable
fun StatusDot(color: Color, size: Dp = 8.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}
