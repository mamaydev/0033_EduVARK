package com.mamay.eduvark_newrepo.core.network

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.mamay.eduvark_newrepo.core.datastore.SessionStore
import com.mamay.eduvark_newrepo.domain.model.AuthSession
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AuthInterceptorTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: SessionStore
    private lateinit var interceptor: AuthInterceptor

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(folder.root, "auth-interceptor.preferences_pb") },
        )
        store = SessionStore(dataStore)
        interceptor = AuthInterceptor(store)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun activeSessionAddsBearerAndEpochTag() = runBlocking {
        store.saveSession(session())
        val active = store.readStoredSession().snapshot as com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot.Active
        val chain = FakeChain(Request.Builder().url("https://example.test/api/v1/topics").build())

        interceptor.intercept(chain)

        assertEquals("Bearer access-token", chain.proceeded!!.header("Authorization"))
        assertEquals(
            SessionRequestTag(
                epoch = active.epoch,
                credentialVersion = 0L,
                contextVersion = 0L,
                authenticatedOrigin = "https://example.test:443",
            ),
            chain.proceeded!!.tag(SessionRequestTag::class.java),
        )
    }

    @Test
    fun existingTagKeepsRetryMarkerAndWriterContextButRefreshesCredentialVersion() = runBlocking {
        store.saveSession(session())
        val active = store.readStoredSession().snapshot as
            com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot.Active
        val staleTag = SessionRequestTag(
            epoch = active.epoch,
            credentialVersion = 0L,
            contextVersion = 7L,
            authRetryCount = 1,
        )
        val request = Request.Builder()
            .url("https://example.test/api/v1/auth/me")
            .tag(SessionRequestTag::class.java, staleTag)
            .build()
        val chain = FakeChain(request)

        interceptor.intercept(chain)

        assertEquals(
            SessionRequestTag(
                epoch = active.epoch,
                credentialVersion = 0L,
                contextVersion = 7L,
                authRetryCount = 1,
                authenticatedOrigin = "https://example.test:443",
            ),
            chain.proceeded!!.tag(SessionRequestTag::class.java),
        )
    }

    @Test
    fun loginAndHealthStayPublicEvenWhenASessionExists() = runBlocking {
        store.saveSession(session())
        for (path in listOf("auth/login", "auth/refresh", "health")) {
            val chain = FakeChain(Request.Builder().url("https://example.test/api/v1/$path").build())
            interceptor.intercept(chain)
            assertNull(path, chain.proceeded!!.header("Authorization"))
        }
    }

    @Test
    fun requestTaggedForAnOldEpochIsRejectedBeforeDispatch() = runBlocking {
        store.saveSession(session())
        val oldEpoch = (store.readStoredSession().snapshot as
            com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot.Active).epoch
        store.saveSession(session(access = "new-access"))
        val request = Request.Builder()
            .url("https://example.test/api/v1/auth/me")
            .tag(SessionRequestTag::class.java, SessionRequestTag(oldEpoch))
            .build()
        val chain = FakeChain(request)

        assertThrows(IOException::class.java) { interceptor.intercept(chain) }
        assertNull(chain.proceeded)
    }

    @Test
    fun endedSessionRejectsARequestThatWasAlreadyBound() = runBlocking {
        store.saveSession(session())
        val epoch = (store.readStoredSession().snapshot as
            com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot.Active).epoch
        store.endSession(epoch, com.mamay.eduvark_newrepo.core.datastore.SessionEndReason.LOGGED_OUT)
        val request = Request.Builder()
            .url("https://example.test/api/v1/topics")
            .tag(SessionRequestTag::class.java, SessionRequestTag(epoch))
            .build()
        val chain = FakeChain(request)

        assertThrows(IOException::class.java) { interceptor.intercept(chain) }
        assertNull(chain.proceeded)
    }

    private fun session(access: String = "access-token"): AuthSession = AuthSession(
        accessToken = access,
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

    private class FakeChain(private val request: Request) : Interceptor.Chain {
        var proceeded: Request? = null

        override fun request(): Request = request

        override fun proceed(request: Request): Response {
            proceeded = request
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("".toResponseBody(null))
                .build()
        }

        override fun connection(): Connection? = null

        override fun call(): Call = throw UnsupportedOperationException("not used")

        override fun connectTimeoutMillis(): Int = 0

        override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this

        override fun readTimeoutMillis(): Int = 0

        override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this

        override fun writeTimeoutMillis(): Int = 0

        override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
    }
}
