package com.water0.hydration.domain.usecase

import com.water0.hydration.data.local.entity.HydrationEntry
import com.water0.hydration.data.local.entity.UserProfile
import com.water0.hydration.data.repository.HydrationRepository
import com.water0.hydration.domain.engine.RecommendationEngine
import java.util.Calendar
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

class GetTodayProgressUseCase(
    private val repository: HydrationRepository,
    private val recommendationEngine: RecommendationEngine
) {

    data class ProgressResult(
        val entries: List<HydrationEntry>,
        val totalEffectiveMl: Int,
        val goalMl: Int,
        val percentage: Int,
        val remainingMl: Int,
        val status: RecommendationEngine.HydrationStatus.Status,
        val recommendations: List<RecommendationEngine.Recommendation>,
        // Pacing truth: what should be drunk by this hour. The tank
        // headlines lag-vs-expected, not the whole day.
        val expectedMl: Int,
        // Wake→sleep window the pace curve draws against.
        val wakeHour: Int,
        val sleepHour: Int,
        // Wake-anchored day: most recent wake boundary (pre-wake small
        // hours belong to yesterday). Entries below are already scoped.
        val dayStartMs: Long,
        // The ghost: sip waypoints across today's window.
        val sipPlan: List<RecommendationEngine.Companion.SipSlot>,
        // Best lights-out for an 8h night before the wake hour.
        val bedtimeHour: Float,
        // How today actually started: measured/observed/learned/profile.
        val wakeEstimate: RecommendationEngine.WakeEstimate,
        // Raw entries for the week timeline on Home: 8 fixed days from
        // today's midnight with an open end (a just-logged sip must ride
        // the same tick as the tank). Home slices them into wake-anchored
        // days at draw time.
        val recentEntries: List<HydrationEntry> = emptyList()
    )

    operator fun invoke(): Flow<ProgressResult> = invoke(hourlyClock()) { System.currentTimeMillis() }

    internal operator fun invoke(
        clock: Flow<Long>,
        evaluationTime: (Long) -> Long = { it }
    ): Flow<ProgressResult> {
        // Nullable flows with defaults: Room emits nothing for an empty
        // table, so a non-nullable flow would make combine hang forever.
        val profileFlow = repository.getUserProfile()
            .map { it ?: UserProfile() }
        val behaviorFlow = repository.getUserBehavior()
            .map { it ?: com.water0.hydration.data.local.entity.UserBehavior() }
        val todayStart = startOfTodayMillis()
        val entriesFlow = repository.getEntriesInRange(todayStart - 16 * DAY_MILLIS, Long.MAX_VALUE)

        return combine(profileFlow, entriesFlow, behaviorFlow, clock) { profile, entries, behavior, tick ->
            // Repository changes use their actual arrival time even between clock ticks.
            val nowMs = evaluationTime(tick)
            val midnight = startOfTodayMillis(nowMs)
            val pastWeek = entries.filter { it.timestamp in (midnight - 7 * DAY_MILLIS) until midnight }
            val estimatorEntries = entries.filter { it.timestamp in (nowMs - 15 * DAY_MILLIS)..nowMs }
            val timelineEntries = entries.filter { it.timestamp >= midnight - 8 * DAY_MILLIS }
            val goal = recommendationEngine.calculateDailyGoal(profile).totalMl
            val dayStart = RecommendationEngine.dayStartMillis(
                profile.wakeUpHour, profile.sleepHour, nowMs
            )
            // Wake estimator: observed = first log after the previous
            // evening's silence; learned = median first-sip clock time
            // across past wake-anchored days; measured = Health Connect.
            val span = RecommendationEngine.windowSpanHours(
                profile.wakeUpHour, profile.sleepHour
            )
            val prevSleepMs = dayStart - (24 - span) * 3600_000L
            val allTs = estimatorEntries.map { it.timestamp }
            val observed = RecommendationEngine.firstLogAfterGap(
                allTs, 4 * 3600_000L, prevSleepMs
            )
            val firstSips = (1..14).mapNotNull { back ->
                val ds = dayStart - back * 24 * 3600_000L
                estimatorEntries
                    .filter { it.timestamp in ds until ds + 24 * 3600_000L }
                    .minOfOrNull { it.timestamp }
                    ?.let { RecommendationEngine.timeOfDayMs(it) }
            }
            val learnedDayMs = RecommendationEngine.medianWakeTime(firstSips)
            // Median clock time -> nearest such wall clock at/before now.
            val learned = learnedDayMs?.let { tod ->
                val cal = java.util.Calendar.getInstance().apply {
                    timeInMillis = nowMs
                    set(java.util.Calendar.HOUR_OF_DAY, 0)
                    set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }
                val base = cal.timeInMillis + tod
                if (base <= nowMs) base else base - 24 * 3600_000L
            }
            val measured = try {
                repository.getLastNightSleep()?.wakeTimeMs
            } catch (_: Exception) {
                null
            }
            val wakeEstimate = RecommendationEngine.estimateWake(
                measured, observed, learned, dayStart, nowMs
            )
            val dayEntries = entries.filter { it.timestamp in dayStart..nowMs }
            val totalEffective = dayEntries.sumOf { it.effectiveHydrationMl }
            // Time-aware judgment: the same total at 1am vs 9pm means very
            // different things (chug vs finish).
            val currentHour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
            val paceHour = if (RecommendationEngine.isAwakeHour(currentHour, profile.wakeUpHour, profile.sleepHour)) {
                currentHour
            } else {
                profile.sleepHour
            }
            val status = recommendationEngine.calculateStatus(
                totalEffective,
                goal,
                currentHour = paceHour,
                wakeUpHour = profile.wakeUpHour,
                sleepHour = profile.sleepHour
            )
            val recommendations = recommendationEngine.generateRecommendations(
                profile, behavior, status, dayEntries, paceHour, pastWeek,
                // Measured workouts (Health Connect) or the manual
                // "just worked out" tap (degoogled / no provider).
                // False when unwired — the nudge simply stays silent.
                workoutRecently = repository.hadRecentWorkout() ||
                    repository.hasManualWorkoutBoost()
            )
            // Pacing truth for the tank headline: what should be drunk
            // by this hour, not the whole day.
            val zone = java.util.TimeZone.getDefault()
            val elapsedHours = (nowMs - dayStart + zone.getOffset(nowMs) - zone.getOffset(dayStart)) / 3_600_000f
            val expectedMl = (goal * RecommendationEngine.paceGuideFraction(elapsedHours / span)).roundToInt()

            ProgressResult(
                entries = dayEntries,
                totalEffectiveMl = totalEffective,
                goalMl = goal,
                percentage = status.percentage,
                remainingMl = status.remainingMl,
                status = status.status,
                recommendations = recommendations,
                expectedMl = expectedMl,
                wakeHour = profile.wakeUpHour,
                sleepHour = profile.sleepHour,
                dayStartMs = dayStart,
                sipPlan = RecommendationEngine.sipPlan(
                    goal, profile.wakeUpHour, profile.sleepHour
                ),
                bedtimeHour = RecommendationEngine.recommendedBedtime(
                    profile.wakeUpHour
                ),
                wakeEstimate = wakeEstimate,
                recentEntries = timelineEntries
            )
        }
    }

    private fun hourlyClock(): Flow<Long> = flow {
        while (true) {
            val now = System.currentTimeMillis()
            emit(now)
            delay(30_000L)
        }
    }

    private fun startOfTodayMillis(timestamp: Long = System.currentTimeMillis()): Long {
        return Calendar.getInstance().apply {
            timeInMillis = timestamp
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    companion object {
        private const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    }
}
