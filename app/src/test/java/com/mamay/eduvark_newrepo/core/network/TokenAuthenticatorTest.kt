package com.mamay.eduvark_newrepo.core.network

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.mamay.eduvark_newrepo.core.datastore.SessionEndReason
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.core.datastore.SessionStore
import com.mamay.eduvark_newrepo.data.remote.dto.RefreshRequest
import com.mamay.eduvark_newrepo.data.remote.dto.RefreshResponse
import com.mamay.eduvark_newrepo.data.remote.dto.TokenPairDto
import com.mamay.eduvark_newrepo.domain.model.AuthSession
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.HttpException
import retrofit2.Response as RetrofitResponse

class TokenAuthenticatorTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: SessionStore
    private lateinit var refreshApi: FakeRefreshApi
    private lateinit var authenticator: TokenAuthenticator

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(folder.root, "authenticator.preferences_pb") },
        )
        store = SessionStore(dataStore)
        refreshApi = FakeRefreshApi()
        authenticator = TokenAuthenticator(store, refreshApi)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun successfulRefreshRetriesWithTheRotatedAccessToken() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { response("new-access", "new-refresh") }
        val request = requestWith(store.activeEpoch(), failedToken = "access-token")

        val retried = authenticator.authenticate(null, unauthorized(request))

        assertNotNull(retried)
        assertEquals("Bearer new-access", retried!!.header("Authorization"))
        assertEquals(1, refreshApi.calls)
        assertEquals("new-access", store.readStoredSession().accessToken)
        val retriedTag = retried.tag(SessionRequestTag::class.java)!!
        assertEquals(1, retriedTag.authRetryCount)
        assertEquals(1L, retriedTag.credentialVersion)
    }

    @Test
    fun transientNetworkFailurePreservesTheSessionForAControlledRetry() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { throw IOException("network down") }
        val request = requestWith(store.activeEpoch(), failedToken = "access-token")

        assertThrows(IOException::class.java) {
            authenticator.authenticate(null, unauthorized(request))
        }
        val preserved = store.readStoredSession()
        assertNotNull(preserved.snapshot as? SessionSnapshot.Active)
        assertEquals("access-token", preserved.accessToken)
        assertEquals("refresh-token", preserved.refreshToken)
    }

    @Test
    fun sameAccessTokenWithANewCredentialVersionIsStillRetriedOnce() = runBlocking {
        store.saveSession(session())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        // A server may rotate only the refresh token while re-issuing the same
        // access-token string. The version still proves the credential changed.
        store.saveRefreshedTokens(
            expectedEpoch = active.epoch,
            expectedRefreshToken = "refresh-token",
            expectedCredentialVersion = 0L,
            accessToken = "access-token",
            refreshToken = "rotated-refresh",
        )
        val request = requestWith(active.epoch, failedToken = "access-token")

        val retried = authenticator.authenticate(null, unauthorized(request))

        assertNotNull(retried)
        assertEquals("Bearer access-token", retried!!.header("Authorization"))
        assertEquals(0, refreshApi.calls)
        assertEquals(1, retried.tag(SessionRequestTag::class.java)!!.authRetryCount)
        assertEquals(1L, retried.tag(SessionRequestTag::class.java)!!.credentialVersion)
        assertNotNull(store.readStoredSession().snapshot as? SessionSnapshot.Active)
    }

    @Test
    fun exhaustedRetryForANewerCredentialVersionDoesNotRefreshOrEndTheSession() = runBlocking {
        store.saveSession(session())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        store.saveRefreshedTokens(
            expectedEpoch = active.epoch,
            expectedRefreshToken = "refresh-token",
            expectedCredentialVersion = 0L,
            accessToken = "access-token",
            refreshToken = "rotated-refresh",
        )
        val request = requestWith(
            active.epoch,
            failedToken = "access-token",
            credentialVersion = 0L,
            authRetryCount = 1,
        )

        assertNull(authenticator.authenticate(null, unauthorized(request)))
        assertEquals(0, refreshApi.calls)
        assertNotNull(store.readStoredSession().snapshot as? SessionSnapshot.Active)
        assertEquals("rotated-refresh", store.readStoredSession().refreshToken)
    }

    @Test
    fun cancellationPropagatesThroughTheSuspendRefreshPath() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { throw CancellationException("test cancellation") }
        val request = requestWith(store.activeEpoch(), failedToken = "access-token")

        assertThrows(CancellationException::class.java) {
            runBlocking {
                authenticator.refreshFor(
                    tag = request.tag(SessionRequestTag::class.java)!!,
                    response = unauthorized(request),
                    request = request,
                )
            }
        }
        assertNotNull(store.readStoredSession().snapshot as? SessionSnapshot.Active)
    }

    @Test
    fun cancellationAtTheSynchronousOkHttpBoundaryBecomesARetryableIoFailure() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { throw CancellationException("test cancellation") }
        val request = requestWith(store.activeEpoch(), failedToken = "access-token")

        val failure = assertThrows(IOException::class.java) {
            authenticator.authenticate(null, unauthorized(request))
        }
        assertTrue(
            "the synchronous OkHttp boundary must not leak CancellationException",
            failure !is CancellationException,
        )
        assertNotNull(store.readStoredSession().snapshot as? SessionSnapshot.Active)
        assertEquals("access-token", store.readStoredSession().accessToken)
        assertEquals("refresh-token", store.readStoredSession().refreshToken)
    }

    @Test
    fun actualOkHttpCallRetriesTheSameAccessTokenWhenOnlyTheVersionChanged() = runBlocking {
        store.saveSession(session())
        runBlocking {
            val active = store.readStoredSession().snapshot as SessionSnapshot.Active
            store.saveRefreshedTokens(
                expectedEpoch = active.epoch,
                expectedRefreshToken = "refresh-token",
                expectedCredentialVersion = 0L,
                accessToken = "access-token",
                refreshToken = "rotated-refresh",
            )
        }
        SyntheticAuthServer(listOf(401 to "", 200 to "ok")).use { server ->
            val client = OkHttpClient.Builder().authenticator(authenticator).build()
            val request = Request.Builder()
                .url(server.url)
                .header("Authorization", "Bearer access-token")
                .tag(
                    SessionRequestTag::class.java,
                    SessionRequestTag(epoch = runBlocking { store.activeEpoch() }),
                )
                .build()

            val response = client.newCall(request).execute()

            response.use { assertEquals(200, it.code) }
            assertEquals(2, server.requests.get())
            assertEquals(0, refreshApi.calls)
            assertNotNull(runBlocking { store.readStoredSession() }.snapshot as? SessionSnapshot.Active)
        }
    }

    @Test
    fun actualOkHttpCallForAnExhaustedRetryReturnsThe401WithoutTerminalState() = runBlocking {
        store.saveSession(session())
        runBlocking {
            val active = store.readStoredSession().snapshot as SessionSnapshot.Active
            store.saveRefreshedTokens(
                expectedEpoch = active.epoch,
                expectedRefreshToken = "refresh-token",
                expectedCredentialVersion = 0L,
                accessToken = "access-token",
                refreshToken = "rotated-refresh",
            )
        }
        SyntheticAuthServer(listOf(401 to "")).use { server ->
            val client = OkHttpClient.Builder().authenticator(authenticator).build()
            val request = Request.Builder()
                .url(server.url)
                .header("Authorization", "Bearer access-token")
                .tag(
                    SessionRequestTag::class.java,
                    SessionRequestTag(
                        epoch = runBlocking { store.activeEpoch() },
                        credentialVersion = 0L,
                        authRetryCount = 1,
                    ),
                )
                .build()

            val response = client.newCall(request).execute()

            response.use { assertEquals(401, it.code) }
            assertEquals(1, server.requests.get())
            assertEquals(0, refreshApi.calls)
            assertNotNull(runBlocking { store.readStoredSession() }.snapshot as? SessionSnapshot.Active)
        }
    }

    @Test
    fun actualOkHttpCallMapsCancellationToIoFailureAndKeepsTheSession() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { throw CancellationException("test cancellation") }
        SyntheticAuthServer(listOf(401 to "")).use { server ->
            val client = OkHttpClient.Builder().authenticator(authenticator).build()
            val request = Request.Builder()
                .url(server.url)
                .header("Authorization", "Bearer access-token")
                .tag(
                    SessionRequestTag::class.java,
                    SessionRequestTag(epoch = runBlocking { store.activeEpoch() }),
                )
                .build()

            val failure = assertThrows(IOException::class.java) {
                client.newCall(request).execute()
            }

            assertTrue(failure !is CancellationException)
            assertEquals(1, server.requests.get())
            val preserved = runBlocking { store.readStoredSession() }
            assertNotNull(preserved.snapshot as? SessionSnapshot.Active)
            assertEquals("access-token", preserved.accessToken)
            assertEquals("refresh-token", preserved.refreshToken)
        }
    }

    @Test
    fun rateLimitedRefreshIsTransientNotTerminal() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { throw httpError(429) }
        val request = requestWith(store.activeEpoch(), failedToken = "access-token")

        assertThrows(IOException::class.java) {
            authenticator.authenticate(null, unauthorized(request))
        }
        assertNotNull(store.readStoredSession().snapshot as? SessionSnapshot.Active)
        assertEquals("access-token", store.readStoredSession().accessToken)
    }

    @Test
    fun serverErrorDuringRefreshIsTransientNotTerminal() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { throw httpError(500) }
        val request = requestWith(store.activeEpoch(), failedToken = "access-token")

        assertThrows(IOException::class.java) {
            authenticator.authenticate(null, unauthorized(request))
        }
        assertNotNull(store.readStoredSession().snapshot as? SessionSnapshot.Active)
    }

    @Test
    fun rejectedRefreshEndsTheSessionWithAnExplainableReason() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { throw httpError(401) }
        val request = requestWith(store.activeEpoch(), failedToken = "access-token")

        assertNull(authenticator.authenticate(null, unauthorized(request)))
        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.REFRESH_REJECTED),
            store.readStoredSession().snapshot,
        )
        assertNull(store.readStoredSession().accessToken)
    }

    @Test
    fun secondUnauthorizedResponseForTheSameRetriedCredentialIsTerminal() = runBlocking {
        store.saveSession(session())
        val request = requestWith(
            store.activeEpoch(),
            failedToken = "access-token",
            authRetryCount = 1,
        )

        assertNull(authenticator.authenticate(null, unauthorized(request)))
        assertEquals(0, refreshApi.calls)
        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.SESSION_EXPIRED),
            store.readStoredSession().snapshot,
        )
    }

    @Test
    fun redirectHistoryDoesNotConsumeTheSingleAuthenticationRetry() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { response("new-access", "new-refresh") }
        val request = requestWith(store.activeEpoch(), failedToken = "access-token")
        val prior = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(302)
            .message("Found")
            .build()
        val second = unauthorized(request).newBuilder().priorResponse(prior).build()

        val retried = authenticator.authenticate(null, second)

        assertNotNull(retried)
        assertEquals(1, refreshApi.calls)
        assertNotNull(store.readStoredSession().snapshot as? SessionSnapshot.Active)
    }

    @Test
    fun crossOriginRedirectReceivesNoCredentialAndDoesNotChangeTheSession() = runBlocking {
        store.saveSession(session())
        val crossOrigin = Request.Builder()
            .url("https://other-origin.test/api/v1/auth/me")
            .header("Authorization", "Bearer access-token")
            .tag(
                SessionRequestTag::class.java,
                SessionRequestTag(
                    epoch = store.activeEpoch(),
                    credentialVersion = 0L,
                    authenticatedOrigin = "https://example.test:443",
                ),
            )
            .build()

        val retried = authenticator.authenticate(null, unauthorized(crossOrigin))

        assertNull("a redirect to another origin must not be retried with credentials", retried)
        assertEquals(0, refreshApi.calls)
        assertNotNull(store.readStoredSession().snapshot as? SessionSnapshot.Active)
        assertEquals("access-token", store.readStoredSession().accessToken)
    }

    @Test
    fun staleRetriedResponseCannotEndARefreshedSession() = runBlocking {
        store.saveSession(session(access = "old-access"))
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        store.saveRefreshedTokens(
            expectedEpoch = active.epoch,
            expectedRefreshToken = "refresh-token",
            expectedCredentialVersion = 0L,
            accessToken = "rotated-access",
            refreshToken = "rotated-refresh",
        )
        val request = requestWith(active.epoch, failedToken = "old-access", authRetryCount = 1)

        assertNull(authenticator.authenticate(null, unauthorized(request)))
        assertEquals(0, refreshApi.calls)
        assertNotNull(store.readStoredSession().snapshot as? SessionSnapshot.Active)
        assertEquals("rotated-access", store.readStoredSession().accessToken)
    }

    @Test
    fun responseBoundToAnOldEpochCannotRefreshANewerLogin() = runBlocking {
        store.saveSession(session(access = "old-access"))
        val oldEpoch = store.activeEpoch()
        store.saveSession(session(access = "new-access"))
        val request = requestWith(oldEpoch, failedToken = "old-access")

        assertNull(authenticator.authenticate(null, unauthorized(request)))
        assertEquals(0, refreshApi.calls)
        assertEquals("new-access", store.readStoredSession().accessToken)
    }

    @Test
    fun parallelCallThatAlreadyRefreshedReusesTheStoredToken() = runBlocking {
        store.saveSession(session(access = "old-access"))
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        store.saveRefreshedTokens(
            expectedEpoch = active.epoch,
            expectedRefreshToken = "refresh-token",
            expectedCredentialVersion = 0L,
            accessToken = "already-refreshed",
            refreshToken = "rotated-refresh",
        )
        val request = requestWith(active.epoch, failedToken = "old-access")

        val retried = authenticator.authenticate(null, unauthorized(request))

        assertEquals("Bearer already-refreshed", retried!!.header("Authorization"))
        assertEquals(0, refreshApi.calls)
        assertEquals(
            1L,
            retried.tag(SessionRequestTag::class.java)!!.credentialVersion,
        )
    }

    @Test
    fun emptyRefreshPayloadIsTerminal() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { RefreshResponse(data = null) }
        val request = requestWith(store.activeEpoch(), failedToken = "access-token")

        assertNull(authenticator.authenticate(null, unauthorized(request)))
        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.REFRESH_REJECTED),
            store.readStoredSession().snapshot,
        )
    }

    private fun requestWith(
        epoch: Long,
        failedToken: String,
        credentialVersion: Long = 0L,
        authRetryCount: Int = 0,
    ): Request = Request.Builder()
        .url("https://example.test/api/v1/auth/me")
        .header("Authorization", "Bearer $failedToken")
        .tag(
            SessionRequestTag::class.java,
            SessionRequestTag(
                epoch = epoch,
                credentialVersion = credentialVersion,
                authRetryCount = authRetryCount,
                authenticatedOrigin = "https://example.test:443",
            ),
        )
        .build()

    private fun unauthorized(request: Request): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(401)
        .message("Unauthorized")
        .body("".toResponseBody(null))
        .build()

    private fun response(access: String, refresh: String) = RefreshResponse(
        data = TokenPairDto(
            accessToken = access,
            refreshToken = refresh,
            expiresIn = 3600,
        ),
    )

    private fun httpError(code: Int): HttpException = HttpException(
        RetrofitResponse.error<Unit>(code, "".toResponseBody(null)),
    )

    private fun session(
        access: String = "access-token",
        refresh: String = "refresh-token",
    ): AuthSession = AuthSession(
        accessToken = access,
        refreshToken = refresh,
        user = UserProfile(
            id = "student-id",
            loginId = "student",
            fullName = "Student",
            role = UserRole.STUDENT,
            mustChangePassword = false,
            activeVark = VarkType.VISUAL,
        ),
        varkRequired = false,
        activeVark = VarkType.VISUAL,
    )

    private suspend fun SessionStore.activeEpoch(): Long =
        (readStoredSession().snapshot as SessionSnapshot.Active).epoch

    /** Tiny HTTP/1.1 fixture; no MockWebServer dependency is added. */
    private class SyntheticAuthServer(
        private val responses: List<Pair<Int, String>>,
    ) : AutoCloseable {
        private val socket = ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))
        val requests = AtomicInteger()
        val url: String = "http://127.0.0.1:${socket.localPort}/api/v1/auth/me"
        private val thread = Thread {
            try {
                while (!socket.isClosed) {
                    socket.accept().use { connection ->
                        val reader = connection.getInputStream().bufferedReader()
                        var line = reader.readLine()
                        while (line != null && line.isNotEmpty()) line = reader.readLine()
                        val index = requests.getAndIncrement()
                        val (code, body) = responses.getOrElse(index) { responses.last() }
                        val bytes = body.toByteArray()
                        val reason = if (code == 401) "Unauthorized" else "OK"
                        val head = "HTTP/1.1 $code $reason\r\n" +
                            "Content-Length: ${bytes.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        connection.getOutputStream().apply {
                            write(head.toByteArray())
                            write(bytes)
                            flush()
                        }
                    }
                }
            } catch (_: IOException) {
                // Closing the fixture interrupts accept().
            }
        }.apply { isDaemon = true; start() }

        override fun close() {
            socket.close()
            thread.join(2_000)
        }
    }

    private class FakeRefreshApi : RefreshApi {
        var calls = 0
        var result: suspend (RefreshRequest) -> RefreshResponse = {
            error("unexpected refresh")
        }

        override suspend fun refresh(request: RefreshRequest): RefreshResponse {
            calls += 1
            return result(request)
        }
    }
}
