package com.familyconnect.app.template

internal interface TemplateRepository {
    enum class Scenario { Content, Empty, TransientError }

    suspend fun load(scenario: Scenario): List<String>
}
