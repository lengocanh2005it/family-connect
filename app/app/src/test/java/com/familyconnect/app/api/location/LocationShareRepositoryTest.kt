package com.familyconnect.app.api.location

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class LocationShareRepositoryTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun everyoneShareOmitsRecipients() {
        val body = json.encodeToString(CreateShareRequestDto.serializer(), CreateShareRequestDto("f1", "2026-12-04T15:30:00Z", "cmd-1"))
        assertEquals("""{"familyId":"f1","expiry":"2026-12-04T15:30:00Z","commandId":"cmd-1"}""", body)
    }

    @Test fun recipientShareListsRecipients() {
        val body = json.encodeToString(
            CreateShareRequestDto.serializer(),
            CreateShareRequestDto("f1", "2026-12-04T15:30:00Z", "cmd-1", listOf("u2")),
        )
        assertEquals("""{"familyId":"f1","expiry":"2026-12-04T15:30:00Z","commandId":"cmd-1","recipients":["u2"]}""", body)
    }

    @Test fun publishBodyOmitsMissingBattery() {
        val body = json.encodeToString(
            PublishLocationRequestDto.serializer(),
            PublishLocationRequestDto("s1", 10.0, 106.0, 12.5, "2026-12-04T15:00:00Z", 1),
        )
        assertEquals(
            """{"sampleId":"s1","lat":10.0,"lon":106.0,"accuracy":12.5,"capturedAt":"2026-12-04T15:00:00Z","seq":1}""",
            body,
        )
    }

    @Test fun updateToFamilySendsOnlyTheMode() {
        val body = json.encodeToString(UpdateShareRequestDto.serializer(), UpdateShareRequestDto(VISIBILITY_FAMILY))
        assertEquals("""{"visibilityMode":"FAMILY"}""", body)
    }

    @Test fun updateToRecipientsListsThem() {
        val body = json.encodeToString(
            UpdateShareRequestDto.serializer(),
            UpdateShareRequestDto(VISIBILITY_RECIPIENTS, listOf("u2", "u3")),
        )
        assertEquals("""{"visibilityMode":"RECIPIENTS","recipients":["u2","u3"]}""", body)
    }
}
