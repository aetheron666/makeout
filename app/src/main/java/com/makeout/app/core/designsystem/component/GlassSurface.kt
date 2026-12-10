package com.makeout.app.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.supportsBackgroundBlur

/**
 * Glassmorphism surface used for profile info panels, floating nav and sheets.
 *
 * Blur is expensive, so it is limited to API 31+ and to a single layer per
 * screen; the translucent fill carries the look everywhere else.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    tint: Color = MakeOutColors.Glass,
    borderColor: Color = MakeOutColors.Outline,
    borderWidth: Dp = 1.dp,
    blurRadius: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val shouldBlur = blurRadius > 0.dp && supportsBackgroundBlur()
    Box(
        modifier = modifier
            .clip(shape)
            .then(if (shouldBlur) Modifier.blur(blurRadius) else Modifier)
            .background(tint, shape)
            .border(BorderStroke(borderWidth, borderColor), shape),
        content = content,
    )
}

/** Frosted panel with a soft top highlight, used for the discovery info card. */
@Composable
fun FrostedPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xD91A1A20), Color(0xF20A0A0C))), shape)
            .border(BorderStroke(1.dp, Color(0x26FFFFFF)), shape),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0x14FFFFFF), Color.Transparent),
                    ),
                ),
        )
        content()
    }
}

/** Thin neon hairline used to separate sections without a hard divider. */
@Composable
fun NeonDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, MakeOutColors.Pink.copy(alpha = 0.45f), Color.Transparent),
                ),
            ),
    )
}
