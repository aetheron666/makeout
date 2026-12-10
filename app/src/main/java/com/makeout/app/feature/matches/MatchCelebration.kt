package com.makeout.app.feature.matches

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutGradients
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.NeonButton
import com.makeout.app.core.designsystem.component.ProfileImage
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.core.designsystem.rememberMotion
import com.makeout.app.feature.discovery.MatchCelebration
import com.makeout.app.domain.model.ProfilePhoto
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

/**
 * Mutual-match celebration. Two overlapping photographs, a pulsing heart and an
 * intentionally oversized wordmark, matching the supplied reference.
 */
@Composable
fun MatchCelebrationOverlay(
    celebration: MatchCelebration,
    onChat: () -> Unit,
    onKeepDiscovering: () -> Unit,
) {
    val motion = rememberMotion()
    val scale = remember { Animatable(0.86f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        alpha.animateTo(1f, tween(if (motion.enabled) 240 else 1))
        scale.animateTo(1f, tween(if (motion.enabled) 420 else 1))
    }

    val pulse = if (motion.enabled) {
        val transition = rememberInfiniteTransition(label = "matchHeart")
        val value by transition.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(tween(720), RepeatMode.Reverse),
            label = "matchHeartScale",
        )
        value
    } else 1f

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xF7050505))
            .graphicsLayer { this.alpha = alpha.value }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Box(Modifier.fillMaxSize().background(MakeOutGradients.matchGlow))

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier
                    .height(230.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    },
            ) {
                PhotoCard(
                    photo = celebration.myPhoto,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .rotate(-7f)
                        .padding(start = 6.dp),
                )
                PhotoCard(
                    photo = celebration.otherPhoto,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .rotate(7f)
                        .padding(end = 6.dp),
                )
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(64.dp)
                        .graphicsLayer {
                            scaleX = pulse
                            scaleY = pulse
                        }
                        .clip(RoundedCornerShape(MakeOutRadius.pill))
                        .background(MakeOutColors.Pink),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Favorite, null, tint = MakeOutColors.White, modifier = Modifier.size(30.dp))
                }
            }

            Spacer(Modifier.height(40.dp))
            Text(
                "match",
                style = MakeOutTypography.displayLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontStyle = FontStyle.Normal,
                    fontSize = MakeOutTypography.displayLarge.fontSize * 1.6f,
                ),
                color = MakeOutColors.White,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "You and ${celebration.otherName} liked each other.\nSay something better than \"hey\".",
                style = MakeOutTypography.bodyMedium,
                color = MakeOutColors.TextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(44.dp))
            NeonButton(
                text = "Chat now",
                onClick = onChat,
                brush = Brush.horizontalGradient(listOf(MakeOutColors.Orange, MakeOutColors.Pink)),
                contentColor = MakeOutColors.White,
            )
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(MakeOutRadius.pill))
                    .clickableNoRipple(true, remember { MutableInteractionSource() }, onKeepDiscovering)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    "KEEP DISCOVERING",
                    style = MakeOutTypography.labelMedium,
                    color = MakeOutColors.TextPrimary,
                )
            }
        }
    }
}

@Composable
private fun PhotoCard(photo: ProfilePhoto?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(width = 150.dp, height = 200.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(MakeOutColors.Card)
            .border(2.dp, Color(0x33FFFFFF), RoundedCornerShape(26.dp)),
    ) {
        if (photo != null) {
            ProfileImage(
                photo = photo,
                variant = ProfilePhoto.VARIANT_THUMB,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(listOf(MakeOutColors.Pink, MakeOutColors.Cyan))),
            )
        }
    }
}
