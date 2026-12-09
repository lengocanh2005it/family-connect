package com.familyconnect.app.api.moments

import com.familyconnect.app.api.profile.ProfileService
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.model.MomentEdit
import com.familyconnect.app.repository.momentsrepository.MomentsRepositoryImpl
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class MomentHttpClientTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var retrofit: Retrofit

    private val queued = ArrayDeque<MockResponse>()

    private var me: MockResponse = MockResponse().setResponseCode(500)

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/v1/me") me else synchronized(queued) { queued.removeFirst() }
        }
        server.start()
        retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @After fun tearDown() { server.shutdown() }

    private fun response(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun respond(code: Int, body: String) {
        synchronized(queued) { queued.addLast(response(code, body)) }
    }

    @Test
    fun uploadSendsMultipartJpegAndReportsProgress() = runTest {
        respond(201, """{"id":"m-1","familyId":"f-1","uploaderId":"u-1","mimeType":"image/jpeg","sizeBytes":3,"width":1,"height":1,"createdAt":"2026-12-03T01:00:00.000Z"}""")
        val progress = mutableListOf<Float>()
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

        val result = MomentUploadRepositoryImpl(retrofit, json).uploadPhoto("f-1", jpeg) { progress += it }

        assertEquals(ApiResult.Success(UploadedMedia("m-1")), result)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/families/f-1/media", request.path)
        assertTrue(request.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
        val body = request.body.readUtf8()
        assertTrue(body.contains("""Content-Disposition: form-data; name="file"; filename="moment.jpg""""))
        assertTrue(body.contains("Content-Type: image/jpeg"))
        assertEquals(1f, progress.last())
    }

    @Test
    fun createSendsContractBodyWithoutNullFields() = runTest {
        respond(201, """{"id":"moment-1","familyId":"f-1","authorId":"u-1","requestId":"r-1","author":{"id":"u-1","displayName":"Minh","avatarPath":null},"caption":"Hi","placeName":null,"lat":null,"lon":null,"momentAt":"2026-12-03T01:00:00.000Z","createdAt":"2026-12-03T01:00:00.000Z","updatedAt":"2026-12-03T01:00:00.000Z","media":[],"commentCount":0,"reactionCounts":{}}""")

        val result = MomentUploadRepositoryImpl(retrofit, json).createMoment(
            "f-1",
            CreateMomentRequest(requestId = "r-1", caption = "Hi", mediaIds = listOf("m-1"), momentAt = "2026-12-03T01:00:00Z"),
        )

        assertEquals(ApiResult.Success(CreatedMoment("moment-1")), result)
        val request = server.takeRequest()
        assertEquals("/v1/families/f-1/moments", request.path)
        val sent = json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals(setOf("requestId", "caption", "mediaIds", "momentAt"), sent.keys)
        assertEquals("m-1", sent.getValue("mediaIds").jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun retryReturning200IsStillSuccess() = runTest {
        respond(200, """{"id":"moment-1","familyId":"f-1","authorId":"u-1","requestId":"r-1","author":{"id":"u-1","displayName":"Minh"},"momentAt":"2026-12-03T01:00:00.000Z","createdAt":"2026-12-03T01:00:00.000Z","updatedAt":"2026-12-03T01:00:00.000Z"}""")

        val result = MomentUploadRepositoryImpl(retrofit, json).createMoment("f-1", CreateMomentRequest(requestId = "r-1"))

        assertEquals(ApiResult.Success(CreatedMoment("moment-1")), result)
    }

    @Test
    fun feedParsesContractPageAndFollowsCursor() = runTest {
        respond(200, """{"items":[{"id":"a","familyId":"f-1","authorId":"u-1","requestId":"r-a","author":{"id":"u-1","displayName":"Minh","avatarPath":null},"caption":"Sunset","placeName":"Da Lat","lat":11.94,"lon":108.45,"momentAt":"2026-12-03T01:00:00.000Z","createdAt":"2026-12-03T01:00:00.000Z","updatedAt":"2026-12-03T01:00:00.000Z","media":[{"id":"m-a","mimeType":"image/webp","sizeBytes":10,"sortOrder":0}],"commentCount":2,"reactionCounts":{}}],"nextCursor":"next=1"}""")
        respond(200, """{"items":[],"nextCursor":null}""")
        val repository = realRepository()

        assertEquals(ApiResult.Success(Unit), repository.refresh("f-1"))
        val moment = repository.moments.value.single()
        assertEquals(listOf("m-a"), moment.mediaIds)
        assertEquals("Da Lat", moment.place?.label)
        assertEquals(2, moment.commentCount)
        val paths = listOf(server.takeRequest().path, server.takeRequest().path)
        assertTrue("/v1/families/f-1/moments" in paths)
        assertTrue("/v1/me" in paths)

        repository.loadMore()
        assertEquals("/v1/families/f-1/moments?cursor=next%3D1", server.takeRequest().path)
        assertFalse(repository.hasMore)
    }

    @Test
    fun editDeleteAndCommentCallsMatchTheContract() = runTest {
        val repository = realRepository()
        respond(200, MOMENT_A.replace("\"Sunset\"", "null"))
        respond(204, "")
        respond(200, """{"items":[$COMMENT],"nextCursor":"c=1"}""")
        respond(201, COMMENT)
        respond(200, COMMENT.replace("Great photo!", "Edited"))
        respond(204, "")

        assertTrue(repository.updateMoment("a", MomentEdit(caption = "", clearPlace = true)) is ApiResult.Success)
        val patch = server.takeRequest()
        assertEquals("PATCH" to "/v1/moments/a", patch.method to patch.path)
        assertEquals(
            json.parseToJsonElement("""{"caption":null,"placeName":null,"lat":null,"lon":null}"""),
            json.parseToJsonElement(patch.body.readUtf8()),
        )

        assertEquals(ApiResult.Success(Unit), repository.deleteMoment("a"))
        server.takeRequest().let { assertEquals("DELETE" to "/v1/moments/a", it.method to it.path) }

        val page = (repository.loadComments("a", "c=0") as ApiResult.Success).value
        assertEquals("Great photo!", page.items.single().text)
        assertEquals("c=1", page.nextCursor)
        server.takeRequest().let { assertEquals("GET" to "/v1/moments/a/comments?cursor=c%3D0", it.method to it.path) }

        assertTrue(repository.addComment("a", " Great photo! ") is ApiResult.Success)
        server.takeRequest().let {
            assertEquals("POST" to "/v1/moments/a/comments", it.method to it.path)
            assertEquals("""{"body":"Great photo!"}""", it.body.readUtf8())
        }

        assertEquals("Edited", (repository.editComment("c-1", "Edited") as ApiResult.Success).value.text)
        server.takeRequest().let {
            assertEquals("PATCH" to "/v1/comments/c-1", it.method to it.path)
            assertEquals("""{"body":"Edited"}""", it.body.readUtf8())
        }

        assertEquals(ApiResult.Success(Unit), repository.deleteComment("a", "c-1"))
        server.takeRequest().let { assertEquals("DELETE" to "/v1/comments/c-1", it.method to it.path) }
    }

    @Test
    fun meGivesTheProfileIdUsedAsAuthorId() = runTest {
        me = response(200, """{"id":"u-1","email":"me@example.test","displayName":"Minh"}""")
        respond(200, """{"items":[],"nextCursor":null}""")
        val repository = realRepository()

        repository.refresh("f-1")

        assertEquals("u-1", repository.myProfileId.value)
    }

    private fun realRepository() =
        MomentsRepositoryImpl(
            retrofit.create(MomentsService::class.java),
            retrofit.create(ProfileService::class.java),
            json,
            com.familyconnect.app.core.cache.FakeCacheDao(),
            com.familyconnect.app.core.cache.CachePolicy(com.familyconnect.app.core.cache.MutableClock()),
        )

    private companion object {
        const val MOMENT_A = """{"id":"a","familyId":"f-1","authorId":"u-1","requestId":"r-a","author":{"id":"u-1","displayName":"Minh","avatarPath":null},"caption":"Sunset","placeName":null,"lat":null,"lon":null,"momentAt":"2026-12-03T01:00:00.000Z","createdAt":"2026-12-03T01:00:00.000Z","updatedAt":"2026-12-03T02:00:00.000Z","media":[],"commentCount":0,"reactionCounts":{}}"""
        const val COMMENT = """{"id":"c-1","momentId":"a","authorId":"u-1","author":{"id":"u-1","displayName":"Minh","avatarPath":null},"body":"Great photo!","createdAt":"2026-12-03T01:00:00.000Z","updatedAt":"2026-12-03T01:00:00.000Z"}"""
    }
}
