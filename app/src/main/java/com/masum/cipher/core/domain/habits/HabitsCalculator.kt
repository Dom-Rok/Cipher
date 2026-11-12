package com.masum.cipher.core.domain.habits

import com.masum.cipher.core.data.local.entity.TransactionEntity
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure, side-effect free aggregation behind the "Spending habits" screen.
 *
 * Only real expenses count: income and TRANSFER rows are ignored, so moving money between the
 * user's own accounts never shows up as a habit.
 */
object HabitsCalculator {

    const val DAY_PART_COUNT = 4

    /** A purchase is flagged as an outlier when it exceeds the median ticket by this factor. */
    private const val OUTLIER_FACTOR = 2.5
    private const val MIN_TX_FOR_OUTLIERS = 5
    private const val MIN_TX_FOR_INSIGHTS = 5
    private const val MIN_ACTIVE_MONTHS = 2
    private const val MAX_OUTLIERS = 5

    fun isExpense(tx: TransactionEntity): Boolean =
        !tx.isIncome && !tx.category.equals("TRANSFER", ignoreCase = true)

    fun keyFor(type: HabitSubjectType, tx: TransactionEntity): String = when (type) {
        HabitSubjectType.CATEGORY -> tx.category.trim().uppercase()
        HabitSubjectType.MERCHANT -> tx.merchant.trim().ifEmpty { "Unknown" }.lowercase()
    }

    /** Subjects with spend inside [period], biggest first. */
    fun subjects(
        transactions: List<TransactionEntity>,
        type: HabitSubjectType,
        period: HabitsPeriod,
        now: Long = System.currentTimeMillis()
    ): List<HabitSubject> {
        val start = windowStart(period, now)
        return transactions.asSequence()
            .filter { isExpense(it) && it.timestamp >= start }
            .groupBy { keyFor(type, it) }
            .map { (key, txs) ->
                val name = when (type) {
                    HabitSubjectType.CATEGORY -> txs.first().category.trim()
                    HabitSubjectType.MERCHANT -> txs
                        .groupingBy { it.merchant.trim().ifEmpty { "Unknown" } }
                        .eachCount()
                        .maxByOrNull { it.value }?.key ?: key
                }
                HabitSubject(key = key, name = name, total = txs.sumOf { it.amount }, count = txs.size)
            }
            .sortedByDescending { it.total }
            .toList()
    }

    fun compute(
        transactions: List<TransactionEntity>,
        type: HabitSubjectType,
        subjectKey: String,
        period: HabitsPeriod,
        now: Long = System.currentTimeMillis()
    ): HabitsData {
        val subjectTxs = transactions.filter { isExpense(it) && keyFor(type, it) == subjectKey }
        if (subjectTxs.isEmpty()) return HabitsData.empty(subjectKey)

        val windowStart = windowStart(period, now)
        val txs = subjectTxs.filter { it.timestamp >= windowStart }.sortedByDescending { it.timestamp }
        if (txs.isEmpty()) return HabitsData.empty(subjectKey)

        val total = txs.sumOf { it.amount }
        val sortedAmounts = txs.map { it.amount }.sorted()
        val median = median(sortedAmounts)

        // --- monthly series ---------------------------------------------------------------
        val firstTs = txs.minOf { it.timestamp }
        val lastTs = txs.maxOf { it.timestamp }
        val seriesStart = if (period.months == null) monthStart(firstTs) else windowStart
        val monthly = buildMonthly(txs, seriesStart, now)
        val activeMonths = monthly.count { it.count > 0 }
        val monthlyAverage = if (monthly.isEmpty()) 0.0 else total / monthly.size

        // --- buckets ------------------------------------------------------------------------
        val weekdayAmounts = DoubleArray(7)
        val weekdayCounts = IntArray(7)
        val partAmounts = DoubleArray(DAY_PART_COUNT)
        val partCounts = IntArray(DAY_PART_COUNT)
        val cal = Calendar.getInstance()
        txs.forEach { tx ->
            cal.timeInMillis = tx.timestamp
            val wd = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Monday = 0 … Sunday = 6
            val part = cal.get(Calendar.HOUR_OF_DAY) / 6
            weekdayAmounts[wd] += tx.amount
            weekdayCounts[wd]++
            partAmounts[part] += tx.amount
            partCounts[part]++
        }
        val weekday = (0 until 7).map { HabitBucket(it, weekdayAmounts[it], weekdayCounts[it]) }
        val dayParts = (0 until DAY_PART_COUNT).map { HabitBucket(it, partAmounts[it], partCounts[it]) }

        // --- frequency ------------------------------------------------------------------------
        val gap = if (txs.size >= 2) {
            val ts = txs.map { it.timestamp }.sorted()
            val diffs = ts.zipWithNext { a, b -> b - a }
            diffs.average() / TimeUnit.DAYS.toMillis(1).toDouble()
        } else null

        // --- change vs previous window ----------------------------------------------------------
        val change = period.months?.let { months ->
            val prevStart = addMonths(windowStart, -months)
            val prevTotal = subjectTxs
                .filter { it.timestamp in prevStart until windowStart }
                .sumOf { it.amount }
            if (prevTotal > 0.0) (total - prevTotal) / prevTotal * 100.0 else null
        }

        // --- outliers ---------------------------------------------------------------------------
        val outliers = if (txs.size >= MIN_TX_FOR_OUTLIERS && median > 0.0) {
            txs.filter { it.amount > median * OUTLIER_FACTOR }
                .sortedByDescending { it.amount }
                .take(MAX_OUTLIERS)
        } else emptyList()

        val hasEnoughHistory = activeMonths >= MIN_ACTIVE_MONTHS && txs.size >= MIN_TX_FOR_INSIGHTS

        val insights = if (hasEnoughHistory) {
            buildInsights(txs, total, weekday, dayParts, monthly, outliers)
        } else emptyList()

        return HabitsData(
            subjectKey = subjectKey,
            total = total,
            count = txs.size,
            monthlyAverage = monthlyAverage,
            averageTicket = total / txs.size,
            medianTicket = median,
            largest = txs.maxByOrNull { it.amount },
            firstTimestamp = firstTs,
            lastTimestamp = lastTs,
            monthly = monthly,
            weekday = weekday,
            dayParts = dayParts,
            averageGapDays = gap,
            changeVsPreviousPercent = change,
            activeMonths = activeMonths,
            hasEnoughHistory = hasEnoughHistory,
            outliers = outliers,
            insights = insights,
            transactions = txs
        )
    }

    private fun buildInsights(
        txs: List<TransactionEntity>,
        total: Double,
        weekday: List<HabitBucket>,
        dayParts: List<HabitBucket>,
        monthly: List<MonthlyPoint>,
        outliers: List<TransactionEntity>
    ): List<HabitInsight> {
        val result = mutableListOf<HabitInsight>()
        if (total <= 0.0) return result

        val weekendShare = (weekday[5].amount + weekday[6].amount) / total
        if (weekendShare >= 0.5) {
            result += HabitInsight.WeekendHeavy((weekendShare * 100).roundToInt())
        } else {
            val top = weekday.maxByOrNull { it.amount }
            if (top != null && top.amount / total >= 0.35) {
                result += HabitInsight.PeakWeekday(top.index, (top.amount / total * 100).roundToInt())
            }
        }

        val topPart = dayParts.maxByOrNull { it.amount }
        if (topPart != null && topPart.amount / total >= 0.5) {
            result += HabitInsight.PeakDayPart(topPart.index, (topPart.amount / total * 100).roundToInt())
        }

        val latest = monthly.lastOrNull { it.count > 0 }
        if (latest != null) {
            val latestTxs = txs.filter { it.timestamp >= latest.monthStart }
            val earlierTxs = txs.filter { it.timestamp < latest.monthStart }
            if (latestTxs.size >= 2 && earlierTxs.size >= 3) {
                val latestAvg = latestTxs.sumOf { it.amount } / latestTxs.size
                val earlierAvg = earlierTxs.sumOf { it.amount } / earlierTxs.size
                if (earlierAvg > 0.0) {
                    val pct = ((latestAvg - earlierAvg) / earlierAvg * 100).roundToInt()
                    if (abs(pct) >= 15) result += HabitInsight.TicketTrend(pct)
                }
            }
        }

        if (outliers.isNotEmpty()) result += HabitInsight.Outliers(outliers.size)
        return result
    }

    private fun buildMonthly(
        txs: List<TransactionEntity>,
        seriesStart: Long,
        now: Long
    ): List<MonthlyPoint> {
        val amounts = HashMap<Long, Double>()
        val counts = HashMap<Long, Int>()
        txs.forEach { tx ->
            val key = monthStart(tx.timestamp)
            amounts[key] = (amounts[key] ?: 0.0) + tx.amount
            counts[key] = (counts[key] ?: 0) + 1
        }
        val result = mutableListOf<MonthlyPoint>()
        val lastMonth = maxOf(monthStart(now), txs.maxOf { monthStart(it.timestamp) })
        var cursor = monthStart(seriesStart)
        while (cursor <= lastMonth) {
            result += MonthlyPoint(cursor, amounts[cursor] ?: 0.0, counts[cursor] ?: 0)
            cursor = addMonths(cursor, 1)
        }
        return result
    }

    /** Start of the window; 0 for ALL. */
    fun windowStart(period: HabitsPeriod, now: Long): Long {
        val months = period.months ?: return 0L
        return addMonths(monthStart(now), -(months - 1))
    }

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

    private fun median(sorted: List<Double>): Double {
        if (sorted.isEmpty()) return 0.0
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }
}
