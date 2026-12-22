package com.stridewell.app.ui.main.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.stridewell.app.model.PlanDayStatus
import com.stridewell.app.ui.background.heatmap.HeatmapBackgroundView
import com.stridewell.app.ui.background.heatmap.HeatmapViewModel
import com.stridewell.app.ui.main.rememberNavBarBottomInset
import com.stridewell.app.ui.components.WeekNavigator
import com.stridewell.app.ui.components.WeekOverviewCard
import com.stridewell.app.ui.components.WorkoutCard
import com.stridewell.app.ui.components.WorkoutDetailSheet
import com.stridewell.app.ui.theme.CornerRadius
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.ui.theme.Spacing
import com.stridewell.app.ui.theme.StridewellTheme
import com.stridewell.app.util.DateUtils

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun PlanScreen(
    onOpenPlanChange: () -> Unit,
    onOpenWeeklySummary: () -> Unit = {},
    onNavigateToRunDetail: (String) -> Unit = {},
    onChooseNextGoal: (cycleId: String?) -> Unit = {},
    onOpenPastPlans: () -> Unit = {},
    hasLocationPermission: Boolean,
    heatmapViewModel: HeatmapViewModel,
    modifier: Modifier = Modifier,
    viewModel: PlanViewModel = hiltViewModel(),
    goalViewModel: PlanGoalViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val goalRow by goalViewModel.row.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    LaunchedEffect(goalViewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { goalViewModel.followRequestedPlan() }
    }

    Box(modifier = modifier.fillMaxSize()) {
        HeatmapBackgroundView(
            hasLocationPermission = hasLocationPermission,
            isDarkTheme = isDarkTheme,
            heatmapViewModel = heatmapViewModel
        )

        when (uiState.screenState) {
            PlanViewModel.ScreenState.Loading ->
                com.stridewell.app.ui.components.skeleton.PlanScreenSkeleton(
                    modifier = Modifier.fillMaxSize()
                )
            is PlanViewModel.ScreenState.Error -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text((uiState.screenState as PlanViewModel.ScreenState.Error).message)
                    Text(
                        "Tap to retry",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = viewModel::retry)
                    )
                }
            }
            PlanViewModel.ScreenState.Empty,
            PlanViewModel.ScreenState.Loaded -> {
                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = {
                        viewModel.pullToRefresh()
                        goalViewModel.refresh()
                    },
                    modifier = Modifier.fillMaxSize()
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                        contentPadding = PaddingValues(
                            start = Spacing.md,
                            end = Spacing.md,
                            top = Spacing.md,
                            bottom = Spacing.md + rememberNavBarBottomInset()
                        )
                    ) {
                        if (uiState.isOffline) {
                            item {
                                androidx.compose.material3.Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = "Offline \u2014 viewing cached data",
                                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (uiState.hasPlanChanged) {
                            item {
                                androidx.compose.material3.Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = onOpenPlanChange),
                                    tonalElevation = 2.dp,
                                    shadowElevation = 2.dp
                                ) {
                                    Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                        Text("Your plan was updated", style = sectionTitleStyle(), color = MaterialTheme.colorScheme.onSurface)
                                        Text("Tap to see what changed", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        if (uiState.isRecovering) {
                            item(key = "next-goal") {
                                NextGoalCallToAction(onClick = { onChooseNextGoal(uiState.recoveringFromCycleId) })
                            }
                        }

                        item {
                            WeekNavigator(
                                label = DateUtils.weekRangeLabel(uiState.selectedMonday),
                                onPrevious = viewModel::previousWeek,
                                onNext = viewModel::nextWeek
                            )
                        }

                        item {
                            WeekOverviewCard(
                                days = uiState.displayedWeek?.days.orEmpty(),
                                weekRuns = uiState.weekRuns,
                                monday = uiState.selectedMonday,
                                unitSystem = uiState.unitSystem,
                                phaseLabel = uiState.displayedWeek?.phase_label
                            )
                        }

                        if (uiState.screenState == PlanViewModel.ScreenState.Empty) {
                            item {
                                Text(
                                    text = "No workouts this week",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = Spacing.lg)
                                )
                            }
                        } else {
                            items(uiState.displayedWeek?.days.orEmpty().size) { index ->
                                val day = uiState.displayedWeek!!.days[index]
                                WorkoutCard(
                                    day = day,
                                    unitSystem = uiState.unitSystem,
                                    // Completed/modified days deep-link to
                                    // RunDetailScreen; everything else opens the sheet.
                                    onClick = {
                                        val linked = day.linkedRun
                                        if (linked != null &&
                                            (day.status == PlanDayStatus.COMPLETED || day.status == PlanDayStatus.MODIFIED)
                                        ) {
                                            onNavigateToRunDetail(linked.id)
                                        } else {
                                            viewModel.selectDay(day)
                                        }
                                    }
                                )
                            }
                        }

                        // V2 Phase 2 — Weekly Summary link
                        item {
                            androidx.compose.material3.Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onOpenWeeklySummary),
                                tonalElevation = 2.dp,
                                shadowElevation = 2.dp
                            ) {
                                Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                    Text("Weekly Summary", style = sectionTitleStyle(), color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        "Volume, compliance, long run, and quality sessions.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        val coachingNotes = uiState.displayedWeek?.coaching_notes
                        if (!coachingNotes.isNullOrBlank()) {
                            item {
                                androidx.compose.material3.Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    tonalElevation = 2.dp,
                                    shadowElevation = 2.dp
                                ) {
                                    Text(
                                        text = coachingNotes,
                                        modifier = Modifier.padding(Spacing.md),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        item(key = "goal") {
                            PlanGoalCard(
                                goal = goalRow,
                                onOpenGoal = { onChooseNextGoal(null) },
                                onOpenPastPlans = onOpenPastPlans
                            )
                        }
                    }
                }
            }
        }
    }

    uiState.selectedDay?.let { day ->
        ModalBottomSheet(onDismissRequest = viewModel::dismissSelectedDay) {
            WorkoutDetailSheet(day = day, unitSystem = uiState.unitSystem)
        }
    }
}

/** Shown while the athlete is recovering after a completed goal. */
@Composable
private fun NextGoalCallToAction(onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CornerRadius.lg),
        tonalElevation = 2.dp,
        shadowElevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text("Recovery week", style = sectionTitleStyle(), color = MaterialTheme.colorScheme.onSurface)
            Text(
                "Easy running while you decide what comes next.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Choose your next goal",
                style = sectionTitleStyle(),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Preview(name = "Choose your next goal")
@Composable
private fun NextGoalCallToActionPreview() {
    StridewellTheme(darkTheme = false) {
        Box(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(Spacing.md)
        ) { NextGoalCallToAction(onClick = {}) }
    }
}

@Preview(name = "Choose your next goal, dark")
@Composable
private fun NextGoalCallToActionDarkPreview() {
    StridewellTheme(darkTheme = true) {
        Box(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(Spacing.md)
        ) { NextGoalCallToAction(onClick = {}) }
    }
}

private fun sectionTitleStyle() = TextStyle(
    fontFamily = SofiaSansFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 16.sp
)
