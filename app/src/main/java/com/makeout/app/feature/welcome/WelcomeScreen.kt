package com.makeout.app.feature.welcome

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.makeout.app.R
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.GlassButton
import com.makeout.app.core.designsystem.component.NeonButton
import com.makeout.app.core.designsystem.rememberMotion
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.delay

/**
 * Splash-adjacent welcome screen. The photograph carries the mood; a vertical
 * scrim keeps the type legible on any crop.
 */
@Composable
fun WelcomeScreen(
    onJoin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = rememberMotion()
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(if (motion.enabled) 90 else 0)
        revealed = true
    }

    Box(modifier.fillMaxSize().background(MakeOutColors.Black)) {
        Image(
            painter = painterResource(R.drawable.hero_welcome),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxSize(0.68f)
                .clip(RoundedCornerShape(bottomStart = 38.dp, bottomEnd = 38.dp)),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxSize(0.68f)
                .background(
                    Brush.verticalGradient(
                        0f to Color(0x66050505),
                        0.35f to Color(0x11050505),
                        0.72f to Color(0xCC050505),
                        1f to MakeOutColors.Black,
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(modifier = Modifier.padding(top = 18.dp)) {
                Text(
                    text = "MakeOut",
                    style = MakeOutTypography.titleLarge,
                    color = MakeOutColors.White,
                )
            }

            Column(
                Modifier.padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AnimatedVisibility(
                    visible = revealed,
                    enter = fadeIn(tween(motion.durationMillis(520))) +
                        slideInVertically(tween(motion.durationMillis(640))) { it / 6 },
                ) {
                    Text(
                        text = "Find Your\nPeople.",
                        style = MakeOutTypography.displayLarge,
                        color = MakeOutColors.White,
                    )
                }
                AnimatedVisibility(
                    visible = revealed,
                    enter = fadeIn(tween(motion.durationMillis(700), delayMillis = motion.durationMillis(120))),
                ) {
                    Text(
                        text = "Dating and friendship discovery for people who want something real.",
                        style = MakeOutTypography.bodyLarge,
                        // Always light: this sits on the photo scrim in both themes.
                        color = MakeOutColors.White.copy(alpha = 0.82f),
                    )
                }

                Spacer(Modifier.height(10.dp))
                NeonButton(
                    text = "Join Us",
                    onClick = onJoin,
                    icon = Icons.Rounded.ArrowForward,
                    brush = Brush.horizontalGradient(listOf(MakeOutColors.Cyan, Color(0xFF39E4F5))),
                )
                Text(
                    text = "MakeOut is for members. Sign in to discover real people, like, match and chat.",
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.White.copy(alpha = 0.55f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun Row(modifier: Modifier, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Row(modifier = modifier) { content() }
}
