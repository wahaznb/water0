package com.water0.hydration

import com.water0.hydration.data.local.entity.HydrationEntry
import com.water0.hydration.data.local.entity.UserProfile
import com.water0.hydration.domain.engine.RecommendationEngine
import com.water0.hydration.domain.usecase.CalculateRecommendationUseCase
import com.water0.hydration.domain.usecase.GetTodayProgressUseCase
import com.water0.hydration.domain.usecase.GetHistoryUseCase
import com.water0.hydration.domain.usecase.LogHydrationUseCase
import java.util.Calendar
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UseCaseTest {

    private lateinit var repository: FakeHydrationRepository
    private lateinit var engine: RecommendationEngine

    @Before
    fun setUp() {
        // 70kg / moderate / temperate / male -> goal 2972 ml.
        repository = FakeHydrationRepository(
            initialProfile = UserProfile(
                weightKg = 70f,
                activityLevel = UserProfile.ActivityLevel.MODERATE,
                climate = UserProfile.Climate.TEMPERATE,
                sex = UserProfile.Sex.MALE
            )
        )
        engine = RecommendationEngine()
    }

    @Test
    fun `logging water stores entry and updates behavior`() = runBlocking {
        val log = LogHydrationUseCase(repository)

        log(250, HydrationEntry.DrinkType.WATER)

        val entries = repository.getTodayEntries().first()
        assertEquals(1, entries.size)
        assertEquals(250, entries[0].amountMl)

        val behavior = repository.getUserBehaviorSuspend()!!
        assertEquals(1, behavior.totalLogs)
        assertEquals(250L, behavior.totalConsumedMl)
    }

    @Test
    fun `coffee counts with diuretic factor`() = runBlocking {
        LogHydrationUseCase(repository)(250, HydrationEntry.DrinkType.COFFEE)

        // 250ml coffee x 0.6 = 150ml effective.
        assertEquals(150, repository.getTodayTotalEffectiveMl())
    }

    @Test
    fun `today progress combines entries, goal and status`() = runBlocking {
        val log = LogHydrationUseCase(repository)
        log(250, HydrationEntry.DrinkType.WATER)
        log(500, HydrationEntry.DrinkType.WATER)

        val result = GetTodayProgressUseCase(repository, engine)().first()

        assertEquals(750, result.totalEffectiveMl)
        assertEquals(2972, result.goalMl)
        assertEquals(750 * 100 / 2972, result.percentage)
        assertEquals(
            RecommendationEngine.HydrationStatus.Status.BEHIND,
            result.status
        )
        assertEquals(2, result.entries.size)
        assertTrue(
            result.recommendations.any {
                it.reason == RecommendationEngine.Recommendation.Reason.BEHIND_GOAL
            }
        )
    }

    @Test
    fun `after-midnight drinks stay on the previous wake day until the clock crosses wake`() = runBlocking {
        repository.updateUserProfile(UserProfile(wakeUpHour = 7, sleepHour = 23))
        val wake = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 7)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val beforeWake = wake - 45 * 60_000L
        val overnight = wake - 6 * 3_600_000L
        repository.insertEntry(HydrationEntry(amountMl = 250, timestamp = overnight))
        val clock = MutableStateFlow(beforeWake)
        val updates = Channel<GetTodayProgressUseCase.ProgressResult>(Channel.UNLIMITED)
        val job = launch { GetTodayProgressUseCase(repository, engine)(clock).collect { updates.send(it) } }
        try {
            val before = updates.receive()
            assertEquals(250, before.totalEffectiveMl)
            assertEquals(overnight, before.entries.single().timestamp)
            assertEquals(before.goalMl, before.expectedMl)

            clock.value = wake
            val after = updates.receive()
            assertEquals(wake, after.dayStartMs)
            assertTrue(after.entries.isEmpty())
            assertTrue(after.expectedMl < after.goalMl)
            assertTrue(after.recentEntries.any { it.timestamp == overnight })
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `history groups overnight drinks into the wake anchored day`() = runBlocking {
        repository.updateUserProfile(UserProfile(wakeUpHour = 7, sleepHour = 23))
        val wake = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 7)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val beforeWake = wake - 60_000L
        repository.insertEntry(HydrationEntry(amountMl = 250, timestamp = beforeWake - 3_600_000L))
        val history = GetHistoryUseCase(repository, engine).historyAt(7, beforeWake).first()
        assertEquals(7, history.size)
        assertEquals(250, history.first().totalEffectiveMl)
        assertEquals("Today", history.first().label)
        assertTrue(history.first().dayStartMillis < beforeWake)
    }

    @Test
    fun `sixty day history includes empty days`() = runBlocking {
        val days = GetHistoryUseCase(repository, engine).historyAt(60, System.currentTimeMillis()).first()
        assertEquals(60, days.size)
        assertTrue(days.all { it.entryCount == 0 && it.totalEffectiveMl == 0 })
        assertTrue(days.zipWithNext().all { (newer, older) -> newer.dayStartMillis > older.dayStartMillis })
    }

    @Test
    fun `pace guide and headline use the same wake day curve`() = runBlocking {
        val now = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 11)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        repository.updateUserProfile(UserProfile(wakeUpHour = 7, sleepHour = 23))
        val result = GetTodayProgressUseCase(repository, engine)(MutableStateFlow(now)).first()
        val guide = com.water0.hydration.presentation.home.components.guideMlAt(result.goalMl, 16f, 4.5f)
        assertEquals(kotlin.math.round(guide).toInt(), result.expectedMl)
    }

    @Test
    fun `goal breakdown explains the total`() {
        val breakdown = CalculateRecommendationUseCase(engine)(
            UserProfile(weightKg = 70f, sex = UserProfile.Sex.MALE)
        )
        assertEquals(2972, breakdown.totalMl)
        assertTrue(breakdown.explanation.contains("2972"))
    }
}
