package com.makeout.app.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography

/**
 * Selectable chip used across onboarding (marital status, zodiac, interests).
 * Emoji-first by design: the reference screens lean on playful glyphs rather
 * than icons for personality.
 */
@Composable
fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emoji: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    selectedColor: Color = MakeOutColors.Pink,
) {
    val palette = LocalMakeOutPalette.current
    val shape = RoundedCornerShape(MakeOutRadius.chip)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (selected) selectedColor.copy(alpha = if (palette.dark) 0.18f else 0.14f) else palette.chipBackground)
            .border(
                width = 1.dp,
                color = if (selected) selectedColor.copy(alpha = 0.9f) else palette.outline,
                shape = shape,
            )
            // `selectable` publishes the checked state to accessibility services
            // and gives the whole 48dp target the tap gesture.
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.Checkbox,
                onClick = onClick,
            )
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = palette.textPrimary,
                modifier = Modifier.size(14.dp),
            )
        }
        if (emoji != null) {
            Text(emoji, style = MakeOutTypography.bodyMedium)
        } else if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) selectedColor else palette.iconSecondary,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = label,
            style = MakeOutTypography.labelMedium,
            color = if (selected) palette.textPrimary else palette.textSecondary,
        )
    }
}

/** Read-only metadata pill (distance, height, status) shown on profile cards. */
@Composable
fun MetaPill(
    text: String,
    modifier: Modifier = Modifier,
    emoji: String? = null,
    icon: ImageVector? = null,
    container: Color? = null,
    contentColor: Color? = null,
) {
    val palette = LocalMakeOutPalette.current
    val shape = RoundedCornerShape(MakeOutRadius.pill)
    Row(
        modifier = modifier
            .clip(shape)
            .background(container ?: palette.chipBackground)
            .border(1.dp, palette.outline, shape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (emoji != null) Text(emoji, style = MakeOutTypography.labelSmall)
        if (icon != null) Icon(icon, null, tint = contentColor ?: palette.textSecondary, modifier = Modifier.size(13.dp))
        Text(text, style = MakeOutTypography.labelMedium, color = contentColor ?: palette.textPrimary)
    }
}

/** Small status badge (PREMIUM, ONLINE, SPONSORED). */
@Composable
fun StatusBadge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MakeOutColors.Pink,
    emoji: String? = null,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(MakeOutRadius.pill))
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (emoji != null) Text(emoji, style = MakeOutTypography.labelSmall)
        Text(text.uppercase(), style = MakeOutTypography.labelSmall, color = color)
    }
}

/**
 * Segmented pill tabs used by the Discover header ("For you" / "Nearby").
 *
 * The capsule wraps its chips; callers lay out the remaining space outside it
 * (see DiscoveryScreen) so the border never stretches toward the filter button.
 */
@Composable
fun SegmentedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMakeOutPalette.current
    val shape = RoundedCornerShape(MakeOutRadius.pill)
    Row(
        modifier = modifier
            .clip(shape)
            .background(palette.glass)
            .border(1.dp, palette.outline, shape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val background by animateColorAsState(
                targetValue = if (selected) palette.selectedSurface else Color.Transparent,
                animationSpec = tween(180),
                label = "segmentBackground",
            )
            val foreground by animateColorAsState(
                targetValue = if (selected) palette.selectedForeground else palette.textSecondary,
                animationSpec = tween(180),
                label = "segmentForeground",
            )
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(background)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(index) }
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            ) {
                Text(text = label, style = MakeOutTypography.labelMedium, color = foreground)
            }
        }
    }
}

/** Shared no-ripple clickable modifier with press feedback handled by callers. */
fun Modifier.clickableNoRipple(
    enabled: Boolean,
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
): Modifier = this.then(
    Modifier.clickable(
        enabled = enabled,
        interactionSource = interactionSource,
        indication = null,
        onClick = onClick,
    ),
)
