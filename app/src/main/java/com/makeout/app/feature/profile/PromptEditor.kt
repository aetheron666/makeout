@file:OptIn(ExperimentalLayoutApi::class)

package com.makeout.app.feature.profile

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.makeout.app.core.designsystem.component.MakeOutTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.SelectableChip
import com.makeout.app.core.designsystem.component.StoryCard
import com.makeout.app.core.designsystem.component.clickableNoRipple
import com.makeout.app.core.designsystem.component.makeOutTextFieldColors
import com.makeout.app.domain.model.PromptCategory
import com.makeout.app.domain.model.PromptDraft
import com.makeout.app.domain.model.ProfilePrompt
import com.makeout.app.domain.usecase.PromptRules
import androidx.compose.foundation.text.KeyboardOptions

/**
 * Prompt browser + answer editor.
 *
 * Used by onboarding and by the dedicated Edit Profile screen, so the two
 * experiences cannot drift. The catalogue comes from the server (PromptCatalog
 * via ProfileRepository); this composable only renders and reports edits.
 */
@Composable
fun PromptEditor(
    catalog: List<ProfilePrompt>,
    drafts: List<PromptDraft>,
    onDraftsChange: (List<PromptDraft>) -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    maxPrompts: Int = PromptRules.MAX_PROMPTS,
) {
    val palette = LocalMakeOutPalette.current
    var browsing by remember { mutableStateOf(drafts.isEmpty()) }
    var category by remember { mutableStateOf(PromptCategory.DATING) }

    val chosenKeys = drafts.map { it.prompt.key }.toSet()
    val atLimit = drafts.size >= maxPrompts

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            "Choose a prompt that describes you.",
            style = MakeOutTypography.titleMedium,
            color = palette.textPrimary,
        )
        Text(
            "Pick a question you enjoy answering and let people discover something about you. " +
                "You can add up to $maxPrompts, and one is enough.",
            style = MakeOutTypography.bodySmall,
            color = palette.textSecondary,
        )

        drafts.forEachIndexed { index, draft ->
            PromptDraftEditor(
                draft = draft,
                index = index,
                lastIndex = drafts.lastIndex,
                onAnswerChange = { answer ->
                    onDraftsChange(
                        drafts.mapIndexed { i, item ->
                            if (i == index) item.copy(answer = answer.take(PromptRules.MAX_LENGTH + 40)) else item
                        },
                    )
                },
                onToggleVisible = {
                    onDraftsChange(
                        drafts.mapIndexed { i, item ->
                            if (i == index) item.copy(isVisible = !item.isVisible) else item
                        },
                    )
                },
                onMoveUp = {
                    if (index > 0) {
                        val next = drafts.toMutableList()
                        val item = next.removeAt(index)
                        next.add(index - 1, item)
                        onDraftsChange(next)
                    }
                },
                onMoveDown = {
                    if (index < drafts.lastIndex) {
                        val next = drafts.toMutableList()
                        val item = next.removeAt(index)
                        next.add(index + 1, item)
                        onDraftsChange(next)
                    }
                },
                onRemove = { onDraftsChange(drafts.filterIndexed { i, _ -> i != index }) },
            )
        }

        if (!atLimit) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.card)
                    .border(1.dp, palette.outline, RoundedCornerShape(16.dp))
                    .clickableNoRipple(true, remember { MutableInteractionSource() }) {
                        browsing = !browsing
                    }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Add, null, tint = MakeOutColors.Pink)
                Text(
                    if (browsing) "Hide prompt library" else "Add a prompt",
                    style = MakeOutTypography.titleSmall,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${drafts.size}/$maxPrompts",
                    style = MakeOutTypography.labelSmall,
                    color = palette.textTertiary,
                )
            }
        }

        AnimatedVisibility(visible = browsing && !atLimit) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Browse by category",
                    style = MakeOutTypography.labelMedium,
                    color = palette.textTertiary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PromptCategory.entries.forEach { item ->
                        SelectableChip(
                            label = "${item.emoji} ${item.label}",
                            selected = category == item,
                            onClick = { category = item },
                        )
                    }
                }

                if (loading) {
                    Text(
                        "Loading prompts…",
                        style = MakeOutTypography.bodySmall,
                        color = palette.textTertiary,
                    )
                }

                catalog
                    .filter { it.category == category }
                    .sortedBy { it.displayOrder }
                    .forEach { prompt ->
                        val alreadyChosen = prompt.key in chosenKeys
                        val enabled = !alreadyChosen && drafts.size < maxPrompts
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (alreadyChosen) palette.cardElevated else palette.card)
                                .border(1.dp, palette.outline, RoundedCornerShape(14.dp))
                                .clickableNoRipple(enabled, remember { MutableInteractionSource() }) {
                                    if (enabled) {
                                        onDraftsChange(drafts + PromptDraft(prompt = prompt, answer = ""))
                                        browsing = false
                                    }
                                }
                                .padding(13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                prompt.text,
                                style = MakeOutTypography.bodyMedium,
                                color = if (alreadyChosen) palette.textTertiary else palette.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (alreadyChosen) {
                                Text("Added", style = MakeOutTypography.labelSmall, color = palette.textTertiary)
                            }
                        }
                    }
            }
        }

        drafts.firstOrNull { it.isVisible }?.let { draft ->
            PromptPreview(draft)
        }
    }
}

@Composable
private fun PromptDraftEditor(
    draft: PromptDraft,
    index: Int,
    lastIndex: Int,
    onAnswerChange: (String) -> Unit,
    onToggleVisible: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    val error = remember(draft.answer) { PromptRules.validate(draft.answer) }
    val remaining = PromptRules.MAX_LENGTH - draft.answer.length

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.card)
            .border(1.dp, palette.outline, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                draft.prompt.text.uppercase(),
                style = MakeOutTypography.labelMedium,
                color = MakeOutColors.Pink,
                modifier = Modifier.weight(1f),
            )
            PromptIconAction(
                icon = Icons.Rounded.ArrowUpward,
                label = "Move prompt up",
                enabled = index > 0,
                onClick = onMoveUp,
            )
            PromptIconAction(
                icon = Icons.Rounded.ArrowDownward,
                label = "Move prompt down",
                enabled = index < lastIndex,
                onClick = onMoveDown,
            )
            PromptIconAction(
                icon = Icons.Rounded.Close,
                label = "Remove prompt",
                onClick = onRemove,
            )
        }
        MakeOutTextField(
            value = draft.answer,
            onValueChange = onAnswerChange,
            placeholder = {
                Text(
                    "Your answer…",
                    style = MakeOutTypography.bodyMedium,
                    color = palette.textTertiary,
                )
            },
            minLines = 3,
            maxLines = 6,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            shape = RoundedCornerShape(14.dp),
            textStyle = MakeOutTypography.bodyMedium,
            colors = makeOutTextFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                error ?: "Shown on your profile as you write it.",
                style = MakeOutTypography.labelSmall,
                color = if (error != null) MakeOutColors.Danger else palette.textTertiary,
                modifier = Modifier.weight(1f),
            )
            Text(
                "$remaining",
                style = MakeOutTypography.labelSmall,
                color = if (remaining < 0) MakeOutColors.Danger else palette.textTertiary,
            )
        }

        Row(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickableNoRipple(true, remember { MutableInteractionSource() }, onToggleVisible)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                if (draft.isVisible) "Visible on your profile" else "Hidden from your profile",
                style = MakeOutTypography.labelSmall,
                color = if (draft.isVisible) MakeOutColors.Cyan else palette.textTertiary,
            )
            Text(
                if (draft.isVisible) "· Hide" else "· Show",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.Pink,
            )
        }
    }
}

@Composable
private fun PromptIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalMakeOutPalette.current
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickableNoRipple(enabled, remember { MutableInteractionSource() }, onClick)
            .padding(6.dp),
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (enabled) palette.iconSecondary else palette.textTertiary.copy(alpha = 0.4f),
            modifier = Modifier.height(16.dp),
        )
    }
}

/** Exactly how the answer will read on the profile card. */
@Composable
fun PromptPreview(draft: PromptDraft, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Text(
            "Preview",
            style = MakeOutTypography.labelSmall,
            color = LocalMakeOutPalette.current.textTertiary,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        StoryCard(title = draft.prompt.text, emoji = "✎") {
            Text(
                text = "\u201C${draft.answer.trim().ifBlank { "Your answer appears here" }}\u201D",
                style = MakeOutTypography.bodyMedium,
                color = LocalMakeOutPalette.current.textSecondary,
            )
        }
        Spacer(Modifier.height(2.dp))
    }
}
