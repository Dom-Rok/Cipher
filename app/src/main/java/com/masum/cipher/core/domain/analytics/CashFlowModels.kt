package com.masum.cipher.core.domain.analytics

/**
 * Income, spending and money moved into savings for some window.
 *
 * Transfers between the user's own accounts are never income or spending. Transfers that land in a
 * savings or investment account are reported separately as [movedToSavings] (net of withdrawals).
 */
data class CashFlowTotals(
    val income: Double,
    val expense: Double,
    val movedToSavings: Double
) {
    /** What was left of the income after spending. Negative when spending exceeded income. */
    val net: Double get() = income - expense

    /** Share of income that was not spent (-1..1), null when there was no income. */
    val savingsRate: Float?
        get() = if (income > 0.0) (net / income).toFloat().coerceIn(-1f, 1f) else null

    companion object {
        val EMPTY = CashFlowTotals(0.0, 0.0, 0.0)
    }
}

data class MonthCashFlow(
    /** First millisecond of the month in the device time zone. */
    val monthStart: Long,
    val totals: CashFlowTotals
)

/** One expected recurring charge between now and the end of the month. */
data class UpcomingCharge(
    val merchant: String,
    val amount: Double,
    val date: Long
)

/** Projection of this month's spending from the pace so far plus the recurring charges still to come. */
data class MonthForecast(
    val monthStart: Long,
    val daysInMonth: Int,
    /** Days of the month that have started, today included. */
    val daysElapsed: Int,
    val spentSoFar: Double,
    /** Part of [spentSoFar] that is fixed (bills, rent, subscriptions); it is not extrapolated. */
    val fixedSoFar: Double,
    /** Average variable spend per elapsed day. */
    val variableDailyPace: Double,
    val upcomingCharges: List<UpcomingCharge>,
    val projectedTotal: Double,
    val incomeSoFar: Double,
    /** Spending of the whole previous month, used as a reference when no budget is set. */
    val previousMonthTotal: Double
) {
    val daysRemaining: Int get() = (daysInMonth - daysElapsed).coerceAtLeast(0)
    val upcomingTotal: Double get() = upcomingCharges.sumOf { it.amount }
}

/** Year to date compared with the same part of the previous year. */
data class YearOverYear(
    val year: Int,
    val current: CashFlowTotals,
    val previous: CashFlowTotals
)

data class FixedSpendItem(
    val label: String,
    val amount: Double,
    val count: Int
)

data class FixedVsVariable(
    val fixedTotal: Double,
    val variableTotal: Double,
    /** Largest fixed payees, biggest first. */
    val topFixed: List<FixedSpendItem>
) {
    val total: Double get() = fixedTotal + variableTotal

    /** Fixed share of spending (0..1). */
    val fixedShare: Float get() = if (total > 0.0) (fixedTotal / total).toFloat() else 0f

    companion object {
        val EMPTY = FixedVsVariable(0.0, 0.0, emptyList())
    }
}

data class CashFlowInsights(
    /** Totals for the selected time range. */
    val selectedRange: CashFlowTotals = CashFlowTotals.EMPTY,
    /** Average savings rate over the completed months in [months] that had income. */
    val averageSavingsRate: Float? = null,
    /** Always the current month, whatever range is selected. Null when there is no data yet. */
    val forecast: MonthForecast? = null,
    /** The last [CashFlowCalculator.COMPARISON_MONTHS] months, oldest first, current month last. */
    val months: List<MonthCashFlow> = emptyList(),
    /** Null when there is nothing recorded in the previous year to compare with. */
    val yearOverYear: YearOverYear? = null,
    /** Split of the selected range's spending. */
    val fixedVsVariable: FixedVsVariable = FixedVsVariable.EMPTY
)
