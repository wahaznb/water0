package com.water0.hydration.domain.usecase

import com.water0.hydration.data.local.entity.HydrationEntry
import com.water0.hydration.data.local.entity.UserProfile
import com.water0.hydration.data.repository.HydrationRepository
import com.water0.hydration.domain.engine.RecommendationEngine
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi

class GetHistoryUseCase(
    private val repository: HydrationRepository,
    private val engine: RecommendationEngine
) {

    data class DaySummary(
        val dayStartMillis: Long,
        val label: String,
        val totalEffectiveMl: Int,
        val goalMl: Int,
        val percentage: Int,
        val entryCount: Int,
        val entries: List<HydrationEntry>
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(daysBack: Int): Flow<List<DaySummary>> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(60_000)
        }
    }.flatMapLatest { now -> historyAt(daysBack, now) { System.currentTimeMillis() } }

    internal fun historyAt(
        daysBack: Int,
        now: Long,
        currentTime: () -> Long = { now }
    ): Flow<List<DaySummary>> {
        val profileFlow: Flow<UserProfile> =
            repository.getUserProfile().map { p ->
                p ?: UserProfile()
            }
        // Wide enough for the oldest wake day, including DST transitions.
        val entriesFlow = repository.getEntriesInRange(
            now - (daysBack + 2L) * DAY_MILLIS, Long.MAX_VALUE
        )
        return combine(profileFlow, entriesFlow) { profile, entries ->
            val evaluationTime = currentTime()
            buildDays(profile, entries.filter { it.timestamp <= evaluationTime }, daysBack, evaluationTime)
        }
    }

    private fun buildDays(
        profile: UserProfile,
        entries: List<HydrationEntry>,
        daysBack: Int,
        now: Long
    ): List<DaySummary> {
        val goalMl = engine.calculateDailyGoal(profile).totalMl
        val wakeHour = profile.wakeUpHour
        val sleepHour = profile.sleepHour
        val today = RecommendationEngine.dayStartMillis(wakeHour, sleepHour, now)
        val byDay = entries.groupBy {
            RecommendationEngine.dayStartMillis(wakeHour, sleepHour, it.timestamp)
        }
        return (0 until daysBack.coerceAtLeast(0)).map { back ->
            val cursor = Calendar.getInstance().apply {
                timeInMillis = today
                add(Calendar.DAY_OF_YEAR, -back)
            }.timeInMillis
            val dayEntries =
                (byDay[cursor] ?: emptyList()).sortedByDescending { it.timestamp }
            val total = dayEntries.sumOf { it.effectiveHydrationMl }
            DaySummary(
                    dayStartMillis = cursor,
                    label = when (back) {
                        0 -> "Today"
                        1 -> "Yesterday"
                        else -> SimpleDateFormat("EEE, MMM d", Locale.getDefault())
                            .format(java.util.Date(cursor))
                    },
                    totalEffectiveMl = total,
                    goalMl = goalMl,
                    percentage = if (goalMl > 0) (total * 100) / goalMl else 0,
                    entryCount = dayEntries.size,
                    entries = dayEntries
            )
        }
    }

    companion object {
        private const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    }
}
