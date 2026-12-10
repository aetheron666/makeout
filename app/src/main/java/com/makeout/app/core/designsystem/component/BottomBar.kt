package com.makeout.app.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.rememberMotion

data class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    /** Unread/new count. 0 hides the badge; the tab never changes size. */
    val badgeCount: Int = 0,
)

/**
 * Floating, translucent five-section navigation.
 *
 * The badge is an overlay inside a fixed-size icon box: it can never reflow the
 * tab, push the label or change the touch target.
 */
@Composable
fun MakeOutBottomBar(
    items: List<BottomNavItem>,
    selectedRoute: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMakeOutPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .clip(RoundedCornerShape(MakeOutRadius.panel))
                .background(palette.navContainer)
                .border(BorderStroke(1.dp, palette.navBorder), RoundedCornerShape(MakeOutRadius.panel))
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            items.forEach { item ->
                NavTab(
                    item = item,
                    selected = item.route == selectedRoute,
                    onClick = { onSelect(item.route) },
                )
            }
        }
    }
}

@Composable
private fun NavTab(item: BottomNavItem, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalMakeOutPalette.current
    val motion = rememberMotion()
    val tint by animateFloatAsState(
        targetValue = if (selected) 1f else 0.55f,
        animationSpec = motion.springFor(),
        label = "navTint",
    )
    val badgeText = Formatters.badgeCount(item.badgeCount)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickableNoRipple(
                true,
                androidx.compose.foundation.interaction.MutableInteractionSource(),
                onClick,
            )
            .padding(horizontal = 9.dp, vertical = 8.dp),
    ) {
        Box(
            contentAlignment = Alignment.TopEnd,
            modifier = Modifier.height(26.dp).defaultMinSize(minWidth = 24.dp),
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = if (badgeText.isBlank()) item.label else "${item.label}, $badgeText new",
                tint = if (selected) palette.navActive else palette.navInactive.copy(alpha = tint),
                modifier = Modifier
                    .size(23.dp)
                    .align(Alignment.BottomStart),
            )
            if (badgeText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .offset(x = 11.dp, y = (-5).dp)
                        .defaultMinSize(minWidth = 16.dp)
                        .height(16.dp)
                        .clip(CircleShape)
                        .background(palette.notificationBadge)
                        .border(1.5.dp, palette.navContainer, CircleShape)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 9.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.notificationBadgeText,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = item.label,
            style = MakeOutTypography.labelSmall,
            color = if (selected) palette.textPrimary else palette.textTertiary,
        )
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .size(width = if (selected) 16.dp else 0.dp, height = 2.dp)
                .clip(CircleShape)
                .background(palette.navActive),
        )
    }
}
