package com.familyconnect.app.repository.templaterepository

internal interface TemplateRepository {
    enum class Scenario { Content, Empty, TransientError }

    suspend fun load(scenario: Scenario): List<String>
}
