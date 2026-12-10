@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.makeout.app.feature.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutRadius
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.core.designsystem.component.NeonButton
import com.makeout.app.core.designsystem.component.SelectableChip
import com.makeout.app.domain.model.DiscoveryFilters
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.GenderIdentity

@Composable
fun DiscoveryFiltersSheet(
    initial: DiscoveryFilters,
    onDismiss: () -> Unit,
    onApply: (DiscoveryFilters) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var intent by remember { mutableStateOf(initial.intent) }
    var minAge by remember { mutableFloatStateOf(initial.minAge.toFloat()) }
    var maxAge by remember { mutableFloatStateOf(initial.maxAge.toFloat()) }
    var distance by remember { mutableFloatStateOf(initial.maxDistanceKm.toFloat()) }
    var genders by remember { mutableStateOf(initial.gender) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MakeOutColors.Surface,
        scrimColor = Color(0xCC000000),
        dragHandle = {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .height(4.dp)
                        .fillMaxWidth(0.12f)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MakeOutColors.OutlineStrong),
                )
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Discovery filters", style = MakeOutTypography.headlineMedium, color = MakeOutColors.TextPrimary)
            Text(
                "Only people who match these preferences will appear in your deck.",
                style = MakeOutTypography.bodySmall,
                color = MakeOutColors.TextSecondary,
            )

            Label("Looking for")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DiscoveryIntent.entries.forEach { option ->
                    SelectableChip(
                        label = "${option.emoji} ${option.label}",
                        selected = intent == option,
                        onClick = { intent = option },
                    )
                }
            }

            Label("Show me")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GenderIdentity.entries.take(4).forEach { gender ->
                    SelectableChip(
                        label = gender.label,
                        selected = gender in genders,
                        selectedColor = MakeOutColors.Cyan,
                        onClick = {
                            genders = if (gender in genders) genders - gender else genders + gender
                        },
                    )
                }
            }
            Text(
                if (genders.isEmpty()) "Everyone" else "${genders.size} selected",
                style = MakeOutTypography.labelSmall,
                color = MakeOutColors.TextTertiary,
            )

            Label("Age · ${minAge.toInt()}–${maxAge.toInt()}")
            RangeSlider(
                value = minAge..maxAge,
                onValueChange = { range ->
                    minAge = range.start
                    maxAge = range.endInclusive
                },
                valueRange = 18f..80f,
                steps = 61,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = MakeOutColors.Pink,
                    activeTrackColor = MakeOutColors.Pink,
                    inactiveTrackColor = MakeOutColors.Outline,
                ),
            )

            Label("Distance · ${distance.toInt()} km")
            Slider(
                value = distance,
                onValueChange = { distance = it },
                valueRange = 1f..100f,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = MakeOutColors.Cyan,
                    activeTrackColor = MakeOutColors.Cyan,
                    inactiveTrackColor = MakeOutColors.Outline,
                ),
            )

            Spacer(Modifier.height(4.dp))
            NeonButton(
                text = "Apply filters",
                onClick = {
                    onApply(
                        DiscoveryFilters(
                            intent = intent,
                            minAge = minAge.toInt(),
                            maxAge = maxAge.toInt(),
                            maxDistanceKm = distance.toInt(),
                            gender = genders,
                        ),
                    )
                },
                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(MakeOutColors.Pink, MakeOutColors.Orange),
                ),
                contentColor = MakeOutColors.White,
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(),
        style = MakeOutTypography.labelSmall,
        color = MakeOutColors.TextTertiary,
        modifier = Modifier.padding(top = 4.dp),
    )
}
