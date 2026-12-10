package com.masum.cipher.core.sms

import com.masum.cipher.core.data.local.entity.CustomParserRuleEntity
import com.masum.cipher.core.domain.model.ParsedTransaction
import com.masum.cipher.core.sms.config.TransactionPatterns
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/**
 * Applies user-defined regex rules. Pure logic so it can be unit tested and reused by the
 * rule editor's live "test your regex" preview.
 */
object CustomRuleParser {

    sealed class Validation {
        object Valid : Validation()
        data class Invalid(val reason: String) : Validation()
    }

    private const val GROUP_AMOUNT = "amount"
    private const val GROUP_MERCHANT = "merchant"
    private const val GROUP_ACCOUNT = "account"
    private const val GROUP_TYPE = "type"

    private val GROUP_NAME_REGEX = Regex("\\(\\?<([A-Za-z][A-Za-z0-9]*)>")
    private val GROUPING_SPACE_REGEX = Regex("[ \\u00A0\\u202F]")
    private val DECIMAL_COMMA_REGEX = Regex("^\\d{1,3}(?:\\.\\d{3})*,\\d{1,2}$|^\\d+,\\d{1,2}$")
    private val NON_NUMERIC_REGEX = Regex("[^\\d.]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    fun validatePattern(pattern: String): Validation {
        if (pattern.isBlank()) return Validation.Invalid("Pattern is empty")
        try {
            Pattern.compile(pattern, Pattern.CASE_INSENSITIVE)
        } catch (e: PatternSyntaxException) {
            return Validation.Invalid(e.description ?: "Invalid regex")
        }
        val names = GROUP_NAME_REGEX.findAll(pattern).map { it.groupValues[1] }.toSet()
        if (GROUP_AMOUNT !in names) {
            return Validation.Invalid("Pattern needs an (?<amount>…) group")
        }
        return Validation.Valid
    }

    fun validateSourceFilter(filter: String): Validation {
        if (filter.isBlank()) return Validation.Valid
        return try {
            Pattern.compile(filter, Pattern.CASE_INSENSITIVE)
            Validation.Valid
        } catch (e: PatternSyntaxException) {
            Validation.Invalid(e.description ?: "Invalid regex")
        }
    }

    /**
     * @param source sender address (SMS) or app label/package/title (notification); matched
     * against each rule's [CustomParserRuleEntity.sourceFilter]. Null never satisfies a
     * non-blank filter.
     */
    fun parse(
        message: String,
        source: String?,
        rules: List<CustomParserRuleEntity>,
        preferredCurrency: String?
    ): ParsedTransaction? {
        val clean = message.replace(MULTI_SPACE_REGEX, " ").trim()
        for (rule in rules) {
            if (!rule.isEnabled) continue
            parseWithRule(clean, source, rule, preferredCurrency)?.let { return it }
        }
        return null
    }

    fun parseWithRule(
        message: String,
        source: String?,
        rule: CustomParserRuleEntity,
        preferredCurrency: String?
    ): ParsedTransaction? {
        if (!sourceMatches(rule.sourceFilter, source)) return null

        val matcher = try {
            Pattern.compile(rule.pattern, Pattern.CASE_INSENSITIVE).matcher(message)
        } catch (_: PatternSyntaxException) {
            return null
        }
        if (!matcher.find()) return null

        val amount = group(matcher, GROUP_AMOUNT)?.let(::normalizeAmount) ?: return null
        if (amount <= 0) return null

        val merchant = group(matcher, GROUP_MERCHANT)
            ?.takeIf { it.isNotBlank() }
            ?.let { sanitizeMerchant(it) }
            ?.takeIf { it.isNotBlank() }
            ?: rule.name.trim().uppercase().ifBlank { "MISCELLANEOUS" }

        val isIncome = when (rule.direction) {
            CustomParserRuleEntity.DIRECTION_INCOME -> true
            CustomParserRuleEntity.DIRECTION_EXPENSE -> false
            else -> {
                // Prefer the user's `type` group; fall back to the whole message when it
                // is absent or inconclusive (e.g. a bare "CR"/"DR" code).
                fun direction(text: String): Boolean? {
                    val isDebit = TransactionPatterns.DEBIT_KEYWORDS.any { text.contains(it, ignoreCase = true) }
                    val isCredit = TransactionPatterns.CREDIT_KEYWORDS.any { text.contains(it, ignoreCase = true) }
                    return when {
                        isDebit -> false
                        isCredit -> true
                        else -> null
                    }
                }
                group(matcher, GROUP_TYPE)?.let(::direction) ?: direction(message) ?: false
            }
        }

        val account = group(matcher, GROUP_ACCOUNT)
            ?.filter { it.isDigit() }
            ?.takeLast(4)
            ?.takeIf { it.length >= 3 }

        val currency = rule.currency.trim().uppercase().ifBlank {
            preferredCurrency?.uppercase()?.takeIf { it.isNotBlank() } ?: "INR"
        }

        return ParsedTransaction(
            amount = amount,
            merchant = merchant,
            currency = currency,
            isIncome = isIncome,
            accountLast4 = account
        )
    }

    private fun sourceMatches(filter: String, source: String?): Boolean {
        if (filter.isBlank()) return true
        if (source.isNullOrBlank()) return false
        return try {
            Pattern.compile(filter, Pattern.CASE_INSENSITIVE).matcher(source).find()
        } catch (_: PatternSyntaxException) {
            false
        }
    }

    // A named group that is absent from the pattern throws IllegalArgumentException.
    private fun group(matcher: java.util.regex.Matcher, name: String): String? =
        try {
            matcher.group(name)?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun normalizeAmount(raw: String): Double? {
        val trimmed = raw.replace(GROUPING_SPACE_REGEX, "").trim().trimEnd('.', ',')
        val normalized = if (DECIMAL_COMMA_REGEX.matches(trimmed)) {
            trimmed.replace(".", "").replace(",", ".")
        } else {
            trimmed.replace(",", "").replace(NON_NUMERIC_REGEX, "")
        }
        return normalized.toDoubleOrNull()
    }

    private fun sanitizeMerchant(raw: String): String =
        raw.split(" ").filter { it.isNotBlank() }.take(3).joinToString(" ").uppercase()
}
