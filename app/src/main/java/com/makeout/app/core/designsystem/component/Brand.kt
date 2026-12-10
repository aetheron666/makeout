package com.makeout.app.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.makeout.app.R
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import java.time.Instant
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The MakeOut monogram used on the Welcome Back / sign-in screen.
 *
 * This is the same approved artwork the launcher and splash use: the tightened,
 * transparent, black-to-magenta gradient master — never the full adaptive
 * launcher tile and never the superseded thin login mark.
 *
 * Dark mode keeps the same geometry and alpha and paints the ink white, so the
 * mark stays legible on the dark surface without a second, differently-drawn
 * asset. SrcIn tints only where the artwork has ink, so the transparent
 * surrounding stays transparent and nothing is cropped or enlarged.
 */
@Composable
fun MakeOutLogo(
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    contentDescription: String? = "MakeOut",
) {
    val palette = LocalMakeOutPalette.current
    Image(
        painter = painterResource(R.drawable.logo_makeout_monogram_tight),
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        colorFilter = if (palette.dark) {
            ColorFilter.tint(Color.White, BlendMode.SrcIn)
        } else {
            null
        },
        modifier = modifier.size(size),
    )
}

/**
 * Verified badge: an original 12-point rosette with a bold central check.
 *
 * Drawn as vector paths (no raster, no Unicode tick) so it stays crisp from 16 dp
 * to billboard sizes. Only rendered when the backend reports the account as
 * verified — [isVerified] is never defaulted to true.
 */
@Composable
fun VerifiedBadge(
    isVerified: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    contentDescription: String = "Verified profile",
) {
    if (!isVerified) return
    val palette = LocalMakeOutPalette.current
    Canvas(
        modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription },
    ) {
        val radius = this.size.minDimension / 2f
        val centerX = this.size.width / 2f
        val centerY = this.size.height / 2f
        val inner = radius * 0.79f
        val points = 12

        val rosette = Path()
        for (i in 0 until points * 2) {
            val r = if (i % 2 == 0) radius else inner
            val angle = (-PI / 2 + i * PI / points).toFloat()
            val x = centerX + r * cos(angle)
            val y = centerY + r * sin(angle)
            if (i == 0) rosette.moveTo(x, y) else rosette.lineTo(x, y)
        }
        rosette.close()
        drawPath(rosette, palette.verifiedBadgeBackground)

        val w = this.size.width
        val h = this.size.height
        val check = Path().apply {
            moveTo(w * 0.30f, h * 0.52f)
            lineTo(w * 0.44f, h * 0.665f)
            lineTo(w * 0.715f, h * 0.355f)
        }
        drawPath(
            path = check,
            color = palette.verifiedBadgeForeground,
            style = Stroke(
                width = w * 0.135f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

/**
 * Live activity status.
 *
 * Derived from the server's `last_active_at` only — the app never asserts
 * "Online" without recent data, and never shows an exact timestamp.
 */
@Composable
fun ActivityPill(
    lastActiveAt: Instant?,
    modifier: Modifier = Modifier,
    now: Instant = Instant.now(),
    onDarkSurface: Boolean = false,
) {
    if (lastActiveAt == null) return
    val palette = LocalMakeOutPalette.current
    val online = Formatters.isOnline(lastActiveAt, now)
    val accent = if (online) palette.online else palette.recentlyActive
    val label = Formatters.activityLabel(lastActiveAt, now)
    val container = when {
        online -> accent.copy(alpha = if (onDarkSurface) 0.24f else 0.16f)
        onDarkSurface -> androidx.compose.ui.graphics.Color(0x33FFFFFF)
        else -> palette.chipBackground
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(MakeOutRadius.pill))
            .background(container)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(MakeOutRadius.pill))
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Text(
            text = label,
            style = MakeOutTypography.labelSmall,
            color = if (onDarkSurface) androidx.compose.ui.graphics.Color(0xFFF4F4F6) else palette.textSecondary,
        )
    }
}
