@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package com.makeout.app.feature.profile

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.makeout.app.core.designsystem.component.MakeOutTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.common.Validation
import com.makeout.app.core.common.ZodiacSign
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.GlassButton
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.NeonButton
import com.makeout.app.core.designsystem.component.ProfileImage
import com.makeout.app.core.designsystem.component.SelectableChip
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.core.designsystem.component.makeOutTextFieldColors
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.MaritalStatus
import com.makeout.app.domain.model.MyProfile
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.model.PromptAnswer
import com.makeout.app.feature.discovery.DiscoveryFiltersSheet
import com.makeout.app.feature.discovery.SwipeProfileCard
import com.makeout.app.feature.discovery.rememberSwipeDeckState

/**
 * Profile → Edit Profile.
 *
 * A separate destination that edits a finished profile directly; it never routes
 * back through the nine-step onboarding wizard. Photo changes persist per action
 * (with stable upload ids, so retries cannot duplicate a row), text/prompt/
 * interest changes persist through one section-aware Save.
 */
@Composable
fun EditProfileScreen(
    onBack: () -> Unit,
    viewModel: EditProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = LocalMakeOutPalette.current
    var showDiscard by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    val dirty = viewModel.hasUnsavedChanges()

    BackHandler(enabled = dirty) { showDiscard = true }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(viewModel::addPhoto) }

    MakeOutBackground {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = { if (dirty) showDiscard = true else onBack() },
                )
                Column(Modifier.weight(1f)) {
                    Text("Edit profile", style = MakeOutTypography.headlineMedium, color = palette.textPrimary)
                    Text(
                        "Changes save to your existing profile — onboarding isn't repeated.",
                        style = MakeOutTypography.labelSmall,
                        color = palette.textTertiary,
                    )
                }
                TextButton(onClick = { showPreview = true }) {
                    Text("Preview", style = MakeOutTypography.labelMedium, color = MakeOutColors.Pink)
                }
            }

            val profile = state.profile
            if (profile == null) {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (state.loading) "Loading your profile…" else state.error ?: "Profile unavailable",
                        style = MakeOutTypography.bodyMedium,
                        color = palette.textSecondary,
                    )
                }
                if (!state.loading) GlassButton("Retry", onClick = viewModel::load)
                return@Column
            }

            state.savedMessage?.let { message ->
                NoticeChip(message, MakeOutColors.Success, viewModel::dismissSaved)
            }
            state.error?.let { message ->
                NoticeChip(message, MakeOutColors.Danger, viewModel::dismissError)
            }

            EditSection("Personal information") {
                MakeOutTextField(
                    value = state.displayName,
                    onValueChange = viewModel::onName,
                    label = { Text("Display name", style = MakeOutTypography.labelSmall) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MakeOutTypography.bodyMedium,
                    colors = makeOutTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                MakeOutTextField(
                    value = state.profession,
                    onValueChange = viewModel::onProfession,
                    label = { Text("Profession (optional)", style = MakeOutTypography.labelSmall) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MakeOutTypography.bodyMedium,
                    colors = makeOutTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                MakeOutTextField(
                    value = state.bio,
                    onValueChange = viewModel::onBio,
                    label = { Text("About you", style = MakeOutTypography.labelSmall) },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MakeOutTypography.bodyMedium,
                    colors = makeOutTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "${state.bio.length}/${Validation.BIO_MAX}",
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                    modifier = Modifier.align(Alignment.End),
                )

                Text(
                    "Height · ${Formatters.heightDual(state.heightCm)}",
                    style = MakeOutTypography.bodySmall,
                    color = palette.textSecondary,
                )
                Slider(
                    value = state.heightCm.toFloat(),
                    onValueChange = { viewModel.onHeight(it.toInt()) },
                    valueRange = 120f..230f,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = MakeOutColors.Pink,
                        activeTrackColor = MakeOutColors.Pink,
                        inactiveTrackColor = palette.outline,
                    ),
                )

                Text("Relationship status", style = MakeOutTypography.bodySmall, color = palette.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MaritalStatus.entries.forEach { status ->
                        SelectableChip(
                            label = "${status.emoji} ${status.label}",
                            selected = state.maritalStatus == status,
                            onClick = {
                                viewModel.onMarital(if (state.maritalStatus == status) null else status)
                            },
                        )
                    }
                }

                Text("Star sign", style = MakeOutTypography.bodySmall, color = palette.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ZodiacSign.ordered.forEach { sign ->
                        SelectableChip(
                            label = "${sign.emoji} ${sign.displayName}",
                            selected = state.zodiac == sign,
                            onClick = { viewModel.onZodiac(if (state.zodiac == sign) null else sign) },
                            selectedColor = MakeOutColors.Orange,
                        )
                    }
                }
            }

            EditSection("Email address") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.field)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            state.email ?: "Signed in with your MakeOut account",
                            style = MakeOutTypography.bodyMedium,
                            color = palette.textPrimary,
                        )
                        Text(
                            "Email address cannot be changed here.",
                            style = MakeOutTypography.labelSmall,
                            color = palette.textTertiary,
                        )
                    }
                }
                Text(
                    "To change the address on your account, contact support from Profile → Data request.",
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                )
            }

            EditSection("Photos") {
                if (state.uploading) {
                    Text(
                        "Uploading… ${(state.uploadProgress * 100).toInt()}%",
                        style = MakeOutTypography.labelSmall,
                        color = MakeOutColors.Cyan,
                    )
                }
                profile.photos.forEachIndexed { index, photo ->
                    PhotoEditorRow(
                        photo = photo,
                        index = index,
                        lastIndex = profile.photos.lastIndex,
                        caption = state.captionEdits[photo.id] ?: photo.caption.orEmpty(),
                        onCaptionChange = { viewModel.editCaption(photo.id, it) },
                        onPrimary = { viewModel.setPrimary(photo.id) },
                        onUp = { viewModel.movePhoto(photo, -1) },
                        onDown = { viewModel.movePhoto(photo, 1) },
                        onDelete = { viewModel.deletePhoto(photo.id) },
                    )
                }
                if (profile.photos.size < Validation.MAX_PHOTOS) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(72.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.card)
                            .border(1.dp, palette.outline, RoundedCornerShape(16.dp))
                            .clickableNoRipple(!state.uploading, remember { MutableInteractionSource() }) {
                                picker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = MakeOutColors.Pink)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Add photo · ${profile.photos.size}/${Validation.MAX_PHOTOS}",
                            style = MakeOutTypography.titleSmall,
                            color = palette.textPrimary,
                        )
                    }
                }
                Text(
                    "Photos are compressed on-device and reviewed before appearing in discovery. " +
                        "Retries reuse the same upload, so no duplicate is created.",
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                )
            }

            EditSection("Profile prompts") {
                PromptEditor(
                    catalog = state.promptCatalog,
                    drafts = state.promptDrafts,
                    onDraftsChange = viewModel::setPromptDrafts,
                    loading = state.loadingPrompts,
                )
                if (state.promptError != null) {
                    Text(state.promptError!!, style = MakeOutTypography.labelSmall, color = MakeOutColors.Danger)
                }
            }

            EditSection("Hobbies & interests") {
                Text(
                    "${state.selectedInterestIds.size} selected · at least ${Validation.MIN_INTERESTS}, up to ${Validation.MAX_INTERESTS}",
                    style = MakeOutTypography.labelSmall,
                    color = if (state.selectedInterestIds.size < Validation.MIN_INTERESTS) MakeOutColors.Danger else palette.textTertiary,
                )
                MakeOutTextField(
                    value = state.interestSearch,
                    onValueChange = viewModel::onInterestSearch,
                    placeholder = {
                        Text("Search interests", style = MakeOutTypography.bodySmall, color = palette.textTertiary)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MakeOutTypography.bodyMedium,
                    colors = makeOutTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                val query = state.interestSearch.trim().lowercase()
                val visible = state.interests
                    .filter { query.isBlank() || it.name.lowercase().contains(query) }
                    .sortedBy { it.name }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    visible.take(80).forEach { interest ->
                        SelectableChip(
                            label = "${interest.emoji} ${interest.name}",
                            selected = interest.id in state.selectedInterestIds,
                            onClick = { viewModel.toggleInterest(interest.id) },
                            selectedColor = MakeOutColors.Cyan,
                        )
                    }
                }
            }

            EditSection("Relationship preferences") {
                Text(
                    "Intent, age range, distance and who you'd like to discover.",
                    style = MakeOutTypography.bodySmall,
                    color = palette.textSecondary,
                )
                GlassButton("Edit discovery preferences", onClick = viewModel::openFilters)
            }

            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                NeonButton(
                    text = if (dirty) "Save changes" else "Saved",
                    onClick = viewModel::save,
                    enabled = state.canSave,
                    loading = state.saving,
                    brush = Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)),
                    contentColor = MakeOutColors.White,
                )
                Text(
                    "Only the sections you changed are sent. Your onboarding completion and email stay untouched.",
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Spacer(Modifier.height(42.dp).navigationBarsPadding())
        }
    }

    if (state.filtersOpen) {
        DiscoveryFiltersSheet(
            initial = com.makeout.app.domain.model.DiscoveryFilters(
                intent = state.profile?.intent ?: com.makeout.app.domain.model.DiscoveryIntent.BOTH,
            ),
            onDismiss = viewModel::closeFilters,
            onApply = viewModel::applyFilters,
        )
    }

    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            containerColor = palette.surface,
            title = { Text("Discard changes?", color = palette.textPrimary) },
            text = {
                Text(
                    "Your unsaved edits to your profile will be lost. Photos you already changed are saved.",
                    style = MakeOutTypography.bodyMedium,
                    color = palette.textSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDiscard = false
                    onBack()
                }) { Text("Discard", color = MakeOutColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false }) {
                    Text("Keep editing", color = MakeOutColors.TextSecondary)
                }
            },
        )
    }

    if (showPreview) {
        state.profile?.let { profile ->
            ProfilePreviewDialog(
                profile = profile,
                state = state,
                onDismiss = { showPreview = false },
            )
        }
    }
}

@Composable
private fun EditSection(title: String, content: @Composable () -> Unit) {
    val palette = LocalMakeOutPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 7.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(palette.card)
            .border(1.dp, palette.outline, RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title.uppercase(), style = MakeOutTypography.labelSmall, color = MakeOutColors.Pink)
        content()
    }
}

@Composable
private fun PhotoEditorRow(
    photo: ProfilePhoto,
    index: Int,
    lastIndex: Int,
    caption: String,
    onCaptionChange: (String) -> Unit,
    onPrimary: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.cardElevated)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .size(width = 64.dp, height = 84.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.card),
            ) {
                ProfileImage(
                    photo = photo,
                    variant = ProfilePhoto.VARIANT_THUMB,
                    modifier = Modifier.fillMaxSize(),
                )
                if (photo.isPrimary) {
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MakeOutColors.Pink)
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        Text("COVER", style = MakeOutTypography.labelSmall, color = Color.White)
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    photo.moderationStatus.apiValue.replaceFirstChar { it.uppercase() },
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    MiniAction(Icons.Rounded.Star, "Set as cover", photo.isPrimary.not(), onPrimary)
                    MiniAction(Icons.Rounded.ArrowUpward, "Move up", index > 0, onUp)
                    MiniAction(Icons.Rounded.ArrowDownward, "Move down", index < lastIndex, onDown)
                    MiniAction(Icons.Rounded.Delete, "Remove photo", true, onDelete)
                }
            }
        }
        MakeOutTextField(
            value = caption,
            onValueChange = onCaptionChange,
            placeholder = {
                Text("Add a one-line caption", style = MakeOutTypography.bodySmall, color = palette.textTertiary)
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            textStyle = MakeOutTypography.bodySmall,
            colors = makeOutTextFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MiniAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickableNoRipple(enabled, remember { MutableInteractionSource() }, onClick)
            .padding(7.dp),
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (enabled) palette.iconSecondary else palette.textTertiary.copy(alpha = 0.35f),
            modifier = Modifier.size(17.dp),
        )
    }
}

@Composable
private fun NoticeChip(text: String, accent: Color, onDismiss: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.12f))
            .clickableNoRipple(true, remember { MutableInteractionSource() }, onDismiss)
            .padding(11.dp),
    ) {
        Text(text, style = MakeOutTypography.labelMedium, color = accent)
    }
}

/** Uses the real discovery card component, not a look-alike. */
@Composable
private fun ProfilePreviewDialog(
    profile: MyProfile,
    state: EditProfileViewModel.UiState,
    onDismiss: () -> Unit,
) {
    val prompts = state.promptDrafts.mapIndexed { index, draft ->
        PromptAnswer(
            promptKey = draft.prompt.key,
            promptText = draft.prompt.text,
            category = draft.prompt.category,
            answer = draft.answer,
            displayOrder = index,
        )
    }
    val preview = DiscoveryProfile(
        id = profile.id,
        displayName = state.displayName.ifBlank { profile.displayName },
        age = profile.age,
        distanceKm = null,
        city = profile.city,
        bio = state.bio,
        photos = profile.photos,
        interests = state.interests.filter { it.id in state.selectedInterestIds },
        heightCm = state.heightCm,
        maritalStatus = state.maritalStatus,
        zodiac = state.zodiac,
        intent = profile.intent,
        isPremium = profile.isPremium,
        isVerified = profile.isVerified,
        prompts = prompts,
    )
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xF2050505))) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "How your card appears",
                        style = MakeOutTypography.titleMedium,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    GlassIconButton(Icons.Rounded.Close, "Close preview", onDismiss)
                }
                val deckState = rememberSwipeDeckState()
                Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp)) {
                    SwipeProfileCard(
                        profile = preview,
                        nextProfile = null,
                        deckState = deckState,
                        showDistance = false,
                        onPass = {},
                        onLike = {},
                        onSuperLike = {},
                        onOpenDetail = {},
                    )
                }
                Text(
                    "This is a preview of the card, not a published change. Save to make it live.",
                    style = MakeOutTypography.labelSmall,
                    color = Color(0xB3FFFFFF),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
