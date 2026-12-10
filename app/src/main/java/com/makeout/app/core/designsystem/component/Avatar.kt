package com.makeout.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.clickableNoRipple
import androidx.compose.foundation.interaction.MutableInteractionSource

/** Frosted circular icon button used in the discover header and detail sheets. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Int = 44,
    tint: Color = MakeOutColors.IconPrimary,
) {
    val palette = LocalMakeOutPalette.current
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(palette.glassLight)
            .border(1.dp, palette.outline, CircleShape)
            .clickableNoRipple(true, androidx.compose.runtime.remember { MutableInteractionSource() }, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size((size * 0.42f).dp))
    }
}

/** WhatsApp-style unread counter. */
@Composable
fun UnreadBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = MakeOutTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = MakeOutColors.White,
        )
    }
}

/** Small avatar+label column used in the inbox "stories" rail. */
@Composable
fun StoryAvatar(
    name: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
    ring: Boolean = true,
    online: Boolean = false,
) {
    Box(modifier, contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier
                .clip(CircleShape)
                .background(
                    if (ring) Brush.linearGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange, MakeOutColors.Cyan))
                    else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)),
                )
                .padding(2.dp),
        ) {
            Box(Modifier.size(58.dp).clip(CircleShape).background(MakeOutColors.Card)) {
                content()
            }
        }
        if (online) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 4.dp, bottom = 2.dp)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(MakeOutColors.Success)
                    .border(2.dp, MakeOutColors.Black, CircleShape),
            )
        }
    }
}

@Composable
fun OnlineDot(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(MakeOutColors.Success),
    )
}
