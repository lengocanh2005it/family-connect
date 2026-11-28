package com.familyconnect.app.ui.template

internal sealed interface TemplateUiState {
    data object Initial : TemplateUiState
    data class Loading(val previous: TemplateUiState) : TemplateUiState
    data class Content(val items: List<String>) : TemplateUiState
    data object Empty : TemplateUiState
    data class Error(val previous: TemplateUiState, val message: String) : TemplateUiState
}
