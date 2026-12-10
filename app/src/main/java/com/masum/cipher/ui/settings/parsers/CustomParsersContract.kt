package com.masum.cipher.ui.settings.parsers

import androidx.compose.runtime.Immutable
import com.masum.cipher.core.data.local.entity.CustomParserRuleEntity
import com.masum.cipher.core.mvi.UiEffect
import com.masum.cipher.core.sms.CustomParserPresets
import com.masum.cipher.core.mvi.UiIntent
import com.masum.cipher.core.mvi.UiState

class CustomParsersContract {
    sealed class Intent : UiIntent {
        data class Save(val rule: CustomParserRuleEntity) : Intent()
        data class Delete(val rule: CustomParserRuleEntity) : Intent()
        data class Restore(val rule: CustomParserRuleEntity) : Intent()
        data class SetEnabled(val rule: CustomParserRuleEntity, val enabled: Boolean) : Intent()
        data class AddPreset(val preset: CustomParserPresets.Preset) : Intent()
    }

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val rules: List<CustomParserRuleEntity> = emptyList(),
        val currencyCode: String = "INR"
    ) : UiState

    sealed class Effect : UiEffect {
        data class ShowUndoDelete(val rule: CustomParserRuleEntity) : Effect()
    }
}
