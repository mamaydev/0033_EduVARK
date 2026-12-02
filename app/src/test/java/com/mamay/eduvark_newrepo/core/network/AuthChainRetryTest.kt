package com.mamay.eduvark_newrepo.core.network

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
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
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * PF-03 r6 full-chain proof: a real [OkHttpClient] wired with the production
 * [AuthInterceptor] *and* the production [TokenAuthenticator].
 *
 * The earlier r5 OkHttp tests installed the Authorization header and the
 * [SessionRequestTag] by hand, so the interceptor that installs the credential in
 * production was never exercised together with the authenticator that retries it.
 * Here the test builds a plain request: only the production chain may attach the
 * credential, and only the production authenticator may retry it.
 */
class AuthChainRetryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: SessionStore
    private lateinit var refreshApi: RecordingRefreshApi
    private lateinit var client: OkHttpClient
    private val attempts = CopyOnWriteArrayList<Attempt>()

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(folder.root, "auth-chain.preferences_pb") },
        )
        store = SessionStore(dataStore)
        refreshApi = RecordingRefreshApi()
        client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(store))
            .authenticator(TokenAuthenticator(store, refreshApi))
            // A network interceptor runs once per wire attempt, so it can see
            // exactly what the authenticator released: header and request tag.
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val tag = request.tag(SessionRequestTag::class.java)
                attempts += Attempt(
                    authorization = request.header("Authorization"),
                    epoch = tag?.epoch,
                    credentialVersion = tag?.credentialVersion,
                    authRetryCount = tag?.authRetryCount,
                )
                chain.proceed(request)
            }
            .build()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun interceptorCredentialIsRetriedOnceWithTheRotatedCredential() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { refreshed("new-access", "new-refresh") }

        SyntheticServer(listOf(401 to "", 200 to "[]", 200 to "[]")).use { server ->
            // No Authorization header and no SessionRequestTag is installed here:
            // the production interceptor is the only source of the credential.
            val first = Request.Builder().url(server.url).build()

            val firstResponse = client.newCall(first).execute()
            firstResponse.use {
                assertEquals("the caller must observe the successful retry", 200, it.code)
            }

            assertEquals("interceptor + authenticator must issue exactly two calls", 2, server.hits.get())
            assertEquals(
                "AuthInterceptor must install the stored credential on the first attempt",
                "Bearer access-token",
                server.authorizations[0],
            )
            assertEquals(
                "the authenticator retry must carry the rotated credential",
                "Bearer new-access",
                server.authorizations[1],
            )
            assertEquals("the refresh must run exactly once", 1, refreshApi.calls)

            // The wire attempts prove the authenticator released both the rotated
            // token and the rotated credential version, not just the body.
            assertEquals(2, attempts.size)
            assertEquals("Bearer access-token", attempts[0].authorization)
            assertEquals("a first attempt must not look retried", 0, attempts[0].authRetryCount)
            assertEquals(0L, attempts[0].credentialVersion)
            assertEquals("Bearer new-access", attempts[1].authorization)
            assertEquals("the retry must be tagged as a single retry", 1, attempts[1].authRetryCount)
            assertEquals(
                "the retry tag must carry the rotated credential version",
                1L,
                attempts[1].credentialVersion,
            )
            assertEquals("the retry tag must keep the session epoch", attempts[0].epoch, attempts[1].epoch)

            val stored = store.readStoredSession()
            assertNotNull("a successful retry must keep the session active", stored.snapshot as? SessionSnapshot.Active)
            assertEquals("new-access", stored.accessToken)
            assertEquals("new-refresh", stored.refreshToken)
            assertEquals("a successful rotation bumps the credential version", 1L, stored.credentialVersion)

            // A later call must be installed with the newest credential and must
            // not refresh again: the chain is consistent after the retry.
            val secondResponse = client.newCall(Request.Builder().url(server.url).build()).execute()
            secondResponse.use { assertEquals(200, it.code) }
            assertEquals("Bearer new-access", server.authorizations[2])
            assertEquals("a post-retry call must not refresh again", 1, refreshApi.calls)
            assertEquals(0, attempts[2].authRetryCount)
            assertEquals(1L, attempts[2].credentialVersion)
            assertEquals(
                "a post-retry call must reuse the rotated credential version",
                1L,
                store.readStoredSession().credentialVersion,
            )
        }
    }

    @Test
    fun transientRefreshFailureAtTheChainBoundaryIsRetryableAndNotTerminal() = runBlocking {
        store.saveSession(session())
        refreshApi.result = { throw IOException("network down") }

        SyntheticServer(listOf(401 to "")).use { server ->
            val request = Request.Builder().url(server.url).build()

            assertThrows(IOException::class.java) {
                client.newCall(request).execute()
            }

            assertEquals("the caller must not be retried twice", 1, server.hits.get())
            assertEquals("the refresh must have been attempted once", 1, refreshApi.calls)
            val stored = store.readStoredSession()
            assertNotNull("a transient refresh failure must not end the session", stored.snapshot as? SessionSnapshot.Active)
            assertEquals("access-token", stored.accessToken)
            assertEquals("a failed refresh must not rotate the credential", 0L, stored.credentialVersion)
        }
    }

    private fun refreshed(access: String, refresh: String) = RefreshResponse(
        data = TokenPairDto(accessToken = access, refreshToken = refresh, expiresIn = 3600),
    )

    private fun session(): AuthSession = AuthSession(
        accessToken = "access-token",
        refreshToken = "refresh-token",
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

    /** Synthetic HTTP/1.1 fixture on loopback; no MockWebServer dependency. */
    private class SyntheticServer(
        private val responses: List<Pair<Int, String>>,
    ) : AutoCloseable {
        private val socket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        private val hitsCounter = AtomicInteger()
        val hits: AtomicInteger get() = hitsCounter
        val authorizations = CopyOnWriteArrayList<String?>()
        val url: String = "http://127.0.0.1:${socket.localPort}/api/v1/cases"
        private val thread = Thread {
            try {
                while (!socket.isClosed) {
                    socket.accept().use { connection ->
                        val reader = connection.getInputStream().bufferedReader()
                        var authorization: String? = null
                        var line = reader.readLine()
                        while (line != null && line.isNotEmpty()) {
                            if (line.startsWith("Authorization:", ignoreCase = true)) {
                                authorization = line.substringAfter(':').trim()
                            }
                            line = reader.readLine()
                        }
                        authorizations += authorization
                        val index = hitsCounter.getAndIncrement()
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

    /** What the production chain actually put on the wire for one attempt. */
    private data class Attempt(
        val authorization: String?,
        val epoch: Long?,
        val credentialVersion: Long?,
        val authRetryCount: Int?,
    )

    private class RecordingRefreshApi : RefreshApi {
        var calls = 0
        var result: suspend (RefreshRequest) -> RefreshResponse = { error("unexpected refresh") }

        override suspend fun refresh(request: RefreshRequest): RefreshResponse {
            calls += 1
            return result(request)
        }
    }
}
