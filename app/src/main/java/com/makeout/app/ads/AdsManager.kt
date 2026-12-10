package com.makeout.app.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.makeout.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

sealed interface RewardResult {
    data object Earned : RewardResult
    data object Dismissed : RewardResult
    data object NotReady : RewardResult
    data object Disabled : RewardResult
    data class Failed(val message: String) : RewardResult
}

/**
 * Advertising abstraction. Business logic depends on this interface-like
 * singleton, never on the AdMob SDK directly, so the provider can be swapped
 * (or disabled with `makeout.adsEnabled=false`) without touching features.
 *
 * A client-side "earned" callback is only a hint: the reward is granted after
 * the backend verifies AdMob's server-side verification callback.
 */
@Singleton
class AdsManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val consent: AdConsentManager,
) {
    private val initialized = AtomicBoolean(false)

    val enabled: Boolean get() = BuildConfig.ADS_ENABLED

    /**
     * Initialises the SDK only once consent allows ad requests. Returns false
     * when the consent flow has not permitted ads, so no ad request is made.
     */
    private suspend fun ensureInitialized(): Boolean {
        if (!consent.canRequestAds()) return false
        if (initialized.get()) return true
        withTimeoutOrNull(6_000) {
            suspendCancellableCoroutine { continuation ->
                MobileAds.initialize(context) {
                    initialized.set(true)
                    if (continuation.isActive) continuation.resume(Unit)
                }
            }
        }
        initialized.set(true)
        return true
    }

    /** Preloads a rewarded ad so the tap-to-reward flow feels instant. */
    suspend fun preloadRewarded() {
        if (!enabled) return
        runCatching { if (ensureInitialized()) loadRewarded() }
    }

    private suspend fun loadRewarded(): RewardedAd? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            RewardedAd.load(
                context,
                BuildConfig.REWARDED_AD_UNIT_ID,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        if (continuation.isActive) continuation.resume(ad)
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w("AdsManager", "Rewarded load failed: ${error.code}")
                        if (continuation.isActive) continuation.resume(null)
                    }
                },
            )
        }
    }

    /**
     * Shows a rewarded ad. [customData] carries the server claim nonce to AdMob,
     * which echoes it in the SSV callback so the backend can match the reward.
     */
    suspend fun showRewarded(activity: Activity, customData: String): RewardResult {
        if (!enabled) return RewardResult.Disabled
        if (!ensureInitialized()) return RewardResult.NotReady

        val ad = loadRewarded() ?: return RewardResult.NotReady

        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                var earned = false
                var resumed = false

                fun finish(result: RewardResult) {
                    if (!resumed && continuation.isActive) {
                        resumed = true
                        continuation.resume(result)
                    }
                }

                ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                    override fun onAdDismissedFullScreenContent() {
                        finish(if (earned) RewardResult.Earned else RewardResult.Dismissed)
                    }

                    override fun onAdFailedToShowFullScreenContent(error: AdError) {
                        finish(RewardResult.Failed(error.message))
                    }
                }

                ad.show(activity) { rewardItem ->
                    earned = true
                    Log.d("AdsManager", "Earned ${rewardItem.amount} ${rewardItem.type}")
                }

                continuation.invokeOnCancellation { ad.fullScreenContentCallback = null }
            }
        }
    }
}
