package com.makeout.app.core.designsystem.component

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors

/**
 * The single text field for the whole app.
 *
 * Material's filled `TextField` draws only a bottom indicator line, which is the
 * underline that appeared when a field received focus. This wrapper keeps the
 * exact same text field (same input behaviour, validation, password
 * transformation, keyboard types, icons, spacing and dimensions) but:
 *
 *  - removes the indicator line entirely via [makeOutTextFieldColors], and
 *  - draws a complete outline around the whole field, using the MakeOut pink
 *    accent while focused and the existing error colour while invalid.
 *
 * Everything else is forwarded unchanged, so a caller that already used
 * `TextField(...)` only has to rename the call.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MakeOutTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    shape: Shape = TextFieldDefaults.shape,
    colors: TextFieldColors = makeOutTextFieldColors(isError),
    interactionSource: MutableInteractionSource? = null,
) {
    val palette = LocalMakeOutPalette.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()

    val outline = when {
        isError -> MakeOutColors.Danger
        focused -> MakeOutColors.Pink
        else -> palette.outline
    }
    val width: Dp = if (focused || isError) 1.5.dp else 1.dp

    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.border(width, outline, shape),
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        shape = shape,
        colors = colors,
        interactionSource = source,
    )
}
