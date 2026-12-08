package com.water0.hydration.presentation.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.water0.hydration.data.local.entity.HydrationEntry
import com.water0.hydration.di.AppContainer
import com.water0.hydration.presentation.home.components.AddWaterDialog
import com.water0.hydration.presentation.home.components.PaceTimelineCard
import com.water0.hydration.presentation.home.components.QuickAddButtons
import com.water0.hydration.presentation.home.components.TodayEntriesList
import java.util.Calendar
import kotlinx.coroutines.launch

/**
 * Log tab: fix mistakes and log precisely. Drink-type selector (the
 * hydration factors feed the engine's caffeine-offset logic), presets,
 * custom amounts, and today's entries with working delete — deleting
 * also kicks the hero glass tilt via the shared ViewModel.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogScreen(
    viewModel: HomeViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    modifier: Modifier = Modifier,
    topGutter: androidx.compose.ui.unit.Dp = 0.dp,
    // Midpoint handed over by a tapped recommendation: opens the custom
    // dialog prefilled, unlogged. Cleared on first open either way.
    prefillAmount: Int? = null,
    onPrefillConsumed: () -> Unit = {},
    bottomGutter: androidx.compose.ui.unit.Dp = 0.dp
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showCustomAmount by remember { mutableStateOf(false) }
    var customInitial by remember { mutableStateOf(250) }
    var drinkType by remember { mutableStateOf(HydrationEntry.DrinkType.WATER) }
    // Manual workout flag: the no-Google path to the post-workout nudge.
    // Tapping stamps now (2h window); state refreshes from the repo.
    val logContext = LocalContext.current
    var workoutBoost by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        workoutBoost = AppContainer.getRepository(logContext).hasManualWorkoutBoost()
    }
    var pickedTimeMs by remember { mutableStateOf<Long?>(null) }
    var logDelayHours by remember { mutableStateOf(0) }
    var showTimePicker by remember { mutableStateOf(false) }

    fun notify(message: String) {
        scope.launch {
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    // "Added 250 ml water" + " · 2h ago" only when backdated.
    fun logAndNotify(amount: Int, type: HydrationEntry.DrinkType = drinkType) {
        val now = System.currentTimeMillis()
        val ts = (pickedTimeMs ?: (now - logDelayHours * 3_600_000L)).coerceAtMost(now)
        val suffix = if (now - ts < 60_000L) "" else " · ${backdateLabel(ts, now)}"
        viewModel.logWater(amount, type, timestampMs = ts) {
            notify("Added $amount ml ${type.name.lowercase()}$suffix")
        }
    }

    LaunchedEffect(notice) {
        notice?.let {
            snackbarHostState.showSnackbar(it, duration = SnackbarDuration.Short)
            viewModel.consumeNotice()
        }
    }

    // Arriving with a recommendation's midpoint: pop the custom dialog
    // prefilled so the amount is visible in-tab. Confirm logs it, cancel
    // walks away — behavior tracking records whichever happens.
    LaunchedEffect(prefillAmount) {
        if (prefillAmount != null) {
            customInitial = prefillAmount
            showCustomAmount = true
            onPrefillConsumed()
        }
    }

    HomeUiFrame(
        uiState = uiState,
        modifier = modifier,
        onRetry = { viewModel.refresh() },
        bottomGutter = bottomGutter
    ) { state ->
        // Scrollable clearance for the floating "Update" lens — scrolls
        // away so entries later glide behind the glass.
        androidx.compose.foundation.layout.Spacer(
            modifier = Modifier.height(topGutter)
        )
        // Title lives in the shell's top glass bar; content starts with tools.
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HydrationEntry.DrinkType.entries.forEach { type ->
                PressableGlassChip(
                    selected = drinkType == type,
                    onClick = { drinkType = type }
                ) {
                    Text(
                        type.name.lowercase().replaceFirstChar { it.uppercase() },
                        fontSize = 13.sp
                    )
                }
            }
        }

        // When did you actually drink it? Defaults to now — nobody
        // carries a stopwatch, so backdating keeps the day honest.
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "When:",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            for ((hours, label) in LOG_DELAY_OPTIONS) {
                BackdateChip(
                    label = label,
                    selected = pickedTimeMs == null && logDelayHours == hours,
                    onClick = {
                        pickedTimeMs = null
                        logDelayHours = hours
                    }
                )
            }
            BackdateChip(
                label = pickedTimeMs?.let {
                    java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.getDefault()).format(it)
                } ?: "Pick time…",
                selected = pickedTimeMs != null,
                onClick = { showTimePicker = true }
            )
            PressableGlassChip(
                selected = workoutBoost,
                onClick = {
                    scope.launch {
                        val repo = AppContainer.getRepository(logContext)
                        repo.markManualWorkout()
                        workoutBoost = repo.hasManualWorkoutBoost()
                        if (workoutBoost) notify("Workout noted — recovery nudge on")
                    }
                }
            ) {
                Text(
                    "Just worked out",
                    fontSize = 13.sp
                )
            }
        }

        if (showTimePicker) {
            LogTimePickerDialog(
                onDismiss = { showTimePicker = false },
                onConfirm = { hour, minute ->
                    val now = System.currentTimeMillis()
                    pickedTimeMs = Calendar.getInstance().apply {
                        timeInMillis = now
                        set(Calendar.HOUR_OF_DAY, hour)
                        set(Calendar.MINUTE, minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                        if (timeInMillis > now) add(Calendar.DAY_OF_YEAR, -1)
                    }.timeInMillis
                    showTimePicker = false
                }
            )
        }

        QuickAddButtons(
            onAdd = { amount -> logAndNotify(amount) },
            onCustomClick = { showCustomAmount = true }
        )

        // Recent servings as one-tap shortcuts: your actual habits, not
        // just fixed presets. Distinct type+amount pairs, latest first.
        if (state.entries.isNotEmpty()) {
            val recents = remember(state.entries) {
                state.entries.distinctBy { it.type to it.amountMl }.take(5)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Recent",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    recents.forEach { recent ->
                        PressableGlassChip(
                            selected = false,
                            onClick = { logAndNotify(recent.amountMl, recent.type) }
                        ) {
                            Text(
                                text = "${recent.type.name.lowercase()
                                    .replaceFirstChar { it.uppercase() }} " +
                                    "${recent.amountMl}ml",
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        if (showCustomAmount) {
            AddWaterDialog(
                initialAmount = customInitial,
                onDismiss = { showCustomAmount = false },
                onConfirm = { amount ->
                    logAndNotify(amount)
                    showCustomAmount = false
                }
            )
        }

        PaceTimelineCard(
            recentEntries = state.recentEntries,
            dayStartMs = state.dayStartMs,
            goalMl = state.goalMl,
            wakeHour = state.wakeHour,
            sleepHour = state.sleepHour,
            plan = state.sipPlan
        )

        com.water0.hydration.ui.theme.SectionHeader(
            text = "Today's entries (${state.entries.size})"
        )
        TodayEntriesList(
            entries = state.entries,
            onDelete = { id ->
                // Mark first so the Tetris flash+collapse plays, then
                // actually delete once the exit animation has run.
                scope.launch {
                    viewModel.markDeleting(id)
                    kotlinx.coroutines.delay(350)
                    viewModel.deleteEntry(id)
                    viewModel.unmarkDeleting(id)
                    notify("Entry deleted")
                }
            },
            markedForDelete = viewModel.deletingIds.collectAsStateWithLifecycle().value
        )
        if (state.entries.isEmpty()) {
            Text(
                text = "Nothing to fix — log something first.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun BackdateChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    PressableGlassChip(selected = selected, onClick = onClick) {
        Text(label, fontSize = 13.sp)
    }
}

/**
 * One frost chip for every small control (refract=false: labels can
 * never bend). Rim/border + fills carry the look; press glow + haptic
 * still fire. The LensCard wrapper stays as the explicit frost seam
 * so lenses have one place to come back.
 */
@Composable
private fun PressableGlassChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    // The lens rim is the single outline: a Material border drawn
    // inside would bend apart from it (doubled edges).
    val lensed = com.water0.hydration.ui.theme.isLensActive()
    androidx.compose.runtime.LaunchedEffect(pressed) {
        if (pressed) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    // Update tab is frost, not glass (explicit call): no refractive
    // element here, so labels can never bend or smear. Rim/border and
    // fills carry the look; press glow + haptic still fire.
    com.water0.hydration.ui.theme.LensCard(
        shape = RoundedCornerShape(8.dp),
        refract = false,
        elevation = 0.dp,
        // Locked height: selected and unselected chips can never sit
        // at different heights on any device, font scale, or state.
        modifier = modifier.height(48.dp)
    ) {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = label,
            interactionSource = interaction,
            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ),
            border = if (lensed) null else FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = selected,
                selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            )
        )
    }
}

/** "2h ago" / "45min ago" / "14:05" for toasts and the picked chip. */
private val LOG_DELAY_OPTIONS = listOf(0 to "Now", 1 to "1h ago", 3 to "3h ago")

private fun backdateLabel(ts: Long, now: Long): String {
    val mins = ((now - ts) / 60_000L).coerceAtLeast(0L)
    return when {
        mins < 1 -> "now"
        mins < 60 -> "${mins}min ago"
        mins < 24 * 60 -> {
            val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(ts))
            "${mins / 60}h ago · $clock"
        }
        else -> {
            val day = java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(ts))
            day
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun LogTimePickerDialog(
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit
) {
    val pickerState = androidx.compose.material3.rememberTimePickerState(is24Hour = true)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("When did you drink it?") },
        text = { androidx.compose.material3.TimePicker(state = pickerState) },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = { onConfirm(pickerState.hour, pickerState.minute) }
            ) { Text("Set time") }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
