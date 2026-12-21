package com.stridewell.app.ui.main.recap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.stridewell.app.model.CycleRecap
import com.stridewell.app.model.NextChoice
import com.stridewell.app.model.RaceResult
import com.stridewell.app.model.RecapStats
import com.stridewell.app.ui.components.VolumeBar
import com.stridewell.app.ui.components.VolumeBarChart
import com.stridewell.app.ui.components.skeleton.SkeletonBlock
import com.stridewell.app.navigation.NextPlanEntry
import com.stridewell.app.ui.main.nextplan.ActiveBuild
import com.stridewell.app.ui.main.nextplan.WhatsNextSection
import com.stridewell.app.ui.main.nextplan.WhatsNextState
import com.stridewell.app.ui.main.nextplan.withRecap
import com.stridewell.app.ui.main.recap.GoalRecapViewModel.Content
import com.stridewell.app.ui.main.recap.GoalRecapViewModel.EntryMode
import com.stridewell.app.ui.theme.CornerRadius
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme
import com.stridewell.app.util.FormatUtils
import com.stridewell.app.util.UnitSystem

/**
 * Goal recap for a completed training cycle: race result (or result entry while pending),
 * plan in numbers, weekly volume, fitness gains, the coach's review, a way into chat and,
 * while the athlete is between goals, "What's next?".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalRecapScreen(
    onBack: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenNextPlan: (entry: NextPlanEntry, cycleId: String) -> Unit,
    modifier: Modifier = Modifier,
    background: @Composable () -> Unit = {},
    viewModel: GoalRecapViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.pollWhilePending() }
    }
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.refreshNextPlan() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        background()

        when (val content = uiState.content) {
            Content.Loading -> RecapMessage(onBack = onBack) { CircularProgressIndicator() }
            Content.NotFound -> RecapMessage(onBack = onBack) {
                RecapBodyText("This recap isn't available.", textAlign = TextAlign.Center)
            }
            is Content.Error -> RecapMessage(onBack = onBack) {
                RecapBodyText(content.message, textAlign = TextAlign.Center)
                TextButton(onClick = viewModel::load) { Text("Retry") }
            }
            is Content.Loaded -> GoalRecapContent(
                recap = content.recap,
                unitSystem = uiState.unitSystem,
                onBack = onBack,
                onOpenEntry = viewModel::openEntry,
                onAskCoach = {
                    viewModel.askCoach()
                    onOpenChat()
                },
                whatsNext = uiState.whatsNext.takeIf { uiState.showsWhatsNext },
                onSelectNext = viewModel::selectNext,
                onContinueNext = {
                    when (uiState.whatsNext.selection) {
                        NextChoice.race -> onOpenNextPlan(NextPlanEntry.race, viewModel.cycleId)
                        NextChoice.fitness -> onOpenNextPlan(NextPlanEntry.fitness, viewModel.cycleId)
                        NextChoice.maintain -> viewModel.recordMaintain()
                        null -> Unit
                    }
                },
                onOpenNextBuild = { onOpenNextPlan(NextPlanEntry.choose, viewModel.cycleId) },
                onChooseAgain = viewModel::chooseAgain
            )
        }
    }

    val entryMode = uiState.entryMode
    if (entryMode != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::closeEntry,
            sheetState = sheetState
        ) {
            RaceResultEntrySheet(
                mode = entryMode,
                candidates = uiState.candidates,
                unitSystem = uiState.unitSystem,
                submitting = uiState.submitting,
                error = uiState.entryError,
                onSubmit = viewModel::submit,
                onRetryCandidates = viewModel::loadCandidates
            )
        }
    }
}

/** The loaded recap. Stateless, so previews can render every state. [whatsNext] null hides that section. */
@Composable
fun GoalRecapContent(
    recap: CycleRecap,
    unitSystem: UnitSystem,
    onBack: () -> Unit,
    onOpenEntry: (EntryMode) -> Unit,
    onAskCoach: () -> Unit,
    modifier: Modifier = Modifier,
    whatsNext: WhatsNextState? = null,
    onSelectNext: (NextChoice) -> Unit = {},
    onContinueNext: () -> Unit = {},
    onOpenNextBuild: () -> Unit = {},
    onChooseAgain: () -> Unit = {}
) {
    val insets = WindowInsets.systemBars.asPaddingValues()
    val stats = recap.stats

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        contentPadding = PaddingValues(
            start = Spacing.md + Spacing.xs,
            end = Spacing.md + Spacing.xs,
            top = insets.calculateTopPadding() + Spacing.sm,
            bottom = insets.calculateBottomPadding() + Spacing.xl
        )
    ) {
        item(key = "header") { RecapHeader(recap = recap, onBack = onBack) }

        recap.raceCard()?.let { card ->
            item(key = "race") {
                RaceResultCard(card = card, recap = recap, unitSystem = unitSystem, onOpenEntry = onOpenEntry)
            }
        }

        if (stats != null) {
            item(key = "numbers") { PlanNumbersCard(stats = stats, unitSystem = unitSystem) }
            if (stats.volume.weekly.isNotEmpty()) {
                item(key = "weekly") { WeeklyVolumeCard(recap = recap, stats = stats, unitSystem = unitSystem) }
            }
            val rows = fitnessRows(stats.fitness, stats.long_runs, unitSystem)
            if (rows.isNotEmpty()) {
                item(key = "fitness") {
                    FitnessCard(title = fitnessTitle(stats.fitness, stats.long_runs), rows = rows)
                }
            }
        } else {
            item(key = "stats-loading") { StatsLoadingCard() }
        }

        item(key = "coach") { CoachReviewCard(recap = recap) }
        item(key = "ask") { AskCoachRow(recap = recap, onClick = onAskCoach) }

        if (whatsNext != null) {
            item(key = "whats-next") {
                WhatsNextSection(
                    state = whatsNext,
                    onSelect = onSelectNext,
                    onContinue = onContinueNext,
                    onOpenBuild = onOpenNextBuild,
                    onChooseAgain = onChooseAgain,
                    modifier = Modifier.padding(top = Spacing.md)
                )
            }
        }
    }
}

// MARK: - Header

@Composable
private fun RecapHeader(recap: CycleRecap, onBack: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        BackToHome(onBack)
        Spacer(modifier = Modifier.height(Spacing.sm))
        RecapSectionLabel(completionLabel(recap.race_result))
        Text(
            text = recap.title(),
            style = recapStyle(FontWeight.Bold, 32.sp, 38.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
        recap.dateLine()?.let {
            Text(
                text = it,
                style = recapStyle(FontWeight.Normal, 17.sp, 22.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BackToHome(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(CornerRadius.sm))
            .clickable(onClick = onBack)
            .padding(vertical = Spacing.xs, horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Home",
            style = recapStyle(FontWeight.Normal, 18.sp, 22.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun RecapMessage(onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val insets = WindowInsets.systemBars.asPaddingValues()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = insets.calculateTopPadding() + Spacing.sm, start = Spacing.md, end = Spacing.md)
    ) {
        BackToHome(onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically),
            content = content
        )
    }
}

// MARK: - Race result

@Composable
private fun RaceResultCard(
    card: RaceCard,
    recap: CycleRecap,
    unitSystem: UnitSystem,
    onOpenEntry: (EntryMode) -> Unit
) {
    RecapCard {
        RecapSectionLabel("Race result")
        when (card) {
            RaceCard.Entry -> RaceResultEntryOptions(onOpenEntry)
            RaceCard.DidNotRace -> {
                RecapSectionTitle(didNotRaceTitle(recap.did_not_race_reason))
                recap.message?.let { RecapBodyText(it) }
            }
            RaceCard.Loading -> SkeletonBlock(height = 44.dp, width = 160.dp)
            RaceCard.Finished -> FinishedRace(recap, unitSystem)
        }
    }
}

@Composable
private fun FinishedRace(recap: CycleRecap, unitSystem: UnitSystem) {
    val goal = recap.stats?.goal
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = goal?.finish_time_s?.let(FormatUtils::formatRaceTime) ?: "--",
            modifier = Modifier.weight(1f),
            style = recapStyle(FontWeight.Bold, 44.sp, 50.sp),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        val margin = goal?.margin_s
        if (margin != null && goal.goal_time_s != null) RecapPill(marginLabel(margin))
    }

    val tiles = buildList {
        goal?.distance_m?.let { add(FormatUtils.distance(it, unitSystem) to "Distance") }
        goal?.avg_pace_s_per_km?.let { add(FormatUtils.pace(it, unitSystem) to "Avg pace") }
        goal?.goal_time_s?.let { add(FormatUtils.formatRaceTime(it) to "Goal time") }
    }
    if (tiles.isNotEmpty()) {
        RecapDivider()
        Row(modifier = Modifier.fillMaxWidth()) {
            tiles.forEach { (value, label) -> RecapStatTile(value, label, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun RaceResultEntryOptions(onOpenEntry: (EntryMode) -> Unit) {
    RecapSectionTitle("How did race day go?")
    RecapBodyText("We couldn't find your race on Strava. Add your result and your coach will finish the recap.")
    Column {
        RecapActionRow("Link a run", "Pick your race from recent activities") { onOpenEntry(EntryMode.LinkRun) }
        RecapDivider()
        RecapActionRow("Enter my finish time", "Ran without a watch? Type it in") { onOpenEntry(EntryMode.FinishTime) }
        RecapDivider()
        RecapActionRow("I didn't race", "Postponed, skipped or didn't finish") { onOpenEntry(EntryMode.DidNotRace) }
    }
}

@Composable
private fun RecapActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.sm + Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = recapStyle(FontWeight.SemiBold, 17.sp, 22.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = recapStyle(FontWeight.Normal, 14.sp, 18.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface
        )
    }
}

// MARK: - Plan in numbers

@Composable
private fun PlanNumbersCard(stats: RecapStats, unitSystem: UnitSystem) {
    val volume = stats.volume
    val consistency = stats.consistency
    RecapCard {
        RecapSectionLabel("Your plan in numbers")
        Row(modifier = Modifier.fillMaxWidth().padding(top = Spacing.sm)) {
            RecapStatTile(FormatUtils.distance(volume.plan_distance_m, unitSystem), planDistanceLabel(volume), Modifier.weight(1f))
            RecapStatTile("${volume.runs}", "Runs", Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(Spacing.sm))
        Row(modifier = Modifier.fillMaxWidth()) {
            RecapStatTile(FormatUtils.formatHoursMinutes(volume.total_time_s), "Time on feet", Modifier.weight(1f))
            RecapStatTile(
                consistency.completion_rate?.let(FormatUtils::formatPercent) ?: "--",
                "Workouts done",
                Modifier.weight(1f)
            )
        }
        RecapDivider()
        if (volume.extra_distance_m > 0) {
            RecapDetailRow("Extra running", FormatUtils.distance(volume.extra_distance_m, unitSystem))
        }
        biggestWeekValue(volume, unitSystem)?.let { RecapDetailRow("Biggest week", it) }
        RecapDetailRow("Longest streak", streakValue(consistency.longest_streak))
        RecapDetailRow("Plan adjustments", "${stats.adjustments.count}")
    }
}

// MARK: - Weekly volume

@Composable
private fun WeeklyVolumeCard(recap: CycleRecap, stats: RecapStats, unitSystem: UnitSystem) {
    val accent = MaterialTheme.colorScheme.primary
    val taperColor = accent.copy(alpha = 0.4f)
    val raceDate = if (recap.isRace) stats.goal.race_date ?: recap.end_date else null
    val weeks = remember(stats.volume.weekly, raceDate, recap.race_result) {
        recapChartWeeks(
            weekly = stats.volume.weekly,
            raceDate = raceDate,
            raceWasRun = recap.race_result != RaceResult.did_not_race
        )
    }
    val bars = weeks.map { week ->
        VolumeBar(
            value = FormatUtils.distanceValue(week.distanceM, unitSystem),
            label = week.label,
            color = if (week.isTaper) taperColor else accent,
            emphasizeLabel = week.isRaceWeek
        )
    }
    val peak = bars.maxOfOrNull { it.value }

    RecapCard {
        RecapSectionLabel("Weekly mileage")
        weeklyChartTitle(stats.volume.weekly, unitSystem)?.let { RecapSectionTitle(it) }
        VolumeBarChart(
            bars = bars,
            modifier = Modifier.padding(top = Spacing.md),
            height = 180.dp,
            showGrid = false,
            barWidthFraction = 0.74f,
            barCornerRadius = 3.dp,
            peakLabel = peak?.let { "%.1f".format(it) },
            headroom = 1.2f
        )
        if (weeks.any { it.isTaper }) {
            Row(
                modifier = Modifier.padding(top = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                LegendItem(accent, "Build")
                LegendItem(taperColor, "Taper")
            }
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, RoundedCornerShape(2.dp))
        )
        Text(
            text = label,
            style = recapStyle(FontWeight.Normal, 14.sp, 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// MARK: - Fitness gains

@Composable
private fun FitnessCard(title: String, rows: List<FitnessRow>) {
    RecapCard {
        RecapSectionLabel("Fitness gains")
        RecapSectionTitle(title)
        Spacer(modifier = Modifier.height(Spacing.xs))
        rows.forEach { RecapDetailRow(it.label, it.value) }
    }
}

@Composable
private fun StatsLoadingCard() {
    RecapCard {
        RecapSectionLabel("Your plan in numbers")
        SkeletonBlock(height = 28.dp, width = 160.dp)
        SkeletonBlock(height = 14.dp)
        SkeletonBlock(height = 14.dp, width = 220.dp)
    }
}

// MARK: - Coach's review

@Composable
private fun CoachReviewCard(recap: CycleRecap) {
    RecapCard {
        RecapSectionLabel("Coach's review")
        when (recap.coachReviewState()) {
            CoachReviewState.Review -> {
                val narrative = recap.narrative ?: return@RecapCard
                RecapSectionTitle(narrative.headline)
                RecapBodyText(narrative.summary)
                if (narrative.went_well.isNotEmpty() || narrative.to_work_on.isNotEmpty()) RecapDivider()
                ReviewList("Went well", narrative.went_well)
                ReviewList("To work on", narrative.to_work_on)
            }
            CoachReviewState.AwaitingResult -> {
                RecapBodyText("Your coach writes this up once your race result is in.")
                PlaceholderLines()
            }
            CoachReviewState.Writing -> {
                RecapBodyText("Your coach is writing your review.")
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.padding(top = Spacing.xs)) {
                    SkeletonBlock(height = 12.dp)
                    SkeletonBlock(height = 12.dp, width = 260.dp)
                    SkeletonBlock(height = 12.dp, width = 180.dp)
                }
            }
            CoachReviewState.Fallback -> {
                recap.headline?.let { RecapSectionTitle(it) }
                recap.message?.let { RecapBodyText(it) }
            }
        }
    }
}

@Composable
private fun ReviewList(title: String, items: List<String>) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(
            text = title.uppercase(),
            style = recapStyle(FontWeight.SemiBold, 12.sp, 16.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        items.forEach {
            Text(
                text = it,
                style = recapStyle(FontWeight.Normal, 17.sp, 23.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun PlaceholderLines() {
    val color = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.padding(top = Spacing.xs)) {
        listOf(1f, 0.88f, 0.55f).forEach { fraction ->
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(12.dp)
                    .background(color, RoundedCornerShape(6.dp))
            )
        }
    }
}

// MARK: - Ask your coach

@Composable
private fun AskCoachRow(recap: CycleRecap, onClick: () -> Unit) {
    val title = askCoachPrompt(recap).first
    RecapCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.width(Spacing.md))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = recapStyle(FontWeight.SemiBold, 17.sp, 22.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Ask your coach",
                    style = recapStyle(FontWeight.Normal, 14.sp, 18.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

// MARK: - Building blocks

@Composable
private fun RecapCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(CornerRadius.lg)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.06f),
                spotColor = Color.Black.copy(alpha = 0.08f)
            )
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .then(modifier)
            .padding(Spacing.md + Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        content = content
    )
}

@Composable
private fun RecapSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = recapStyle(FontWeight.SemiBold, 13.sp, 16.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun RecapSectionTitle(text: String) {
    Text(
        text = text,
        style = recapStyle(FontWeight.Bold, 22.sp, 28.sp),
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun RecapBodyText(text: String, textAlign: TextAlign? = null) {
    Text(
        text = text,
        style = recapStyle(FontWeight.Normal, 17.sp, 23.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = textAlign
    )
}

@Composable
private fun RecapDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = Spacing.xs),
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    )
}

@Composable
private fun RecapStatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = recapStyle(FontWeight.SemiBold, 20.sp, 26.sp),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(
            text = label,
            style = recapStyle(FontWeight.Normal, 14.sp, 18.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RecapDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label.uppercase(),
            modifier = Modifier.weight(1f),
            style = recapStyle(FontWeight.SemiBold, 12.sp, 16.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = recapStyle(FontWeight.Normal, 18.sp, 22.sp),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun RecapPill(text: String) {
    val accent = MaterialTheme.colorScheme.primary
    Text(
        text = text,
        modifier = Modifier
            .background(accent.copy(alpha = 0.12f), RoundedCornerShape(50))
            .padding(horizontal = Spacing.sm + Spacing.xs, vertical = 6.dp),
        style = recapStyle(FontWeight.SemiBold, 14.sp, 18.sp),
        color = accent,
        maxLines = 1
    )
}

private fun recapStyle(weight: FontWeight, size: TextUnit, lineHeight: TextUnit) = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight
)

// MARK: - Previews

@Composable
private fun RecapPreviewFrame(
    recap: CycleRecap,
    unitSystem: UnitSystem,
    darkTheme: Boolean = false,
    whatsNext: WhatsNextState? = null
) {
    StridewellTheme(darkTheme = darkTheme) {
        Box(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
            GoalRecapContent(
                recap = recap,
                unitSystem = unitSystem,
                onBack = {},
                onOpenEntry = {},
                onAskCoach = {},
                whatsNext = whatsNext
            )
        }
    }
}

@Preview(name = "What's next, coach's pick", heightDp = 3000)
@Composable
private fun GoalRecapWhatsNextPreview() {
    RecapPreviewFrame(RecapPreviewData.ready, UnitSystem.IMPERIAL, whatsNext = WhatsNextState().withRecap(RecapPreviewData.ready))
}

@Preview(name = "What's next, plan ready", heightDp = 2800)
@Composable
private fun GoalRecapNextPlanReadyPreview() {
    RecapPreviewFrame(
        RecapPreviewData.ready,
        UnitSystem.IMPERIAL,
        whatsNext = WhatsNextState().withRecap(RecapPreviewData.ready).copy(activeBuild = ActiveBuild.Ready)
    )
}

@Preview(name = "Ready, imperial", heightDp = 2200)
@Composable
private fun GoalRecapReadyImperialPreview() {
    RecapPreviewFrame(RecapPreviewData.ready, UnitSystem.IMPERIAL)
}

@Preview(name = "Ready, metric", heightDp = 2200)
@Composable
private fun GoalRecapReadyMetricPreview() {
    RecapPreviewFrame(RecapPreviewData.ready, UnitSystem.METRIC)
}

@Preview(name = "Result pending", heightDp = 2000)
@Composable
private fun GoalRecapResultPendingPreview() {
    RecapPreviewFrame(RecapPreviewData.resultPending, UnitSystem.IMPERIAL)
}

@Preview(name = "Narrative null (generation failed)", heightDp = 2000)
@Composable
private fun GoalRecapNarrativeFailedPreview() {
    RecapPreviewFrame(RecapPreviewData.narrativeFailed, UnitSystem.IMPERIAL)
}

@Preview(name = "Review being written", heightDp = 2000)
@Composable
private fun GoalRecapWritingPreview() {
    RecapPreviewFrame(RecapPreviewData.writing, UnitSystem.METRIC)
}

@Preview(name = "Result saved, stats rebuilding", heightDp = 2000)
@Composable
private fun GoalRecapRebuildingPreview() {
    RecapPreviewFrame(RecapPreviewData.rebuilding, UnitSystem.IMPERIAL)
}

@Preview(name = "Race postponed", heightDp = 2000)
@Composable
private fun GoalRecapPostponedPreview() {
    RecapPreviewFrame(RecapPreviewData.postponed, UnitSystem.IMPERIAL)
}

@Preview(name = "Non-race block, metric", heightDp = 2000)
@Composable
private fun GoalRecapNonRacePreview() {
    RecapPreviewFrame(RecapPreviewData.nonRace, UnitSystem.METRIC)
}

@Preview(name = "Stats still building", heightDp = 1200)
@Composable
private fun GoalRecapBuildingPreview() {
    RecapPreviewFrame(RecapPreviewData.building, UnitSystem.IMPERIAL)
}

@Preview(name = "Ready, dark", heightDp = 2200)
@Composable
private fun GoalRecapDarkPreview() {
    RecapPreviewFrame(RecapPreviewData.ready, UnitSystem.IMPERIAL, darkTheme = true)
}
