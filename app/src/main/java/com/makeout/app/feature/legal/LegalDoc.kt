package com.makeout.app.feature.legal

import androidx.annotation.RawRes
import com.makeout.app.BuildConfig
import com.makeout.app.R

/**
 * The two legal documents, in one place.
 *
 * Each document ships inside the app so the links always work — even before the
 * owner has published the hosted pages, and offline. When a public HTTPS URL is
 * configured in `local.properties` (`makeout.privacyPolicyUrl` /
 * `makeout.termsUrl`) the link opens that page instead, which is what the Play
 * Store listing and the web should point at.
 */
enum class LegalDoc(
    val key: String,
    val title: String,
    @RawRes val rawRes: Int,
) {
    PRIVACY("privacy", "Privacy Policy", R.raw.legal_privacy_policy),
    TERMS("terms", "Terms & Conditions", R.raw.legal_terms);

    /** Hosted page, or null when only the bundled copy is available. */
    val hostedUrl: String?
        get() = when (this) {
            PRIVACY -> BuildConfig.LEGAL_PRIVACY_URL
            TERMS -> BuildConfig.LEGAL_TERMS_URL
        }.trim().takeIf { it.startsWith("https://") && it.length > "https://".length }

    companion object {
        /** Bump only when the wording changes materially and consent is re-asked. */
        const val PRIVACY_VERSION = "2026-12-09"
        const val TERMS_VERSION = "2026-12-09"

        fun fromKey(key: String?): LegalDoc = entries.firstOrNull { it.key == key } ?: PRIVACY
    }
}
