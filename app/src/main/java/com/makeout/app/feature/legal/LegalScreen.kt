package com.makeout.app.feature.legal

import android.content.Context
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground

/**
 * Opens a legal document.
 *
 * A configured public URL wins and opens in a Custom Tab (the member keeps
 * MakeOut in the back stack); otherwise the bundled copy is shown in-app. The
 * app therefore never shows a dead link and never pretends a page is hosted when
 * it is not.
 */
fun openLegal(context: Context, doc: LegalDoc, fallback: (LegalDoc) -> Unit) {
    val url = doc.hostedUrl
    if (url == null) {
        fallback(doc)
        return
    }
    val opened = runCatching {
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url))
    }.isSuccess
    if (!opened) fallback(doc)
}

@Composable
fun LegalScreen(
    doc: LegalDoc,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMakeOutPalette.current
    val context = LocalContext.current
    val blocks = remember(doc) {
        val html = context.resources.openRawResource(doc.rawRes).bufferedReader().use { it.readText() }
        parseLegalHtml(html)
    }

    // Edge-to-edge is enabled app-wide, so the document header has to inset
    // itself: without this the title and the Back button sit under the clock,
    // signal and battery icons. The background still paints behind the system
    // bars; only the content is pushed into the safe area, and exactly once.
    MakeOutBackground(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Spacer(Modifier.width(12.dp))
                Text(doc.title, style = MakeOutTypography.titleLarge, color = palette.textPrimary)
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp),
            ) {
                Spacer(Modifier.height(6.dp))
                blocks.forEach { block ->
                    when (block) {
                        is LegalBlock.Heading -> Text(
                            text = block.text,
                            style = MakeOutTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary,
                            modifier = Modifier.padding(top = 22.dp, bottom = 6.dp),
                        )

                        is LegalBlock.Paragraph -> Text(
                            text = block.text,
                            style = MakeOutTypography.bodyMedium,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )

                        is LegalBlock.Bullet -> Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                        ) {
                            Text(
                                "•",
                                style = MakeOutTypography.bodyMedium,
                                color = palette.textTertiary,
                                modifier = Modifier.width(16.dp),
                            )
                            Text(
                                text = block.text,
                                style = MakeOutTypography.bodyMedium,
                                color = palette.textSecondary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}
