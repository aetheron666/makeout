@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.makeout.app.feature.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.makeout.app.core.designsystem.component.MakeOutTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.makeout.app.core.common.Formatters
import com.makeout.app.core.common.Validation
import com.makeout.app.core.common.ZodiacSign
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.GlassButton
import com.makeout.app.core.designsystem.component.GlassIconButton
import com.makeout.app.core.designsystem.component.MakeOutBackground
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.core.designsystem.component.NeonButton
import com.makeout.app.core.designsystem.component.SelectableChip
import com.makeout.app.core.designsystem.component.makeOutTextFieldColors
import com.makeout.app.core.designsystem.component.safeDrawingPadding
import com.makeout.app.core.designsystem.rememberMotion
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.GenderIdentity
import com.makeout.app.domain.model.Interest
import com.makeout.app.domain.model.InterestCategory
import com.makeout.app.domain.model.MaritalStatus
import com.makeout.app.feature.profile.PromptEditor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    onExit: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val motion = rememberMotion()

    LaunchedEffect(state.completed) {
        if (state.completed) onFinished()
    }

    MakeOutBackground {
        Column(
            Modifier
                .fillMaxSize()
                // Consume status bars, display cutout, navigation bars and the
                // IME once at the root. The background still draws edge-to-edge.
                .safeDrawingPadding(),
        ) {
            // Progress + back
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                GlassIconButton(
                    icon = if (state.stepIndex == 0) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = { if (!viewModel.back()) onExit() },
                )
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(CircleShape),
                    color = MakeOutColors.Pink,
                    trackColor = MakeOutColors.Outline,
                )
                Text(
                    "${state.stepIndex + 1}/${OnboardingViewModel.Step.entries.size}",
                    style = MakeOutTypography.labelMedium,
                    color = MakeOutColors.TextSecondary,
                )
            }

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp),
            ) {
                Text(state.step.title, style = MakeOutTypography.headlineMedium, color = MakeOutColors.TextPrimary)
                Spacer(Modifier.height(8.dp))
                Text(state.step.subtitle, style = MakeOutTypography.bodyMedium, color = MakeOutColors.TextSecondary)
                Spacer(Modifier.height(22.dp))

                AnimatedContent(
                    targetState = state.step,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                        (slideInHorizontally(tween(motion.durationMillis(280))) { it * direction / 3 } + fadeIn(tween(motion.durationMillis(240))))
                            .togetherWith(slideOutHorizontally(tween(motion.durationMillis(200))) { -it * direction / 4 } + fadeOut(tween(120)))
                    },
                    label = "onboardingStep",
                ) { step ->
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        when (step) {
                            OnboardingViewModel.Step.NAME -> NameStep(state, viewModel)
                            OnboardingViewModel.Step.BIRTH -> BirthStep(state, viewModel)
                            OnboardingViewModel.Step.GENDER -> GenderStep(state, viewModel)
                            OnboardingViewModel.Step.HEIGHT -> HeightStep(state, viewModel)
                            OnboardingViewModel.Step.MARITAL -> MaritalStep(state, viewModel)
                            OnboardingViewModel.Step.ZODIAC -> ZodiacStep(state, viewModel)
                            OnboardingViewModel.Step.INTERESTS -> InterestsStep(state, viewModel)
                            OnboardingViewModel.Step.BIO -> BioStep(state, viewModel)
                            OnboardingViewModel.Step.PHOTOS -> PhotosStep(state, viewModel)
                        }
                        Spacer(Modifier.height(90.dp))
                    }
                }
            }

            Column(Modifier.padding(horizontal = 22.dp, vertical = 8.dp)) {
                AnimatedVisibility(visible = state.stepError != null || state.error != null || state.submitting) {
                    Column(Modifier.padding(bottom = 10.dp)) {
                        if (state.submitting) {
                            LinearProgressIndicator(
                                progress = { state.uploadProgress },
                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                                color = MakeOutColors.Cyan,
                                trackColor = MakeOutColors.Outline,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Optimising and uploading your photos… ${(state.uploadProgress * 100).toInt()}%",
                                style = MakeOutTypography.labelSmall,
                                color = MakeOutColors.Cyan,
                            )
                        }
                        Text(
                            state.error ?: state.stepError.orEmpty(),
                            style = MakeOutTypography.bodySmall,
                            color = MakeOutColors.Danger,
                        )
                    }
                }
                NeonButton(
                    text = if (state.stepIndex == OnboardingViewModel.Step.entries.lastIndex) "Finish profile" else "Continue",
                    onClick = {
                        if (state.stepIndex == OnboardingViewModel.Step.entries.lastIndex) viewModel.submit() else viewModel.next()
                    },
                    enabled = state.canContinue && !state.submitting,
                    loading = state.submitting,
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    brush = Brush.horizontalGradient(listOf(MakeOutColors.Pink, MakeOutColors.Orange)),
                    contentColor = MakeOutColors.White,
                )
            }
        }
    }

    if (state.showDatePicker) {
        BirthDatePicker(
            initial = state.draft.birthDate,
            onDismiss = viewModel::dismissDatePicker,
            onConfirm = viewModel::setBirthDate,
        )
    }
}

// ---------------------------------------------------------------------------
// Steps
// ---------------------------------------------------------------------------
@Composable
private fun NameStep(state: OnboardingViewModel.UiState, viewModel: OnboardingViewModel) {
    val check = Validation.displayName(state.draft.displayName)
    DarkInput(
        value = state.draft.displayName,
        onValueChange = viewModel::onNameChange,
        placeholder = "Alex",
        label = "Display name",
        error = if (state.draft.displayName.isNotEmpty() && !check.isValid) check.error else null,
        helper = "2–30 characters. Letters only — no numbers.",
    )
}

@Composable
private fun BirthStep(state: OnboardingViewModel.UiState, viewModel: OnboardingViewModel) {
    val formatted = state.draft.birthDate
        ?.format(DateTimeFormatter.ofPattern("d MMMM yyyy"))
        ?: "Select your birthday"
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MakeOutColors.Field)
            .border(1.dp, MakeOutColors.Outline, RoundedCornerShape(18.dp))
            .padding(18.dp)
            .clickableNoRipple(true, remember { MutableInteractionSource() }, viewModel::openDatePicker),
    ) {
        Column {
            Text("Date of birth", style = MakeOutTypography.labelMedium, color = MakeOutColors.TextSecondary)
            Spacer(Modifier.height(6.dp))
            Text(
                formatted,
                style = MakeOutTypography.bodyLarge,
                color = if (state.draft.birthDate == null) MakeOutColors.TextTertiary else MakeOutColors.TextPrimary,
            )
            if (state.draft.birthDate != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "You're ${Validation.age(state.draft.birthDate)}. Your exact birth date is never shown.",
                    style = MakeOutTypography.labelSmall,
                    color = MakeOutColors.Cyan,
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Text(
        "🔞 MakeOut only allows adults aged 18 and over. Accounts that misrepresent age are removed.",
        style = MakeOutTypography.bodySmall,
        color = MakeOutColors.TextSecondary,
    )
}

@Composable
private fun GenderStep(state: OnboardingViewModel.UiState, viewModel: OnboardingViewModel) {
    SectionLabel("I am")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GenderIdentity.entries.forEach { gender ->
            SelectableChip(
                label = gender.label,
                selected = state.draft.gender == gender,
                onClick = { viewModel.setGender(gender) },
            )
        }
    }

    Spacer(Modifier.height(24.dp))
    SectionLabel("I'd like to discover")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GenderIdentity.entries.take(4).forEach { gender ->
            SelectableChip(
                label = gender.label,
                selected = gender in state.draft.discoverGenders,
                onClick = { viewModel.toggleDiscoverGender(gender) },
            )
        }
        SelectableChip(
            label = "Everyone",
            selected = state.draft.discoverGenders.isEmpty(),
            onClick = { state.draft.discoverGenders.forEach(viewModel::toggleDiscoverGender) },
        )
    }

    Spacer(Modifier.height(24.dp))
    SectionLabel("I'm here for")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DiscoveryIntent.entries.forEach { intent ->
            SelectableChip(
                label = "${intent.emoji} ${intent.label}",
                selected = state.draft.intent == intent,
                onClick = { viewModel.setIntent(intent) },
                selectedColor = MakeOutColors.Cyan,
            )
        }
    }

    Spacer(Modifier.height(24.dp))
    SectionLabel("Age range · ${state.draft.minAge}–${state.draft.maxAge}")
    RangeSlider(
        value = state.draft.minAge.toFloat()..state.draft.maxAge.toFloat(),
        onValueChange = { range -> viewModel.setAgeRange(range.start.toInt(), range.endInclusive.toInt()) },
        valueRange = 18f..80f,
        steps = 61,
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = MakeOutColors.Pink,
            activeTrackColor = MakeOutColors.Pink,
            inactiveTrackColor = MakeOutColors.Outline,
        ),
    )

    Spacer(Modifier.height(16.dp))
    SectionLabel("Maximum distance · ${state.draft.maxDistanceKm} km")
    Slider(
        value = state.draft.maxDistanceKm.toFloat(),
        onValueChange = { viewModel.setDistance(it.toInt()) },
        valueRange = 1f..100f,
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = MakeOutColors.Cyan,
            activeTrackColor = MakeOutColors.Cyan,
            inactiveTrackColor = MakeOutColors.Outline,
        ),
    )
}

@Composable
private fun HeightStep(state: OnboardingViewModel.UiState, viewModel: OnboardingViewModel) {
    val palette = LocalMakeOutPalette.current
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(palette.cardElevated, palette.card)))
            .border(1.dp, MakeOutColors.Outline, RoundedCornerShape(22.dp))
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                Formatters.heightDual(state.draft.heightCm),
                style = MakeOutTypography.displayMedium,
                color = palette.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text("Most people add this", style = MakeOutTypography.labelSmall, color = MakeOutColors.TextTertiary)
        }
    }
    Spacer(Modifier.height(20.dp))
    Slider(
        value = state.draft.heightCm.toFloat(),
        onValueChange = { viewModel.setHeight(it.toInt()) },
        valueRange = 120f..230f,
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = MakeOutColors.Pink,
            activeTrackColor = MakeOutColors.Pink,
            inactiveTrackColor = MakeOutColors.Outline,
        ),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("120 cm", style = MakeOutTypography.labelSmall, color = MakeOutColors.TextTertiary)
        Text("230 cm", style = MakeOutTypography.labelSmall, color = MakeOutColors.TextTertiary)
    }
    Spacer(Modifier.height(16.dp))
    Text(
        "You can hide your height later in profile settings. Metric is the default; feet and inches are shown alongside.",
        style = MakeOutTypography.bodySmall,
        color = MakeOutColors.TextSecondary,
    )
}

@Composable
private fun MaritalStep(state: OnboardingViewModel.UiState, viewModel: OnboardingViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MaritalStatus.entries.forEach { status ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (state.draft.maritalStatus == status) MakeOutColors.Pink.copy(alpha = 0.14f)
                        else MakeOutColors.ChipBackground,
                    )
                    .border(
                        1.dp,
                        if (state.draft.maritalStatus == status) MakeOutColors.Pink.copy(alpha = 0.8f) else MakeOutColors.Outline,
                        RoundedCornerShape(16.dp),
                    )
                    .clickableNoRipple(true, remember { MutableInteractionSource() }) { viewModel.setMarital(status) }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(status.emoji, style = MakeOutTypography.titleMedium)
                Text(status.label, style = MakeOutTypography.bodyLarge, color = MakeOutColors.TextPrimary)
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Text(
        "Only shown on your profile if you keep it visible. Prefer not to say is a complete answer.",
        style = MakeOutTypography.bodySmall,
        color = MakeOutColors.TextSecondary,
    )
}

@Composable
private fun ZodiacStep(state: OnboardingViewModel.UiState, viewModel: OnboardingViewModel) {
    if (state.draft.birthDate != null) {
        Text(
            "From your birthday we'd guess ${ZodiacSign.fromBirthDate(state.draft.birthDate).displayName}. Change it freely.",
            style = MakeOutTypography.bodySmall,
            color = MakeOutColors.TextSecondary,
        )
        Spacer(Modifier.height(14.dp))
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ZodiacSign.ordered.forEach { sign ->
            SelectableChip(
                label = "${sign.emoji} ${sign.displayName}",
                selected = state.draft.zodiac == sign,
                onClick = { viewModel.setZodiac(sign) },
                selectedColor = MakeOutColors.Orange,
            )
        }
    }
}

@Composable
internal fun InterestsStep(state: OnboardingViewModel.UiState, viewModel: OnboardingViewModel) {
    MakeOutTextField(
        value = state.interestSearch,
        onValueChange = viewModel::onInterestSearchChange,
        placeholder = { Text("Search interests", style = MakeOutTypography.bodyMedium, color = MakeOutColors.TextTertiary) },
        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = MakeOutColors.TextTertiary) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        textStyle = MakeOutTypography.bodyMedium,
        colors = makeOutTextFieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )

    Spacer(Modifier.height(12.dp))
    InterestSelectionSummary(selectedCount = state.draft.selectedInterestIds.size)

    // Fixed-height rail: showing the current selection must never reflow the
    // grid under the user's finger while they are tapping chips.
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().height(48.dp)) {
        if (state.selectedInterests.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state.selectedInterests.forEach { interest ->
                    SelectableChip(
                        label = "${interest.emoji} ${interest.name}",
                        selected = true,
                        onClick = { viewModel.onInterestToggled(interest.id) },
                        modifier = Modifier.testTag("interest-selected-${interest.id}"),
                        selectedColor = MakeOutColors.Cyan,
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    when {
        state.loadingInterests -> InterestLoadingSkeleton()
        state.interestLoadError != null -> InterestLoadFailure(
            message = state.interestLoadError,
            onRetry = viewModel::retryInterests,
        )
        state.categories.isEmpty() -> InterestLoadFailure(
            message = "No interests are available yet.",
            onRetry = viewModel::retryInterests,
        )
        else -> {
            val query = state.interestSearch.trim().lowercase()
            state.categories.forEach { category ->
                val visible = if (query.isBlank()) {
                    category.interests
                } else {
                    category.interests.filter { it.name.lowercase().contains(query) }
                }
                if (visible.isEmpty()) return@forEach
                val expanded = category.slug in state.expandedCategories || query.isNotBlank()
                CategoryBlock(
                    category = category.copy(interests = visible),
                    expanded = expanded,
                    selectedIds = state.draft.selectedInterestIds,
                    onToggleCategory = { viewModel.toggleCategory(category.slug) },
                    onToggleInterest = viewModel::onInterestToggled,
                )
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    Text(
        "Your picks are saved when you finish, not while you browse.",
        style = MakeOutTypography.labelSmall,
        color = MakeOutColors.TextTertiary,
    )
}

@Composable
private fun InterestSelectionSummary(selectedCount: Int) {
    val minimum = Validation.MIN_INTERESTS
    val remaining = (minimum - selectedCount).coerceAtLeast(0)
    Column {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "$selectedCount of $minimum interests selected",
                style = MakeOutTypography.labelMedium,
                color = if (selectedCount >= minimum) MakeOutColors.Cyan else MakeOutColors.Pink,
            )
            Text(
                "up to ${Validation.MAX_INTERESTS}",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.TextTertiary,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (remaining == 0) {
                "You're ready to continue."
            } else {
                "Pick $remaining more to continue."
            },
            style = MakeOutTypography.bodySmall,
            color = if (remaining == 0) MakeOutColors.TextSecondary else MakeOutColors.Danger,
        )
    }
}

@Composable
private fun InterestLoadingSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(4) {
                    Box(
                        Modifier
                            .size(width = 84.dp, height = 36.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MakeOutColors.Card),
                    )
                }
            }
        }
    }
}

@Composable
private fun InterestLoadFailure(message: String, onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MakeOutColors.ChipBackground)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Couldn't load interests", style = MakeOutTypography.titleSmall, color = MakeOutColors.TextPrimary)
        Text(message, style = MakeOutTypography.bodySmall, color = MakeOutColors.TextSecondary)
        GlassButton(text = "Try again", onClick = onRetry)
    }
}

@Composable
private fun CategoryBlock(
    category: InterestCategory,
    expanded: Boolean,
    selectedIds: Set<String>,
    onToggleCategory: () -> Unit,
    onToggleInterest: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickableNoRipple(true, remember { MutableInteractionSource() }, onToggleCategory)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(category.emoji, style = MakeOutTypography.titleMedium)
            Text(category.name, style = MakeOutTypography.titleSmall, color = MakeOutColors.TextPrimary, modifier = Modifier.weight(1f))
            Text(
                "${category.interests.count { it.id in selectedIds }}/${category.interests.size}",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.TextTertiary,
            )
        }
        AnimatedVisibility(visible = expanded) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                category.interests.forEach { interest ->
                    SelectableChip(
                        label = "${interest.emoji} ${interest.name}",
                        selected = interest.id in selectedIds,
                        onClick = { onToggleInterest(interest.id) },
                        modifier = Modifier.testTag("interest-grid-${interest.id}"),
                        selectedColor = MakeOutColors.Cyan,
                    )
                }
            }
        }
    }
}

@Composable
private fun BioStep(state: OnboardingViewModel.UiState, viewModel: OnboardingViewModel) {
    PromptEditor(
        catalog = state.promptCatalog,
        drafts = state.promptDrafts,
        onDraftsChange = viewModel::setPromptDrafts,
        loading = state.loadingPrompts,
    )

    Spacer(Modifier.height(26.dp))
    Text(
        "Prefer a free-form intro? Write one instead — either works.",
        style = MakeOutTypography.labelMedium,
        color = MakeOutColors.TextSecondary,
    )
    Spacer(Modifier.height(8.dp))
    MakeOutTextField(
        value = state.draft.bio,
        onValueChange = viewModel::onBioChange,
        placeholder = {
            Text(
                "What makes you interesting? What do you enjoy on weekends?",
                style = MakeOutTypography.bodyMedium,
                color = MakeOutColors.TextTertiary,
            )
        },
        minLines = 5,
        maxLines = 8,
        shape = RoundedCornerShape(18.dp),
        textStyle = MakeOutTypography.bodyLarge,
        colors = makeOutTextFieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            if (Validation.containsContactDetails(state.draft.bio)) "Don't share phone numbers or emails publicly." else "",
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.Danger,
        )
        Text(
            "${state.draft.bio.length}/${Validation.BIO_MAX}",
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.TextTertiary,
        )
    }
    Spacer(Modifier.height(18.dp))
    Text("Need a nudge?", style = MakeOutTypography.labelMedium, color = MakeOutColors.TextSecondary)
    Spacer(Modifier.height(8.dp))
    listOf(
        "What makes you interesting?",
        "What do you enjoy doing on weekends?",
        "What kind of people do you enjoy spending time with?",
    ).forEach { prompt ->
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MakeOutColors.ChipBackground)
                .clickableNoRipple(true, remember { MutableInteractionSource() }) {
                    viewModel.onBioChange("$prompt ${state.draft.bio}".trim().take(Validation.BIO_MAX))
                }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("✨", style = MakeOutTypography.bodySmall)
            Text(prompt, style = MakeOutTypography.bodySmall, color = MakeOutColors.TextSecondary)
        }
    }
}

@Composable
private fun PhotosStep(state: OnboardingViewModel.UiState, viewModel: OnboardingViewModel) {
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(Validation.MAX_PHOTOS),
    ) { uris -> viewModel.addPhotos(uris.map { it.toString() }) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        state.pickedPhotos.forEachIndexed { index, photo ->
            Column {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 5f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MakeOutColors.Card),
                ) {
                    AsyncImage(
                        model = photo.uri,
                        contentDescription = "Selected photo ${index + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (index == 0) {
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MakeOutColors.Pink)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text("COVER", style = MakeOutTypography.labelSmall, color = MakeOutColors.White)
                        }
                    }
                    GlassIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Remove photo",
                        onClick = { viewModel.removePhoto(photo.localId) },
                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                        size = 34,
                    )
                }
                Spacer(Modifier.height(8.dp))
                MakeOutTextField(
                    value = photo.caption,
                    onValueChange = { viewModel.setCaption(photo.localId, it) },
                    placeholder = {
                        Text("Add a one-line caption", style = MakeOutTypography.bodySmall, color = MakeOutColors.TextTertiary)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MakeOutTypography.bodySmall,
                    colors = makeOutTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (state.pickedPhotos.size < Validation.MAX_PHOTOS) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MakeOutColors.Card)
                    .border(1.dp, MakeOutColors.Outline, RoundedCornerShape(20.dp))
                    .clickableNoRipple(true, remember { MutableInteractionSource() }) {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(MakeOutColors.Pink.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = MakeOutColors.Pink)
                    }
                    Column {
                        Text("Add photo", style = MakeOutTypography.titleSmall, color = MakeOutColors.TextPrimary)
                        Text(
                            "${state.pickedPhotos.size}/4 · pick from your gallery",
                            style = MakeOutTypography.labelSmall,
                            color = MakeOutColors.TextTertiary,
                        )
                    }
                }
            }
        }

        Text(
            "We crop, rotate and compress every photo on-device before upload, strip GPS metadata, and store three sizes. " +
                "Photos are reviewed before they appear in discovery.",
            style = MakeOutTypography.labelSmall,
            color = MakeOutColors.TextTertiary,
        )
    }
}

// ---------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------
@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MakeOutTypography.labelSmall,
        color = MakeOutColors.TextTertiary,
        modifier = Modifier.padding(bottom = 10.dp),
    )
}

@Composable
private fun DarkInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    label: String,
    error: String? = null,
    helper: String? = null,
) {
    Column {
        Text(label, style = MakeOutTypography.labelMedium, color = MakeOutColors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        MakeOutTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder, style = MakeOutTypography.bodyLarge, color = MakeOutColors.TextTertiary) },
            singleLine = true,
            isError = error != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            shape = RoundedCornerShape(18.dp),
            textStyle = MakeOutTypography.headlineMedium,
            colors = makeOutTextFieldColors(error = error != null),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            error ?: helper.orEmpty(),
            style = MakeOutTypography.labelSmall,
            color = if (error != null) MakeOutColors.Danger else MakeOutColors.TextTertiary,
        )
    }
}

@Composable
private fun BirthDatePicker(
    initial: LocalDate?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    val today = LocalDate.now()
    val maxDate = today.minusYears(18)
    val maxMillis = maxDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val minMillis = today.minusYears(99).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        yearRange = (today.year - 99)..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis in minMillis..maxMillis

            override fun isSelectableYear(year: Int): Boolean =
                year in (today.year - 99)..(today.year - 18)
        },
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                pickerState.selectedDateMillis?.let { millis ->
                    onConfirm(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                }
            }) { Text("Confirm", color = MakeOutColors.Pink) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = MakeOutColors.TextSecondary) } },
        colors = androidx.compose.material3.DatePickerDefaults.colors(
            containerColor = MakeOutColors.Surface,
            titleContentColor = MakeOutColors.TextPrimary,
            headlineContentColor = MakeOutColors.TextPrimary,
            weekdayContentColor = MakeOutColors.TextSecondary,
            dayContentColor = MakeOutColors.TextPrimary,
            selectedDayContainerColor = MakeOutColors.Pink,
            todayContentColor = MakeOutColors.Cyan,
        ),
    ) {
        DatePicker(state = pickerState)
    }
}
