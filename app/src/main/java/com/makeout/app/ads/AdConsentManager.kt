package com.makeout.app.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.makeout.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Google User Messaging Platform consent.
 *
 * The flow runs on every launch: request the current consent status, show the
 * form when the provider says one is required, then remember the answer. Ads are
 * requested only when [canRequestAds] is true, so a personalised ad is never
 * served before consent permits it. With ads disabled at build time none of this
 * runs.
 */
@Singleton
class AdConsentManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val information: ConsentInformation
        get() = UserMessagingPlatform.getConsentInformation(context)

    /** Fails closed: false until a consent update has succeeded. */
    fun canRequestAds(): Boolean = !BuildConfig.ADS_ENABLED || information.canRequestAds()

    fun isPrivacyOptionsRequired(): Boolean =
        BuildConfig.ADS_ENABLED &&
            information.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun refresh(activity: Activity, onReady: () -> Unit) {
        if (!BuildConfig.ADS_ENABLED) {
            onReady()
            return
        }
        val parameters = ConsentRequestParameters.Builder()
            // MakeOut is 18+ only; never tag the request as under-age.
            .setTagForUnderAgeOfConsent(false)
            .build()

        information.requestConsentInfoUpdate(
            activity,
            parameters,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                    if (error != null) {
                        Log.w("AdConsent", "Consent form: ${error.errorCode} ${error.message}")
                    }
                    onReady()
                }
            },
            { error ->
                // A failed update leaves canRequestAds false, which is the safe path.
                Log.w("AdConsent", "Consent update failed: ${error.errorCode} ${error.message}")
                onReady()
            },
        )
    }

    /** Re-opens the consent form from Settings, when the provider requires it. */
    fun showPrivacyOptions(activity: Activity) {
        if (!BuildConfig.ADS_ENABLED) return
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (error != null) {
                Log.w("AdConsent", "Privacy options: ${error.errorCode} ${error.message}")
            }
        }
    }
}
