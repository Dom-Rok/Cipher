package com.masum.cipher.core.domain.habits

import com.masum.cipher.core.data.local.entity.TransactionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.concurrent.TimeUnit

class HabitsCalculatorTest {

    /** Fixed "now": 15 June 2026, 12:00 local time. */
    private val now: Long = Calendar.getInstance().apply {
        clear()
        set(2026, Calendar.JUNE, 15, 12, 0, 0)
    }.timeInMillis

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, 0, 0)
        }.timeInMillis

    private fun tx(
        amount: Double,
        timestamp: Long,
        merchant: String = "Cafe",
        category: String = "FOOD",
        isIncome: Boolean = false
    ) = TransactionEntity(
        amount = amount,
        merchant = merchant,
        currency = "EUR",
        timestamp = timestamp,
        category = category,
        rawSms = null,
        isIncome = isIncome
    )

    private fun compute(
        txs: List<TransactionEntity>,
        key: String = "FOOD",
        type: HabitSubjectType = HabitSubjectType.CATEGORY,
        period: HabitsPeriod = HabitsPeriod.MONTHS_3
    ) = HabitsCalculator.compute(txs, type, key, period, now)

    @Test
    fun `empty when subject has no transactions`() {
        val data = compute(listOf(tx(10.0, at(2026, Calendar.JUNE, 1), category = "OTHERS")))
        assertEquals(0, data.count)
        assertFalse(data.hasEnoughHistory)
        assertTrue(data.monthly.isEmpty())
    }

    @Test
    fun `income and transfers are ignored`() {
        val data = compute(
            listOf(
                tx(10.0, at(2026, Calendar.JUNE, 1)),
                tx(500.0, at(2026, Calendar.JUNE, 2), isIncome = true),
                tx(200.0, at(2026, Calendar.JUNE, 3), category = "TRANSFER")
            )
        )
        assertEquals(1, data.count)
        assertEquals(10.0, data.total, 0.001)
        assertTrue(HabitsCalculator.subjects(
            listOf(tx(200.0, at(2026, Calendar.JUNE, 3), category = "TRANSFER")),
            HabitSubjectType.CATEGORY, HabitsPeriod.ALL, now
        ).isEmpty())
    }

    @Test
    fun `mean and median ticket`() {
        val data = compute(
            listOf(
                tx(10.0, at(2026, Calendar.JUNE, 1)),
                tx(20.0, at(2026, Calendar.JUNE, 2)),
                tx(90.0, at(2026, Calendar.JUNE, 3))
            )
        )
        assertEquals(120.0, data.total, 0.001)
        assertEquals(40.0, data.averageTicket, 0.001)
        assertEquals(20.0, data.medianTicket, 0.001)
        assertEquals(90.0, data.largest!!.amount, 0.001)
    }

    @Test
    fun `monthly series is zero filled across the window`() {
        val data = compute(
            listOf(
                tx(30.0, at(2026, Calendar.APRIL, 10)),
                tx(60.0, at(2026, Calendar.JUNE, 10))
            )
        )
        // April, May, June
        assertEquals(3, data.monthly.size)
        assertEquals(listOf(30.0, 0.0, 60.0), data.monthly.map { it.amount })
        assertEquals(30.0, data.monthlyAverage, 0.001)
        assertEquals(2, data.activeMonths)
    }

    @Test
    fun `transactions before the window are excluded`() {
        val data = compute(
            listOf(
                tx(100.0, at(2026, Calendar.JANUARY, 10)),
                tx(10.0, at(2026, Calendar.JUNE, 10))
            )
        )
        assertEquals(1, data.count)
        assertEquals(10.0, data.total, 0.001)
    }

    @Test
    fun `all time window starts at the first purchase month`() {
        val data = compute(
            listOf(
                tx(10.0, at(2026, Calendar.JANUARY, 10)),
                tx(10.0, at(2026, Calendar.JUNE, 10))
            ),
            period = HabitsPeriod.ALL
        )
        assertEquals(6, data.monthly.size)
        assertNull(data.changeVsPreviousPercent)
    }

    @Test
    fun `change vs previous window`() {
        val data = compute(
            listOf(
                // previous 3 months: Jan-Mar -> 100
                tx(100.0, at(2026, Calendar.FEBRUARY, 10)),
                // current window Apr-Jun -> 150
                tx(150.0, at(2026, Calendar.MAY, 10))
            )
        )
        assertEquals(50.0, data.changeVsPreviousPercent!!, 0.001)
    }

    @Test
    fun `change is null without previous spend`() {
        val data = compute(listOf(tx(150.0, at(2026, Calendar.MAY, 10))))
        assertNull(data.changeVsPreviousPercent)
    }

    @Test
    fun `weekday buckets are monday first`() {
        // 15 June 2026 is a Monday, 14 June 2026 a Sunday
        val data = compute(
            listOf(
                tx(10.0, at(2026, Calendar.JUNE, 15)),
                tx(30.0, at(2026, Calendar.JUNE, 14))
            )
        )
        assertEquals(10.0, data.weekday[0].amount, 0.001)
        assertEquals(30.0, data.weekday[6].amount, 0.001)
    }

    @Test
    fun `day parts bucket by hour`() {
        val data = compute(
            listOf(
                tx(1.0, at(2026, Calendar.JUNE, 10, hour = 2)),
                tx(2.0, at(2026, Calendar.JUNE, 10, hour = 8)),
                tx(4.0, at(2026, Calendar.JUNE, 10, hour = 14)),
                tx(8.0, at(2026, Calendar.JUNE, 10, hour = 23))
            )
        )
        assertEquals(listOf(1.0, 2.0, 4.0, 8.0), data.dayParts.map { it.amount })
    }

    @Test
    fun `average gap between purchases`() {
        val data = compute(
            listOf(
                tx(10.0, at(2026, Calendar.JUNE, 1)),
                tx(10.0, at(2026, Calendar.JUNE, 5)),
                tx(10.0, at(2026, Calendar.JUNE, 9))
            )
        )
        assertEquals(4.0, data.averageGapDays!!, 0.01)
    }

    @Test
    fun `single purchase has no gap`() {
        assertNull(compute(listOf(tx(10.0, at(2026, Calendar.JUNE, 1)))).averageGapDays)
    }

    @Test
    fun `outliers are flagged against the median`() {
        val txs = (1..5).map { tx(10.0, at(2026, Calendar.JUNE, it)) } +
            tx(100.0, at(2026, Calendar.JUNE, 8))
        val data = compute(txs)
        assertEquals(1, data.outliers.size)
        assertEquals(100.0, data.outliers[0].amount, 0.001)
    }

    @Test
    fun `no outliers with too few purchases`() {
        val data = compute(
            listOf(tx(10.0, at(2026, Calendar.JUNE, 1)), tx(500.0, at(2026, Calendar.JUNE, 2)))
        )
        assertTrue(data.outliers.isEmpty())
    }

    @Test
    fun `insights need enough history`() {
        val oneMonth = (1..6).map { tx(10.0, at(2026, Calendar.JUNE, it)) }
        val data = compute(oneMonth)
        assertFalse(data.hasEnoughHistory)
        assertTrue(data.insights.isEmpty())
    }

    @Test
    fun `weekend heavy insight`() {
        // Saturdays/Sundays of April and May 2026
        val weekendDays = listOf(
            at(2026, Calendar.APRIL, 4), at(2026, Calendar.APRIL, 5),
            at(2026, Calendar.MAY, 2), at(2026, Calendar.MAY, 3)
        )
        val data = compute(weekendDays.map { tx(20.0, it) } + tx(10.0, at(2026, Calendar.MAY, 6)))
        assertTrue(data.hasEnoughHistory)
        val weekend = data.insights.filterIsInstance<HabitInsight.WeekendHeavy>().singleOrNull()
        assertNotNull(weekend)
        assertEquals(89, weekend!!.percent)
    }

    @Test
    fun `merchant matching ignores case and whitespace`() {
        val txs = listOf(
            tx(10.0, at(2026, Calendar.JUNE, 1), merchant = "Lidl"),
            tx(10.0, at(2026, Calendar.JUNE, 2), merchant = " LIDL "),
            tx(10.0, at(2026, Calendar.JUNE, 3), merchant = "Tesco")
        )
        val data = compute(txs, key = "lidl", type = HabitSubjectType.MERCHANT)
        assertEquals(2, data.count)
    }

    @Test
    fun `subjects are ranked by spend and respect the window`() {
        val txs = listOf(
            tx(10.0, at(2026, Calendar.JUNE, 1), category = "FOOD"),
            tx(50.0, at(2026, Calendar.JUNE, 2), category = "SHOPPING"),
            tx(999.0, at(2025, Calendar.JANUARY, 2), category = "TRAVEL")
        )
        val subjects = HabitsCalculator.subjects(txs, HabitSubjectType.CATEGORY, HabitsPeriod.MONTHS_3, now)
        assertEquals(listOf("SHOPPING", "FOOD"), subjects.map { it.key })
    }

    @Test
    fun `window start for months`() {
        val start = HabitsCalculator.windowStart(HabitsPeriod.MONTHS_3, now)
        val cal = Calendar.getInstance().apply { timeInMillis = start }
        assertEquals(Calendar.APRIL, cal.get(Calendar.MONTH))
        assertEquals(1, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0L, HabitsCalculator.windowStart(HabitsPeriod.ALL, now))
        assertTrue(TimeUnit.MILLISECONDS.toDays(now - start) in 60L..120L)
    }
}
