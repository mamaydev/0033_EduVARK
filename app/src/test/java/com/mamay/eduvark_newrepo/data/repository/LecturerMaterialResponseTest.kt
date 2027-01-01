package com.mamay.eduvark_newrepo.data.repository

import com.mamay.eduvark_newrepo.core.network.NetworkModule
import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.UploadPayload
import com.mamay.eduvark_newrepo.domain.model.VarkType
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LecturerMaterialResponseTest {
    private val row = """{"id":"m1","topicId":"topic","vark":"VISUAL","title":"ERD","kind":"LINK","url":"https://example.org"}"""

    private fun repository(body: String): TopicRepositoryImpl {
        val json = NetworkModule.provideJson()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (request.method == "POST") 201 else 200).message("Local response")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val api = NetworkModule.provideEduVarkApi(NetworkModule.provideRetrofit(json, client))
        return TopicRepositoryImpl(api, ApiExecutor(json), json)
    }

    @Test
    fun onlyAnExplicitEmptyListMayReplaceSavedMaterialsWithAnEmptyList() = runTest {
        assertTrue(repository("""{"data":[]}""").listLecturerMaterials("topic").isEmpty())
        for (body in listOf("{}", """{"data":null}""", """{"data":[],"error":{}}""")) {
            val failure = runCatching { repository(body).listLecturerMaterials("topic") }.exceptionOrNull()
            assertTrue(failure is AppFailure)
        }
    }

    @Test
    fun aRefreshCannotDisplayMaterialsFromAnotherTopicOrWithoutAnId() = runTest {
        for (invalid in listOf(row.replace("m1", ""), row.replace("\"topic\"", "\"other\""))) {
            val failure = runCatching {
                repository("""{"data":[$invalid]}""").listLecturerMaterials("topic")
            }.exceptionOrNull()
            assertTrue(failure is AppFailure)
        }
    }

    @Test
    fun fileReplacementMustPreserveTheMaterialIdAndFileKind() = runTest {
        val upload = UploadPayload("file.pdf", "application/pdf", 1) { byteArrayOf(1).inputStream() }
        val file = row.replace("LINK", "FILE")
        for (invalid in listOf(row, file.replace("m1", "other"))) {
            val body = """{"data":{"material":$invalid,"previousFileDeletion":"PENDING"}}"""
            val failure = runCatching { repository(body).replaceMaterialFile("m1", upload) }.exceptionOrNull()
            assertTrue(failure is AppFailure)
        }
    }

    @Test
    fun aConfirmedRowMustIdentifyTheCreatedMaterialAndItsCategory() = runTest {
        suspend fun create(body: String) = repository(body)
            .createLinkMaterial("topic", "ERD", VarkType.VISUAL, "https://example.org")
        val success = """{"data":$row}"""
        assertEquals("m1", create(success).id)
        for (body in listOf(
            success.replace("m1", ""),
            success.replace("\"topic\"", "\"elsewhere\""),
            success.replace("VISUAL", "AURAL"),
            success.replace("LINK", "FILE"),
            """{"data":$row,"error":{}}""",
        )) {
            assertTrue(runCatching { create(body) }.exceptionOrNull() is AppFailure)
        }
    }
}
