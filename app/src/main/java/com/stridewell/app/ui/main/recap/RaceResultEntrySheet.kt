package com.stridewell.app.ui.main.recap

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stridewell.app.model.DidNotRaceReason
import com.stridewell.app.model.RaceResultRequest
import com.stridewell.app.model.Run
import com.stridewell.app.ui.components.PrimaryButton
import com.stridewell.app.ui.main.recap.GoalRecapViewModel.Candidates
import com.stridewell.app.ui.main.recap.GoalRecapViewModel.EntryMode
import com.stridewell.app.ui.theme.CornerRadius
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme
import com.stridewell.app.util.DateUtils
import com.stridewell.app.util.FormatUtils
import com.stridewell.app.util.UnitSystem

/** Bottom sheet content for adding a pending race result. */
@Composable
fun RaceResultEntrySheet(
    mode: EntryMode,
    candidates: Candidates,
    unitSystem: UnitSystem,
    submitting: Boolean,
    error: String?,
    onSubmit: (RaceResultRequest) -> Unit,
    onRetryCandidates: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = Spacing.md, end = Spacing.md, bottom = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        when (mode) {
            EntryMode.LinkRun -> LinkRunEntry(candidates, unitSystem, submitting, error, onSubmit, onRetryCandidates)
            EntryMode.FinishTime -> FinishTimeEntry(submitting, error, onSubmit)
            EntryMode.DidNotRace -> DidNotRaceEntry(submitting, error, onSubmit)
        }
    }
}

// MARK: - Link a run

@Composable
private fun LinkRunEntry(
    candidates: Candidates,
    unitSystem: UnitSystem,
    submitting: Boolean,
    error: String?,
    onSubmit: (RaceResultRequest) -> Unit,
    onRetry: () -> Unit
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }

    SheetTitle("Link a run")
    SheetSubtitle("Pick your race from recent activities.")

    when (candidates) {
        Candidates.Loading -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.xl),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator() }
        is Candidates.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            SheetSubtitle(candidates.message)
            TextButton(onClick = onRetry) { Text("Retry") }
        }
        is Candidates.Loaded -> {
            val runs = candidates.runs
            if (runs.isEmpty) {
                SheetSubtitle("No runs found. Enter your finish time instead.")
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm)
                ) {
                    if (runs.aroundRaceDay.isNotEmpty()) {
                        item(key = "near-header") { SheetSectionLabel("Around race day") }
                        items(runs.aroundRaceDay, key = { "near-${it.id}" }) { run ->
                            CandidateRow(run, unitSystem, selected = run.id == selectedId) { selectedId = run.id }
                        }
                    }
                    if (runs.other.isNotEmpty()) {
                        item(key = "other-header") { SheetSectionLabel("Recent runs") }
                        items(runs.other, key = { "other-${it.id}" }) { run ->
                            CandidateRow(run, unitSystem, selected = run.id == selectedId) { selectedId = run.id }
                        }
                    }
                }
            }
        }
    }

    SheetFooter(error)
    PrimaryButton(
        text = "Use this run",
        onClick = { selectedId?.let { onSubmit(RaceResultRequest.linkedRun(it)) } },
        enabled = selectedId != null,
        isLoading = submitting
    )
}

@Composable
private fun CandidateRow(run: Run, unitSystem: UnitSystem, selected: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(CornerRadius.md)
    val start = DateUtils.parseISO8601(run.start_time)
    val day = start?.let { DateUtils.workoutCardDateFormatter.format(it) } ?: run.start_time.take(10)
    val time = DateUtils.activityTime(run.start_time)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(
                BorderStroke(if (selected) 2.dp else 1.dp, if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                shape
            )
            .background(if (selected) accent.copy(alpha = 0.06f) else MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = run.title?.takeIf { it.isNotBlank() } ?: "Run",
            style = sheetStyle(FontWeight.SemiBold, 16.sp, 20.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = listOf(day, time).filter { it.isNotBlank() }.joinToString(" \u00b7 "),
            style = sheetStyle(FontWeight.Normal, 14.sp, 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "${FormatUtils.distance(run.distance_m, unitSystem)} \u00b7 ${FormatUtils.formatRaceTime(run.duration_s)}",
            style = sheetStyle(FontWeight.Normal, 14.sp, 18.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

// MARK: - Finish time

@Composable
private fun FinishTimeEntry(
    submitting: Boolean,
    error: String?,
    onSubmit: (RaceResultRequest) -> Unit
) {
    var hours by rememberSaveable { mutableStateOf("") }
    var minutes by rememberSaveable { mutableStateOf("") }
    var seconds by rememberSaveable { mutableStateOf("") }
    val total = finishTimeSeconds(hours, minutes, seconds)
    val anyEntered = listOf(hours, minutes, seconds).any { it.isNotBlank() }

    SheetTitle("Enter my finish time")
    SheetSubtitle("Your official or watch time.")
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        TimeField(hours, { hours = it.digitsOnly(2) }, "Hours", Modifier.weight(1f))
        TimeField(minutes, { minutes = it.digitsOnly(2) }, "Minutes", Modifier.weight(1f))
        TimeField(seconds, { seconds = it.digitsOnly(2) }, "Seconds", Modifier.weight(1f), ImeAction.Done)
    }
    if (anyEntered && total == null) {
        Text(
            text = "Enter a time between 1:00 and 48:00:00, with minutes and seconds under 60.",
            style = sheetStyle(FontWeight.Normal, 13.sp, 17.sp),
            color = MaterialTheme.colorScheme.error
        )
    }

    SheetFooter(error)
    PrimaryButton(
        text = "Save result",
        onClick = { total?.let { onSubmit(RaceResultRequest.finishTime(it)) } },
        enabled = total != null,
        isLoading = submitting
    )
}

@Composable
private fun TimeField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Next
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction)
    )
}

private fun String.digitsOnly(maxLength: Int): String = filter(Char::isDigit).take(maxLength)

// MARK: - Didn't race

private data class DidNotRaceOption(val reason: DidNotRaceReason, val title: String, val subtitle: String)

private val didNotRaceOptions = listOf(
    DidNotRaceOption(DidNotRaceReason.postponed, "Postponed", "The race moved to a later date."),
    DidNotRaceOption(DidNotRaceReason.skipped, "Skipped", "I decided not to run it."),
    DidNotRaceOption(DidNotRaceReason.dnf, "Didn't finish", "I started but stopped before the finish.")
)

@Composable
private fun DidNotRaceEntry(
    submitting: Boolean,
    error: String?,
    onSubmit: (RaceResultRequest) -> Unit
) {
    var selected by rememberSaveable { mutableStateOf<DidNotRaceReason?>(null) }

    SheetTitle("I didn't race")
    SheetSubtitle("Your training block still counts. Tell your coach what happened.")
    Column {
        didNotRaceOptions.forEach { option ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CornerRadius.sm))
                    .clickable { selected = option.reason }
                    .padding(vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = selected == option.reason, onClick = { selected = option.reason })
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = option.title,
                        style = sheetStyle(FontWeight.SemiBold, 16.sp, 20.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = option.subtitle,
                        style = sheetStyle(FontWeight.Normal, 14.sp, 18.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    SheetFooter(error)
    PrimaryButton(
        text = "Save",
        onClick = { selected?.let { onSubmit(RaceResultRequest.didNotRace(it)) } },
        enabled = selected != null,
        isLoading = submitting
    )
}

// MARK: - Shared

@Composable
private fun SheetTitle(text: String) {
    Text(
        text = text,
        style = sheetStyle(FontWeight.Bold, 22.sp, 28.sp),
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun SheetSubtitle(text: String) {
    Text(
        text = text,
        style = sheetStyle(FontWeight.Normal, 15.sp, 20.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SheetSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        modifier = Modifier.padding(top = Spacing.xs),
        style = sheetStyle(FontWeight.SemiBold, 12.sp, 16.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** The result cannot be changed once saved, so say so next to the button. */
@Composable
private fun SheetFooter(error: String?) {
    error?.let {
        Text(
            text = it,
            style = sheetStyle(FontWeight.SemiBold, 14.sp, 18.sp),
            color = MaterialTheme.colorScheme.error
        )
    }
    Text(
        text = "Once saved, your coach finishes your recap. The result can't be changed later.",
        style = sheetStyle(FontWeight.Normal, 13.sp, 17.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun sheetStyle(weight: FontWeight, size: TextUnit, lineHeight: TextUnit) = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight
)

// MARK: - Previews

@Composable
private fun SheetPreviewFrame(content: @Composable () -> Unit) {
    StridewellTheme {
        Box(modifier = Modifier.background(MaterialTheme.colorScheme.surface).padding(top = Spacing.md)) {
            content()
        }
    }
}

@Preview(name = "Link a run, imperial")
@Composable
private fun LinkRunImperialPreview() {
    SheetPreviewFrame {
        RaceResultEntrySheet(
            mode = EntryMode.LinkRun,
            candidates = Candidates.Loaded(raceRunCandidates(RecapPreviewData.runs, "2026-03-07")),
            unitSystem = UnitSystem.IMPERIAL,
            submitting = false,
            error = null,
            onSubmit = {},
            onRetryCandidates = {}
        )
    }
}

@Preview(name = "Link a run, metric, error")
@Composable
private fun LinkRunMetricPreview() {
    SheetPreviewFrame {
        RaceResultEntrySheet(
            mode = EntryMode.LinkRun,
            candidates = Candidates.Loaded(raceRunCandidates(RecapPreviewData.runs, "2026-03-07")),
            unitSystem = UnitSystem.METRIC,
            submitting = false,
            error = "We couldn't find that run. Pick another one.",
            onSubmit = {},
            onRetryCandidates = {}
        )
    }
}

@Preview(name = "Finish time")
@Composable
private fun FinishTimePreview() {
    SheetPreviewFrame {
        RaceResultEntrySheet(
            mode = EntryMode.FinishTime,
            candidates = Candidates.Loading,
            unitSystem = UnitSystem.IMPERIAL,
            submitting = false,
            error = null,
            onSubmit = {},
            onRetryCandidates = {}
        )
    }
}

@Preview(name = "Didn't race, saving")
@Composable
private fun DidNotRacePreview() {
    SheetPreviewFrame {
        RaceResultEntrySheet(
            mode = EntryMode.DidNotRace,
            candidates = Candidates.Loading,
            unitSystem = UnitSystem.IMPERIAL,
            submitting = true,
            error = null,
            onSubmit = {},
            onRetryCandidates = {}
        )
    }
}
