package com.makeout.app.domain.model

import java.time.Instant

/** The three location audiences. Sharing itself is always a separate switch. */
enum class LocationAudience(val apiValue: String, val label: String) {
    EVERYONE("everyone", "Everyone on MakeOut"),
    MATCHES("matches", "Friends and matches only"),
    SELECTED("selected", "Selected people");

    companion object {
        fun fromApi(value: String?): LocationAudience =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: MATCHES
    }
}

/**
 * Server-owned location-sharing state. `enabled` is false until the member
 * turns it on; the client never assumes a default.
 */
data class LocationSharing(
    val enabled: Boolean = false,
    val audience: LocationAudience = LocationAudience.MATCHES,
    val selectedUserIds: Set<String> = emptySet(),
    val consentAt: Instant? = null,
    val updatedAt: Instant? = null,
)

/** One append-only consent or withdrawal event. */
data class ConsentRecord(
    val documentKey: String,
    val documentVersion: String,
    val purpose: String,
    val action: String,
    val createdAt: Instant?,
)

/**
 * The privacy-request categories promised by the Privacy Policy and Terms.
 * `apiValue` is what `submit_privacy_request` accepts.
 */
enum class PrivacyRequestType(val apiValue: String, val label: String) {
    ACCESS("access", "Access my data"),
    CORRECTION("correction", "Correct my data"),
    DELETION("deletion", "Delete my data"),
    CONSENT_WITHDRAWAL("consent_withdrawal", "Withdraw consent"),
    COMPLAINT("complaint", "Make a complaint"),
}

/** A privacy request the member has submitted, as stored on the server. */
data class PrivacyRequest(
    val reference: String,
    val type: String,
    val status: String,
    val details: String,
    val resolutionNote: String?,
    val requestedAt: Instant?,
    val updatedAt: Instant?,
)

/** Result of submitting a request: the server reference, plus a dedupe flag. */
data class PrivacyRequestReceipt(
    val reference: String,
    val status: String,
    val duplicate: Boolean,
)


