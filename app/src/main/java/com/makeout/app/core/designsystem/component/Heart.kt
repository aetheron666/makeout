package com.makeout.app.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.rememberMotion

/**
 * Heart that blooms when a like lands. Rendered above the card so it does not
 * cause the profile card to recompose during the swipe settle animation.
 */
@Composable
fun LikeHeartOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = MakeOutColors.Pink,
) {
    val motion = rememberMotion()
    val pulse = if (motion.enabled) {
        val transition = rememberInfiniteTransition(label = "heartPulse")
        val value by transition.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(760), RepeatMode.Reverse),
            label = "heartScale",
        )
        value
    } else 1f

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = scaleIn(initialScale = 0.4f, animationSpec = tween(if (motion.enabled) 260 else 1)) + fadeIn(tween(120)),
        exit = scaleOut(targetScale = 0.6f, animationSpec = tween(160)) + fadeOut(tween(120)),
    ) {
        Box(
            Modifier
                .size(112.dp)
                .scale(pulse)
                .clip(CircleShape)
                .background(Color(0x33FF2994))
                .border(1.dp, Color(0x66FF2994), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Favorite,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .size(60.dp)
                    .background(Brush.radialGradient(listOf(tint, Color(0x00FF2994)))),
            )
        }
    }
}
