package com.masum.cipher.core.domain.usecase

import com.masum.cipher.core.data.local.dao.SubscriptionDao
import com.masum.cipher.core.data.local.entity.SubscriptionEntity
import com.masum.cipher.core.data.local.entity.TransactionEntity
import com.masum.cipher.core.data.local.pref.AccentColor
import com.masum.cipher.core.data.local.pref.AppTheme
import com.masum.cipher.core.data.local.pref.UserPreferences
import com.masum.cipher.core.data.local.pref.UserSettings
import com.masum.cipher.core.data.repository.CategoryRepository
import com.masum.cipher.core.data.repository.TransactionRepository
import com.masum.cipher.core.domain.SubscriptionDetector
import com.masum.cipher.core.domain.model.TimePeriod
import com.masum.cipher.core.domain.model.TimeRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.util.Calendar
import java.util.concurrent.TimeUnit

class GetInsightsUseCaseTest {

    private lateinit var repository: TransactionRepository
    private lateinit var categoryRepository: CategoryRepository
    private lateinit var subscriptionDao: SubscriptionDao
    private lateinit var userPreferences: UserPreferences
    private lateinit var useCase: GetInsightsUseCase

    private fun settings() = UserSettings(
        theme = AppTheme.SYSTEM,
        isBiometricEnabled = false,
        isPrivacyModeEnabled = false,
        isHapticsEnabled = true,
        currency = "INR",
        autoLockTimeout = 0L,
        lastStopTime = 0L,
        monthlyBudget = 0.0,
        accentColor = AccentColor.INDIGO
    )

    private fun daysAgo(days: Int): Long = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days.toLong())

    private fun timestampAtHour(hour: Int): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun expense(amount: Double, daysAgo: Int = 0, merchant: String = "MERCHANT", category: String = "OTHERS", timestamp: Long? = null) = TransactionEntity(
        amount = amount,
        merchant = merchant,
        currency = "INR",
        category = category,
        timestamp = timestamp ?: daysAgo(daysAgo),
        rawSms = null,
        isIncome = false
    )

    private fun income(amount: Double, daysAgo: Int = 0, merchant: String = "SALARY") = TransactionEntity(
        amount = amount,
        merchant = merchant,
        currency = "INR",
        category = "INCOME",
        timestamp = daysAgo(daysAgo),
        rawSms = null,
        isIncome = true
    )

    private fun stub(
        rangeTransactions: List<TransactionEntity>,
        recentExpenses: List<TransactionEntity> = emptyList(),
        allTransactions: List<TransactionEntity> = rangeTransactions,
        subscriptions: List<SubscriptionEntity> = emptyList(),
        settings: UserSettings = settings()
    ) {
        whenever(repository.getTransactionsBetween(any(), any())).thenReturn(flowOf(rangeTransactions))
        whenever(repository.getExpensesSince(any())).thenReturn(flowOf(recentExpenses))
        whenever(repository.getAllTransactions()).thenReturn(flowOf(allTransactions))
        whenever(subscriptionDao.getAllSubscriptions()).thenReturn(flowOf(subscriptions))
        whenever(categoryRepository.getAllCustomCategoriesFlow()).thenReturn(flowOf(emptyList()))
        whenever(userPreferences.settingsFlow).thenReturn(flowOf(settings))
    }

    @Before
    fun setup() {
        repository = mock()
        categoryRepository = mock()
        subscriptionDao = mock()
        userPreferences = mock()
        useCase = GetInsightsUseCase(repository, categoryRepository, SubscriptionDetector(), subscriptionDao, userPreferences)
    }

    private fun invoke(transactions: List<TransactionEntity>) = runBlocking {
        stub(rangeTransactions = transactions)
        useCase(TimeRange.from(TimePeriod.THIS_MONTH)).first()
    }

    // ─── category breakdown ──────────────────────────────────────────────

    @Test
    fun `category breakdown sums amounts per category and computes percentages`() {
        val state = invoke(listOf(
            expense(300.0, category = "FOOD"),
            expense(100.0, category = "FOOD"),
            expense(200.0, category = "SHOPPING")
        ))

        val food = state.categoryBreakdown.first { it.amount == 400.0 }
        val shopping = state.categoryBreakdown.first { it.amount == 200.0 }
        assertEquals(400.0 / 600.0, food.percentage.toDouble(), 0.001)
        assertEquals(200.0 / 600.0, shopping.percentage.toDouble(), 0.001)
    }

    @Test
    fun `category breakdown excludes income transactions`() {
        val state = invoke(listOf(expense(100.0, category = "FOOD"), income(5000.0)))

        assertEquals(1, state.categoryBreakdown.size)
        assertEquals(100.0, state.categoryBreakdown[0].amount, 0.001)
    }

    @Test
    fun `category breakdown is sorted by amount descending`() {
        val state = invoke(listOf(
            expense(50.0, category = "SHOPPING"),
            expense(500.0, category = "FOOD"),
            expense(200.0, category = "TRANSPORT")
        ))

        val amounts = state.categoryBreakdown.map { it.amount }
        assertEquals(listOf(500.0, 200.0, 50.0), amounts)
    }

    @Test
    fun `no expenses yields empty category breakdown`() {
        val state = invoke(listOf(income(1000.0)))
        assertTrue(state.categoryBreakdown.isEmpty())
    }

    // ─── monthly average by category ─────────────────────────────────────

    private fun ts(year: Int, month: Int, day: Int, hour: Int = 0): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, 0, 0)
        }.timeInMillis

    @Test
    fun `months in range counts whole past months`() {
        val months = calculateMonthsInRange(
            rangeStart = ts(2025, Calendar.JANUARY, 1),
            rangeEnd = ts(2025, Calendar.APRIL, 1) - 1,
            firstTransactionTime = ts(2024, Calendar.JUNE, 10),
            now = ts(2025, Calendar.JUNE, 15)
        )
        assertEquals(3.0, months, 0.001)
    }

    @Test
    fun `months in range prorates the current month`() {
        // Jan 1 -> Feb 16 00:00 is 1 full month + 15 of 28 days (2025 is not a leap year)
        val months = calculateMonthsInRange(
            rangeStart = ts(2025, Calendar.JANUARY, 1),
            rangeEnd = ts(2026, Calendar.JANUARY, 1) - 1,
            firstTransactionTime = ts(2025, Calendar.JANUARY, 5),
            now = ts(2025, Calendar.FEBRUARY, 16)
        )
        assertEquals(1.0 + 15.0 / 28.0, months, 0.001)
    }

    @Test
    fun `months in range starts at the first transaction month for all time`() {
        val months = calculateMonthsInRange(
            rangeStart = 0L,
            rangeEnd = Long.MAX_VALUE,
            firstTransactionTime = ts(2025, Calendar.MARCH, 20),
            now = ts(2025, Calendar.JUNE, 1)
        )
        assertEquals(3.0, months, 0.001) // March, April, May
    }

    @Test
    fun `months in range is at least one for short ranges`() {
        val months = calculateMonthsInRange(
            rangeStart = ts(2025, Calendar.MARCH, 3),
            rangeEnd = ts(2025, Calendar.MARCH, 10) - 1,
            firstTransactionTime = ts(2024, Calendar.JANUARY, 1),
            now = ts(2025, Calendar.JUNE, 1)
        )
        assertEquals(1.0, months, 0.001)
    }

    @Test
    fun `months in range defaults to one when there are no transactions`() {
        assertEquals(1.0, calculateMonthsInRange(0L, Long.MAX_VALUE, null, ts(2025, Calendar.JUNE, 1)), 0.001)
    }

    @Test
    fun `category monthly averages are empty without expenses`() {
        val state = invoke(listOf(income(1000.0)))
        assertTrue(state.categoryMonthlyAverages.isEmpty())
    }

    @Test
    fun `category monthly averages exclude income and transfers and sort descending`() {
        val transfer = TransactionEntity(
            amount = 999.0, merchant = "Transfer", currency = "INR", category = "TRANSFER",
            timestamp = daysAgo(0), rawSms = null, isIncome = false
        )
        val state = invoke(listOf(
            expense(100.0, category = "TRANSPORT"),
            expense(300.0, category = "FOOD"),
            income(5000.0),
            transfer
        ))

        assertEquals(2, state.categoryMonthlyAverages.size)
        assertEquals(300.0, state.categoryMonthlyAverages[0].total, 0.001)
        assertEquals(1f, state.categoryMonthlyAverages[0].fractionOfMax, 0.001f)
        assertEquals(1f / 3f, state.categoryMonthlyAverages[1].fractionOfMax, 0.001f)
    }

    @Test
    fun `category monthly average divides the total by months in range`() {
        val state = invoke(listOf(expense(300.0, category = "FOOD")))
        // THIS_MONTH is clamped to a single (>= 1.0) month, so average equals total here
        assertEquals(1.0, state.monthsInRange, 0.001)
        assertEquals(300.0, state.categoryMonthlyAverages.single().monthlyAverage, 0.001)
    }

    // ─── top merchants ───────────────────────────────────────────────────

    @Test
    fun `top merchants aggregates amount and count per merchant`() {
        val state = invoke(listOf(
            expense(100.0, merchant = "ZOMATO"),
            expense(150.0, merchant = "ZOMATO"),
            expense(50.0, merchant = "UBER")
        ))

        val zomato = state.topMerchants.first { it.merchant == "ZOMATO" }
        assertEquals(250.0, zomato.amount, 0.001)
        assertEquals(2, zomato.count)
    }

    @Test
    fun `top merchants is capped at 5 entries sorted by amount`() {
        val state = invoke((1..6).map { expense(it * 10.0, merchant = "MERCHANT_$it") })

        assertEquals(5, state.topMerchants.size)
        assertEquals("MERCHANT_6", state.topMerchants.first().merchant)
    }

    @Test
    fun `top merchants excludes income`() {
        val state = invoke(listOf(income(500.0, merchant = "EMPLOYER")))
        assertTrue(state.topMerchants.none { it.merchant == "EMPLOYER" })
    }

    // ─── monthly summary ─────────────────────────────────────────────────

    @Test
    fun `monthly summary only counts transactions from the current month`() {
        val state = invoke(listOf(
            expense(100.0, daysAgo = 0),
            expense(500.0, daysAgo = 90) // almost certainly a different month
        ))

        assertEquals(100.0, state.monthlySummary.expense, 0.001)
    }

    @Test
    fun `monthly summary savings rate is computed from income and expense`() {
        val state = invoke(listOf(income(1000.0, daysAgo = 0), expense(400.0, daysAgo = 0)))

        assertEquals(1000.0, state.monthlySummary.income, 0.001)
        assertEquals(400.0, state.monthlySummary.expense, 0.001)
        assertEquals(0.6f, state.monthlySummary.savingsRate, 0.001f)
    }

    @Test
    fun `monthly summary savings rate is zero when there is no income`() {
        val state = invoke(listOf(expense(400.0, daysAgo = 0)))
        assertEquals(0f, state.monthlySummary.savingsRate, 0.001f)
    }

    // ─── weekday breakdown ───────────────────────────────────────────────

    @Test
    fun `weekday breakdown exactly one day is flagged as max and totals match`() {
        val state = invoke(listOf(expense(300.0, daysAgo = 0), expense(100.0, daysAgo = 1)))

        assertEquals(1, state.weekdayBreakdown.count { it.isMax })
        assertEquals(400.0, state.weekdayBreakdown.sumOf { it.amount }, 0.001)
        assertTrue(state.weekdayBreakdown.first { it.isMax }.amount >= 100.0)
    }

    // ─── peak hours ──────────────────────────────────────────────────────

    @Test
    fun `peak hours buckets a morning transaction correctly`() {
        val state = invoke(listOf(expense(200.0, timestamp = timestampAtHour(8))))
        val morning = state.peakHours.first { it.label == "Morning" }
        assertEquals(200.0, morning.amount, 0.001)
        assertEquals(1f, morning.percentage, 0.001f)
    }

    @Test
    fun `peak hours buckets a night transaction correctly`() {
        val state = invoke(listOf(expense(150.0, timestamp = timestampAtHour(23))))
        val night = state.peakHours.first { it.label == "Night" }
        assertEquals(150.0, night.amount, 0.001)
    }

    @Test
    fun `peak hours has all four buckets even when empty`() {
        val state = invoke(emptyList())
        assertEquals(setOf("Morning", "Afternoon", "Evening", "Night"), state.peakHours.map { it.label }.toSet())
    }

    // ─── no-spend streak ─────────────────────────────────────────────────

    @Test
    fun `no spend streak is zero when there was an expense today`() {
        val state = invoke(listOf(expense(50.0, daysAgo = 0)))
        assertEquals(0, state.noSpendStreak)
    }

    @Test
    fun `no spend streak counts days since the last expense`() {
        val state = invoke(listOf(expense(50.0, daysAgo = 3)))
        assertEquals(3, state.noSpendStreak)
    }

    // ─── average transaction size ────────────────────────────────────────

    @Test
    fun `average transaction size divides total expense by expense count`() {
        val state = invoke(listOf(expense(100.0), expense(200.0), expense(300.0)))
        assertEquals(200.0, state.avgTransactionSize, 0.001)
    }

    @Test
    fun `average transaction size excludes income from both sum and count`() {
        val state = invoke(listOf(expense(100.0), income(9000.0)))
        assertEquals(100.0, state.avgTransactionSize, 0.001)
    }

    // ─── calendar heatmap ────────────────────────────────────────────────

    @Test
    fun `calendar heatmap sums amounts landing on the same day`() {
        val today = daysAgo(0)
        val state = invoke(listOf(expense(100.0, daysAgo = 0), expense(50.0, daysAgo = 0)))
        assertEquals(150.0, state.calendarHeatmap.values.sum(), 0.001)
        assertEquals(1, state.calendarHeatmap.size)
    }

    // ─── financial flow history ──────────────────────────────────────────

    @Test
    fun `financial flow history final point equals total running expense`() {
        val state = invoke(listOf(expense(100.0, daysAgo = 2), expense(50.0, daysAgo = 0)))
        assertEquals(150.0, state.expenseTrendHistory.last().y.toDouble(), 0.001)
    }

    @Test
    fun `financial flow history is empty for no transactions`() {
        val state = invoke(emptyList())
        assertTrue(state.expenseTrendHistory.isEmpty())
        assertTrue(state.incomeTrendHistory.isEmpty())
        assertTrue(state.netFlowTrendHistory.isEmpty())
    }

    // ─── subscriptions ───────────────────────────────────────────────────

    @Test
    fun `manual subscriptions are surfaced with full confidence`() = runBlocking {
        stub(
            rangeTransactions = emptyList(),
            subscriptions = listOf(
                SubscriptionEntity(merchant = "NETFLIX", amount = 649.0, category = "ENTERTAINMENT", frequencyDays = 30, nextExpectedDate = daysAgo(-5))
            )
        )
        val state = useCase(TimeRange.from(TimePeriod.THIS_MONTH)).first()

        val manual = state.detectedSubscriptions.first { it.merchant == "NETFLIX" }
        assertEquals(1.0f, manual.confidence, 0.001f)
    }

    @Test
    fun `ignored subscriptions are filtered out of auto detected results`() = runBlocking {
        val subscriptionTxs = listOf(
            expense(100.0, daysAgo = 90, merchant = "GYM"),
            expense(100.0, daysAgo = 60, merchant = "GYM"),
            expense(100.0, daysAgo = 30, merchant = "GYM")
        )
        stub(
            rangeTransactions = subscriptionTxs,
            allTransactions = subscriptionTxs,
            settings = settings().copy(ignoredSubscriptions = setOf("GYM"))
        )
        val state = useCase(TimeRange.from(TimePeriod.THIS_MONTH)).first()

        assertTrue(state.detectedSubscriptions.none { it.merchant.equals("GYM", ignoreCase = true) })
    }

    // ─── spending velocity ───────────────────────────────────────────────

    @Test
    fun `spending velocity current week average is total spend over 7 days`() = runBlocking {
        stub(rangeTransactions = emptyList(), recentExpenses = listOf(expense(70.0, daysAgo = 0)))
        val state = useCase(TimeRange.from(TimePeriod.THIS_MONTH)).first()

        assertEquals(70.0 / 7.0, state.spendingVelocity.currentWeekAvg, 0.001)
    }

    @Test
    fun `transfers are excluded from income, expenses, category breakdown and top merchants`() = runBlocking {
        val transferOut = TransactionEntity(
            amount = 2000.0,
            merchant = "Transfer to Savings",
            currency = "INR",
            category = "TRANSFER",
            timestamp = daysAgo(1),
            rawSms = null,
            isIncome = false
        )
        val transferIn = TransactionEntity(
            amount = 2000.0,
            merchant = "Transfer from Checking",
            currency = "INR",
            category = "TRANSFER",
            timestamp = daysAgo(1),
            rawSms = null,
            isIncome = true
        )
        val realIncome = income(100.0, daysAgo = 2, merchant = "Client")
        val realExpense = expense(50.0, daysAgo = 2, merchant = "Grocery Store", category = "GROCERIES")

        val txList = listOf(transferOut, transferIn, realIncome, realExpense)
        stub(
            rangeTransactions = txList,
            recentExpenses = listOf(realExpense),
            allTransactions = txList
        )

        val state = useCase(TimeRange.from(TimePeriod.THIS_MONTH)).first()

        assertEquals(100.0, state.monthlySummary.income, 0.001)
        assertEquals(50.0, state.monthlySummary.expense, 0.001)
        assertTrue(state.categoryBreakdown.none { it.category.equals("Transfer", ignoreCase = true) })
        assertTrue(state.topMerchants.none { it.merchant.contains("Transfer", ignoreCase = true) })
    }
}
