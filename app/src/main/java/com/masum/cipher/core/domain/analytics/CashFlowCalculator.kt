package com.masum.cipher.core.domain.analytics

import com.masum.cipher.core.data.local.entity.TransactionEntity
import com.masum.cipher.core.domain.SubscriptionDetector
import com.masum.cipher.core.domain.habits.HabitsCalculator
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Pure, side-effect free aggregation behind the savings rate, month-end forecast, month-by-month
 * comparison and fixed vs. variable cards on the Insights screen.
 *
 * Spending follows [HabitsCalculator.isExpense] (no income, no TRANSFER rows) so the numbers match
 * the rest of the app.
 */
object CashFlowCalculator {

    const val COMPARISON_MONTHS = 12

    /** Category words that mark a payment as fixed (rent, bills and similar obligations). */
    private val FIXED_CATEGORY_WORDS = setOf(
        "bill", "bills", "utility", "utilities", "rent", "mortgage", "insurance", "loan", "loans", "housing"
    )
    private val NON_LETTERS = Regex("[^\\p{L}]+")

    fun compute(
        transactions: List<TransactionEntity>,
        rangeStart: Long,
        rangeEnd: Long,
        recurring: List<SubscriptionDetector.Subscription>,
        savingsAccountIds: Set<Long>,
        now: Long = System.currentTimeMillis()
    ): CashFlowInsights {
        val recurringMerchants = recurring.map { it.merchant.trim().uppercase() }.toSet()
        val inRange = transactions.filter { it.timestamp in rangeStart..rangeEnd }
        val months = monthly(transactions, savingsAccountIds, now)
        val completedRates = months.dropLast(1).mapNotNull { it.totals.savingsRate }

        return CashFlowInsights(
            selectedRange = totals(inRange, savingsAccountIds),
            averageSavingsRate = if (completedRates.isNotEmpty()) completedRates.average().toFloat() else null,
            forecast = forecast(transactions, recurring, recurringMerchants, now),
            months = months,
            yearOverYear = yearOverYear(transactions, savingsAccountIds, now),
            fixedVsVariable = fixedVsVariable(inRange, recurringMerchants)
        )
    }

    fun isIncome(tx: TransactionEntity): Boolean = tx.isIncome && !isTransfer(tx)

    /** Bills, rent-like categories and payees the app knows as recurring (subscriptions). */
    fun isFixed(tx: TransactionEntity, recurringMerchants: Set<String>): Boolean {
        if (recurringMerchants.contains(tx.merchant.trim().uppercase())) return true
        return tx.category.lowercase().split(NON_LETTERS).any { it in FIXED_CATEGORY_WORDS }
    }

    fun totals(transactions: List<TransactionEntity>, savingsAccountIds: Set<Long>): CashFlowTotals {
        var income = 0.0
        var expense = 0.0
        var moved = 0.0
        transactions.forEach { tx ->
            when {
                isTransfer(tx) -> if (tx.accountId != null && tx.accountId in savingsAccountIds) {
                    moved += if (tx.isIncome) tx.amount else -tx.amount
                }
                tx.isIncome -> income += tx.amount
                else -> expense += tx.amount
            }
        }
        return CashFlowTotals(income, expense, moved)
    }

    /** The last [count] calendar months up to and including the current one, oldest first. */
    fun monthly(
        transactions: List<TransactionEntity>,
        savingsAccountIds: Set<Long>,
        now: Long,
        count: Int = COMPARISON_MONTHS
    ): List<MonthCashFlow> {
        val currentMonth = monthStart(now)
        val firstMonth = addMonths(currentMonth, -(count - 1))
        val byMonth = transactions
            .filter { it.timestamp >= firstMonth && it.timestamp < addMonths(currentMonth, 1) }
            .groupBy { monthStart(it.timestamp) }
        return (0 until count).map { offset ->
            val month = addMonths(firstMonth, offset)
            MonthCashFlow(month, totals(byMonth[month].orEmpty(), savingsAccountIds))
        }
    }

    fun forecast(
        transactions: List<TransactionEntity>,
        recurring: List<SubscriptionDetector.Subscription>,
        recurringMerchants: Set<String>,
        now: Long
    ): MonthForecast? {
        val monthStart = monthStart(now)
        val nextMonthStart = addMonths(monthStart, 1)
        val previousMonthStart = addMonths(monthStart, -1)
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val daysElapsed = cal.get(Calendar.DAY_OF_MONTH)

        val thisMonth = transactions.filter { it.timestamp in monthStart until nextMonthStart }
        val expenses = thisMonth.filter { HabitsCalculator.isExpense(it) }
        val previousMonthTotal = transactions
            .filter { it.timestamp in previousMonthStart until monthStart && HabitsCalculator.isExpense(it) }
            .sumOf { it.amount }
        if (expenses.isEmpty() && recurring.isEmpty() && previousMonthTotal == 0.0) return null

        val spentSoFar = expenses.sumOf { it.amount }
        val fixedSoFar = expenses.filter { isFixed(it, recurringMerchants) }.sumOf { it.amount }
        val pace = (spentSoFar - fixedSoFar) / daysElapsed
        val upcoming = upcomingCharges(recurring, monthStart, nextMonthStart, now)
        val daysRemaining = (daysInMonth - daysElapsed).coerceAtLeast(0)

        return MonthForecast(
            monthStart = monthStart,
            daysInMonth = daysInMonth,
            daysElapsed = daysElapsed,
            spentSoFar = spentSoFar,
            fixedSoFar = fixedSoFar,
            variableDailyPace = pace,
            upcomingCharges = upcoming,
            projectedTotal = spentSoFar + pace * daysRemaining + upcoming.sumOf { it.amount },
            incomeSoFar = thisMonth.filter { isIncome(it) }.sumOf { it.amount },
            previousMonthTotal = previousMonthTotal
        )
    }

    /**
     * Recurring charges expected after [now] and before the month ends. A charge that is overdue by
     * less than one cycle and fell in this month is still expected; older ones are treated as
     * stopped.
     */
    fun upcomingCharges(
        recurring: List<SubscriptionDetector.Subscription>,
        monthStart: Long,
        nextMonthStart: Long,
        now: Long
    ): List<UpcomingCharge> {
        val result = mutableListOf<UpcomingCharge>()
        recurring.forEach { sub ->
            if (sub.frequencyDays <= 0 || sub.amount <= 0.0) return@forEach
            val step = TimeUnit.DAYS.toMillis(sub.frequencyDays.toLong())
            var next = sub.nextExpectedDate
            if (next < now - step) return@forEach
            if (next <= now) {
                if (next >= monthStart) result += UpcomingCharge(sub.merchant, sub.amount, next)
                while (next <= now) next += step
            }
            while (next < nextMonthStart) {
                result += UpcomingCharge(sub.merchant, sub.amount, next)
                next += step
            }
        }
        return result.sortedBy { it.date }
    }

    /** Year to date against the same days of the previous year; null without previous-year data. */
    fun yearOverYear(
        transactions: List<TransactionEntity>,
        savingsAccountIds: Set<Long>,
        now: Long
    ): YearOverYear? {
        val yearStart = Calendar.getInstance().apply {
            timeInMillis = monthStart(now)
            set(Calendar.MONTH, Calendar.JANUARY)
        }
        val year = yearStart.get(Calendar.YEAR)
        val currentStart = yearStart.timeInMillis
        val previousStart = Calendar.getInstance().apply { timeInMillis = currentStart; add(Calendar.YEAR, -1) }.timeInMillis
        val previousEnd = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.YEAR, -1) }.timeInMillis

        val previous = transactions.filter { it.timestamp in previousStart..previousEnd }
        if (previous.none { !isTransfer(it) }) return null
        val current = transactions.filter { it.timestamp in currentStart..now }
        return YearOverYear(year, totals(current, savingsAccountIds), totals(previous, savingsAccountIds))
    }

    fun fixedVsVariable(
        transactions: List<TransactionEntity>,
        recurringMerchants: Set<String>,
        topCount: Int = 5
    ): FixedVsVariable {
        val (fixed, variable) = transactions
            .filter { HabitsCalculator.isExpense(it) }
            .partition { isFixed(it, recurringMerchants) }
        val top = fixed
            .groupBy { it.merchant.trim().uppercase() }
            .map { (_, txs) ->
                val label = txs.groupingBy { it.merchant.trim().ifEmpty { "Unknown" } }
                    .eachCount().maxByOrNull { it.value }?.key ?: "Unknown"
                FixedSpendItem(label, txs.sumOf { it.amount }, txs.size)
            }
            .sortedByDescending { it.amount }
            .take(topCount)
        return FixedVsVariable(fixed.sumOf { it.amount }, variable.sumOf { it.amount }, top)
    }

    private fun isTransfer(tx: TransactionEntity): Boolean = tx.category.equals("TRANSFER", ignoreCase = true)

    private fun monthStart(timestamp: Long): Long = Calendar.getInstance().apply {
        timeInMillis = timestamp
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun addMonths(timestamp: Long, months: Int): Long = Calendar.getInstance().apply {
        timeInMillis = timestamp
        add(Calendar.MONTH, months)
    }.timeInMillis
}
