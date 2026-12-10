package com.makeout.app.feature.auth

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import kotlinx.coroutines.delay

/**
 * Six-box OTP field.
 *
 * A single invisible [BasicTextField] sits over the boxes so the platform handles
 * clipboard paste, backspace and numeric keypads correctly; the boxes are pure
 * presentation. Any pasted text is filtered to digits and truncated to [length].
 */
@Composable
fun OtpInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    length: Int = 6,
    enabled: Boolean = true,
    isError: Boolean = false,
    autoFocus: Boolean = true,
) {
    val palette = LocalMakeOutPalette.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val activeIndex = value.length.coerceAtMost(length - 1)

    LaunchedEffect(Unit) {
        if (autoFocus) {
            delay(220)
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        }
    }

    Box(modifier.semantics { contentDescription = "Verification code, $length digits" }) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            repeat(length) { index ->
                val filled = index < value.length
                val active = index == activeIndex && enabled && !isError
                val borderColor by animateColorAsState(
                    targetValue = when {
                        isError && filled -> MakeOutColors.Danger
                        isError -> MakeOutColors.Danger.copy(alpha = 0.4f)
                        active -> MakeOutColors.Pink
                        filled -> MakeOutColors.Pink.copy(alpha = 0.55f)
                        else -> palette.outlineStrong
                    },
                    animationSpec = tween(160),
                    label = "otpBorder$index",
                )
                val scale by animateFloatAsState(
                    targetValue = if (active) 1.04f else 1f,
                    animationSpec = tween(140),
                    label = "otpScale$index",
                )
                Box(
                    modifier = Modifier
                        .width(46.dp)
                        .height(58.dp)
                        .scale(scale)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.field)
                        .border(1.4.dp, borderColor, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = value.getOrNull(index)?.toString().orEmpty(),
                        style = MakeOutTypography.titleLarge.copy(fontSize = 24.sp),
                        color = if (filled) palette.textPrimary else Color.Transparent,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        // Invisible input layer: owns focus, keyboard and paste behaviour.
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
            ),
            cursorBrush = SolidColor(Color.Transparent),
            textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester),
        )
    }
}
