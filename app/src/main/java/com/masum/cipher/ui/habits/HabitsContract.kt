package com.masum.cipher.ui.habits

import androidx.compose.runtime.Immutable
import com.masum.cipher.core.data.local.entity.CustomCategoryEntity
import com.masum.cipher.core.domain.habits.HabitSubject
import com.masum.cipher.core.domain.habits.HabitSubjectType
import com.masum.cipher.core.domain.habits.HabitsData
import com.masum.cipher.core.domain.habits.HabitsPeriod
import com.masum.cipher.core.mvi.UiEffect
import com.masum.cipher.core.mvi.UiIntent
import com.masum.cipher.core.mvi.UiState

class HabitsContract {
    sealed class Intent : UiIntent {
        data class SetSubjectType(val type: HabitSubjectType) : Intent()
        data class SelectSubject(val key: String) : Intent()
        data class SetPeriod(val period: HabitsPeriod) : Intent()
    }

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val currencySymbol: String = com.masum.cipher.core.domain.model.AppCurrency.detectDefault().symbol,
        val isHapticsEnabled: Boolean = true,
        val subjectType: HabitSubjectType = HabitSubjectType.CATEGORY,
        val period: HabitsPeriod = HabitsPeriod.MONTHS_6,
        /** Subjects available for the current type and period, biggest spend first. */
        val subjects: List<HabitSubject> = emptyList(),
        val selectedKey: String? = null,
        val data: HabitsData = HabitsData.empty(),
        val customCategories: List<CustomCategoryEntity> = emptyList()
    ) : UiState {
        val selectedSubject: HabitSubject? get() = subjects.firstOrNull { it.key == selectedKey }
    }

    sealed class Effect : UiEffect
}
