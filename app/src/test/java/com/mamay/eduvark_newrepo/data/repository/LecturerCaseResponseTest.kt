package com.mamay.eduvark_newrepo.data.repository

import com.mamay.eduvark_newrepo.core.network.NetworkModule
import com.mamay.eduvark_newrepo.core.session.CacheLookup
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LecturerCaseResponseTest {
    private val cache = SessionDataCache()
    private val json = NetworkModule.provideJson()
    private val complete = """
        {"data":{"id":"case","topicId":"topic","instructions":"Jawab soal",
          "deadlineAt":"2030-05-03T17:00:45.987Z","submissionCount":2}}
    """.trimIndent()

    // Exercise the actual Retrofit converter without sending any network traffic.
    private fun repository(body: String): CaseRepositoryImpl {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val api = NetworkModule.provideEduVarkApi(NetworkModule.provideRetrofit(json, client))
        return CaseRepositoryImpl(api, ApiExecutor(json), json)
    }

    private suspend fun read(body: String) =
        GetLecturerCaseUseCase(repository(body), cache)("topic")

    @Test
    fun explicitNullIsACacheableAbsence() = runTest {
        assertNull(read("""{"data":null}"""))
        assertEquals(CacheLookup.Present(null), cache.lookupLecturerCase("topic"))
    }

    @Test
    fun existingCaseRetainsItsDeadlineAndSubmissionCount() = runTest {
        val study = requireNotNull(read(complete))
        assertEquals("2030-05-03T17:00:45.987Z", study.deadlineAt)
        assertEquals(2, study.submissionCount)
    }

    @Test
    fun missingDataOrAnErrorCannotEnableCreation() = runTest {
        assertRejected("{}")
        assertRejected("""{"error":{"code":"TOPIC_NOT_FOUND"}}""")
        assertRejected("""{"data":null,"error":{"message":"Gagal"}}""")
    }

    @Test
    fun incompleteOrInvalidCasesAreNotCachedAsEditable() = runTest {
        assertRejected(complete.replace(""","submissionCount":2""", ""))
        assertRejected(complete.replace("2030-05-03T17:00:45.987Z", ""))
        assertRejected(complete.replace("2030-05-03", "2030-02-30"))
        assertRejected(complete.replace("45.987Z", "45.987Zxx"))
        assertRejected(complete.replace("45.987Z", "45"))
        assertRejected(complete.replace("Jawab soal", ""))
        assertRejected(complete.replace("\"topic\"", "\"other\""))
    }

    @Test
    fun incompleteSaveResponseCannotUnlockAnExistingDeadline() = runTest {
        val incomplete = complete.replace(""","submissionCount":2""", "")
        val failure = runCatching {
            repository(incomplete).upsertCase("topic", null, "Koreksi", "2030-05-03T17:00:45.987Z")
        }.exceptionOrNull()
        assertTrue(failure is AppFailure)
    }

    private suspend fun assertRejected(body: String) {
        val failure = runCatching { read(body) }.exceptionOrNull()
        assertTrue("expected a read failure for $body", failure is AppFailure)
        assertEquals(CacheLookup.Missing, cache.lookupLecturerCase("topic"))
    }
}
