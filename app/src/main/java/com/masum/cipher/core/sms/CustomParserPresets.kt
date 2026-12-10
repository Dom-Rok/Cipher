package com.masum.cipher.core.sms

import com.masum.cipher.core.data.local.entity.CustomParserRuleEntity

/**
 * Ready-made [CustomParserRuleEntity] sets for banks, added from the Custom Bank Parsers screen
 * in one tap. They are ordinary custom rules once added, so the user can edit or disable them.
 */
object CustomParserPresets {

    data class Preset(val name: String, val rules: () -> List<CustomParserRuleEntity>)

    // "1 179,99" / "0,50": Slovak amounts group thousands with a (non-breaking) space.
    private const val SK_AMOUNT = """(?<amount>\d[\d   ]*(?:,\d{1,2})?)"""

    // An optional counterparty IBAN before the name: "SK7575000000000413064563 LUBOMIR ..."
    private const val IBAN = """(?:[A-Z]{2}\d{2}[A-Z0-9]{8,30} )?"""

    /**
     * Prima banka notifications all end with ", DISPO: <balance>", which keeps these rules from
     * firing for other banks. Own-account transfers ("Prevod z/na ...") are not matched, so the
     * built-in transfer handling still pairs both sides of a savings transfer.
     */
    val PRIMA_BANKA = Preset("Prima banka") {
        listOf(
            CustomParserRuleEntity(
                name = "Prima banka – card payment",
                pattern = """Platba kartou \*(?<account>\d{4}) v sume $SK_AMOUNT EUR, (?<merchant>[^,]+),.*?\bDISPO:""",
                direction = CustomParserRuleEntity.DIRECTION_EXPENSE,
                currency = "EUR"
            ),
            // "Storno transakcie kartou *3677 v sume 16,51 EUR, ALIEXPRESS.COM,Luxembourg,LU, DISPO: ..."
            // The parser files these under Refunds.
            CustomParserRuleEntity(
                name = "Prima banka – card refund (storno)",
                pattern = """Storno transakcie kartou \*(?<account>\d{4}) v sume $SK_AMOUNT EUR, (?<merchant>[^,]+),.*?\bDISPO:""",
                direction = CustomParserRuleEntity.DIRECTION_INCOME,
                currency = "EUR"
            ),
            CustomParserRuleEntity(
                name = "Prima banka – incoming payment",
                pattern = """bola pripísaná suma $SK_AMOUNT EUR, $IBAN(?!Prevod\b)(?<merchant>[^,]+),.*?\bDISPO:""",
                direction = CustomParserRuleEntity.DIRECTION_INCOME,
                currency = "EUR"
            ),
            CustomParserRuleEntity(
                name = "Prima banka – outgoing payment",
                pattern = """bola odpísaná suma $SK_AMOUNT EUR, $IBAN(?!Prevod\b)(?<merchant>[^,]+),.*?\bDISPO:""",
                direction = CustomParserRuleEntity.DIRECTION_EXPENSE,
                currency = "EUR"
            )
        )
    }

    val ALL: List<Preset> = listOf(PRIMA_BANKA)
}
