package com.stridewell.app.ui.main.nextplan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stridewell.app.model.NextChoice
import com.stridewell.app.ui.components.PrimaryButton
import com.stridewell.app.ui.theme.CornerRadius
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme

/**
 * "What's next?": the three options with the coach's pick badged, then Continue. While a plan
 * the athlete asked for is building or ready, a card leads back to it instead.
 */
@Composable
fun WhatsNextSection(
    state: WhatsNextState,
    onSelect: (NextChoice) -> Unit,
    onContinue: () -> Unit,
    onOpenBuild: () -> Unit,
    onChooseAgain: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(
            text = "What's next?",
            style = nextStyle(FontWeight.Bold, 22.sp, 28.sp),
            color = MaterialTheme.colorScheme.onSurface
        )

        when (state.activeBuild) {
            ActiveBuild.Building -> ActiveBuildCard(
                title = "Your next plan is being built",
                message = "We'll let you know when it's ready.",
                actionLabel = "View progress",
                onAction = onOpenBuild
            )
            ActiveBuild.Ready -> ActiveBuildCard(
                title = "Your next plan is ready",
                message = "Take a look and start it when you're ready.",
                actionLabel = "Review plan",
                onAction = onOpenBuild,
                secondaryLabel = "Choose something else".takeUnless { state.choosingAgain },
                onSecondary = onChooseAgain
            )
            null -> Unit
        }

        if (state.showsOptions) {
            Text(
                text = whatsNextSubtitle(state),
                style = nextStyle(FontWeight.Normal, 17.sp, 23.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(
                modifier = Modifier
                    .padding(top = Spacing.xs)
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm + Spacing.xs)
            ) {
                nextOptions.forEach { option ->
                    NextOptionCard(
                        title = option.title,
                        subtitle = option.subtitle,
                        selected = state.selection == option.choice,
                        isCoachPick = state.suggestion == option.choice,
                        enabled = !state.submitting,
                        onClick = { onSelect(option.choice) }
                    )
                }
            }

            state.error?.let {
                Text(
                    text = it,
                    style = nextStyle(FontWeight.Normal, 14.sp, 18.sp),
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (state.showsMaintainConfirmation) {
                Text(
                    text = MAINTAIN_CONFIRMATION,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.sm)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                            RoundedCornerShape(CornerRadius.md)
                        )
                        .padding(Spacing.md),
                    style = nextStyle(FontWeight.Normal, 16.sp, 22.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
            } else {
                PrimaryButton(
                    text = "Continue",
                    onClick = onContinue,
                    modifier = Modifier.padding(top = Spacing.sm),
                    enabled = state.canContinue,
                    isLoading = state.submitting
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NextOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    isCoachPick: Boolean = false
) {
    val shape = RoundedCornerShape(CornerRadius.md)
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(border, shape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = Spacing.sm, vertical = Spacing.md),
        verticalAlignment = Alignment.Top
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled,
            colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.padding(horizontal = Spacing.sm)
        )
        Column(modifier = Modifier.weight(1f).padding(end = Spacing.sm), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    text = title,
                    style = nextStyle(FontWeight.SemiBold, 17.sp, 22.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (isCoachPick) {
                    Text(
                        text = "Coach's pick",
                        modifier = Modifier.align(Alignment.CenterVertically),
                        style = nextStyle(FontWeight.SemiBold, 14.sp, 19.sp),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Text(
                text = subtitle,
                style = nextStyle(FontWeight.Normal, 14.sp, 19.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ActiveBuildCard(
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: () -> Unit = {}
) {
    val shape = RoundedCornerShape(CornerRadius.md)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary), shape)
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        Text(
            text = title,
            style = nextStyle(FontWeight.SemiBold, 17.sp, 22.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = message,
            style = nextStyle(FontWeight.Normal, 14.sp, 19.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PrimaryButton(text = actionLabel, onClick = onAction, modifier = Modifier.padding(top = Spacing.sm))
        if (secondaryLabel != null) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton(onClick = onSecondary) { Text(secondaryLabel) }
            }
        }
    }
}

private fun nextStyle(weight: FontWeight, size: TextUnit, lineHeight: TextUnit) = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight
)

// MARK: - Previews

@Composable
private fun SectionPreviewFrame(state: WhatsNextState, darkTheme: Boolean = false) {
    StridewellTheme(darkTheme = darkTheme) {
        Box(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(Spacing.md + Spacing.xs)
        ) {
            WhatsNextSection(state = state, onSelect = {}, onContinue = {}, onOpenBuild = {}, onChooseAgain = {})
        }
    }
}

@Preview(name = "Coach's pick")
@Composable
private fun WhatsNextCoachPickPreview() {
    SectionPreviewFrame(
        WhatsNextState(
            suggestion = NextChoice.race,
            suggestionReason = "Your coach suggests a new race while this fitness is fresh."
        )
    )
}

@Preview(name = "Coach's pick, dark")
@Composable
private fun WhatsNextCoachPickDarkPreview() {
    SectionPreviewFrame(WhatsNextState(suggestion = NextChoice.fitness), darkTheme = true)
}

@Preview(name = "Coach's pick, large font", widthDp = 360, fontScale = 1.6f)
@Composable
private fun WhatsNextCoachPickLargeFontPreview() {
    SectionPreviewFrame(WhatsNextState(suggestion = NextChoice.fitness))
}

@Preview(name = "Result pending")
@Composable
private fun WhatsNextPendingPreview() {
    SectionPreviewFrame(WhatsNextState(resultPending = true))
}

@Preview(name = "Maintain recorded")
@Composable
private fun WhatsNextMaintainPreview() {
    SectionPreviewFrame(
        WhatsNextState(suggestion = NextChoice.maintain, selected = NextChoice.maintain, maintainRecorded = true)
    )
}

@Preview(name = "Building")
@Composable
private fun WhatsNextBuildingPreview() {
    SectionPreviewFrame(WhatsNextState(activeBuild = ActiveBuild.Building))
}

@Preview(name = "Ready, dark")
@Composable
private fun WhatsNextReadyPreview() {
    SectionPreviewFrame(WhatsNextState(suggestion = NextChoice.fitness, activeBuild = ActiveBuild.Ready), darkTheme = true)
}
