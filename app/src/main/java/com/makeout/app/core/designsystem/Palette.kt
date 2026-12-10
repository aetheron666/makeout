package com.makeout.app.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Semantic design tokens.
 *
 * Everything visual reads from this object instead of hardcoded hex values, so a
 * theme change (dark/light) updates the logo, navigation icons, badges, chips and
 * surfaces together. Brand accents (pink/cyan/orange) stay identical in both
 * themes — only their contrast partners change.
 */
@Immutable
data class MakeOutPalette(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val card: Color,
    val cardElevated: Color,
    val glass: Color,
    val glassLight: Color,
    val field: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val outline: Color,
    val outlineStrong: Color,
    val iconPrimary: Color,
    val iconSecondary: Color,
    val iconMuted: Color,
    val navActive: Color,
    val navInactive: Color,
    val navContainer: Color,
    val navBorder: Color,
    val chipBackground: Color,
    val chipSelectedBackground: Color,
    val chipSelectedForeground: Color,
    val selectedSurface: Color,
    val selectedForeground: Color,
    val verifiedBadgeBackground: Color,
    val verifiedBadgeForeground: Color,
    val online: Color,
    val recentlyActive: Color,
    val notificationBadge: Color,
    val notificationBadgeText: Color,
    val switchOffTrack: Color,
    val switchOffThumb: Color,
    val shimmerBase: Color,
    val shimmerHighlight: Color,
    val placeholderStart: Color,
    val placeholderEnd: Color,
    val avatarStart: Color,
    val avatarEnd: Color,
    val scrim: Color,
)

val MakeOutDarkPalette = MakeOutPalette(
    dark = true,
    background = Color(0xFF050505),
    surface = Color(0xFF0D0D10),
    card = Color(0xFF17171B),
    cardElevated = Color(0xFF1E1E23),
    glass = Color(0x99111115),
    glassLight = Color(0xCC1A1A20),
    field = Color(0xFF121216),
    textPrimary = Color(0xFFF4F4F6),
    textSecondary = Color(0xFFA6A6AD),
    textTertiary = Color(0xFF6E6E76),
    outline = Color(0x1FFFFFFF),
    outlineStrong = Color(0x33FFFFFF),
    iconPrimary = Color(0xFFFFFFFF),
    iconSecondary = Color(0xFFA6A6AD),
    iconMuted = Color(0xFF6E6E76),
    navActive = Color(0xFFFF2994),
    navInactive = Color(0xFF8A8A93),
    navContainer = Color(0xF7141418),
    navBorder = Color(0x1FFFFFFF),
    chipBackground = Color(0xFF141418),
    chipSelectedBackground = Color(0x2EFF2994),
    chipSelectedForeground = Color(0xFFFFFFFF),
    selectedSurface = Color(0xFFFFFFFF),
    selectedForeground = Color(0xFF050505),
    // Dark theme: bright rosette, contrasting ink check.
    verifiedBadgeBackground = Color(0xFFFFFFFF),
    verifiedBadgeForeground = Color(0xFF0A0A0C),
    online = Color(0xFF35E08B),
    recentlyActive = Color(0xFFA6A6AD),
    notificationBadge = Color(0xFFFF2994),
    notificationBadgeText = Color(0xFFFFFFFF),
    switchOffTrack = Color(0xFF24242B),
    switchOffThumb = Color(0xFF6E6E76),
    shimmerBase = Color(0xFF15151A),
    shimmerHighlight = Color(0xFF23232B),
    placeholderStart = Color(0xFF1A1A20),
    placeholderEnd = Color(0xFF101014),
    avatarStart = Color(0xFF2A2A33),
    avatarEnd = Color(0xFF17171B),
    scrim = Color(0xCC000000),
)

val MakeOutLightPalette = MakeOutPalette(
    dark = false,
    // Pure, neutral white: the v0.3 light theme must not read pink or lavender.
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    card = Color(0xFFFFFFFF),
    cardElevated = Color(0xFFF5F5F5),
    glass = Color(0xF2FFFFFF),
    glassLight = Color(0xFAFFFFFF),
    field = Color(0xFFF5F5F5),
    textPrimary = Color(0xFF161616),
    textSecondary = Color(0xFF777777),
    textTertiary = Color(0xFFA5A5A5),
    outline = Color(0xFFE5E5E5),
    outlineStrong = Color(0xFFD4D4D4),
    iconPrimary = Color(0xFF161616),
    iconSecondary = Color(0xFF777777),
    iconMuted = Color(0xFFA5A5A5),
    navActive = Color(0xFFFF2994),
    navInactive = Color(0xFF777777),
    navContainer = Color(0xFFFFFFFF),
    navBorder = Color(0xFFE5E5E5),
    chipBackground = Color(0xFFF8F8F8),
    chipSelectedBackground = Color(0x1FFF2994),
    chipSelectedForeground = Color(0xFFC4006B),
    selectedSurface = Color(0xFF161616),
    selectedForeground = Color(0xFFFFFFFF),
    // Light theme: dark rosette, light check — same geometry.
    verifiedBadgeBackground = Color(0xFF161616),
    verifiedBadgeForeground = Color(0xFFFFFFFF),
    online = Color(0xFF12A05C),
    recentlyActive = Color(0xFF777777),
    notificationBadge = Color(0xFFE81C82),
    notificationBadgeText = Color(0xFFFFFFFF),
    // Light-theme neutrals: switches, skeletons and image placeholders must read
    // as soft grey surfaces, never as a dark card that leaked from the dark theme.
    switchOffTrack = Color(0xFFE3E3E3),
    switchOffThumb = Color(0xFFA5A5A5),
    shimmerBase = Color(0xFFEDEDED),
    shimmerHighlight = Color(0xFFF8F8F8),
    placeholderStart = Color(0xFFF2F2F2),
    placeholderEnd = Color(0xFFE6E6E6),
    avatarStart = Color(0xFFEDEDED),
    avatarEnd = Color(0xFFDDDDDD),
    scrim = Color(0x99000000),
)

val LocalMakeOutPalette = staticCompositionLocalOf { MakeOutDarkPalette }

/** Current semantic palette; safe to read from any composable. */
val makeOutPalette: MakeOutPalette
    @androidx.compose.runtime.Composable get() = LocalMakeOutPalette.current
