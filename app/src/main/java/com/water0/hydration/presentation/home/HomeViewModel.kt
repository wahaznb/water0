package com.water0.hydration.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.water0.hydration.data.local.entity.HydrationEntry
import com.water0.hydration.data.local.entity.UserProfile
import com.water0.hydration.domain.engine.RecommendationEngine
import com.water0.hydration.domain.usecase.CalculateRecommendationUseCase
import com.water0.hydration.domain.usecase.DeleteHydrationUseCase
import com.water0.hydration.domain.usecase.GetTodayProgressUseCase
import com.water0.hydration.domain.usecase.LogHydrationUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * One-shot animation kick for the hero glass: Pour on every Home log
 * (level rises, droplets fall). Consumed, then cleared. atNanos keeps
 * rapid repeats distinct so StateFlow re-emits each one. Deletes are
 * silent (red flash in the row, level glides down).
 */
sealed interface GlassKick {
    data class Pour(val amountMl: Int, val atNanos: Long = System.nanoTime()) : GlassKick
}

class HomeViewModel(
    private val getTodayProgress: GetTodayProgressUseCase,
    private val logHydration: LogHydrationUseCase,
    private val calculateRecommendation: CalculateRecommendationUseCase,
    private val deleteHydration: DeleteHydrationUseCase
) : ViewModel() {

    sealed interface UiState {
        data class Success(
            val entries: List<HydrationEntry>,
            val totalEffectiveMl: Int,
            val goalMl: Int,
            val percentage: Int,
            val remainingMl: Int,
            val status: RecommendationEngine.HydrationStatus.Status,
            val recommendations: List<RecommendationEngine.Recommendation>,
            // Pacing truth: what should be drunk by this hour. The tank
            // headlines lag-vs-expected; the day goal rides along small.
            val expectedMl: Int,
            // Wake→sleep window the pace curve draws against.
            val wakeHour: Int,
            val sleepHour: Int,
            // Wake-anchored day + the ghost plan + best lights-out.
            val dayStartMs: Long,
            val sipPlan: List<RecommendationEngine.Companion.SipSlot>,
            val bedtimeHour: Float,
            // How today actually started (tier-labeled, never silent).
            val wakeEstimate: RecommendationEngine.WakeEstimate,
            // Raw 8-day entries for the week timeline (Home slices them
            // into wake-anchored days at draw time).
            val recentEntries: List<HydrationEntry>
        ) : UiState

        object Loading : UiState
        data class Error(val message: String) : UiState
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Loading)
    val uiState: StateFlow<UiState> = _uiState

    // One-shot notices (e.g. intake cap). Null = nothing pending.
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    // Data-change ticks for non-UI observers (e.g. MainActivity pokes the
    // persistent notification so the shade never shows a stale total).
    // 0 = nothing yet; every successful log/delete bumps it.
    private val _dataChanged = MutableStateFlow(0)
    val dataChanged: StateFlow<Int> = _dataChanged

    fun consumeNotice() {
        _notice.value = null
    }

    private val _glassKick = MutableStateFlow<GlassKick?>(null)
    val glassKick: StateFlow<GlassKick?> = _glassKick

    fun consumeGlassKick() {
        _glassKick.value = null
    }

    // Rows flashing before the Tetris collapse in the Log tab.
    private val _deletingIds = MutableStateFlow<Set<Long>>(emptySet())
    val deletingIds: StateFlow<Set<Long>> = _deletingIds

    fun markDeleting(entryId: Long) {
        _deletingIds.value = _deletingIds.value + entryId
    }

    fun unmarkDeleting(entryId: Long) {
        _deletingIds.value = _deletingIds.value - entryId
    }

    private var progressJob: Job? = null

    init {
        loadProgress()
    }

    private fun loadProgress() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            getTodayProgress().distinctUntilChanged().collect { result ->
                _uiState.value = UiState.Success(
                    entries = result.entries,
                    totalEffectiveMl = result.totalEffectiveMl,
                    goalMl = result.goalMl,
                    percentage = result.percentage,
                    remainingMl = result.remainingMl,
                    status = result.status,
                    recommendations = result.recommendations,
                    expectedMl = result.expectedMl,
                    wakeHour = result.wakeHour,
                    sleepHour = result.sleepHour,
                    dayStartMs = result.dayStartMs,
                    sipPlan = result.sipPlan,
                    bedtimeHour = result.bedtimeHour,
                    wakeEstimate = result.wakeEstimate,
                    recentEntries = result.recentEntries
                )
            }
        }
    }

    fun logWater(
        amountMl: Int,
        type: HydrationEntry.DrinkType = HydrationEntry.DrinkType.WATER,
        timestampMs: Long = System.currentTimeMillis(),
        onLogged: () -> Unit = {}
    ) {
        val state = _uiState.value
        if (state is UiState.Success) {
            fun wakeDay(timestamp: Long) =
                RecommendationEngine.dayStartMillis(state.wakeHour, state.sleepHour, timestamp)
            val targetDay = wakeDay(timestampMs)
            val targetTotal = if (targetDay == state.dayStartMs) state.totalEffectiveMl
                else state.recentEntries.sumOf {
                    if (wakeDay(it.timestamp) == targetDay) it.effectiveHydrationMl else 0
                }
            if (targetTotal >= RecommendationEngine.safeMaxMl(state.goalMl)) {
                _notice.value = "That wake day has reached its safe daily limit."
                return
            }
        }
        viewModelScope.launch {
            try {
                if (logHydration(amountMl, type, timestampMs = timestampMs)) {
                    _glassKick.value = GlassKick.Pour(amountMl)
                    _dataChanged.value = _dataChanged.value + 1
                    onLogged()
                } else {
                    _notice.value = "Drink wasn’t saved."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _notice.value = "Couldn’t save the drink."
            }
        }
    }

    fun quickAdd(amountMl: Int) {
        logWater(amountMl)
    }

    fun deleteEntry(entryId: Long) {
        viewModelScope.launch {
            try {
                // No glass kick: deletes just vanish (red flash in the row)
                // and the tank level glides down on its own.
                deleteHydration(entryId)
                _dataChanged.value = _dataChanged.value + 1
            } catch (e: Exception) {
                _notice.value = e.message ?: "Delete failed"
            }
        }
    }

    fun getGoalBreakdown(profile: UserProfile) = calculateRecommendation(profile)

    fun refresh() {
        loadProgress()
    }
}
