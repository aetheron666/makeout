package com.makeout.app.feature.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.makeout.app.R
import com.makeout.app.core.designsystem.JakartaSans
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.rememberMotion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The one MakeOut splash.
 *
 * Everything that carries the brand — the original transparent monogram and the
 * MakeOut wordmark — lives in a single [Column], so the composition is centred
 * as one group instead of centring two elements independently. That is what
 * keeps the gap between the mark and the wordmark compact and stable on every
 * screen size.
 *
 * The wordmark is real text, so "Out" is exactly [MakeOutColors.Pink] and can
 * never drift from the app's primary accent. It animates letter by letter.
 *
 * The entrance runs once per presentation: [played] is saved across
 * configuration changes, and the effect never restarts on recomposition. After
 * it settles, a soft shimmer crosses the brand pixels until this screen leaves
 * the composition, which happens as soon as the session is resolved.
 */
@Composable
fun BrandSplash(modifier: Modifier = Modifier) {
    val motion = rememberMotion()
    val played = rememberSaveable { mutableStateOf(false) }
    val animateIn = motion.enabled && !played.value

    val markAlpha = remember { Animatable(if (animateIn) 0f else 1f) }
    val markScale = remember { Animatable(if (animateIn) 0.94f else 1f) }
    val letterAlpha = remember {
        List(WORDMARK.length) { Animatable(if (animateIn) 0f else 1f) }
    }
    val letterShift = remember {
        List(WORDMARK.length) { Animatable(if (animateIn) 10f else 0f) }
    }
    var shimmering by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (animateIn) {
            coroutineScope {
                launch { markAlpha.animateTo(1f, tween(durationMillis = 280, easing = FastOutSlowInEasing)) }
                launch { markScale.animateTo(1f, tween(durationMillis = 480, easing = FastOutSlowInEasing)) }
                // The wordmark starts just after the mark so the eye reads the
                // monogram first, then the name.
                delay(110)
                letterAlpha.forEachIndexed { index, alpha ->
                    launch { alpha.animateTo(1f, tween(durationMillis = 230)) }
                    launch {
                        letterShift[index].animateTo(
                            targetValue = 0f,
                            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                        )
                    }
                    delay(34)
                }
            }
            played.value = true
        }
        // Loading-state shimmer only: it begins after the entrance settles and
        // dies with this composition when navigation succeeds.
        shimmering = true
    }

    val shimmerTransition = rememberInfiniteTransition(label = "brandShimmer")
    val shimmerProgress by shimmerTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "brandShimmerBand",
    )

    Box(
        modifier
            .fillMaxSize()
            .background(Color.White)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clearAndSetSemantics { contentDescription = "MakeOut" }
                .drawWithContent {
                    drawContent()
                    if (shimmering && motion.enabled) {
                        // SrcATop keeps the sweep inside the drawn brand pixels
                        // only: no layer, no blur, no layout change.
                        val band = size.width * 0.32f
                        val x = -band + shimmerProgress * (size.width + band * 2f)
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    // Low intensity: a highlight, not a wash. The
                                    // charcoal "Make" stays charcoal.
                                    Color.White.copy(alpha = 0.22f),
                                    Color.Transparent,
                                ),
                                start = Offset(x, 0f),
                                end = Offset(x + band, size.height),
                            ),
                            blendMode = BlendMode.SrcAtop,
                        )
                    }
                },
        ) {
            Image(
                // Trimmed copy: the source canvas carries ~160px of transparent
                // padding, which would become a fake gap under the mark.
                painter = painterResource(R.drawable.logo_makeout_monogram_tight),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .width(154.dp)
                    .graphicsLayer {
                        alpha = markAlpha.value
                        scaleX = markScale.value
                        scaleY = markScale.value
                    },
            )

            // Compact and part of the same column: this is the only spacing
            // between the mark and the wordmark.
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.Bottom) {
                WORDMARK.forEachIndexed { index, letter ->
                    Text(
                        text = letter.toString(),
                        fontFamily = JakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 40.sp,
                        letterSpacing = (-1.6).sp,
                        color = if (index < MAKE_LENGTH) CHARCOAL else MakeOutColors.Pink,
                        modifier = Modifier.graphicsLayer {
                            alpha = letterAlpha[index].value
                            translationY = letterShift[index].value
                        },
                    )
                }
            }
        }
    }
}

private const val WORDMARK = "MakeOut"
private const val MAKE_LENGTH = 4

/** Brand charcoal; deliberately not a new accent colour. */
private val CHARCOAL = Color(0xFF111114)
