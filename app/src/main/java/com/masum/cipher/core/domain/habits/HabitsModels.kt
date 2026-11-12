package com.masum.cipher.core.domain.habits

import com.masum.cipher.core.data.local.entity.TransactionEntity

enum class HabitSubjectType { CATEGORY, MERCHANT }

/** Look-back window for the habits screen. [months] == null means "all time". */
enum class HabitsPeriod(val months: Int?) {
    MONTHS_3(3),
    MONTHS_6(6),
    MONTHS_12(12),
    ALL(null)
}

/** A selectable category or merchant, ranked by spend inside the active period. */
data class HabitSubject(
    /** Normalized key used for matching (upper-case category / lower-case merchant). */
    val key: String,
    /** Human readable name (raw category name or the most common merchant spelling). */
    val name: String,
    val total: Double,
    val count: Int
)

data class MonthlyPoint(
    /** First millisecond of the month in the device time zone. */
    val monthStart: Long,
    val amount: Double,
    val count: Int
)

/** Spend aggregated into a bucket (weekday 0 = Monday … 6 = Sunday, or day part 0..3). */
data class HabitBucket(val index: Int, val amount: Double, val count: Int)

/** Language-neutral insight; the UI maps [kind] + args to a localized sentence. */
sealed class HabitInsight {
    /** [percent] of spend happens on Saturday/Sunday. */
    data class WeekendHeavy(val percent: Int) : HabitInsight()

    /** One weekday ([dayIndex] 0 = Monday) carries [percent] of spend. */
    data class PeakWeekday(val dayIndex: Int, val percent: Int) : HabitInsight()

    /** One day part ([partIndex], see [HabitsCalculator.DAY_PART_COUNT]) carries [percent] of spend. */
    data class PeakDayPart(val partIndex: Int, val percent: Int) : HabitInsight()

    /** Average ticket moved by [percent] (signed) in the latest month compared to the earlier ones. */
    data class TicketTrend(val percent: Int) : HabitInsight()

    /** [count] purchases are far above the usual ticket size. */
    data class Outliers(val count: Int) : HabitInsight()
}

data class HabitsData(
    val subjectKey: String,
    val total: Double,
    val count: Int,
    val monthlyAverage: Double,
    val averageTicket: Double,
    val medianTicket: Double,
    val largest: TransactionEntity?,
    val firstTimestamp: Long?,
    val lastTimestamp: Long?,
    /** One entry per calendar month of the window, oldest first (zero-filled). */
    val monthly: List<MonthlyPoint>,
    /** Seven buckets, Monday first. */
    val weekday: List<HabitBucket>,
    /** Four buckets: night, morning, afternoon, evening. */
    val dayParts: List<HabitBucket>,
    /** Average number of days between two purchases, null with fewer than two purchases. */
    val averageGapDays: Double?,
    /** Spend change vs the previous window of the same length (percent). Null when unavailable. */
    val changeVsPreviousPercent: Double?,
    /** Number of calendar months with at least one purchase. */
    val activeMonths: Int,
    /** True when there is enough history for trends and generated insights. */
    val hasEnoughHistory: Boolean,
    val outliers: List<TransactionEntity>,
    val insights: List<HabitInsight>,
    /** Matching transactions in the window, newest first. */
    val transactions: List<TransactionEntity>
) {
    companion object {
        fun empty(subjectKey: String = "") = HabitsData(
            subjectKey = subjectKey,
            total = 0.0,
            count = 0,
            monthlyAverage = 0.0,
            averageTicket = 0.0,
            medianTicket = 0.0,
            largest = null,
            firstTimestamp = null,
            lastTimestamp = null,
            monthly = emptyList(),
            weekday = emptyList(),
            dayParts = emptyList(),
            averageGapDays = null,
            changeVsPreviousPercent = null,
            activeMonths = 0,
            hasEnoughHistory = false,
            outliers = emptyList(),
            insights = emptyList(),
            transactions = emptyList()
        )
    }
}
