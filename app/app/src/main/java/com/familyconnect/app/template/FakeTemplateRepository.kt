package com.familyconnect.app.template

import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.delay

internal class FakeTemplateRepository @Inject constructor() : TemplateRepository {
    private var shouldFail = true

    override suspend fun load(scenario: TemplateRepository.Scenario): List<String> {
        delay(600)
        if (scenario == TemplateRepository.Scenario.Empty) return emptyList()
        if (scenario == TemplateRepository.Scenario.TransientError) {
            // Alternate failure and recovery so Retry can demonstrate a transient error.
            val failsThisTime = shouldFail
            shouldFail = !shouldFail
            if (failsThisTime) throw IOException("Không thể tải dữ liệu mẫu.")
        }
        return listOf("Lorem ipsum dolor sit amet.", "Consectetur adipiscing elit.")
    }
}
