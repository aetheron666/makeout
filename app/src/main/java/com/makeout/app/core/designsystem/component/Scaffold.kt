package com.makeout.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography

/**
 * App background: near-black with two very low-alpha neon glows. Cheap to draw
 * (no blur, no animation) and gives the glass surfaces something to sit on.
 */
@Composable
fun MakeOutBackground(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    Box(modifier.fillMaxSize().background(palette.background)) {
        // Neon glows belong to the dark aesthetic only. In light mode the
        // scaffold must render as pure #FFFFFF with no pink/lavender wash.
        if (palette.dark) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color(0x1FFF2994), Color.Transparent),
                            radius = 900f,
                        ),
                    ),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color(0x1418D6ED), Color.Transparent),
                            center = androidx.compose.ui.geometry.Offset(1200f, 2400f),
                            radius = 1100f,
                        ),
                    ),
            )
        }
        content()
    }
}

/**
 * Applies the real system safe area once at a screen root.
 *
 * `WindowInsets.safeDrawing` is the union of status bars, navigation bars,
 * display cutout and the IME. It is the correct single source of padding for a
 * screen that draws its background edge-to-edge: using `statusBarsPadding()`
 * plus a second top inset (or a fixed dp spacer) causes either overlap or
 * double padding depending on the device.
 *
 * Do not combine this with `statusBarsPadding()`, `navigationBarsPadding()` or
 * `imePadding()` on the same content node.
 */
@Composable
fun Modifier.safeDrawingPadding(): Modifier = safeDrawingPadding(WindowInsets.safeDrawing)

/**
 * Testable core of [safeDrawingPadding]: applies exactly one inset pass from
 * the supplied insets. Kept public so unit tests can feed synthetic values and
 * prove that status bar + navigation bar + cutout + IME are applied once, not
 * compounded.
 */
fun Modifier.safeDrawingPadding(insets: WindowInsets): Modifier = windowInsetsPadding(insets)

/** Editorial screen header with optional leading control and trailing actions. */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MakeOutTypography.headlineLarge, color = MakeOutColors.TextPrimary)
                if (subtitle != null) {
                    Text(subtitle, style = MakeOutTypography.bodySmall, color = MakeOutColors.TextSecondary)
                }
            }
            trailing?.invoke()
        }
    }
}


