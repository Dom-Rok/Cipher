package com.masum.cipher.ui.settings.parsers

import androidx.lifecycle.viewModelScope
import com.masum.cipher.core.data.local.dao.CustomParserRuleDao
import com.masum.cipher.core.data.local.pref.UserPreferences
import com.masum.cipher.core.mvi.BaseViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CustomParsersViewModel @Inject constructor(
    private val dao: CustomParserRuleDao,
    userPreferences: UserPreferences
) : BaseViewModel<CustomParsersContract.State, CustomParsersContract.Intent, CustomParsersContract.Effect>(
    initialState = CustomParsersContract.State()
) {
    init {
        viewModelScope.launch {
            combine(dao.observeAll(), userPreferences.settingsFlow) { rules, settings ->
                CustomParsersContract.State(
                    isLoading = false,
                    rules = rules,
                    currencyCode = settings.currencyCode
                )
            }.collect { newState -> updateState { newState } }
        }
    }

    override fun handleIntent(intent: CustomParsersContract.Intent) {
        when (intent) {
            is CustomParsersContract.Intent.Save -> viewModelScope.launch { dao.upsert(intent.rule) }
            is CustomParsersContract.Intent.Restore -> viewModelScope.launch { dao.upsert(intent.rule) }
            is CustomParsersContract.Intent.SetEnabled -> viewModelScope.launch {
                dao.upsert(intent.rule.copy(isEnabled = intent.enabled))
            }
            is CustomParsersContract.Intent.AddPreset -> viewModelScope.launch {
                // Skip rules already added (by name) so a second tap does not duplicate them.
                val existing = dao.getAll().map { it.name }.toSet()
                intent.preset.rules()
                    .filter { it.name !in existing }
                    .forEachIndexed { i, rule ->
                        // Distinct timestamps keep the preset's order in the list.
                        dao.upsert(rule.copy(createdAt = System.currentTimeMillis() + i))
                    }
            }
            is CustomParsersContract.Intent.Delete -> viewModelScope.launch {
                dao.delete(intent.rule)
                emitEffect(CustomParsersContract.Effect.ShowUndoDelete(intent.rule))
            }
        }
    }
}
