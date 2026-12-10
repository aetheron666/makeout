@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.makeout.app.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import com.makeout.app.core.designsystem.component.MakeOutTextField
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.AppThemeMode
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutGradients
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.EmptyState
import com.makeout.app.core.designsystem.component.GlassButton
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.ProfileImage
import com.makeout.app.core.designsystem.component.SelectableChip
import com.makeout.app.core.designsystem.component.StatusBadge
import com.makeout.app.core.designsystem.component.makeOutTextFieldColors
import com.makeout.app.core.designsystem.component.VerifiedBadge
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.domain.model.DiscoveryFilters
import com.makeout.app.domain.model.MyProfile
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.feature.discovery.DiscoveryFiltersSheet
import com.makeout.app.feature.legal.LegalDoc
import com.makeout.app.feature.legal.openLegal
import androidx.compose.foundation.interaction.MutableInteractionSource

@Composable
fun ProfileScreen(
    onOpenPhoto: (String) -> Unit,
    onOpenLegalDoc: (LegalDoc) -> Unit,
    onOpenEditProfile: () -> Unit,
    onOpenPrivacySettings: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showPrivacyChoices by remember { mutableStateOf(false) }

    MakeOutBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    // The mark was removed from this bar only; the logo assets and
                    // every other branded surface are untouched. The title now
                    // starts on the content margin, aligned with the subtitle.
                    Text("Profile", style = MakeOutTypography.headlineLarge, color = MakeOutColors.TextPrimary)
                    Text(
                        "Your space, your rules",
                        style = MakeOutTypography.bodySmall,
                        color = MakeOutColors.TextSecondary,
                    )
                }
                GlassIconButton(Icons.Rounded.Tune, "Discovery preferences", viewModel::openFilters)
            }

            val profile = state.profile
            if (profile == null) {
                Column(
                    Modifier.fillMaxWidth().padding(40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (state.loading) "Loading your profile…" else state.error ?: "Profile unavailable",
                        style = MakeOutTypography.bodyMedium,
                        color = MakeOutColors.TextSecondary,
                    )
                    if (!state.loading) GlassButton("Retry", onClick = viewModel::load)
                }
                return@Column
            }

            ProfileHero(profile = profile)

            // The two new member-facing destinations live here, not in the
            // bottom bar: navigation stays the same five tabs.
            SettingsSection("Your profile") {
                SettingsRow(
                    title = "Edit profile",
                    subtitle = "Photos, prompts, interests and personal details",
                    onClick = onOpenEditProfile,
                )
                state.deletionRequest?.let { request ->
                    SettingsRow(
                        title = "Deletion request · ${request.label}",
                        subtitle = "Reference ${request.reference}",
                        onClick = viewModel::openDeletionStatus,
                    )
                }
            }

            val missing = profile.missingOnboardingSteps()
            if (missing.isNotEmpty()) {
                Column(
                    Modifier
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x1AFFC453))
                        .padding(14.dp),
                ) {
                    Text(
                        "Your profile isn't in discovery yet",
                        style = MakeOutTypography.titleSmall,
                        color = MakeOutColors.Warning,
                    )
                    Text(
                        "Missing: ${missing.joinToString(", ")}",
                        style = MakeOutTypography.bodySmall,
                        color = MakeOutColors.TextSecondary,
                    )
                }
            }

            SettingsSection("Discovery") {
                SettingsSwitch(
                    title = "Pause discovery",
                    subtitle = "Hide from the deck without deleting anything",
                    checked = profile.discoveryPaused,
                    onCheckedChange = viewModel::togglePaused,
                )
                SettingsSwitch(
                    title = "Appear in discovery",
                    subtitle = "Turning this off hides your profile everywhere",
                    checked = profile.isDiscoverable,
                    onCheckedChange = viewModel::toggleDiscoverable,
                )
                SettingsRow(
                    title = "Discovery preferences",
                    subtitle = "Intent, age range and distance",
                    onClick = viewModel::openFilters,
                )
            }

            SettingsSection("Privacy") {
                SettingsSwitch(
                    title = "Show my height",
                    subtitle = profile.heightCm?.let { "$it cm" } ?: "No height set",
                    checked = profile.showHeight,
                    onCheckedChange = viewModel::toggleShowHeight,
                )
                SettingsSwitch(
                    title = "Show relationship status",
                    subtitle = profile.maritalStatus?.label ?: "Not set",
                    checked = profile.showMaritalStatus,
                    onCheckedChange = viewModel::toggleShowMarital,
                )
                SettingsSwitch(
                    title = "Appear in visitor lists",
                    subtitle = "Off means you can browse without being seen",
                    checked = profile.showInViewHistory,
                    onCheckedChange = viewModel::toggleShowInViews,
                )
            }

            SettingsSection("Notifications") {
                SettingsSwitch(
                    title = "New matches",
                    checked = state.notifications.newMatch,
                    onCheckedChange = { viewModel.toggleNotification(newMatch = it) },
                )
                SettingsSwitch(
                    title = "New messages",
                    checked = state.notifications.newMessage,
                    onCheckedChange = { viewModel.toggleNotification(newMessage = it) },
                )
                SettingsSwitch(
                    title = "Likes",
                    checked = state.notifications.newLike,
                    onCheckedChange = { viewModel.toggleNotification(newLike = it) },
                )
                SettingsSwitch(
                    title = "Profile views",
                    checked = state.notifications.profileView,
                    onCheckedChange = { viewModel.toggleNotification(profileView = it) },
                )
                SettingsSwitch(
                    title = "Message previews on lock screen",
                    subtitle = "Off by default. Private content stays private.",
                    checked = state.notifications.messagePreview,
                    onCheckedChange = { viewModel.toggleNotification(messagePreview = it) },
                )
            }

            // Appearance is device-local, applies immediately and is persisted.
            SettingsSection("Appearance") {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Theme", style = MakeOutTypography.bodyMedium, color = MakeOutColors.TextPrimary)
                    Text(
                        "Switch instantly. System follows your device setting.",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.TextTertiary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppThemeMode.entries.forEach { mode ->
                            SelectableChip(
                                label = mode.label,
                                selected = state.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                            )
                        }
                    }
                }
            }

            SettingsSection("Account") {
                SettingsRow(title = "Sign out", subtitle = null, onClick = viewModel::askSignOut)
            }

            // Legal, privacy controls and account deletion live together: the
            // place a member looks for "what do you do with my data" is also
            // where they can act on it.
            SettingsSection("Legal") {
                SettingsRow(
                    title = "Privacy Policy",
                    subtitle = "What we collect, why, and how long we keep it",
                    onClick = { onOpenLegalDoc(LegalDoc.PRIVACY) },
                )
                SettingsRow(
                    title = "Terms & Conditions",
                    subtitle = "The agreement for using MakeOut",
                    onClick = { onOpenLegalDoc(LegalDoc.TERMS) },
                )
                SettingsRow(
                    title = "Location sharing & consent",
                    subtitle = "Off by default. Choose who sees your approximate area",
                    onClick = onOpenPrivacySettings,
                )
                SettingsRow(
                    title = "Manage privacy choices",
                    subtitle = "Location, notifications and device permissions",
                    onClick = { showPrivacyChoices = true },
                )
                SettingsRow(
                    title = "Advertising preferences",
                    subtitle = "Personalised ads and your Google ad settings",
                    onClick = {
                        // When the consent provider requires a persistent entry
                        // point, re-open its form; otherwise send the member to
                        // Google's own ad settings.
                        val activity = context as? android.app.Activity
                        if (activity != null && viewModel.adConsentRequired()) {
                            viewModel.showAdConsent(activity)
                        } else {
                            runCatching {
                                androidx.browser.customtabs.CustomTabsIntent.Builder().build()
                                    .launchUrl(context, android.net.Uri.parse("https://adssettings.google.com/"))
                            }
                        }
                    },
                )
                SettingsRow(
                    title = "Data request / support",
                    subtitle = "Ask for a copy of your data or contact us",
                    onClick = {
                        val email = com.makeout.app.BuildConfig.SUPPORT_EMAIL.trim()
                        if (email.isNotBlank()) {
                            val intent = android.content.Intent(
                                android.content.Intent.ACTION_SENDTO,
                                android.net.Uri.parse("mailto:$email"),
                            ).apply { putExtra(android.content.Intent.EXTRA_SUBJECT, "MakeOut data request") }
                            runCatching { context.startActivity(intent) }
                                .onFailure { onOpenLegalDoc(LegalDoc.PRIVACY) }
                        } else {
                            onOpenLegalDoc(LegalDoc.PRIVACY)
                        }
                    },
                )
                SettingsRow(
                    title = "Request account deletion",
                    subtitle = "Your request will be reviewed and processed by the MakeOut team",
                    danger = true,
                    onClick = viewModel::askDeleteAccount,
                )
            }

            Text(
                "MakeOut is for adults 18+. Report anything that feels unsafe — moderation is reviewed within 24 hours.",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            )
        }

        if (showPrivacyChoices) {
            PrivacyChoicesDialog(
                onDismiss = { showPrivacyChoices = false },
                onOpenAppSettings = {
                    showPrivacyChoices = false
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.fromParts("package", context.packageName, null),
                            ),
                        )
                    }
                },
                onOpenPolicy = {
                    showPrivacyChoices = false
                    onOpenLegalDoc(LegalDoc.PRIVACY)
                },
            )
        }

        if (state.filtersOpen) {
            val profile = state.profile
            DiscoveryFiltersSheet(
                initial = DiscoveryFilters(
                    intent = profile?.intent ?: com.makeout.app.domain.model.DiscoveryIntent.BOTH,
                    minAge = 18,
                    maxAge = 45,
                    maxDistanceKm = 50,
                ),
                onDismiss = viewModel::closeFilters,
                onApply = viewModel::applyFilters,
            )
        }

        if (state.showDeleteDialog) {
            AlertDialog(
                onDismissRequest = viewModel::cancelDeleteAccount,
                containerColor = MakeOutColors.Surface,
                title = { Text("Request account deletion?", color = MakeOutColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Your request will be reviewed and processed by the MakeOut team. " +
                                "Once processed, your profile, photos, prompts, interests, location and " +
                                "messages are removed or anonymised, and your sessions are revoked.",
                            style = MakeOutTypography.bodySmall,
                            color = MakeOutColors.TextSecondary,
                        )
                        Text(
                            "You'll get a reference number to track status. You can keep using MakeOut " +
                                "until the request is processed.",
                            style = MakeOutTypography.labelSmall,
                            color = MakeOutColors.TextTertiary,
                        )
                        MakeOutTextField(
                            value = state.deletionReason,
                            onValueChange = viewModel::onDeletionReasonChange,
                            placeholder = {
                                Text(
                                    "Reason (optional) — skip if you'd rather not say",
                                    style = MakeOutTypography.bodySmall,
                                    color = MakeOutColors.TextTertiary,
                                )
                            },
                            minLines = 2,
                            shape = RoundedCornerShape(12.dp),
                            textStyle = MakeOutTypography.bodySmall,
                            colors = makeOutTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = viewModel::submitDeletionRequest,
                        enabled = !state.deletionSubmitting,
                    ) {
                        Text(
                            if (state.deletionSubmitting) "Submitting…" else "Submit request",
                            color = MakeOutColors.Danger,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::cancelDeleteAccount) {
                        Text("Cancel", color = MakeOutColors.TextSecondary)
                    }
                },
            )
        }

        if (state.signOutDialog) {
            AlertDialog(
                onDismissRequest = { if (!state.signingOut) viewModel.cancelSignOut() },
                containerColor = MakeOutColors.Surface,
                title = { Text("Sign out of MakeOut?", color = MakeOutColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "You will need to sign in again to access your account and conversations.",
                            style = MakeOutTypography.bodySmall,
                            color = MakeOutColors.TextSecondary,
                        )
                        state.signOutError?.let { message ->
                            Text(
                                message,
                                style = MakeOutTypography.bodySmall,
                                color = MakeOutColors.Danger,
                            )
                            Text(
                                "You are still signed in. Try again, or sign out on this device only — " +
                                    "the session then ends here and expires on the server.",
                                style = MakeOutTypography.labelSmall,
                                color = MakeOutColors.TextTertiary,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.confirmSignOut() },
                        enabled = !state.signingOut,
                    ) {
                        if (state.signingOut) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MakeOutColors.Pink,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            when {
                                state.signingOut -> "Signing out…"
                                state.signOutError != null -> "Try again"
                                else -> "Sign Out"
                            },
                            color = if (state.signingOut) MakeOutColors.TextTertiary else MakeOutColors.Pink,
                        )
                    }
                },
                dismissButton = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.signOutError != null) {
                            TextButton(
                                onClick = { viewModel.confirmSignOut(localOnly = true) },
                                enabled = !state.signingOut,
                            ) {
                                Text(
                                    "This device only",
                                    style = MakeOutTypography.labelMedium,
                                    color = MakeOutColors.TextSecondary,
                                )
                            }
                        }
                        TextButton(onClick = viewModel::cancelSignOut, enabled = !state.signingOut) {
                            Text("Cancel", color = MakeOutColors.TextSecondary)
                        }
                    }
                },
            )
        }

        state.deletionRequest?.takeIf { state.showDeletionStatus }?.let { request ->
            AlertDialog(
                onDismissRequest = viewModel::closeDeletionStatus,
                containerColor = MakeOutColors.Surface,
                title = { Text("Deletion request", color = MakeOutColors.TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Reference ${request.reference}",
                            style = MakeOutTypography.titleSmall,
                            color = MakeOutColors.Pink,
                        )
                        Text(
                            "Status: ${request.label}",
                            style = MakeOutTypography.bodyMedium,
                            color = MakeOutColors.TextPrimary,
                        )
                        Text(
                            "The MakeOut team reviews and processes deletion requests, normally within 30 days. " +
                                "A confirmation is sent to your registered email. You can check this status any time " +
                                "from Profile → Settings.",
                            style = MakeOutTypography.bodySmall,
                            color = MakeOutColors.TextSecondary,
                        )
                        Text(
                            "Retention: limited records (such as a deletion audit entry) may be kept where law requires it.",
                            style = MakeOutTypography.labelSmall,
                            color = MakeOutColors.TextTertiary,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = viewModel::closeDeletionStatus) {
                        Text("Close", color = MakeOutColors.Pink)
                    }
                },
            )
        }
    }
}

@Composable
private fun ProfileHero(profile: MyProfile) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(390.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(MakeOutColors.Card),
    ) {
        ProfileImage(
            photo = profile.primaryPhoto,
            variant = ProfilePhoto.VARIANT_CARD,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(MakeOutGradients.cardScrim))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (profile.isPremium) StatusBadge("Premium", color = MakeOutColors.Orange, emoji = "⭐")
                if (profile.isVerified) VerifiedChip()
                if (profile.discoveryPaused) StatusBadge("Paused", color = MakeOutColors.Warning)
            }
            Text(
                "${profile.displayName} ${profile.age ?: ""}".trim(),
                style = MakeOutTypography.headlineLarge,
                color = MakeOutColors.White,
            )
            profile.city?.let { Text("📍 $it", style = MakeOutTypography.bodySmall, color = MakeOutColors.TextSecondary) }
            Text(
                "${profile.photos.count { it.moderationStatus == com.makeout.app.domain.model.PhotoModerationStatus.APPROVED }} of ${profile.photos.size} photos approved",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.TextTertiary,
            )
            if (profile.interests.isNotEmpty()) {
                Text(
                    profile.interests.take(4).joinToString("  ") { "${it.emoji} ${it.name}" },
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.TextSecondary,
                )
            }
        }
    }
}

/** Verified marker for the member's own header: the same vector badge as discovery. */
@Composable
private fun VerifiedChip() {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(MakeOutRadius.pill))
            .background(MakeOutColors.Cyan.copy(alpha = 0.18f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        VerifiedBadge(isVerified = true, size = 12.dp)
        Text("VERIFIED", style = MakeOutTypography.labelSmall, color = MakeOutColors.Cyan)
    }
}

/**
 * The controls that actually exist, in one place. Nothing here claims a
 * capability the app does not have: location is Android's own runtime
 * permission, notifications are Android's, and advertising personalisation is
 * controlled by Google.
 */
@Composable
private fun PrivacyChoicesDialog(
    onDismiss: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenPolicy: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MakeOutColors.Surface,
        title = { Text("Your privacy choices", color = MakeOutColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Location — used only for Nearby. Turning it off keeps the rest of MakeOut working.",
                    style = MakeOutTypography.bodySmall,
                    color = MakeOutColors.TextSecondary,
                )
                Text(
                    "Notifications — messages, matches and likes can each be switched off above.",
                    style = MakeOutTypography.bodySmall,
                    color = MakeOutColors.TextSecondary,
                )
                Text(
                    "Advertising — personalised ads follow your Google ad settings. MakeOut never uses your precise location for ads.",
                    style = MakeOutTypography.bodySmall,
                    color = MakeOutColors.TextSecondary,
                )
                Text(
                    "Visibility — pause discovery, hide from visitor lists, or hide individual profile fields above.",
                    style = MakeOutTypography.bodySmall,
                    color = MakeOutColors.TextSecondary,
                )
                TextButton(onClick = onOpenPolicy, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(
                        "Read the full Privacy Policy",
                        style = MakeOutTypography.labelMedium,
                        color = MakeOutColors.Pink,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onOpenAppSettings) {
                Text("Device permission settings", color = MakeOutColors.Pink)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MakeOutColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            title.uppercase(),
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.TextTertiary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                // Was a fixed #111116, which stayed near-black in the light theme.
                .background(MakeOutColors.Card)
                .border(1.dp, MakeOutColors.Outline, RoundedCornerShape(20.dp)),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MakeOutTypography.bodyMedium, color = MakeOutColors.TextPrimary)
            subtitle?.let {
                Text(it, style = MakeOutTypography.labelSmall, color = MakeOutColors.TextTertiary)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MakeOutColors.White,
                checkedTrackColor = MakeOutColors.Pink,
                uncheckedThumbColor = MakeOutColors.SwitchOffThumb,
                uncheckedTrackColor = MakeOutColors.SwitchOffTrack,
                uncheckedBorderColor = Color.Transparent,
                disabledUncheckedTrackColor = MakeOutColors.SwitchOffTrack,
                disabledUncheckedThumbColor = MakeOutColors.SwitchOffThumb,
            ),
        )
    }
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MakeOutTypography.bodyMedium,
                color = if (danger) MakeOutColors.Danger else MakeOutColors.TextPrimary,
            )
            subtitle?.let {
                Text(it, style = MakeOutTypography.labelSmall, color = MakeOutColors.TextTertiary)
            }
        }
        Text("›", style = MakeOutTypography.titleLarge, color = MakeOutColors.TextTertiary)
        Spacer(Modifier.size(2.dp))
    }
}
