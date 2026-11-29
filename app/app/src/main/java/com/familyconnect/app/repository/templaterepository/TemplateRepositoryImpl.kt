package com.familyconnect.app.repository.templaterepository

import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.delay

internal class TemplateRepositoryImpl @Inject constructor() : TemplateRepository {
    private var shouldFail = true

    override suspend fun load(scenario: TemplateRepository.Scenario): List<String> {
        delay(600)
        if (scenario == TemplateRepository.Scenario.Empty) return emptyList()
        if (scenario == TemplateRepository.Scenario.TransientError) {
            val failsThisTime = shouldFail
            shouldFail = !shouldFail
            if (failsThisTime) throw IOException("Unable to load sample data.")
        }
        return listOf("Lorem ipsum dolor sit amet.", "Consectetur adipiscing elit.")
    }
}
