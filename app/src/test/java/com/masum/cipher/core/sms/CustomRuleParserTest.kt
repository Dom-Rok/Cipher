package com.masum.cipher.core.sms

import com.masum.cipher.core.data.local.entity.CustomParserRuleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomRuleParserTest {

    private fun rule(
        pattern: String,
        source: String = "",
        direction: String = CustomParserRuleEntity.DIRECTION_AUTO,
        currency: String = "",
        name: String = "My Bank",
        enabled: Boolean = true
    ) = CustomParserRuleEntity(
        name = name,
        sourceFilter = source,
        pattern = pattern,
        direction = direction,
        currency = currency,
        isEnabled = enabled
    )

    @Test
    fun `extracts amount merchant and account from named groups`() {
        val r = rule("""Platba kartou \*(?<account>\d{4}) (?<amount>[\d ,.]+) EUR u (?<merchant>.+?) dna""")
        val parsed = CustomRuleParser.parse("Platba kartou *1234 1 234,50 EUR u Tesco Store dna 12.5.", null, listOf(r), "EUR")
        assertNotNull(parsed)
        assertEquals(1234.50, parsed!!.amount, 0.001)
        assertEquals("TESCO STORE", parsed.merchant)
        assertEquals("1234", parsed.accountLast4)
        assertEquals("EUR", parsed.currency)
        assertFalse(parsed.isIncome)
    }

    @Test
    fun `merchant falls back to rule name`() {
        val r = rule("""charged (?<amount>\d+\.\d{2})""", name = "Weird Bank")
        val parsed = CustomRuleParser.parse("You were charged 12.00 today", null, listOf(r), "USD")
        assertEquals("WEIRD BANK", parsed!!.merchant)
    }

    @Test
    fun `fixed direction overrides keywords`() {
        val r = rule("""(?<amount>\d+) booked""", direction = CustomParserRuleEntity.DIRECTION_INCOME)
        assertTrue(CustomRuleParser.parse("debited 50 booked", null, listOf(r), "USD")!!.isIncome)
    }

    @Test
    fun `auto direction uses type group`() {
        val r = rule("""(?<type>CR|DR) (?<amount>\d+)""")
        assertTrue(CustomRuleParser.parse("credited CR 50", null, listOf(r), "USD")!!.isIncome)
        assertFalse(CustomRuleParser.parse("debited DR 50", null, listOf(r), "USD")!!.isIncome)
    }

    @Test
    fun `source filter restricts rule`() {
        val r = rule("""(?<amount>\d+) spent""", source = "MYBANK")
        assertNull(CustomRuleParser.parse("50 spent", "OTHER", listOf(r), "USD"))
        assertNull(CustomRuleParser.parse("50 spent", null, listOf(r), "USD"))
        assertNotNull(CustomRuleParser.parse("50 spent", "AD-mybank", listOf(r), "USD"))
    }

    @Test
    fun `explicit currency wins and disabled rules are skipped`() {
        val r = rule("""(?<amount>\d+) spent""", currency = "czk")
        assertEquals("CZK", CustomRuleParser.parse("50 spent", null, listOf(r), "USD")!!.currency)
        assertNull(CustomRuleParser.parse("50 spent", null, listOf(r.copy(isEnabled = false)), "USD"))
    }

    @Test
    fun `no match and non positive amounts return null`() {
        val r = rule("""paid (?<amount>\d+)""")
        assertNull(CustomRuleParser.parse("nothing here", null, listOf(r), "USD"))
        assertNull(CustomRuleParser.parse("paid 0", null, listOf(r), "USD"))
    }

    @Test
    fun `invalid stored pattern does not crash`() {
        assertNull(CustomRuleParser.parse("x", null, listOf(rule("(?<amount>[")), "USD"))
    }

    @Test
    fun `validation catches bad regex and missing amount group`() {
        assertTrue(CustomRuleParser.validatePattern("""(?<amount>\d+)""") is CustomRuleParser.Validation.Valid)
        assertTrue(CustomRuleParser.validatePattern("""\d+""") is CustomRuleParser.Validation.Invalid)
        assertTrue(CustomRuleParser.validatePattern("(?<amount>[") is CustomRuleParser.Validation.Invalid)
        assertTrue(CustomRuleParser.validatePattern("  ") is CustomRuleParser.Validation.Invalid)
        assertTrue(CustomRuleParser.validateSourceFilter("(") is CustomRuleParser.Validation.Invalid)
        assertTrue(CustomRuleParser.validateSourceFilter("") is CustomRuleParser.Validation.Valid)
    }

    private val prima = CustomParserPresets.PRIMA_BANKA.rules()

    @Test
    fun `Prima banka preset patterns are valid`() {
        prima.forEach {
            assertTrue(it.name, CustomRuleParser.validatePattern(it.pattern) is CustomRuleParser.Validation.Valid)
        }
    }

    @Test
    fun `Prima banka preset parses card payments`() {
        val nyx = CustomRuleParser.parse(
            "Platba kartou *3677 v sume 0,50 EUR, NYX*OCPRESOVsro,Bratislava,SK, DISPO: 19,76 EUR (19,76 EUR), dňa: 30.09.2026 17:14:12",
            "Wallet", prima, "EUR"
        )!!
        assertEquals(0.50, nyx.amount, 0.001)
        assertEquals("NYX*OCPRESOVSRO", nyx.merchant)
        assertEquals("3677", nyx.accountLast4)
        assertFalse(nyx.isIncome)

        val drMax = CustomRuleParser.parse(
            "Platba kartou *3677 v sume 12,19 EUR, Dr.Max 529, PO Novum,Presov,SK, DISPO: 20,26 EUR (20,26 EUR), dňa: 30.09.2026 12:19:53",
            "Wallet", prima, "EUR"
        )!!
        assertEquals(12.19, drMax.amount, 0.001)
        assertEquals("DR.MAX 529", drMax.merchant)
    }

    @Test
    fun `Prima banka preset parses incoming payment with grouping space and IBAN`() {
        val parsed = CustomRuleParser.parse(
            "Na účet SK*5600*18841*001 bola pripísaná suma 1 179,99 EUR, SK7575000000000413064563 LUBOMIR ZOLCAK-ZOLIK, " +
                "DISPO: 1 289,73 EUR (1 289,73 EUR), dňa: 15.10.2026 09:34:27",
            "Wallet", prima, "EUR"
        )!!
        assertEquals(1179.99, parsed.amount, 0.001)
        assertEquals("LUBOMIR ZOLCAK-ZOLIK", parsed.merchant)
        assertEquals("EUR", parsed.currency)
        assertTrue(parsed.isIncome)
    }

    @Test
    fun `Prima banka preset parses outgoing payment`() {
        val parsed = CustomRuleParser.parse(
            "Z účtu SK*5600*18841*001 bola odpísaná suma 2 450,00 EUR, SK3111000000002612345678 FIRMA S.R.O., " +
                "DISPO: 26,76 EUR (26,76 EUR), dňa: 01.10.2026 10:54:07",
            "Wallet", prima, "EUR"
        )!!
        assertEquals(2450.0, parsed.amount, 0.001)
        assertEquals("FIRMA S.R.O.", parsed.merchant)
        assertFalse(parsed.isIncome)
    }

    @Test
    fun `Prima banka preset leaves own-account transfers to the built-in parser`() {
        assertNull(
            CustomRuleParser.parse(
                "Na účet SK*5600*18841*001 bola pripísaná suma 7,00 EUR, Prevod z Odkladacieho účtu SK*5600*18841*021, " +
                    "DISPO: 26,76 EUR (26,76 EUR), dňa: 01.10.2026 09:35:04",
                "Wallet", prima, "EUR"
            )
        )
        assertNull(
            CustomRuleParser.parse(
                "Z účtu SK*5600*18841*001 bola odpísaná suma 10,00 EUR, Prevod na Odkladací účet SK*5600*18841*021, " +
                    "DISPO: 26,76 EUR (26,76 EUR), dňa: 01.10.2026 10:54:07",
                "Wallet", prima, "EUR"
            )
        )
    }

    private val storno = "Storno transakcie kartou *3677 v sume 16,51 EUR, ALIEXPRESS.COM,Luxembourg,LU, " +
        "DISPO: 286,44 EUR (286,44 EUR), dňa: 19.11.2026 21:18:35"

    @Test
    fun `Prima banka preset reads a card storno as income`() {
        val parsed = CustomRuleParser.parse(storno, "Wallet", prima, "EUR")!!
        assertEquals(16.51, parsed.amount, 0.001)
        assertEquals("ALIEXPRESS.COM", parsed.merchant)
        assertEquals("3677", parsed.accountLast4)
        assertTrue(parsed.isIncome)
    }

    @Test
    fun `storno is filed under Refunds with the preset`() {
        val parsed = TransactionParser().parse(storno, "EUR", "Storno transakcie: 16,51 EUR", customRules = prima, source = "Wallet")!!
        assertEquals(16.51, parsed.amount, 0.001)
        assertEquals("ALIEXPRESS.COM", parsed.merchant)
        assertTrue(parsed.isIncome)
        assertEquals("REFUNDS", parsed.category)
    }

    @Test
    fun `storno is filed under Refunds by the built-in parser too`() {
        val parsed = TransactionParser().parse(storno, "EUR", "Storno transakcie: 16,51 EUR")!!
        assertEquals(16.51, parsed.amount, 0.001)
        assertTrue(parsed.isIncome)
        assertEquals("REFUNDS", parsed.category)
    }

    @Test
    fun `a normal card payment gets no preset category`() {
        val parsed = TransactionParser().parse(
            "Platba kartou *3677 v sume 16,51 EUR, ALIEXPRESS.COM,Luxembourg,LU, DISPO: 270,00 EUR (270,00 EUR), dňa: 19.11.2026 21:14:00",
            "EUR", customRules = prima, source = "Wallet"
        )!!
        assertFalse(parsed.isIncome)
        assertNull(parsed.category)
    }

    @Test
    fun `transaction parser prefers custom rules over built in`() {
        val r = rule("""Spent (?<amount>\d+) at (?<merchant>\w+)""")
        val parsed = TransactionParser().parse("Spent 99 at Zorg", "USD", customRules = listOf(r))
        assertEquals(99.0, parsed!!.amount, 0.001)
        assertEquals("ZORG", parsed.merchant)
    }
}
