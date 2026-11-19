package com.masum.cipher.core.sms

import com.masum.cipher.core.domain.model.ParsedTransaction
import com.masum.cipher.core.sms.config.TransactionPatterns
import com.masum.cipher.core.sms.region.RegionParserRules
import com.masum.cipher.core.sms.region.RegionRuleProvider
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TransactionParser @Inject constructor() {

    fun parse(message: String, preferredCurrency: String? = null): ParsedTransaction? {
        val cleanMessage = message.replace(MULTI_SPACE_REGEX, " ")

        val ruleChain = RegionRuleProvider.getAllRules(preferredCurrency ?: "INR")

        for (rules in ruleChain) {
            val parsed = tryParseWithRules(cleanMessage, rules)
            if (parsed != null) return parsed
        }

        return null
    }

    private fun tryParseWithRules(message: String, rules: RegionParserRules): ParsedTransaction? {
        if (hasExclusionKeywords(message, rules)) return null

        // A storno (payment cancellation/reversal) is itself proof of a transaction,
        // so it does not need the region's intent/evidence keywords to be present.
        val isStorno = isStorno(message)
        if (!isStorno) {
            if (!hasTransactionIntent(message, rules)) return null
            if (!hasTransactionEvidence(message, rules)) return null
        }

        val amount = (if (isStorno) extractLocalizedAmount(message) else null)
            ?: extractAmount(message, rules)
            ?: return null

        var merchant = if (isStorno) extractMerchantAfterAmount(message) else null
        if (merchant == null) merchant = extractP2PSender(message)
        if (merchant == null) merchant = findBrandInText(message, rules)
        if (merchant == null) merchant = extractMerchantStructural(message, rules)

        val isDebit = TransactionPatterns.DEBIT_KEYWORDS.any { message.contains(it, ignoreCase = true) }
        val isCredit = TransactionPatterns.CREDIT_KEYWORDS.any { message.contains(it, ignoreCase = true) }
        // A storno always returns money to the user, even if the text mentions the original debit.
        val isIncome = isStorno || (isCredit && !isDebit)
        val accountLast4 = extractAccountLast4(message)

        return ParsedTransaction(
            amount = amount,
            merchant = sanitizeMerchant(merchant ?: if (isStorno) STORNO_MERCHANT else "Miscellaneous"),
            currency = rules.defaultCurrency,
            isIncome = isIncome,
            accountLast4 = accountLast4,
            isStorno = isStorno
        )
    }

    fun isStorno(message: String): Boolean =
        TransactionPatterns.STORNO_PATTERN.matcher(message).find()

    /**
     * Extracts the first amount written next to a currency symbol/code, supporting both
     * "1,234.56" and European "1.234,56" / "25,00" notations. Storno messages come mostly
     * from European banks, where the generic region patterns would misread "25,00" as 2500.
     */
    private fun extractLocalizedAmount(message: String): Double? {
        val match = LOCALIZED_AMOUNT_PATTERNS
            .mapNotNull { pattern ->
                val matcher = pattern.matcher(message)
                if (matcher.find()) matcher.start(1) to matcher.group(1) else null
            }
            .minByOrNull { it.first }
            ?: return null
        val value = parseLocalizedNumber(match.second) ?: return null
        return value.takeIf { it > 0 }
    }

    /**
     * Card notifications from many European banks follow "<amount> <CUR>, <MERCHANT>,<city>,...",
     * e.g. "Storno transakcie kartou *3677 v sume 16,51 EUR, ALIEXPRESS.COM,Luxembourg,LU, ...".
     */
    private fun extractMerchantAfterAmount(message: String): String? {
        val matcher = MERCHANT_AFTER_AMOUNT_PATTERN.matcher(message)
        while (matcher.find()) {
            val raw = matcher.group(2)?.trim() ?: continue // group 1 is the amount
            if (raw.none { it.isLetter() }) continue
            if (TransactionPatterns.MERCHANT_FALSE_POSITIVE_PREFIXES.any { raw.lowercase().startsWith(it) }) continue
            return raw
        }
        return null
    }

    private fun parseLocalizedNumber(raw: String): Double? {
        val compact = raw.replace(WHITESPACE_REGEX, "")
        val lastComma = compact.lastIndexOf(',')
        val lastDot = compact.lastIndexOf('.')
        val normalized = when {
            lastComma >= 0 && lastDot >= 0 -> {
                if (lastComma > lastDot) compact.replace(".", "").replace(',', '.')
                else compact.replace(",", "")
            }
            lastComma >= 0 -> {
                val decimals = compact.length - lastComma - 1
                if (decimals in 1..2 && compact.count { it == ',' } == 1) compact.replace(',', '.')
                else compact.replace(",", "")
            }
            lastDot >= 0 -> {
                val decimals = compact.length - lastDot - 1
                if (decimals in 1..2 && compact.count { it == '.' } == 1) compact
                else compact.replace(".", "")
            }
            else -> compact
        }
        return normalized.toDoubleOrNull()
    }

    private fun hasExclusionKeywords(message: String, rules: RegionParserRules): Boolean {
        val lower = message.lowercase()
        return rules.exclusionKeywords.any { lower.contains(it) }
    }

    private fun hasTransactionIntent(message: String, rules: RegionParserRules): Boolean {
        val lower = message.lowercase()
        return rules.intentKeywords.any { lower.contains(it) }
    }

    private fun hasTransactionEvidence(message: String, rules: RegionParserRules): Boolean {
        return rules.evidencePatterns.any { pattern ->
            pattern.matcher(message).find()
        }
    }

    private fun extractAmount(message: String, rules: RegionParserRules): Double? {
        for (pattern in rules.amountPatterns) {
            val matcher = pattern.matcher(message)
            while (matcher.find()) {
                val match = matcher.group(1) ?: matcher.group(0)
                if (isPartOfAccountNumber(message, matcher.start())) continue

                val numeric = match.replace(",", "").replace(NUMERIC_CLEANUP, "")
                val value = numeric.toDoubleOrNull() ?: continue

                if (value <= 0) continue
                if (value > 1_000_000 && !match.contains(".")) continue

                return value
            }
        }
        return null
    }

    private fun isPartOfAccountNumber(message: String, matchStart: Int): Boolean {
        val matcher = TransactionPatterns.ACCOUNT_EXCLUSION_PATTERN.matcher(message)
        while (matcher.find()) {
            if (matchStart >= matcher.start() && matchStart < matcher.end()) return true
        }
        return false
    }

    companion object {
        const val STORNO_MERCHANT = "STORNO"
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val WHITESPACE_REGEX = Regex("\\s")
        private const val CURRENCY_TOKEN =
            "(?:[$€£¥₹]|\\b(?:EUR|USD|GBP|CHF|CZK|PLN|HUF|RON|RSD|BAM|KM|HRK|BGN|MKD|SEK|NOK|DKK|INR|AED|SGD|CAD|AUD|RS|KN|KČ|ZŁ|DIN|LEI|FT)\\b\\.?)"
        private const val NUMBER_TOKEN = "(\\d{1,3}(?:[.,\\s]\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)"
        private val MERCHANT_AFTER_AMOUNT_PATTERN = java.util.regex.Pattern.compile(
            "(?iu)$NUMBER_TOKEN\\s*$CURRENCY_TOKEN\\s*,\\s*([^,:()]{2,40}?)\\s*,"
        )
        private val LOCALIZED_AMOUNT_PATTERNS = listOf(
            java.util.regex.Pattern.compile("(?iu)$CURRENCY_TOKEN\\s*$NUMBER_TOKEN(?![\\d.,]*\\d)"),
            java.util.regex.Pattern.compile("(?iu)(?<![\\d.,])$NUMBER_TOKEN\\s*$CURRENCY_TOKEN")
        )
        private val MERCHANT_PREFIX_CLEANUP = Regex("^(?:to|from|payment\\s+to|transfer\\s+to)\\s+", RegexOption.IGNORE_CASE)
        private val MERCHANT_TRAILING_CLEANUP = Regex("(?i)\\b(?:using|via|on|ref|vpa|upi|card|with|rrn|txn|id|auth|deposited|credited|in|into|for|towards|bank|account|a/c)\\b.*")
        private val NUMERIC_CLEANUP = Regex("[^\\d.]")
        private val P2P_SENDER_PATTERNS = listOf(
            java.util.regex.Pattern.compile("(?i)^([A-Za-z][A-Za-z0-9\\s&.]{1,40}?)\\s+paid\\s+you"),
            java.util.regex.Pattern.compile("(?i)^([A-Za-z][A-Za-z0-9\\s&.]{1,40}?)\\s+sent\\s+you"),
            java.util.regex.Pattern.compile("(?i)^([A-Za-z][A-Za-z0-9\\s&.]{1,40}?)\\s+transferred\\s+you"),
            java.util.regex.Pattern.compile("(?i)received\\s+(?:(?:rs\\.?|inr|₹)?\\s*[\\d,.]+\\s+)?from\\s+([A-Za-z][A-Za-z0-9\\s&.]{1,40}?)(?=\\s+deposited|\\s+credited|\\s+received|\\s+into|\\s+in\\s+your|\\s+on|\\s+using|\\s+via|\\s+ref|\\s+to|\\s+for|\\s+towards|\\s+a/c|\\s+acc|\\s+account|\\s+bank|\\.|$)")
        )
    }

    private fun extractP2PSender(message: String): String? {
        for (pattern in P2P_SENDER_PATTERNS) {
            val matcher = pattern.matcher(message)
            if (matcher.find()) {
                val raw = matcher.group(1)?.trim() ?: continue
                if (raw.isNotBlank()) {
                    val cleaned = raw.replace(MERCHANT_PREFIX_CLEANUP, "").trim()
                    if (cleaned.isNotBlank() && !TransactionPatterns.MERCHANT_FALSE_POSITIVE_PREFIXES.any { cleaned.lowercase().startsWith(it) }) {
                        return cleaned
                    }
                }
            }
        }
        return null
    }

    private fun findBrandInText(message: String, rules: RegionParserRules): String? {
        val upper = message.uppercase()
        return rules.brandDictionary
            .sortedByDescending { it.length }
            .find { brand ->
                upper.contains(Regex("\\b${Regex.escape(brand)}\\b"))
            }
    }

    private fun extractMerchantStructural(message: String, rules: RegionParserRules): String? {
        for (pattern in rules.structuralMerchantPatterns) {
            val matcher = pattern.matcher(message)
            while (matcher.find()) {
                val raw = matcher.group(1)?.trim() ?: continue
                if (raw.isBlank()) continue

                val lower = raw.lowercase()
                if (TransactionPatterns.MERCHANT_FALSE_POSITIVE_PREFIXES.any { lower.startsWith(it) }) continue

                val cleaned = raw.replace(MERCHANT_PREFIX_CLEANUP, "").trim()

                if (cleaned.isNotBlank()) return cleaned
            }
        }
        return null
    }

    private fun extractAccountLast4(message: String): String? {
        val pattern = java.util.regex.Pattern.compile("(?i)(?:a/c|acct|account|card|ending|ending with|ending in|xx|x{2,}|[*]{2,})\\s*[:#.-]?\\s*[*xX]*(\\d{3,4})\\b")
        val matcher = pattern.matcher(message)
        if (matcher.find()) {
            return matcher.group(1)?.trim()
        }
        return null
    }

    private fun sanitizeMerchant(merchant: String): String {
        return merchant
            .replace(MERCHANT_TRAILING_CLEANUP, "")
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(3)
            .joinToString(" ")
            .uppercase()
    }
}
