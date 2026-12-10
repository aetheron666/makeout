package com.makeout.app.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Core MakeOut palette.
 *
 * Brand accents are fixed constants; every semantic surface/text/icon token is a
 * composable getter backed by [LocalMakeOutPalette], so the whole app follows the
 * active theme without per-screen colour logic.
 */
object MakeOutColors {
    val Black = Color(0xFF050505)
    val White = Color(0xFFFFFFFF)

    val Pink = Color(0xFFFF2994)
    val PinkSoft = Color(0xFFFF5FAF)
    val PinkDeep = Color(0xFFC4006B)
    val Cyan = Color(0xFF18D6ED)
    val Orange = Color(0xFFFF741F)

    val Success = Color(0xFF3DDC97)
    val Danger = Color(0xFFFF4D5E)
    val Warning = Color(0xFFFFC453)

    // --- theme responsive -------------------------------------------------
    val Background: Color @Composable get() = LocalMakeOutPalette.current.background
    val Surface: Color @Composable get() = LocalMakeOutPalette.current.surface
    val Card: Color @Composable get() = LocalMakeOutPalette.current.card
    val CardElevated: Color @Composable get() = LocalMakeOutPalette.current.cardElevated
    val Glass: Color @Composable get() = LocalMakeOutPalette.current.glass
    val GlassLight: Color @Composable get() = LocalMakeOutPalette.current.glassLight
    val Field: Color @Composable get() = LocalMakeOutPalette.current.field

    val TextPrimary: Color @Composable get() = LocalMakeOutPalette.current.textPrimary
    val TextSecondary: Color @Composable get() = LocalMakeOutPalette.current.textSecondary
    val TextTertiary: Color @Composable get() = LocalMakeOutPalette.current.textTertiary

    val Outline: Color @Composable get() = LocalMakeOutPalette.current.outline
    val OutlineStrong: Color @Composable get() = LocalMakeOutPalette.current.outlineStrong

    val IconPrimary: Color @Composable get() = LocalMakeOutPalette.current.iconPrimary
    val IconSecondary: Color @Composable get() = LocalMakeOutPalette.current.iconSecondary
    val IconMuted: Color @Composable get() = LocalMakeOutPalette.current.iconMuted

    val NavActive: Color @Composable get() = LocalMakeOutPalette.current.navActive
    val NavInactive: Color @Composable get() = LocalMakeOutPalette.current.navInactive
    val NavContainer: Color @Composable get() = LocalMakeOutPalette.current.navContainer
    val NavBorder: Color @Composable get() = LocalMakeOutPalette.current.navBorder

    val ChipBackground: Color @Composable get() = LocalMakeOutPalette.current.chipBackground
    val ChipSelectedBackground: Color @Composable get() = LocalMakeOutPalette.current.chipSelectedBackground
    val ChipSelectedForeground: Color @Composable get() = LocalMakeOutPalette.current.chipSelectedForeground
    val SelectedSurface: Color @Composable get() = LocalMakeOutPalette.current.selectedSurface
    val SelectedForeground: Color @Composable get() = LocalMakeOutPalette.current.selectedForeground

    val VerifiedBadgeBackground: Color @Composable get() = LocalMakeOutPalette.current.verifiedBadgeBackground
    val VerifiedBadgeForeground: Color @Composable get() = LocalMakeOutPalette.current.verifiedBadgeForeground
    val Online: Color @Composable get() = LocalMakeOutPalette.current.online
    val RecentlyActive: Color @Composable get() = LocalMakeOutPalette.current.recentlyActive
    val NotificationBadge: Color @Composable get() = LocalMakeOutPalette.current.notificationBadge
    val NotificationBadgeText: Color @Composable get() = LocalMakeOutPalette.current.notificationBadgeText

    // Control + media-placeholder tokens. Theme aware so a switch, a skeleton or
    // an unloaded photo never stays dark after switching to the light theme.
    val SwitchOffTrack: Color @Composable get() = LocalMakeOutPalette.current.switchOffTrack
    val SwitchOffThumb: Color @Composable get() = LocalMakeOutPalette.current.switchOffThumb
    val ShimmerBase: Color @Composable get() = LocalMakeOutPalette.current.shimmerBase
    val ShimmerHighlight: Color @Composable get() = LocalMakeOutPalette.current.shimmerHighlight
    val PlaceholderStart: Color @Composable get() = LocalMakeOutPalette.current.placeholderStart
    val PlaceholderEnd: Color @Composable get() = LocalMakeOutPalette.current.placeholderEnd
    val AvatarStart: Color @Composable get() = LocalMakeOutPalette.current.avatarStart
    val AvatarEnd: Color @Composable get() = LocalMakeOutPalette.current.avatarEnd

    val PinkCyan = listOf(Pink, Cyan)
    val SunsetGlow = listOf(Orange, Pink)
    val NeonButton = listOf(Color(0xFFFF2994), Color(0xFFFF5FAF))
}

/** Reusable gradient brushes. Brand gradients are theme independent. */
object MakeOutGradients {
    val primary = Brush.horizontalGradient(MakeOutColors.NeonButton)
    val pinkCyan = Brush.linearGradient(MakeOutColors.PinkCyan)
    val sunset = Brush.linearGradient(MakeOutColors.SunsetGlow)
    val cardScrim = Brush.verticalGradient(
        0f to Color.Transparent,
        0.45f to Color(0x66000000),
        1f to Color(0xF2050505),
    )
    val panelScrim = Brush.verticalGradient(
        0f to Color(0xB30D0D10),
        1f to Color(0xF7050505),
    )
    val matchGlow = Brush.radialGradient(
        listOf(Color(0x66FF2994), Color(0x2218D6ED), Color.Transparent),
    )
}
