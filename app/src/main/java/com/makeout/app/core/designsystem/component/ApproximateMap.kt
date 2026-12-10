package com.makeout.app.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.domain.model.ApproximateMap
import kotlin.math.max
import kotlin.math.min

/**
 * Where the two markers sit inside the card, as fractions of its width/height.
 * Pure so the layout can be unit-tested without a device.
 */
internal data class MapPlacement(
    val viewerX: Float,
    val viewerY: Float,
    val peerX: Float,
    val peerY: Float,
)

internal fun mapPlacement(map: ApproximateMap): MapPlacement {
    val minLat = min(map.viewer.lat, map.peer.lat)
    val maxLat = max(map.viewer.lat, map.peer.lat)
    val minLng = min(map.viewer.lng, map.peer.lng)
    val maxLng = max(map.viewer.lng, map.peer.lng)

    // Floor the span so two nearly-identical points do not snap to the edges,
    // and clamp afterwards so a wider real span still stays on screen.
    val latSpan = max(maxLat - minLat, MIN_SPAN_DEGREES)
    val lngSpan = max(maxLng - minLng, MIN_SPAN_DEGREES)

    fun x(lng: Double): Float =
        (((lng - minLng) / lngSpan) * INNER + MARGIN).toFloat().coerceIn(0.10f, 0.90f)

    // Latitude grows northwards, screen y grows downwards.
    fun y(lat: Double): Float =
        ((1.0 - (lat - minLat) / latSpan) * INNER + MARGIN).toFloat().coerceIn(0.12f, 0.88f)

    return MapPlacement(
        viewerX = x(map.viewer.lng),
        viewerY = y(map.viewer.lat),
        peerX = x(map.peer.lng),
        peerY = y(map.peer.lat),
    )
}

private const val MIN_SPAN_DEGREES = 0.03
private const val INNER = 0.62
private const val MARGIN = 0.19

/**
 * Illustrative map: two approximate markers and the distance between them.
 *
 * It is drawn locally from the server's generalised points, so there is no tile
 * provider, no API key, no per-view cost and — importantly — no request that
 * could reveal a precise position. A full map SDK can replace this composable
 * later without touching the data contract.
 */
@Composable
fun ApproximateMapCard(
    map: ApproximateMap,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMakeOutPalette.current
    val placement = remember(map) { mapPlacement(map) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(188.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(palette.cardElevated)
                .border(1.dp, palette.outline, RoundedCornerShape(20.dp)),
        ) {
            val width = maxWidth
            val height = maxHeight

            Canvas(Modifier.fillMaxSize()) {
                // A soft grid reads as "map" without claiming real geography.
                val step = size.minDimension / 6f
                var x = step
                while (x < size.width) {
                    drawLine(palette.outline, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = step
                while (y < size.height) {
                    drawLine(palette.outline, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }

                val viewer = Offset(placement.viewerX * size.width, placement.viewerY * size.height)
                val peer = Offset(placement.peerX * size.width, placement.peerY * size.height)

                drawLine(
                    color = MakeOutColors.Pink.copy(alpha = 0.55f),
                    start = viewer,
                    end = peer,
                    strokeWidth = 3f,
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f)),
                )
                drawCircle(palette.background, radius = 13f, center = peer)
                drawCircle(MakeOutColors.Cyan, radius = 9f, center = peer)
                drawCircle(palette.background, radius = 13f, center = viewer)
                drawCircle(MakeOutColors.Pink, radius = 9f, center = viewer)
            }

            MarkerLabel(
                text = "You",
                color = MakeOutColors.Pink,
                x = (width * placement.viewerX) - 22.dp,
                y = (height * placement.viewerY) + 12.dp,
            )
            MarkerLabel(
                text = "Nearby",
                color = MakeOutColors.Cyan,
                x = (width * placement.peerX) - 30.dp,
                y = (height * placement.peerY) + 12.dp,
            )
        }

        Text(
            text = buildString {
                append("Approximate area")
                map.areaLabel?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                append(" · ")
                append(Formatters.distance(map.distanceKm))
            },
            style = MakeOutTypography.labelSmall,
            color = palette.textSecondary,
        )
        Text(
            "Markers show a generalised area, not a real position. Distances are rounded.",
            style = MakeOutTypography.labelSmall,
            color = palette.textTertiary,
        )
    }
}

@Composable
private fun MarkerLabel(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    x: androidx.compose.ui.unit.Dp,
    y: androidx.compose.ui.unit.Dp,
) {
    Box(
        Modifier
            .padding(start = x.coerceAtLeast(0.dp), top = y),
    ) {
        Text(
            text = text,
            style = MakeOutTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = color,
        )
    }
}
