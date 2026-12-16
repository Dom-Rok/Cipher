package com.masum.cipher.core.domain.analytics

import com.masum.cipher.core.data.local.entity.TransactionEntity
import com.masum.cipher.core.domain.SubscriptionDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CashFlowCalculatorTest {

    /** Fixed "now": 10 June 2026, 12:00 local time (June has 30 days). */
    private val now: Long = at(2026, Calendar.JUNE, 10)

    private val checkingId = 1L
    private val savingsId = 2L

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
        isIncome: Boolean = false,
        accountId: Long? = checkingId
    ) = TransactionEntity(
        amount = amount,
        merchant = merchant,
        currency = "EUR",
        timestamp = timestamp,
        category = category,
        rawSms = null,
        isIncome = isIncome,
        accountId = accountId
    )

    private fun transfer(amount: Double, timestamp: Long, from: Long, to: Long) = listOf(
        tx(amount, timestamp, merchant = "Transfer", category = "TRANSFER", accountId = from),
        tx(amount, timestamp + 1, merchant = "Transfer", category = "TRANSFER", isIncome = true, accountId = to)
    )

    private fun sub(merchant: String, amount: Double, next: Long, frequencyDays: Int = 30) =
        SubscriptionDetector.Subscription(
            merchant = merchant,
            amount = amount,
            category = "ENTERTAINMENT",
            frequencyDays = frequencyDays,
            lastDate = 0L,
            nextExpectedDate = next,
            confidence = 1f
        )

    // ─── savings rate ───────────────────────────────────────────────────

    @Test
    fun `savings rate ignores transfers and reports money moved to savings separately`() {
        val txs = listOf(
            tx(2000.0, at(2026, Calendar.JUNE, 1), merchant = "Employer", category = "INCOME", isIncome = true),
            tx(500.0, at(2026, Calendar.JUNE, 2))
        ) + transfer(300.0, at(2026, Calendar.JUNE, 3), from = checkingId, to = savingsId) +
            transfer(50.0, at(2026, Calendar.JUNE, 4), from = savingsId, to = checkingId)

        val totals = CashFlowCalculator.totals(txs, setOf(savingsId))

        assertEquals(2000.0, totals.income, 0.001)
        assertEquals(500.0, totals.expense, 0.001)
        assertEquals(1500.0, totals.net, 0.001)
        assertEquals(0.75f, totals.savingsRate!!, 0.001f)
        assertEquals(250.0, totals.movedToSavings, 0.001)
    }

    @Test
    fun `savings rate is null without income and negative when overspending`() {
        assertNull(CashFlowCalculator.totals(listOf(tx(10.0, now)), emptySet()).savingsRate)

        val over = CashFlowCalculator.totals(
            listOf(tx(100.0, now, isIncome = true, category = "INCOME"), tx(150.0, now)),
            emptySet()
        )
        assertEquals(-0.5f, over.savingsRate!!, 0.001f)
    }

    // ─── month by month ─────────────────────────────────────────────────

    @Test
    fun `monthly series covers twelve months ending with the current one`() {
        val txs = listOf(
            tx(100.0, at(2026, Calendar.JUNE, 5)),
            tx(40.0, at(2026, Calendar.APRIL, 20)),
            tx(1000.0, at(2026, Calendar.APRIL, 1), isIncome = true, category = "INCOME"),
            tx(999.0, at(2025, Calendar.MAY, 31)) // outside the 12-month window
        )

        val months = CashFlowCalculator.monthly(txs, emptySet(), now)

        assertEquals(12, months.size)
        assertEquals(at(2025, Calendar.JULY, 1, 0), months.first().monthStart)
        assertEquals(at(2026, Calendar.JUNE, 1, 0), months.last().monthStart)
        assertEquals(100.0, months.last().totals.expense, 0.001)
        val april = months[months.size - 3]
        assertEquals(1000.0, april.totals.income, 0.001)
        assertEquals(40.0, april.totals.expense, 0.001)
        assertEquals(0.0, months.sumOf { it.totals.expense } - 140.0, 0.001)
    }

    @Test
    fun `year over year compares the same part of both years`() {
        val txs = listOf(
            tx(100.0, at(2026, Calendar.MARCH, 1)),
            tx(80.0, at(2025, Calendar.MARCH, 1)),
            tx(500.0, at(2025, Calendar.JULY, 1)) // after "same day last year", not compared
        )

        val yoy = CashFlowCalculator.yearOverYear(txs, emptySet(), now)

        assertNotNull(yoy)
        assertEquals(2026, yoy!!.year)
        assertEquals(100.0, yoy.current.expense, 0.001)
        assertEquals(80.0, yoy.previous.expense, 0.001)
    }

    @Test
    fun `year over year is null without data last year`() {
        assertNull(CashFlowCalculator.yearOverYear(listOf(tx(10.0, now)), emptySet(), now))
    }

    // ─── forecast ───────────────────────────────────────────────────────

    @Test
    fun `forecast extrapolates variable spending and adds recurring charges still due`() {
        val txs = listOf(
            tx(200.0, at(2026, Calendar.JUNE, 3)), // variable
            tx(600.0, at(2026, Calendar.JUNE, 1), merchant = "Landlord", category = "Rent"), // fixed, not extrapolated
            tx(900.0, at(2026, Calendar.MAY, 15))
        )
        val recurring = listOf(
            sub("Netflix", 12.0, next = at(2026, Calendar.JUNE, 20)),
            sub("Gym", 30.0, next = at(2026, Calendar.JULY, 2)), // next month
            sub("Old service", 5.0, next = at(2026, Calendar.MARCH, 1)) // stale
        )

        val forecast = CashFlowCalculator.forecast(txs, recurring, setOf("NETFLIX", "GYM"), now)!!

        assertEquals(30, forecast.daysInMonth)
        assertEquals(10, forecast.daysElapsed)
        assertEquals(800.0, forecast.spentSoFar, 0.001)
        assertEquals(600.0, forecast.fixedSoFar, 0.001)
        assertEquals(20.0, forecast.variableDailyPace, 0.001)
        assertEquals(listOf("Netflix"), forecast.upcomingCharges.map { it.merchant })
        // 800 so far + 20/day * 20 days + 12 Netflix
        assertEquals(1212.0, forecast.projectedTotal, 0.001)
        assertEquals(900.0, forecast.previousMonthTotal, 0.001)
    }

    @Test
    fun `weekly recurring charges are counted once per remaining week`() {
        val charges = CashFlowCalculator.upcomingCharges(
            listOf(sub("Lunch box", 10.0, next = at(2026, Calendar.JUNE, 12), frequencyDays = 7)),
            monthStart = at(2026, Calendar.JUNE, 1, 0),
            nextMonthStart = at(2026, Calendar.JULY, 1, 0),
            now = now
        )
        // 12, 19, 26 June
        assertEquals(3, charges.size)
    }

    @Test
    fun `forecast is null without any data`() {
        assertNull(CashFlowCalculator.forecast(emptyList(), emptyList(), emptySet(), now))
    }

    // ─── fixed vs variable ──────────────────────────────────────────────

    @Test
    fun `fixed covers bills, rent-like categories and recurring merchants`() {
        val txs = listOf(
            tx(50.0, now, merchant = "Power Co", category = "BILLS"),
            tx(600.0, now, merchant = "Landlord", category = "Rent"),
            tx(12.0, now, merchant = "Netflix", category = "ENTERTAINMENT"),
            tx(12.0, now - 1, merchant = "netflix ", category = "ENTERTAINMENT"),
            tx(100.0, now, merchant = "Cafe", category = "FOOD"),
            tx(20.0, now, merchant = "Parents gift", category = "Parenting"), // "parent" is not "rent"
            tx(2000.0, now, isIncome = true, category = "INCOME")
        )

        val result = CashFlowCalculator.fixedVsVariable(txs, setOf("NETFLIX"))

        assertEquals(674.0, result.fixedTotal, 0.001)
        assertEquals(120.0, result.variableTotal, 0.001)
        assertEquals("Landlord", result.topFixed.first().label)
        assertTrue(result.topFixed.any { it.label == "Netflix" && it.count == 2 })
    }

    @Test
    fun `compute uses only the selected range for savings and fixed split`() {
        val txs = listOf(
            tx(1000.0, at(2026, Calendar.MAY, 1), isIncome = true, category = "INCOME"),
            tx(400.0, at(2026, Calendar.MAY, 2)),
            tx(2000.0, at(2026, Calendar.JUNE, 1), isIncome = true, category = "INCOME"),
            tx(500.0, at(2026, Calendar.JUNE, 2))
        )

        val insights = CashFlowCalculator.compute(
            transactions = txs,
            rangeStart = at(2026, Calendar.JUNE, 1, 0),
            rangeEnd = at(2026, Calendar.JULY, 1, 0) - 1,
            recurring = emptyList(),
            savingsAccountIds = emptySet(),
            now = now
        )

        assertEquals(2000.0, insights.selectedRange.income, 0.001)
        assertEquals(500.0, insights.fixedVsVariable.variableTotal, 0.001)
        // Only May is a completed month with income: 60 %
        assertEquals(0.6f, insights.averageSavingsRate!!, 0.001f)
    }
}
