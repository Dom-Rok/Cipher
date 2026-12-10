package com.masum.cipher.core.domain.usecase

import com.masum.cipher.core.data.local.dao.AccountDao
import com.masum.cipher.core.data.local.dao.CategoryRuleDao
import com.masum.cipher.core.data.local.dao.MerchantAliasDao
import com.masum.cipher.core.data.local.dao.TransactionDao
import com.masum.cipher.core.data.local.entity.AccountEntity
import com.masum.cipher.core.data.local.entity.MerchantAliasEntity
import com.masum.cipher.core.data.local.entity.TransactionEntity
import com.masum.cipher.core.data.local.pref.UserPreferences
import com.masum.cipher.core.domain.CategorizerEngine
import com.masum.cipher.core.domain.model.AccountNumbers
import com.masum.cipher.core.domain.model.TransactionCategory
import com.masum.cipher.core.notifications.LocalNotificationManager
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProcessIncomingTransactionUseCase @Inject constructor(
    private val transactionDao: TransactionDao,
    private val merchantAliasDao: MerchantAliasDao,
    private val categoryRuleDao: CategoryRuleDao,
    private val accountDao: AccountDao?,
    private val categorizerEngine: CategorizerEngine,
    private val localNotificationManager: LocalNotificationManager?,
    private val userPreferences: UserPreferences?,
    private val widgetSyncManager: WidgetSyncManager?
) {
    internal var onSyncWidget: (suspend () -> Unit)? = null
    internal var onGetSettings: (suspend () -> com.masum.cipher.core.data.local.pref.UserSettings)? = null
    internal var onNotifyNewTransaction: ((TransactionEntity) -> Unit)? = null
    internal var onNotifyUncategorized: ((Int) -> Unit)? = null
    internal var onNotifyBudgetAlert: ((isExceeded: Boolean, amount: Double, threshold: Int) -> Unit)? = null
    suspend operator fun invoke(transaction: TransactionEntity): TransactionEntity? {
        if (transaction.rawSms != null) {
            val timeWindow = 60_000L
            val startTime = transaction.timestamp - timeWindow
            val endTime = transaction.timestamp + timeWindow

            val duplicate = transactionDao.findDuplicate(transaction.amount, transaction.isIncome, transaction.merchant.trim(), startTime, endTime)
            if (duplicate != null) {
                return null
            }
        }

        val rawMerchant = transaction.merchant.trim()
        val alias = merchantAliasDao.getAliasForRawName(rawMerchant)
        val resolvedMerchant = alias?.cleanName ?: categorizerEngine.cleanMerchantName(transaction.merchant).also { cleanName ->
            if (cleanName != transaction.merchant) {
                merchantAliasDao.insertAlias(MerchantAliasEntity(rawMerchant, cleanName))
            }
        }
        // A rename rule the user saved from a transaction is keyed by the name they saw, which is
        // the already cleaned name, not the raw SMS / notification text. Follow it from there.
        val finalMerchant = applyUserRenameRules(resolvedMerchant)
        val savedCategory = categoryRuleDao.getCategoryForMerchant(finalMerchant)
        val finalCategory = transaction.category.ifBlank {
            savedCategory ?: categorizerEngine.categorize(finalMerchant).name
        }

        val start = monthStart()
        val previousSpent = transactionDao.sumExpensesSince(start)

        val settings = onGetSettings?.invoke() ?: userPreferences?.settingsFlow?.first()
        val isPro = settings?.isPro == true

        val resolvedAccountId = transaction.accountId ?: run {
            if (accountDao != null) {
                val accounts = accountDao.getAllAccounts()
                val activeAccounts = if (isPro || accounts.size <= 2) {
                    accounts
                } else {
                    val defaultAcc = accounts.firstOrNull { it.isDefault } ?: accounts.first()
                    val secondAcc = accounts.firstOrNull { it.id != defaultAcc.id }
                    listOfNotNull(defaultAcc, secondAcc)
                }
                resolveAccount(transaction.rawSms.orEmpty(), activeAccounts)
            } else {
                null
            }
        }

        val accounts = accountDao?.getAllAccounts() ?: emptyList()
        val rawMessage = transaction.rawSms.orEmpty()
        val otherOwnAccount = findOtherMentionedAccount(rawMessage, resolvedAccountId, accounts)
        val isInternalTransfer = detectInternalTransfer(rawMessage, finalMerchant, accounts) ||
            (hasTransferKeyword(rawMessage) && (otherOwnAccount != null || mentionsSavingsAccount(rawMessage)))
        val transferCounterpart = findTransferCounterpart(transaction, resolvedAccountId)
        // If this side was already filled in automatically from the other notification, take its place
        val autoAddedSide = findAutoAddedSide(transaction, resolvedAccountId)
        val effectiveCategory = if (isInternalTransfer || transferCounterpart != null || autoAddedSide != null) {
            TRANSFER_CATEGORY
        } else {
            finalCategory
        }
        val otherTransferAccount = if (isInternalTransfer && resolvedAccountId != null) {
            otherOwnAccount
                ?: accounts.firstOrNull { it.id != resolvedAccountId && it.name.trim().equals(finalMerchant.trim(), ignoreCase = true) }
                ?: soleSavingsAccount(rawMessage, resolvedAccountId, accounts)
        } else {
            null
        }

        val newTx = transaction.copy(
            id = autoAddedSide?.id ?: transaction.id,
            merchant = otherTransferAccount?.name ?: finalMerchant,
            category = effectiveCategory,
            accountId = resolvedAccountId
        )
        val insertedId = transactionDao.insertTransaction(newTx)
        val savedTx = newTx.copy(id = insertedId)

        if (transferCounterpart != null && !transferCounterpart.category.equals(TRANSFER_CATEGORY, ignoreCase = true)) {
            transactionDao.updateCategory(transferCounterpart.id, TRANSFER_CATEGORY)
        }

        // Banks often notify only the account the money landed in (or left). Record the other
        // side on the user's other account too, so both balances move, unless it already exists.
        if (otherTransferAccount != null && transferCounterpart == null && autoAddedSide == null) {
            val resolvedAccountName = accounts.firstOrNull { it.id == resolvedAccountId }?.name ?: finalMerchant
            transactionDao.insertTransaction(
                TransactionEntity(
                    amount = savedTx.amount,
                    merchant = resolvedAccountName,
                    currency = savedTx.currency,
                    timestamp = savedTx.timestamp + 1,
                    category = TRANSFER_CATEGORY,
                    rawSms = null,
                    isIncome = !savedTx.isIncome,
                    note = AUTO_ADDED_SIDE_NOTE,
                    accountId = otherTransferAccount.id
                )
            )
        }

        onSyncWidget?.invoke() ?: widgetSyncManager?.syncWidget()
        if (settings?.notifyAllTransactions == true) {
            onNotifyNewTransaction?.invoke(savedTx) ?: localNotificationManager?.showNewTransactionNotification(savedTx)
        }
        checkBudgetAlert(previousSpent)

        if (effectiveCategory == TransactionCategory.OTHERS.name) {
            val count = transactionDao.getUncategorizedCount()
            if (count > 0) {
                onNotifyUncategorized?.invoke(count) ?: localNotificationManager?.showUncategorizedReminderNotification(count)
            }
        }

        return savedTx
    }

    private suspend fun applyUserRenameRules(merchant: String): String {
        var current = merchant
        val seen = mutableSetOf(current.lowercase())
        repeat(MAX_RENAME_HOPS) {
            val rule = merchantAliasDao.getAliasForRawName(current.trim()) ?: return current
            if (!rule.isUserDefined) return current
            val next = rule.cleanName.trim()
            if (next.isBlank() || !seen.add(next.lowercase())) return current
            current = next
        }
        return current
    }

    private suspend fun checkBudgetAlert(previousSpent: Double) {
        val settings = onGetSettings?.invoke() ?: userPreferences?.settingsFlow?.first()
        val baseBudget = settings?.monthlyBudget ?: 0.0
        if (baseBudget <= 0) return

        val start = monthStart()
        val totalIncome = if (settings?.isDynamicBudgetEnabled == true) transactionDao.sumIncomeSince(start) else 0.0
        val budget = baseBudget + totalIncome
        val newSpent = transactionDao.sumExpensesSince(start)

        if (budget in previousSpent..<newSpent) {
            onNotifyBudgetAlert?.invoke(true, newSpent - budget, 100) ?: localNotificationManager?.showBudgetAlertNotification(isExceeded = true, amount = newSpent - budget, threshold = 100)
        } else if ((budget * 0.9) in previousSpent..<newSpent) {
            onNotifyBudgetAlert?.invoke(false, budget - newSpent, 90) ?: localNotificationManager?.showBudgetAlertNotification(isExceeded = false, amount = budget - newSpent, threshold = 90)
        } else if ((budget * 0.5) in previousSpent..<newSpent) {
            onNotifyBudgetAlert?.invoke(false, budget - newSpent, 50) ?: localNotificationManager?.showBudgetAlertNotification(isExceeded = false, amount = budget - newSpent, threshold = 50)
        }
    }

    companion object {
        private const val TRANSFER_CATEGORY = "TRANSFER"
        private const val MAX_RENAME_HOPS = 5
        private const val TRANSFER_PAIR_WINDOW_MS = 10 * 60_000L
        internal const val AUTO_ADDED_SIDE_NOTE = "Auto-added: other side of a transfer"
        private val TRANSFER_KEYWORDS = listOf(
            "pripísanie", "prípísanie", "internal transfer", "account to account", "transfer between",
            "vklad", "prevod", "transferred", "between accounts"
        )

        // Slovak banks' own names for a savings account, e.g. Prima banka's "Odkladací účet"
        private val SAVINGS_ACCOUNT_PHRASES = listOf("odkladac", "sporiac", "savings account", "savings vault")

        // Masked IBAN such as "SK*5600*18841*001": the last group identifies the account
        private val MASKED_ACCOUNT_PATTERN = java.util.regex.Pattern.compile("(?i)\\b[A-Z]{2}\\d{0,2}(?:\\*\\d+)+\\*(\\d{3,4})\\b")
    }

    // When the message only says "savings account" without a number the app knows, use the
    // user's savings account if they have exactly one.
    private fun soleSavingsAccount(rawMessage: String, resolvedAccountId: Long, accounts: List<AccountEntity>): AccountEntity? {
        if (!mentionsSavingsAccount(rawMessage)) return null
        return accounts.filter { it.id != resolvedAccountId && it.type == "SAVINGS" }.singleOrNull()
    }

    // An entry this use case added for the other side of a transfer, which a real notification
    // for that side should replace instead of being counted twice.
    private suspend fun findAutoAddedSide(transaction: TransactionEntity, accountId: Long?): TransactionEntity? {
        if (transaction.rawSms == null || accountId == null) return null
        return transactionDao.findByAmountBetween(
            transaction.amount,
            transaction.isIncome,
            transaction.timestamp - TRANSFER_PAIR_WINDOW_MS,
            transaction.timestamp + TRANSFER_PAIR_WINDOW_MS
        ).firstOrNull { it.accountId == accountId && it.note == AUTO_ADDED_SIDE_NOTE }
    }

    private fun mentionsSavingsAccount(rawMessage: String): Boolean {
        return SAVINGS_ACCOUNT_PHRASES.any { rawMessage.contains(it, ignoreCase = true) }
    }

    // Another of the user's accounts named in the message by its masked number, e.g. the savings
    // account in "Prevod z Odkladacieho účtu SK*5600*18841*021".
    private fun findOtherMentionedAccount(
        rawMessage: String,
        resolvedAccountId: Long?,
        accounts: List<AccountEntity>
    ): AccountEntity? {
        val matcher = MASKED_ACCOUNT_PATTERN.matcher(rawMessage)
        while (matcher.find()) {
            val digits = matcher.group(1) ?: continue
            val account = accounts.firstOrNull { acc -> AccountNumbers.matches(acc.accountNumberLast4, digits) }
            if (account != null && account.id != resolvedAccountId) return account
        }
        return null
    }

    private fun monthStart(): Long = com.masum.cipher.core.util.DateTimeUtils.currentMonthStart()

    private fun detectInternalTransfer(
        rawMessage: String,
        merchant: String,
        accounts: List<AccountEntity>
    ): Boolean {
        if (rawMessage.isBlank() || accounts.isEmpty()) return false
        if (!hasTransferKeyword(rawMessage)) return false

        val cleanMerchant = merchant.lowercase()
        return accounts.any { acc ->
            acc.name.trim().lowercase() == cleanMerchant ||
            cleanMerchant.contains(acc.name.trim().lowercase())
        }
    }

    private fun hasTransferKeyword(rawMessage: String?): Boolean {
        if (rawMessage.isNullOrBlank()) return false
        return TRANSFER_KEYWORDS.any { rawMessage.contains(it, ignoreCase = true) }
    }

    // A transfer between two of the user's accounts usually arrives as two notifications, often
    // from different apps: money out of one account and the same amount into another shortly
    // after. Pair them when either side reads like a transfer.
    private suspend fun findTransferCounterpart(transaction: TransactionEntity, accountId: Long?): TransactionEntity? {
        if (transaction.rawSms == null || accountId == null) return null
        val candidates = transactionDao.findByAmountBetween(
            transaction.amount,
            !transaction.isIncome,
            transaction.timestamp - TRANSFER_PAIR_WINDOW_MS,
            transaction.timestamp + TRANSFER_PAIR_WINDOW_MS
        )
        return candidates.firstOrNull { other ->
            other.accountId != null &&
                other.accountId != accountId &&
                other.currency.equals(transaction.currency, ignoreCase = true) &&
                (hasTransferKeyword(transaction.rawSms) || hasTransferKeyword(other.rawSms))
        }
    }

    private fun resolveAccount(
        rawMessage: String,
        accounts: List<AccountEntity>
    ): Long? {
        if (accounts.isEmpty()) return null

        val digitPatterns = listOf(
            MASKED_ACCOUNT_PATTERN,
            java.util.regex.Pattern.compile("(?i)(?:a/c|acct|account|card|ending|ending with|ending in|no\\.?|num|xx|x{2,}|[*]+|\\.{2,})\\s*[:#.-]?\\s*[*xX.]*(\\d{3,4})\\b"),
            java.util.regex.Pattern.compile("(?i)[*xX]{2,}(\\d{3,4})\\b"),
            java.util.regex.Pattern.compile("(?i)\\b(\\d{4})\\s*(?:is debited|was debited|is credited|was credited|used at|spent on)")
        )

        var extractedDigits: String? = null
        if (rawMessage.isNotBlank()) {
            for (pattern in digitPatterns) {
                val matcher = pattern.matcher(rawMessage)
                if (matcher.find()) {
                    val candidate = matcher.group(1)?.trim()
                    if (!candidate.isNullOrBlank()) {
                        extractedDigits = candidate
                        break
                    }
                }
            }
        }

        if (extractedDigits != null) {
            val matchedByDigits = accounts.firstOrNull { acc ->
                AccountNumbers.matches(acc.accountNumberLast4, extractedDigits)
            }
            if (matchedByDigits != null) {
                return matchedByDigits.id
            }
        }

        if (rawMessage.isNotBlank()) {
            val isCreditCardText = rawMessage.contains("credit card", ignoreCase = true) ||
                rawMessage.contains("cc ", ignoreCase = true) ||
                rawMessage.contains("card ending", ignoreCase = true)
            val isWalletText = rawMessage.contains("wallet", ignoreCase = true) ||
                rawMessage.contains("paytm", ignoreCase = true) ||
                rawMessage.contains("upi", ignoreCase = true)

            val matchedByName = accounts.filter { acc ->
                val cleanAccName = acc.name.trim().lowercase()
                if (cleanAccName.length < 2) false
                else {
                    val words = cleanAccName.split(" ").filter { it.length >= 3 }
                    val matchesWhole = rawMessage.contains(cleanAccName, ignoreCase = true)
                    val matchesWord = words.any { word ->
                        rawMessage.contains(Regex("(?i)\\b${Regex.escape(word)}\\b"))
                    }
                    matchesWhole || matchesWord
                }
            }.maxByOrNull { acc ->
                var score = acc.name.length
                if (isCreditCardText && acc.type == "CREDIT_CARD") score += 10
                if (isWalletText && acc.type == "WALLET") score += 10
                if (acc.isDefault) score += 1
                score
            }

            if (matchedByName != null) {
                return matchedByName.id
            }
        }

        val defaultAcc = accounts.firstOrNull { it.isDefault } ?: accounts.firstOrNull()
        return defaultAcc?.id
    }
}
