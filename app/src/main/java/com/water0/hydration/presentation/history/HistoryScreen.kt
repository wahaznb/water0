package com.water0.hydration.presentation.history

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.water0.hydration.di.AppContainer
import com.water0.hydration.domain.usecase.GetHistoryUseCase
import com.water0.hydration.presentation.home.components.EntryListItem
import com.water0.hydration.ui.theme.glassCardBorder
import com.water0.hydration.ui.theme.glassCardContainer
import com.water0.hydration.ui.theme.glassAppearance
import kotlinx.coroutines.launch

class HistoryViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return HistoryViewModel(
            AppContainer.getGetHistoryUseCase(context),
            AppContainer.getDeleteHydrationUseCase(context)
        ) as T
    }
}

// Content-only: the single Scaffold (top bar, glass bottom bar, snackbar
// host) lives in MainActivity.
@Composable
fun HistoryScreen(
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = viewModel(
        factory = HistoryViewModelFactory(LocalContext.current)
    ),
    // Keep the history chart below the floating Logs lens and range controls.
    topGutter: androidx.compose.ui.unit.Dp = 0.dp,
    // Room above the floating dock so the last day card scrolls clear.
    bottomGutter: androidx.compose.ui.unit.Dp = 0.dp
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val daysBack by viewModel.daysBack.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topGutter)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (val state = uiState) {
                HistoryViewModel.UiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 100.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(48.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                is HistoryViewModel.UiState.Error -> {
                    LaunchedEffect(state.message) {
                        snackbarHostState.showSnackbar(
                            state.message,
                            duration = SnackbarDuration.Short
                        )
                        viewModel.clearError()
                    }
                }
                is HistoryViewModel.UiState.Success -> {
                    val chartDays = remember(state.days) { state.days.asReversed() }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            bottom = bottomGutter + 16.dp
                        )
                    ) {
                        item(key = "history_graph") {
                            HistoryGraph(chartDays, activityGrid = daysBack == 60)
                        }
                        items(state.days, key = { it.dayStartMillis }) { day ->
                            DayCard(
                                day = day,
                                initiallyExpanded = day == state.days.first(),
                                onDelete = { id ->
                                    viewModel.deleteEntry(id)
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            "Entry deleted",
                                            duration = SnackbarDuration.Short
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryGraph(days: List<GetHistoryUseCase.DaySummary>, activityGrid: Boolean) {
    if (days.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    var selectedStart by rememberSaveable { mutableStateOf<Long?>(null) }
    val selected = days.find { it.dayStartMillis == selectedStart } ?: days.last()
    val maxMl = remember(days) {
        maxOf(1, days.maxOf { maxOf(it.totalEffectiveMl, it.goalMl) }) * 1.08f
    }
    val dates = remember(days) {
        val format = java.text.SimpleDateFormat("MMM\nd", java.util.Locale.getDefault())
        days.associate { it.dayStartMillis to format.format(java.util.Date(it.dayStartMillis)) }
    }
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = days.lastIndex)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(com.water0.hydration.ui.theme.Radii.md),
        colors = CardDefaults.cardColors(containerColor = glassCardContainer()),
        border = glassCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Last ${days.size} days",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface
            )
            Text(
                if (activityGrid) "Daily hydration · compared with your current goal"
                else "Daily effective hydration (ml) · dashed: current goal",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            if (activityGrid) {
                ActivityGrid(days, selected.dayStartMillis) { selectedStart = it }
            } else BoxWithConstraints(
                Modifier.background(glassAppearance().chartPlot, RoundedCornerShape(8.dp))
            ) {
                val slot = (maxWidth / days.size).coerceIn(48.dp, 72.dp)
                LazyRow(state = scroll, modifier = Modifier.fillMaxWidth()) {
                    items(days, key = { it.dayStartMillis }) { day ->
                        HistoryBar(
                            day = day,
                            date = dates.getValue(day.dayStartMillis),
                            maxMl = maxMl,
                            selected = day.dayStartMillis == selected.dayStartMillis,
                            modifier = Modifier.width(slot),
                            onSelect = { selectedStart = day.dayStartMillis }
                        )
                    }
                }
            }
            Text(
                "${selected.label} · ${selected.totalEffectiveMl} / ${selected.goalMl} ml · " +
                    if (selected.entryCount == 0) "No drinks logged" else "${selected.percentage}% of goal",
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurface
            )
        }
    }
}

internal fun activityLevel(entryCount: Int, totalMl: Int, goalMl: Int): Int = when {
    entryCount <= 0 -> 0
    goalMl <= 0 -> 1
    totalMl >= goalMl -> 4
    totalMl.toLong() * 2 >= goalMl -> 3
    totalMl.toLong() * 4 >= goalMl -> 2
    else -> 1
}

@Composable
private fun ActivityGrid(
    days: List<GetHistoryUseCase.DaySummary>,
    selectedStart: Long,
    onSelect: (Long) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val weeks = remember(days) {
        val first = java.util.Calendar.getInstance().apply { timeInMillis = days.first().dayStartMillis }
        val leading = (first.get(java.util.Calendar.DAY_OF_WEEK) - first.firstDayOfWeek + 7) % 7
        (List<GetHistoryUseCase.DaySummary?>(leading) { null } + days).chunked(7)
    }
    Row(
        modifier = Modifier.fillMaxWidth().background(glassAppearance().chartPlot, RoundedCornerShape(8.dp)).padding(6.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        val labels = remember {
            val calendar = java.util.Calendar.getInstance()
            val weekdayNames = java.text.DateFormatSymbols.getInstance().shortWeekdays
            (0..6).map { offset ->
                weekdayNames[(calendar.firstDayOfWeek - 1 + offset) % 7 + 1]
            }
        }
        Column(modifier = Modifier.padding(end = 5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            labels.forEach { label ->
                Box(Modifier.height(18.dp), contentAlignment = Alignment.CenterEnd) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        weeks.forEach { week ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(end = 3.dp)) {
                repeat(7) { row ->
                    val day = week.getOrNull(row)
                    if (day == null) {
                        Spacer(Modifier.size(18.dp))
                    } else {
                        val level = activityLevel(day.entryCount, day.totalEffectiveMl, day.goalMl)
                        val color = when (level) {
                            0 -> colors.onSurfaceVariant.copy(alpha = 0.12f)
                            1 -> colors.error.copy(alpha = 0.75f)
                            2 -> colors.primary.copy(alpha = 0.4f)
                            3 -> colors.primary.copy(alpha = 0.7f)
                            else -> colors.primary
                        }
                        val description = if (day.entryCount == 0) "${day.label}. No drinks logged."
                            else "${day.label}. ${day.totalEffectiveMl} milliliters, ${day.percentage}% of current goal."
                        Box(
                            Modifier.size(18.dp)
                                .clearAndSetSemantics {
                                    contentDescription = description
                                    selected = day.dayStartMillis == selectedStart
                                    onClick { onSelect(day.dayStartMillis); true }
                                }
                                .clickable { onSelect(day.dayStartMillis) }
                                .background(color, RoundedCornerShape(3.dp))
                                .then(
                                    if (day.dayStartMillis == selectedStart)
                                        Modifier.border(2.dp, colors.onSurface, RoundedCornerShape(3.dp))
                                    else Modifier
                                )
                        )
                    }
                }
            }
        }
    }
    Text(
        "Older → today · empty: no logs · red: low · blue: closer to goal",
        style = MaterialTheme.typography.labelSmall,
        color = colors.onSurfaceVariant
    )
}

@Composable
private fun HistoryBar(
    day: GetHistoryUseCase.DaySummary,
    date: String,
    maxMl: Float,
    selected: Boolean,
    modifier: Modifier,
    onSelect: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val dashes = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) }
    }
    Column(
        modifier = modifier
            .background(if (selected) colors.primary.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(8.dp))
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onSelect
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(Modifier.fillMaxWidth().height(104.dp)) {
            val barW = size.width * 0.54f
            val barH = size.height * day.totalEffectiveMl.coerceAtLeast(0) / maxMl
            val goalY = size.height * (1f - day.goalMl / maxMl)
            val left = (size.width - barW) / 2f
            if (day.entryCount == 0) {
                drawRoundRect(
                    color = colors.onSurfaceVariant.copy(alpha = 0.24f),
                    topLeft = Offset(left, 1.dp.toPx()),
                    size = Size(barW, size.height - 2.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
            } else if (barH > 0f) {
                drawRoundRect(
                    color = if (day.percentage >= 100) colors.primary else colors.secondary,
                    topLeft = Offset(left, size.height - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(minOf(2.dp.toPx(), barH / 2f))
                )
            }
            drawLine(
                color = colors.onSurfaceVariant,
                start = Offset(0f, goalY),
                end = Offset(size.width, goalY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashes
            )
            drawLine(
                color = colors.onSurfaceVariant.copy(alpha = 0.35f),
                start = Offset(0f, size.height - 0.5.dp.toPx()),
                end = Offset(size.width, size.height - 0.5.dp.toPx()),
                strokeWidth = 1.dp.toPx()
            )
        }
        Text(
            text = date,
            modifier = Modifier.padding(vertical = 4.dp).clearAndSetSemantics {
                val intake = if (day.entryCount == 0) "No drinks logged"
                    else "${day.totalEffectiveMl} milliliters, ${day.percentage}% of goal"
                contentDescription = "${day.label}. $intake. Goal ${day.goalMl} milliliters."
            },
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun DayCard(
    day: GetHistoryUseCase.DaySummary,
    initiallyExpanded: Boolean,
    onDelete: (Long) -> Unit
) {
    var expanded by remember(day.dayStartMillis) {
        mutableStateOf(initiallyExpanded)
    }
    val statusColor = when {
        day.percentage >= 100 -> Color(0xFF1E88E5)
        day.percentage >= 70 -> Color(0xFF43A047)
        day.entryCount == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> Color(0xFFEF5350)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(com.water0.hydration.ui.theme.Radii.md),
        colors = CardDefaults.cardColors(
            containerColor = glassCardContainer()
        ),
        border = glassCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = day.label,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${day.totalEffectiveMl} / ${day.goalMl} ml • ${day.entryCount} entries",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "${day.percentage}%",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }

            LinearProgressIndicator(
                progress = { (day.percentage / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                color = statusColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                if (day.entries.isEmpty()) {
                    Text(
                        text = "Nothing logged this day.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        day.entries.forEach { entry ->
                            EntryListItem(entry = entry, onDelete = onDelete)
                        }
                    }
                }
            }
        }
    }
}
