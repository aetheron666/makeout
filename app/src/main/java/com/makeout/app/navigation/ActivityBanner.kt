package com.makeout.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.rounded.People
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.domain.repository.BadgeSection
import kotlinx.coroutines.delay

/**
 * Foreground activity banner. It is driven by a server-derived badge delta, so
 * it only appears when a like or match actually arrived while the app was open;
 * background delivery stays with FCM / Nexconn and is never duplicated here.
 */
@Composable
fun ForegroundActivityBanner(
    banner: ActivityBanner,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(banner) {
        delay(5_000)
        onDismiss()
    }

    val isMatch = banner.section == BadgeSection.MATCHES
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MakeOutColors.Glass)
            .border(1.dp, MakeOutColors.OutlineStrong, RoundedCornerShape(18.dp))
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = if (isMatch) Icons.Rounded.People else Icons.Filled.Favorite,
            contentDescription = null,
            tint = MakeOutColors.Cyan,
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = if (isMatch) "It's a match" else "New like",
                style = MakeOutTypography.titleSmall,
                color = MakeOutColors.TextPrimary,
            )
            Text(
                text = if (isMatch) {
                    "You both liked each other. Say hello."
                } else {
                    "${banner.count} ${if (banner.count == 1) "person likes" else "people like"} you"
                },
                style = MakeOutTypography.labelMedium,
                color = MakeOutColors.TextSecondary,
            )
        }
        Text(
            text = "View",
            style = MakeOutTypography.labelLarge,
            color = MakeOutColors.Cyan,
        )
    }
}
