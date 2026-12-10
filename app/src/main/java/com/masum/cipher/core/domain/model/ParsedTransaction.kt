package com.masum.cipher.core.domain.model

data class ParsedTransaction(
    val amount: Double,
    val merchant: String,
    val currency: String,
    val isIncome: Boolean,
    val accountLast4: String? = null,
    /** Category the message itself implies (e.g. [TransactionCategory.REFUNDS]); null = auto-categorize. */
    val category: String? = null
)
