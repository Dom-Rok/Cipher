package com.masum.cipher.ui.habits

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.masum.cipher.core.data.local.pref.UserPreferences
import com.masum.cipher.core.data.repository.CategoryRepository
import com.masum.cipher.core.data.repository.TransactionRepository
import com.masum.cipher.core.domain.habits.HabitSubjectType
import com.masum.cipher.core.domain.habits.HabitsCalculator
import com.masum.cipher.core.domain.habits.HabitsData
import com.masum.cipher.core.domain.habits.HabitsPeriod
import com.masum.cipher.core.mvi.BaseViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HabitsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val transactionRepository: TransactionRepository,
    private val categoryRepository: CategoryRepository,
    private val userPreferences: UserPreferences
) : BaseViewModel<HabitsContract.State, HabitsContract.Intent, HabitsContract.Effect>(
    initialState = HabitsContract.State(currencySymbol = userPreferences.getCachedCurrencySymbol())
) {

    private data class Selection(
        val type: HabitSubjectType,
        val key: String?,
        val period: HabitsPeriod
    )

    private val selection = MutableStateFlow(
        Selection(
            type = savedStateHandle.get<String>("type")
                ?.let { runCatching { HabitSubjectType.valueOf(it) }.getOrNull() }
                ?: HabitSubjectType.CATEGORY,
            // Navigation arguments are URL-decoded by the NavHost already.
            key = savedStateHandle.get<String>("key")?.takeIf { it.isNotBlank() },
            period = HabitsPeriod.MONTHS_6
        )
    )

    init {
        viewModelScope.launch {
            combine(
                transactionRepository.getAllTransactions(),
                categoryRepository.getAllCustomCategoriesFlow(),
                userPreferences.settingsFlow,
                selection
            ) { transactions, categories, settings, sel ->
                val subjects = HabitsCalculator.subjects(transactions, sel.type, sel.period)
                val resolvedKey = sel.key?.takeIf { key -> subjects.any { it.key == key } }
                    ?: subjects.firstOrNull()?.key
                val data = resolvedKey?.let {
                    HabitsCalculator.compute(transactions, sel.type, it, sel.period)
                } ?: HabitsData.empty()

                HabitsContract.State(
                    isLoading = false,
                    currencySymbol = settings.currencySymbol,
                    isHapticsEnabled = settings.isHapticsEnabled,
                    subjectType = sel.type,
                    period = sel.period,
                    subjects = subjects,
                    selectedKey = resolvedKey,
                    data = data,
                    customCategories = categories
                )
            }
                .flowOn(Dispatchers.Default)
                .collect { newState -> updateState { newState } }
        }
    }

    override fun handleIntent(intent: HabitsContract.Intent) {
        when (intent) {
            // Switching type resets the subject so the top item of the new list is shown.
            is HabitsContract.Intent.SetSubjectType ->
                selection.value = selection.value.copy(type = intent.type, key = null)
            is HabitsContract.Intent.SelectSubject ->
                selection.value = selection.value.copy(key = intent.key)
            is HabitsContract.Intent.SetPeriod ->
                selection.value = selection.value.copy(period = intent.period)
        }
    }
}
