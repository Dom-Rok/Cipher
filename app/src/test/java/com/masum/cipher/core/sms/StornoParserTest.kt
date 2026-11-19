package com.masum.cipher.core.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StornoParserTest {

    private lateinit var parser: TransactionParser

    @Before
    fun setup() {
        parser = TransactionParser()
    }

    // Exactly as TransactionNotificationService joins title + big text of a Slovak bank wallet notification.
    private val slovakStorno = "Storno transakcie: 16,51 EUR Storno transakcie kartou *3677 v sume 16,51 EUR, " +
        "ALIEXPRESS.COM,Luxembourg,LU, DISPO: 286,44 EUR (286,44 EUR), dňa: 19.11.2026 21:18:35"

    @Test
    fun `slovak storno notification is parsed as storno income`() {
        val result = parser.parse(slovakStorno, "EUR")
        assertNotNull(result)
        assertTrue(result!!.isStorno)
        assertTrue(result.isIncome)
        assertEquals(16.51, result.amount, 0.001)
        assertEquals("ALIEXPRESS.COM", result.merchant)
        assertEquals("EUR", result.currency)
    }

    @Test
    fun `storno is detected regardless of preferred currency`() {
        val result = parser.parse(slovakStorno, "INR")
        assertNotNull(result)
        assertTrue(result!!.isStorno)
        assertTrue(result.isIncome)
        assertEquals(16.51, result.amount, 0.001)
    }

    @Test
    fun `storno mentioning original debit is still income`() {
        val result = parser.parse("Stornierung: Ihre Kartenzahlung über 1.234,56 EUR wurde storniert, debited earlier.", "EUR")
        assertNotNull(result)
        assertTrue(result!!.isStorno)
        assertTrue(result.isIncome)
        assertEquals(1234.56, result.amount, 0.001)
    }

    @Test
    fun `storno without recognisable merchant falls back to STORNO`() {
        val result = parser.parse("Storno platby 25,00 EUR", "EUR")
        assertNotNull(result)
        assertEquals(25.0, result!!.amount, 0.001)
        assertEquals(TransactionParser.STORNO_MERCHANT, result.merchant)
    }

    @Test
    fun `english reversal is treated as storno`() {
        val result = parser.parse("Reversal of card transaction USD 12.40 at STEAM on card ending 1234", "USD")
        assertNotNull(result)
        assertTrue(result!!.isStorno)
        assertTrue(result.isIncome)
        assertEquals(12.40, result.amount, 0.001)
    }

    @Test
    fun `regular card payment is not a storno`() {
        val result = parser.parse("You spent €25.99 at CARREFOUR using card ending 1234.", "EUR")
        assertNotNull(result)
        assertFalse(result!!.isStorno)
        assertFalse(result.isIncome)
    }

    @Test
    fun `words merely containing storn are not stornos`() {
        assertFalse(parser.isStorno("Reverse osmosis payment €20.00"))
        assertFalse(parser.isStorno("Hailstorm warning"))
    }
}
