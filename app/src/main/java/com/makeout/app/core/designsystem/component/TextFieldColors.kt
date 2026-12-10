package com.makeout.app.core.designsystem.component

import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors

/**
 * The single text-field palette for the whole app.
 *
 * Every input (name, email, OTP, bio, captions, search, report details) reads
 * from this instead of inline `TextFieldDefaults.colors(...)` with fixed hex
 * containers, which is what left dark input boxes behind in the light theme.
 * Container, text, placeholder, cursor, borders and icon tints all follow the
 * active [LocalMakeOutPalette].
 *
 * The indicator colours are transparent on purpose: the focused underline that
 * Material draws at the bottom of a filled `TextField` is replaced by the full
 * outline drawn by [MakeOutTextField]. Keeping them transparent here also stops
 * the underline from reappearing if a raw `TextField` is used somewhere.
 */
@Composable
fun makeOutTextFieldColors(error: Boolean = false): TextFieldColors {
    val palette = LocalMakeOutPalette.current
    return TextFieldDefaults.colors(
        focusedContainerColor = palette.field,
        unfocusedContainerColor = palette.field,
        disabledContainerColor = palette.field,
        errorContainerColor = palette.field,
        focusedTextColor = palette.textPrimary,
        unfocusedTextColor = palette.textPrimary,
        disabledTextColor = palette.textTertiary,
        errorTextColor = palette.textPrimary,
        focusedPlaceholderColor = palette.textTertiary,
        unfocusedPlaceholderColor = palette.textTertiary,
        disabledPlaceholderColor = palette.textTertiary,
        errorPlaceholderColor = palette.textTertiary,
        cursorColor = MakeOutColors.Pink,
        errorCursorColor = MakeOutColors.Danger,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
        focusedLeadingIconColor = palette.iconSecondary,
        unfocusedLeadingIconColor = palette.iconSecondary,
        disabledLeadingIconColor = palette.iconMuted,
        errorLeadingIconColor = palette.iconSecondary,
        focusedTrailingIconColor = palette.iconSecondary,
        unfocusedTrailingIconColor = palette.iconSecondary,
        disabledTrailingIconColor = palette.iconMuted,
        errorTrailingIconColor = palette.iconSecondary,
    )
}
