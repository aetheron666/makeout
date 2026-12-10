package com.makeout.app.feature.privacy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.MakeOutTextField
import com.makeout.app.core.designsystem.component.NeonButton
import com.makeout.app.core.designsystem.component.SelectableChip
import com.makeout.app.core.designsystem.component.StatusBadge
import com.makeout.app.domain.model.LocationAudience
import com.makeout.app.domain.model.PrivacyRequestType

/**
 * Consent and location controls.
 *
 * Location sharing is off until the member turns it on. The three audiences are
 * enforced by the server, so hiding the map in the UI is only a convenience.
 */
@Composable
fun PrivacySettingsScreen(
    onBack: () -> Unit,
    viewModel: PrivacyViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    MakeOutBackground {
        Column(
            Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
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
                Column(Modifier.weight(1f)) {
                    Text("Privacy & consent", style = MakeOutTypography.titleLarge, color = MakeOutColors.TextPrimary)
                    Text(
                        "You decide what is shared",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.TextTertiary,
                    )
                }
                if (state.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MakeOutColors.Pink,
                    )
                }
            }

            if (state.loading) {
                Text(
                    "Loading your settings…",
                    style = MakeOutTypography.bodyMedium,
                    color = MakeOutColors.TextSecondary,
                    modifier = Modifier.padding(22.dp),
                )
                return@Column
            }

            state.error?.let { message ->
                MessageCard(message, MakeOutColors.Danger)
            }
            state.message?.let { message ->
                MessageCard(message, MakeOutColors.Cyan)
            }

            Card(title = "Approximate location sharing") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Share my approximate area",
                            style = MakeOutTypography.bodyMedium,
                            color = MakeOutColors.TextPrimary,
                        )
                        Text(
                            "Off by default. Only a generalised area is shown — never your exact position.",
                            style = MakeOutTypography.labelSmall,
                            color = MakeOutColors.TextTertiary,
                        )
                    }
                    Switch(
                        checked = state.sharing.enabled,
                        onCheckedChange = viewModel::setSharingEnabled,
                        enabled = !state.busy,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MakeOutColors.White,
                            checkedTrackColor = MakeOutColors.Pink,
                            uncheckedThumbColor = MakeOutColors.SwitchOffThumb,
                            uncheckedTrackColor = MakeOutColors.SwitchOffTrack,
                            uncheckedBorderColor = Color.Transparent,
                        ),
                    )
                }

                if (state.sharing.enabled) {
                    Text(
                        "Who can see it",
                        style = MakeOutTypography.labelMedium,
                        color = MakeOutColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    Column(
                        Modifier.padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LocationAudience.entries.forEach { audience ->
                            SelectableChip(
                                label = audience.label,
                                selected = state.sharing.audience == audience,
                                onClick = { viewModel.setAudience(audience) },
                            )
                        }
                    }

                    if (state.sharing.audience == LocationAudience.SELECTED) {
                        Text(
                            "Choose matches who may see your area",
                            style = MakeOutTypography.labelMedium,
                            color = MakeOutColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                        if (state.matches.isEmpty()) {
                            Text(
                                "You have no matches yet. A selected list can only contain people you matched with.",
                                style = MakeOutTypography.labelSmall,
                                color = MakeOutColors.TextTertiary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        } else {
                            state.matches.forEach { match ->
                                val selected = match.otherUserId in state.sharing.selectedUserIds
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        match.displayName,
                                        style = MakeOutTypography.bodyMedium,
                                        color = MakeOutColors.TextPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = { viewModel.toggleSelected(match.otherUserId) },
                                        enabled = !state.busy,
                                    ) {
                                        Text(
                                            if (selected) "Remove" else "Allow",
                                            color = if (selected) MakeOutColors.Danger else MakeOutColors.Pink,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    TextButton(
                        onClick = viewModel::withdrawLocationConsent,
                        enabled = !state.busy,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Text("Withdraw location consent", color = MakeOutColors.Danger)
                    }
                }
            }

            Card(title = "Terms & Privacy versions") {
                ConsentRow(
                    title = "Terms ${state.termsVersion}",
                    subtitle = "Accept the current Terms of Service",
                    action = "Accept",
                    enabled = !state.busy,
                    onClick = viewModel::acceptTerms,
                )
                ConsentRow(
                    title = "Privacy Policy ${state.privacyVersion}",
                    subtitle = "Acknowledge the current Privacy Policy",
                    action = "Accept",
                    enabled = !state.busy,
                    onClick = viewModel::acceptPrivacy,
                )
                Text(
                    "Acceptance and withdrawal are stored on the server with a timestamp and version. " +
                        "Optional location sharing is a separate choice and never blocks the rest of MakeOut.",
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.TextTertiary,
                    modifier = Modifier.padding(16.dp),
                )
            }

            Card(title = "Consent history") {
                if (state.consents.isEmpty()) {
                    Text(
                        "No consent events recorded yet.",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.TextTertiary,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    state.consents.take(10).forEach { record ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(
                                "${record.documentKey} ${record.documentVersion} · ${record.action}",
                                style = MakeOutTypography.bodySmall,
                                color = MakeOutColors.TextPrimary,
                            )
                            Text(
                                "${record.purpose} · ${record.createdAt ?: "recorded"}",
                                style = MakeOutTypography.labelSmall,
                                color = MakeOutColors.TextTertiary,
                            )
                        }
                    }
                }
            }

            Card(title = "Contact the operator") {
                Text(
                    "MakeOut is operated by Athros. This screen is the privacy, grievance and legal " +
                        "contact channel named in the Privacy Policy and Terms: use it for access, " +
                        "correction, deletion, consent withdrawal or a complaint.",
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.TextTertiary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp),
                )

                Text(
                    "What do you need?",
                    style = MakeOutTypography.labelMedium,
                    color = MakeOutColors.TextSecondary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
                Column(
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrivacyRequestType.entries.forEach { type ->
                        SelectableChip(
                            label = type.label,
                            selected = state.requestType == type,
                            onClick = { viewModel.onRequestTypeChange(type) },
                            enabled = !state.requestSending,
                        )
                    }
                }

                MakeOutTextField(
                    value = state.requestDetails,
                    onValueChange = viewModel::onRequestDetailsChange,
                    placeholder = {
                        Text(
                            "Describe your request. Include anything that helps us find the right " +
                                "records, but never send a password or a payment card number.",
                            style = MakeOutTypography.bodySmall,
                            color = MakeOutColors.TextTertiary,
                        )
                    },
                    textStyle = MakeOutTypography.bodyMedium,
                    minLines = 4,
                    maxLines = 8,
                    enabled = !state.requestSending,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )

                state.requestReceipt?.let { receipt ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MakeOutColors.Cyan.copy(alpha = 0.12f))
                            .padding(12.dp),
                    ) {
                        Column {
                            Text(receipt, style = MakeOutTypography.labelMedium, color = MakeOutColors.Cyan)
                            TextButton(onClick = viewModel::dismissRequestReceipt, enabled = !state.requestSending) {
                                Text("Dismiss", color = MakeOutColors.Pink)
                            }
                        }
                    }
                }

                NeonButton(
                    text = "Send to Athros",
                    onClick = viewModel::submitPrivacyRequest,
                    enabled = state.requestDetails.trim().length >= 5,
                    loading = state.requestSending,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    height = 48.dp,
                )

                Text(
                    "Every request is stored with a reference number, is visible only to you and the " +
                        "operator, and is answered within 30 days or sooner where the law requires.",
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.TextTertiary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                )
            }

            Card(title = "Your requests") {
                if (state.requests.isEmpty()) {
                    Text(
                        "No requests submitted yet.",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.TextTertiary,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    state.requests.forEach { request ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    request.reference,
                                    style = MakeOutTypography.bodySmall,
                                    color = MakeOutColors.TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                StatusBadge(
                                    text = privacyStatusLabel(request.status),
                                    color = privacyStatusColor(request.status),
                                )
                            }
                            Text(
                                "${privacyTypeLabel(request.type)} · ${request.requestedAt?.toString()?.take(10) ?: "submitted"}",
                                style = MakeOutTypography.labelSmall,
                                color = MakeOutColors.TextTertiary,
                            )
                            request.resolutionNote?.let { note ->
                                Text(
                                    note,
                                    style = MakeOutTypography.labelSmall,
                                    color = MakeOutColors.TextSecondary,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(40.dp))
        }
    }
}

/** Human-readable status for a stored privacy request. */
private fun privacyStatusLabel(status: String): String = when (status) {
    "submitted" -> "Submitted"
    "under_review" -> "Under review"
    "more_information_required" -> "Information needed"
    "completed" -> "Completed"
    "rejected" -> "Rejected"
    else -> status.replace('_', ' ')
}

@Composable
private fun privacyStatusColor(status: String): Color = when (status) {
    "completed" -> MakeOutColors.Cyan
    "rejected" -> MakeOutColors.Danger
    "more_information_required" -> MakeOutColors.Pink
    else -> MakeOutColors.TextTertiary
}

private fun privacyTypeLabel(type: String): String = when (type) {
    "access" -> "Access"
    "correction" -> "Correction"
    "deletion" -> "Deletion"
    "consent_withdrawal" -> "Consent withdrawal"
    "complaint" -> "Complaint"
    else -> type.replace('_', ' ')
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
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
                .background(MakeOutColors.Card)
                .border(1.dp, MakeOutColors.Outline, RoundedCornerShape(20.dp)),
        ) {
            content()
        }
    }
}

@Composable
private fun ConsentRow(
    title: String,
    subtitle: String,
    action: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MakeOutTypography.bodyMedium, color = MakeOutColors.TextPrimary)
            Text(subtitle, style = MakeOutTypography.labelSmall, color = MakeOutColors.TextTertiary)
        }
        TextButton(onClick = onClick, enabled = enabled) {
            Text(action, color = MakeOutColors.Pink)
        }
    }
}

@Composable
private fun MessageCard(message: String, color: Color) {
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(12.dp),
    ) {
        Text(message, style = MakeOutTypography.labelMedium, color = color)
    }
}
