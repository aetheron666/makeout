package com.makeout.app.ads

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import com.makeout.app.BuildConfig
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.StatusBadge

/**
 * Clearly labelled sponsored placement for the discovery deck.
 *
 * If no ad fills, [onAvailabilityChanged] fires with `false` and the caller skips
 * the slot entirely — the app never fabricates a sponsored card.
 */
@Composable
fun SponsoredCard(
    modifier: Modifier = Modifier,
    onAvailabilityChanged: (Boolean) -> Unit = {},
) {
    if (!BuildConfig.ADS_ENABLED) {
        onAvailabilityChanged(false)
        return
    }
    val context = LocalContext.current
    val palette = LocalMakeOutPalette.current
    var nativeAd by remember { mutableStateOf<NativeAd?>(null) }

    DisposableEffect(Unit) {
        val loader = AdLoader.Builder(context, BuildConfig.NATIVE_AD_UNIT_ID)
            .forNativeAd { ad ->
                nativeAd = ad
                onAvailabilityChanged(true)
            }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    onAvailabilityChanged(false)
                }
            })
            .build()
        loader.loadAd(AdRequest.Builder().build())
        onDispose { nativeAd?.destroy() }
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MakeOutColors.Card)
            .border(1.dp, MakeOutColors.Outline, RoundedCornerShape(22.dp))
            .padding(14.dp),
    ) {
        StatusBadge(text = "Sponsored", color = MakeOutColors.TextSecondary)
        AndroidView(
            factory = { ctx ->
                NativeAdView(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                }
            },
            update = { view ->
                val ad = nativeAd ?: return@AndroidView
                val ctx = view.context
                if (view.headlineView == null) {
                    val container = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.START
                        setPadding(0, 18, 0, 0)
                    }
                    val media = MediaView(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            520,
                        )
                    }
                    val headline = TextView(ctx).apply {
                        setTextColor(palette.textPrimary.toArgb())
                        textSize = 18f
                        setPadding(0, 18, 0, 6)
                    }
                    val body = TextView(ctx).apply {
                        setTextColor(palette.textSecondary.toArgb())
                        textSize = 13f
                    }
                    val cta = TextView(ctx).apply {
                        setTextColor(android.graphics.Color.BLACK)
                        setBackgroundColor(android.graphics.Color.parseColor("#18D6ED"))
                        setPadding(28, 18, 28, 18)
                        textSize = 13f
                    }
                    container.addView(media)
                    container.addView(headline)
                    container.addView(body)
                    container.addView(cta)
                    view.addView(container)
                    view.mediaView = media
                    view.headlineView = headline
                    view.bodyView = body
                    view.callToActionView = cta
                }
                view.setNativeAd(ad)
                // Reapplied on every update so a live theme switch repaints the
                // native ad copy too (the views are created once).
                (view.headlineView as? TextView)?.apply {
                    text = ad.headline
                    setTextColor(palette.textPrimary.toArgb())
                }
                (view.bodyView as? TextView)?.apply {
                    text = ad.body
                    setTextColor(palette.textSecondary.toArgb())
                }
                (view.callToActionView as? TextView)?.text = ad.callToAction
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Ads keep MakeOut free. They never block messaging or safety tools.",
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.TextTertiary,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
