package com.makeout.app.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.pressScale
import com.makeout.app.core.designsystem.rememberMotion

@Composable
fun NeonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    brush: Brush = Brush.horizontalGradient(listOf(Color(0xFF2AD8F0), Color(0xFF1FC8E4))),
    contentColor: Color = MakeOutColors.Black,
    height: Dp = 56.dp,
) {
    val motion = rememberMotion()
    val palette = LocalMakeOutPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = pressScale(motion.enabled, pressed),
        animationSpec = motion.springFor(),
        label = "neonButtonScale",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .scale(scale)
            .clip(RoundedCornerShape(MakeOutRadius.pill))
            .background(if (enabled) brush else Brush.horizontalGradient(listOf(palette.cardElevated, palette.cardElevated)))
            .clickableNoRipple(enabled && !loading, interaction, onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = contentColor,
                strokeWidth = 2.dp,
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = text,
                    style = MakeOutTypography.labelLarge,
                    color = if (enabled) contentColor else MakeOutColors.TextTertiary,
                )
            }
        }
    }
}

/** Secondary action: translucent glass pill with a hairline border. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    textStyle: TextStyle = MakeOutTypography.labelLarge,
    contentColor: Color = MakeOutColors.TextPrimary,
    height: Dp = 52.dp,
) {
    val palette = LocalMakeOutPalette.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = height)
            .clip(RoundedCornerShape(MakeOutRadius.pill))
            .background(palette.glassLight)
            .border(BorderStroke(1.dp, palette.outline), RoundedCornerShape(MakeOutRadius.pill))
            .clickableNoRipple(enabled, interaction, onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, null, tint = contentColor, modifier = Modifier.size(18.dp))
            Text(text, style = textStyle, color = contentColor)
        }
    }
}

/** Dark circular icon action used by the discovery action row. */
@Composable
fun CircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    background: Color = MakeOutColors.White,
    tint: Color = MakeOutColors.Black,
    elevationGlow: Color? = null,
    enabled: Boolean = true,
) {
    val motion = rememberMotion()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = pressScale(motion.enabled, pressed),
        animationSpec = motion.springFor(),
        label = "circleActionScale",
    )
    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .background(if (enabled) background else background.copy(alpha = 0.4f))
            .then(
                if (elevationGlow != null) {
                    Modifier.border(1.dp, elevationGlow.copy(alpha = 0.35f), CircleShape)
                } else Modifier,
            )
            .clickableNoRipple(enabled, interaction, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(size * 0.42f))
    }
}

/** Row wrapper so action buttons line up at the bottom of a screen. */
@Composable
fun ActionRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
