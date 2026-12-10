package com.familyconnect.app.api.moments

import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.apiCall
import com.familyconnect.app.di.AuthenticatedApi
import javax.inject.Inject
import kotlinx.serialization.json.Json
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import retrofit2.Retrofit

internal class MomentUploadRepositoryImpl @Inject constructor(
    @AuthenticatedApi retrofit: Retrofit,
    private val json: Json,
) : MomentUploadRepository {
    private val service = retrofit.create(MomentUploadService::class.java)

    override suspend fun uploadPhoto(familyId: String, jpeg: ByteArray, session: AccessToken?, onProgress: (Float) -> Unit) =
        json.apiCall {
            val body = ProgressRequestBody(jpeg, JPEG, onProgress)
            service.upload(familyId, MultipartBody.Part.createFormData("file", "moment.jpg", body), session)
        }

    override suspend fun createMoment(familyId: String, request: CreateMomentRequest, session: AccessToken?) =
        json.apiCall { service.create(familyId, request, session) }

    private companion object {
        val JPEG = "image/jpeg".toMediaType()
    }
}

private class ProgressRequestBody(
    private val bytes: ByteArray,
    private val type: MediaType,
    private val onProgress: (Float) -> Unit,
) : RequestBody() {
    override fun contentType() = type

    override fun contentLength() = bytes.size.toLong()

    override fun writeTo(sink: BufferedSink) {
        var written = 0
        while (written < bytes.size) {
            val count = minOf(CHUNK_BYTES, bytes.size - written)
            sink.write(bytes, written, count)
            written += count
            onProgress(written.toFloat() / bytes.size)
        }
    }

    private companion object {
        const val CHUNK_BYTES = 16 * 1024
    }
}
