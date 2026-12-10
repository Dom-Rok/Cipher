package com.masum.cipher.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * A user-defined regex for banks the built-in parsers do not understand.
 *
 * [pattern] uses named capture groups: `amount` (required), and optionally `merchant`,
 * `account` and `type` (text matched against credit/debit keywords). [sourceFilter] is an
 * optional regex tested against the SMS sender or the notification's app/title, so a rule
 * only fires for its own bank.
 */
@Entity(tableName = "custom_parser_rules")
@Serializable
data class CustomParserRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val sourceFilter: String = "",
    val pattern: String,
    /** AUTO, EXPENSE or INCOME. */
    val direction: String = DIRECTION_AUTO,
    /** ISO currency code; blank means the user's currency. */
    val currency: String = "",
    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val DIRECTION_AUTO = "AUTO"
        const val DIRECTION_EXPENSE = "EXPENSE"
        const val DIRECTION_INCOME = "INCOME"
    }
}
