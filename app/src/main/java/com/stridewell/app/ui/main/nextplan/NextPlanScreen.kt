package com.stridewell.app.ui.main.nextplan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.stridewell.R
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.NextPlanRequest
import com.stridewell.app.ui.components.PrimaryButton
import com.stridewell.app.ui.main.nextplan.NextPlanViewModel.Event
import com.stridewell.app.ui.main.nextplan.NextPlanViewModel.Stage
import com.stridewell.app.ui.onboarding.PlanBuildingContent
import com.stridewell.app.ui.onboarding.PlanRevealContent
import com.stridewell.app.ui.onboarding.PlanRevealError
import com.stridewell.app.ui.onboarding.PlanRevealLoading
import com.stridewell.app.ui.onboarding.guided.GuidedBackdrop
import com.stridewell.app.ui.onboarding.guided.RaceDateRow
import com.stridewell.app.ui.onboarding.guided.RaceDistanceSelector
import com.stridewell.app.ui.onboarding.guided.standardRaceDistances
import com.stridewell.app.ui.onboarding.previewPlan
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme
import com.stridewell.app.util.FormatUtils
import com.stridewell.app.util.UnitSystem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The "What's next" flow after a completed goal. */
@Composable
fun NextPlanScreen(
    onClose: () -> Unit,
    onExitToHome: () -> Unit,
    viewModel: NextPlanViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                Event.Close -> onClose()
                Event.ExitToHome -> onExitToHome()
            }
        }
    }
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.pollWhileBuilding() }
    }
    BackHandler(onBack = viewModel::back)

    NextPlanContent(
        stage = uiState.stage,
        unitSystem = uiState.unitSystem,
        onBack = viewModel::back,
        onSelect = viewModel::select,
        onContinue = viewModel::continueWithSelection,
        onUpdateRace = viewModel::updateRace,
        onSubmitRace = viewModel::submitRace,
        onRetry = viewModel::retry,
        onConfirm = viewModel::confirm,
        onChooseAgain = viewModel::chooseSomethingElse,
        onExitToHome = viewModel::exitToHome
    )
}

/** Every stage of the flow. Stateless, so previews can render each one. */
@Composable
fun NextPlanContent(
    stage: Stage,
    unitSystem: UnitSystem,
    onBack: () -> Unit,
    onSelect: (NextChoice) -> Unit,
    onContinue: () -> Unit,
    onUpdateRace: ((RaceGoalForm) -> RaceGoalForm) -> Unit,
    onSubmitRace: () -> Unit,
    onRetry: () -> Unit,
    onConfirm: () -> Unit,
    onChooseAgain: () -> Unit,
    onExitToHome: () -> Unit,
    today: LocalDate = LocalDate.now()
) {
    when (stage) {
        Stage.Loading, Stage.RevealLoading -> PlanRevealLoading()
        is Stage.Choose -> FlowPage(onBack = onBack) {
            WhatsNextSection(
                state = stage.options,
                onSelect = onSelect,
                onContinue = onContinue,
                onOpenBuild = {},
                onChooseAgain = {}
            )
        }
        is Stage.Race -> RaceGoalPage(
            stage = stage,
            unitSystem = unitSystem,
            today = today,
            onBack = onBack,
            onUpdate = onUpdateRace,
            onSubmit = onSubmitRace
        )
        is Stage.Building -> PlanBuildingContent(
            errorMessage = stage.error,
            onRetry = onRetry,
            title = "Building your next plan",
            message = "Your coach is building on everything from your last block. You can leave this screen, and we'll let you know when it's ready.",
            topActionLabel = "Close",
            onTopAction = onBack
        )
        is Stage.Failed -> PlanBuildingContent(
            errorMessage = stage.message,
            onRetry = onRetry,
            title = "Your next plan wasn't built",
            message = "Nothing has changed in your current plan.",
            topActionLabel = "Close",
            onTopAction = onBack
        )
        is Stage.RevealError -> PlanRevealError(message = stage.message, onRetry = onRetry)
        is Stage.Reveal -> PlanRevealContent(
            plan = stage.plan,
            unitSystem = unitSystem,
            confirmError = stage.confirmError,
            isConfirming = stage.confirming,
            onConfirm = onConfirm,
            title = "Your next plan",
            confirmLabel = "Start this plan",
            onClose = onBack,
            onChooseAgain = onChooseAgain
        )
        is Stage.Unavailable -> FlowPage(onBack = onBack) {
            Spacer(modifier = Modifier.height(Spacing.xl))
            FlowBodyText(stage.message, textAlign = TextAlign.Center)
            PrimaryButton(text = "Back to Home", onClick = onExitToHome)
        }
    }
}

@Composable
private fun FlowPage(onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.md + Spacing.xs)
            .padding(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        IconButton(onClick = onBack, modifier = Modifier.padding(top = Spacing.xs)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
        content()
    }
}

// MARK: - Race goal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RaceGoalPage(
    stage: Stage.Race,
    unitSystem: UnitSystem,
    today: LocalDate,
    onBack: () -> Unit,
    onUpdate: ((RaceGoalForm) -> RaceGoalForm) -> Unit,
    onSubmit: () -> Unit
) {
    val form = stage.form
    val selectable = remember(today) { raceDates(today) }
    val goalTime = goalTime(form.hours, form.minutes, form.seconds)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val sheetMaxHeight = maxHeight * RACE_SHEET_FRACTION
        // With the keyboard up the sheet grows, but never over the back button.
        val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val sheetLimit = maxHeight - statusBarHeight - RACE_BACK_CLEARANCE
        GuidedBackdrop(title = "Your Next Race", imageRes = R.drawable.onboarding_goal, titleTopInset = 40.dp)
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(Spacing.xs)
        ) {
            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = sheetLimit)
                .clip(RoundedCornerShape(topStart = RACE_SHEET_CORNER, topEnd = RACE_SHEET_CORNER))
                .background(MaterialTheme.colorScheme.surface)
                .navigationBarsPadding()
                .imePadding()
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = sheetMaxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.md, vertical = Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                FlowBodyText(
                    "Tell your coach about the race. Your next plan builds toward it from the fitness you just earned."
                )

                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    RaceDistanceSelector(
                        options = standardRaceDistances,
                        distanceM = form.distanceM,
                        onDistanceChange = { meters -> onUpdate { it.copy(distanceM = meters) } }
                    )
                    // A postponed race at a distance the segments don't offer; five segments don't fit.
                    form.customDistanceM?.let { meters ->
                        FilterChip(
                            selected = form.distanceM == meters,
                            onClick = { onUpdate { it.copy(distanceM = meters) } },
                            label = { Text("Same as before: ${FormatUtils.distance(meters, unitSystem)}") }
                        )
                    }

                    RaceDateRow(
                        label = "Race date",
                        dateText = form.date?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                            ?: "Pick a date",
                        selectedDateMillis = form.date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
                        selectableDates = selectable,
                        onDateChange = { millis ->
                            val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            onUpdate { it.copy(date = picked) }
                        }
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    FieldLabel("Target time (optional)")
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        TimeField(form.hours, { v -> onUpdate { it.copy(hours = v.digitsOnly(2)) } }, "Hours", Modifier.weight(1f))
                        TimeField(form.minutes, { v -> onUpdate { it.copy(minutes = v.digitsOnly(2)) } }, "Minutes", Modifier.weight(1f))
                        TimeField(form.seconds, { v -> onUpdate { it.copy(seconds = v.digitsOnly(2)) } }, "Seconds", Modifier.weight(1f))
                    }
                    if (goalTime == GoalTime.Invalid) {
                        Text(
                            text = GOAL_TIME_HINT,
                            style = flowStyle(FontWeight.Normal, 13.sp, 17.sp),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                OutlinedTextField(
                    value = form.name,
                    onValueChange = { v -> onUpdate { it.copy(name = v.take(NextPlanRequest.MAX_RACE_NAME_LENGTH)) } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Race name (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done)
                )

                stage.error?.let {
                    Text(
                        text = it,
                        style = flowStyle(FontWeight.Normal, 14.sp, 18.sp),
                        color = MaterialTheme.colorScheme.error
                    )
                }

                PrimaryButton(
                    text = "Build my plan",
                    onClick = onSubmit,
                    enabled = form.date != null && goalTime != GoalTime.Invalid,
                    isLoading = stage.submitting
                )
            }
        }
    }
}

/** The race sheet covers this much of the screen at most, leaving the photo and title above it. */
private const val RACE_SHEET_FRACTION = 0.62f
private val RACE_SHEET_CORNER = 30.dp
private val RACE_BACK_CLEARANCE = 56.dp

/** Days the date picker offers: after today and within a year. */
@OptIn(ExperimentalMaterial3Api::class)
private fun raceDates(today: LocalDate): SelectableDates = object : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
        isValidRaceDate(Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate(), today)

    override fun isSelectableYear(year: Int): Boolean = year in today.year..latestRaceDate(today).year
}

@Composable
private fun TimeField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
    )
}

private fun String.digitsOnly(maxLength: Int): String = filter(Char::isDigit).take(maxLength)

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = flowStyle(FontWeight.SemiBold, 12.sp, 16.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun FlowBodyText(text: String, textAlign: TextAlign? = null) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth(),
        style = flowStyle(FontWeight.Normal, 17.sp, 23.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = textAlign
    )
}

private fun flowStyle(weight: FontWeight, size: TextUnit, lineHeight: TextUnit) = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight
)

// MARK: - Previews

private val previewToday = LocalDate.of(2026, 12, 21)

@Composable
private fun FlowPreviewFrame(stage: Stage, darkTheme: Boolean = false) {
    StridewellTheme(darkTheme = darkTheme) {
        Box(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
            NextPlanContent(
                stage = stage,
                unitSystem = UnitSystem.IMPERIAL,
                onBack = {},
                onSelect = {},
                onContinue = {},
                onUpdateRace = {},
                onSubmitRace = {},
                onRetry = {},
                onConfirm = {},
                onChooseAgain = {},
                onExitToHome = {},
                today = previewToday
            )
        }
    }
}

@Preview(name = "Options from the Plan tab", heightDp = 900)
@Composable
private fun NextPlanChoosePreview() {
    FlowPreviewFrame(Stage.Choose(WhatsNextState(suggestion = NextChoice.fitness)))
}

@Preview(name = "Race goal, postponed race prefilled", heightDp = 900)
@Composable
private fun NextPlanRacePreview() {
    FlowPreviewFrame(
        Stage.Race(
            RaceGoalForm(
                distanceM = 21_097.0,
                date = previewToday.plusWeeks(10),
                hours = "1",
                minutes = "40",
                seconds = "00",
                name = "Lake Sammamish Half"
            )
        )
    )
}

@Preview(name = "Race goal, server error", heightDp = 900)
@Composable
private fun NextPlanRaceErrorPreview() {
    FlowPreviewFrame(
        Stage.Race(
            RaceGoalForm(distanceM = 15_000.0, customDistanceM = 15_000.0, date = previewToday.plusDays(1)),
            error = "The race date must be after today and within a year"
        )
    )
}

@Preview(name = "Building", heightDp = 800)
@Composable
private fun NextPlanBuildingPreview() {
    FlowPreviewFrame(Stage.Building())
}

@Preview(name = "Build failed", heightDp = 800)
@Composable
private fun NextPlanFailedPreview() {
    FlowPreviewFrame(Stage.Failed(NextPlanViewModel.BUILD_FAILED, NextChoice.fitness))
}

@Preview(name = "Reveal", heightDp = 900)
@Composable
private fun NextPlanRevealPreview() {
    FlowPreviewFrame(Stage.Reveal(previewPlan))
}

@Preview(name = "Reveal, dark", heightDp = 900)
@Composable
private fun NextPlanRevealDarkPreview() {
    FlowPreviewFrame(Stage.Reveal(previewPlan, confirmError = NextPlanViewModel.PLAN_CHANGED), darkTheme = true)
}

@Preview(name = "Unavailable", heightDp = 600)
@Composable
private fun NextPlanUnavailablePreview() {
    FlowPreviewFrame(Stage.Unavailable(NextPlanViewModel.NOT_ELIGIBLE))
}
