package com.stridewell.app.ui.main.pastplans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
import com.stridewell.app.model.CycleGoalType
import com.stridewell.app.model.CycleStatus
import com.stridewell.app.model.PastPlan
import com.stridewell.app.model.RaceResult
import com.stridewell.app.ui.components.CenteredMessage
import com.stridewell.app.ui.components.skeleton.SkeletonBlock
import com.stridewell.app.ui.main.pastplans.PastPlansViewModel.Content
import com.stridewell.app.ui.main.recap.RecapBodyText
import com.stridewell.app.ui.main.recap.RecapCard
import com.stridewell.app.ui.main.recap.RecapSectionTitle
import com.stridewell.app.ui.theme.CornerRadius
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme
import com.stridewell.app.util.UnitSystem

/** Finished and ended goals, newest first. */
@Composable
fun PastPlansScreen(
    onBack: () -> Unit,
    onOpenRecap: (cycleId: String) -> Unit,
    viewModel: PastPlansViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.loadAndFollow() }
    }

    PastPlansContent(
        content = uiState.content,
        unitSystem = uiState.unitSystem,
        refreshing = uiState.refreshing,
        onBack = onBack,
        onOpenRecap = onOpenRecap,
        onRetry = viewModel::retry,
        onRefresh = viewModel::pullToRefresh
    )
}

/** Every state of the list. Stateless, so previews can render each one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PastPlansContent(
    content: Content,
    unitSystem: UnitSystem,
    refreshing: Boolean,
    onBack: () -> Unit,
    onOpenRecap: (cycleId: String) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Past plans") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        val modifier = Modifier.fillMaxSize().padding(innerPadding)
        when (content) {
            Content.Loading -> PastPlansSkeleton(modifier)
            is Content.Error -> CenteredMessage(message = content.message, modifier = modifier, onRetry = onRetry)
            is Content.Loaded -> PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = onRefresh,
                modifier = modifier
            ) {
                PastPlansList(content, unitSystem, onOpenRecap)
            }
        }
    }
}

@Composable
private fun PastPlansList(content: Content.Loaded, unitSystem: UnitSystem, onOpenRecap: (cycleId: String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Spacing.md + Spacing.xs, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        if (content.offline) item(key = "offline") { OfflineNotice() }
        if (content.plans.isEmpty()) {
            item(key = "empty") { NoPastPlans(Modifier.fillParentMaxHeight(0.8f)) }
        }
        items(content.plans, key = { it.cycle_id }) { plan ->
            val row = pastPlanRow(plan, unitSystem)
            PastPlanCard(row = row, onClick = { onOpenRecap(row.cycleId) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PastPlanCard(row: PastPlanRow, onClick: () -> Unit) {
    RecapCard(
        modifier = if (row.opensRecap) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm + Spacing.xs)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.title,
                    style = pastPlanStyle(FontWeight.Bold, 18.sp, 22.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
                row.dates?.let { SecondaryLine(it) }
                if (row.outcome != null || row.needsResult) {
                    FlowRow(
                        modifier = Modifier.padding(top = Spacing.sm + Spacing.xs),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                    ) {
                        row.outcome?.let {
                            Text(
                                text = it,
                                style = pastPlanStyle(FontWeight.SemiBold, 16.sp, 20.sp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (row.needsResult) {
                            Text(
                                text = "Add result",
                                style = pastPlanStyle(FontWeight.SemiBold, 16.sp, 20.sp),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                row.totals?.let { SecondaryLine(it) }
            }
            if (row.opensRecap) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SecondaryLine(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 3.dp),
        style = pastPlanStyle(FontWeight.Normal, 14.sp, 18.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun NoPastPlans(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterVertically)
    ) {
        RecapSectionTitle("No past plans yet")
        RecapBodyText("When you finish or end a goal, it is saved here with its recap.", textAlign = TextAlign.Center)
    }
}

@Composable
private fun OfflineNotice() {
    Surface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(
            text = "Offline \u2014 viewing cached data",
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PastPlansSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = Spacing.md + Spacing.xs, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        repeat(3) { SkeletonBlock(height = 132.dp, cornerRadius = CornerRadius.lg) }
    }
}

private fun pastPlanStyle(weight: FontWeight, size: TextUnit, lineHeight: TextUnit) = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight
)

// MARK: - Previews

private val previewHalf = PastPlan(
    cycle_id = "cyc_3",
    status = CycleStatus.completed,
    goal_type = CycleGoalType.race,
    goal_label = "Lake Sammamish Half",
    start_date = "2026-10-05",
    end_date = "2026-12-13",
    outcome_label = "Finished in 1:36:12",
    race_result = RaceResult.detected,
    finish_time_s = 5_772,
    goal_met = true,
    recap_status = "ready",
    distance_m = 502_115.0,
    runs = 48
)

private val previewFitness = PastPlan(
    cycle_id = "cyc_2",
    status = CycleStatus.completed,
    goal_type = CycleGoalType.fitness,
    goal_label = "Fitness",
    start_date = "2026-08-03",
    end_date = "2026-09-27",
    outcome_label = "Block complete",
    recap_status = "ready",
    distance_m = 228_527.0,
    runs = 29
)

private val previewEnded = PastPlan(
    cycle_id = "cyc_1",
    status = CycleStatus.ended_early,
    goal_type = CycleGoalType.race,
    goal_label = "Seattle 10K",
    start_date = "2026-06-01",
    end_date = "2026-07-05",
    outcome_label = "Ended early",
    recap_status = "ready",
    distance_m = 98_170.0,
    runs = 14
)

@Composable
private fun PastPlansPreviewFrame(
    content: Content,
    unitSystem: UnitSystem = UnitSystem.IMPERIAL,
    darkTheme: Boolean = false
) {
    StridewellTheme(darkTheme = darkTheme) {
        PastPlansContent(content, unitSystem, refreshing = false, onBack = {}, onOpenRecap = {}, onRetry = {}, onRefresh = {})
    }
}

@Preview(name = "Past plans", heightDp = 700)
@Composable
private fun PastPlansPreview() =
    PastPlansPreviewFrame(Content.Loaded(listOf(previewHalf, previewFitness, previewEnded)))

@Preview(name = "Past plans, dark, metric", heightDp = 700)
@Composable
private fun PastPlansDarkPreview() = PastPlansPreviewFrame(
    Content.Loaded(listOf(previewHalf, previewFitness, previewEnded)),
    unitSystem = UnitSystem.METRIC,
    darkTheme = true
)

@Preview(name = "Past plans, large font", heightDp = 900, fontScale = 1.6f)
@Composable
private fun PastPlansLargeFontPreview() = PastPlansPreviewFrame(Content.Loaded(listOf(previewHalf, previewFitness)))

@Preview(name = "Other rows", heightDp = 900)
@Composable
private fun PastPlansOtherRowsPreview() = PastPlansPreviewFrame(
    Content.Loaded(
        listOf(
            previewHalf.copy(cycle_id = "a", goal_label = "Portland Marathon", outcome_label = "Finished in 3:58:40", goal_met = false),
            previewHalf.copy(cycle_id = "b", outcome_label = "Result pending", race_result = RaceResult.pending, goal_met = null),
            previewHalf.copy(cycle_id = "c", outcome_label = "Race postponed", race_result = RaceResult.did_not_race, goal_met = null),
            previewEnded.copy(cycle_id = "d", recap_status = "pending", distance_m = null, runs = null),
            previewEnded.copy(cycle_id = "e", recap_status = null, distance_m = null, runs = null)
        )
    )
)

@Preview(name = "Offline", heightDp = 400)
@Composable
private fun PastPlansOfflinePreview() = PastPlansPreviewFrame(Content.Loaded(listOf(previewHalf), offline = true))

@Preview(name = "Nothing yet", heightDp = 600)
@Composable
private fun PastPlansEmptyPreview() = PastPlansPreviewFrame(Content.Loaded(emptyList()))

@Preview(name = "Loading", heightDp = 600)
@Composable
private fun PastPlansLoadingPreview() = PastPlansPreviewFrame(Content.Loading)

@Preview(name = "Error", heightDp = 600)
@Composable
private fun PastPlansErrorPreview() =
    PastPlansPreviewFrame(Content.Error("No internet connection. Please check your network."))
