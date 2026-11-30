package com.familyconnect.app.ui.template

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.repository.templaterepository.TemplateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
internal class TemplateViewModel @Inject constructor(
    private val repository: TemplateRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<TemplateUiState>(TemplateUiState.Initial)
    val state = _state.asStateFlow()
    private var lastScenario: TemplateRepository.Scenario? = null

    fun load(scenario: TemplateRepository.Scenario) {
        val current = _state.value
        if (current is TemplateUiState.Loading) return
        val previous = if (current is TemplateUiState.Error) current.previous else current
        lastScenario = scenario
        _state.value = TemplateUiState.Loading(previous)
        viewModelScope.launch {
            try {
                val items = repository.load(scenario)
                _state.value = if (items.isEmpty()) TemplateUiState.Empty else TemplateUiState.Content(items)
            } catch (error: CancellationException) {
                _state.value = previous
                throw error
            } catch (_: Exception) {
                _state.value = TemplateUiState.Error(previous, "Unable to load data. Please try again.")
            }
        }
    }

    fun retry() {
        if (_state.value is TemplateUiState.Error) lastScenario?.let(::load)
    }
}
