package com.mamay.eduvark_newrepo.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.mamay.eduvark_newrepo.core.datastore.SessionEndReason
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.core.datastore.SessionStore
import com.mamay.eduvark_newrepo.core.network.EduVarkApi
import com.mamay.eduvark_newrepo.core.network.SessionRequestTag
import com.mamay.eduvark_newrepo.data.remote.dto.AuthSessionDto
import com.mamay.eduvark_newrepo.data.remote.dto.LoginResponse
import com.mamay.eduvark_newrepo.data.remote.dto.MeResponse
import com.mamay.eduvark_newrepo.data.remote.dto.UserDto
import com.mamay.eduvark_newrepo.data.remote.dto.VarkDataDto
import com.mamay.eduvark_newrepo.data.remote.dto.VarkResponse
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import java.io.File
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.HttpException
import retrofit2.Response as RetrofitResponse

class AuthRepositoryImplTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: SessionStore
    private lateinit var repository: AuthRepositoryImpl
    private lateinit var handler: suspend (Method, Array<Any?>) -> Any?

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + Job())
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(folder.root, "auth-repository.preferences_pb") },
        )
        store = SessionStore(dataStore)
        handler = { method, _ -> error("unexpected ${method.name}") }
        repository = AuthRepositoryImpl(fakeApi(), store, Json { ignoreUnknownKeys = true })
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun loginPersistsTheSessionAndASecondLoginGetsANewEpoch() = runBlocking {
        handler = { method, _ ->
            when (method.name) {
                "login" -> {
                    loginCount += 1
                    LoginResponse(
                        data = loginDto(
                            access = "access-$loginCount",
                            refresh = "refresh-$loginCount",
                        ),
                    )
                }
                else -> error("unexpected ${method.name}")
            }
        }

        val first = repository.login("student", "password")
        val firstEpoch = (store.readStoredSession().snapshot as SessionSnapshot.Active).epoch
        val second = repository.login("student", "password")
        val secondEpoch = (store.readStoredSession().snapshot as SessionSnapshot.Active).epoch

        assertEquals("access-1", first.accessToken)
        assertEquals("access-2", second.accessToken)
        assertTrue(secondEpoch > firstEpoch)
        assertEquals(UserRole.STUDENT, second.user.role)
        assertEquals(VarkType.VISUAL, second.activeVark)
        // A persisted account preference means the gate is already satisfied
        // on this login; only users without a stored VARK still need it.
        assertFalse(second.varkRequired)
    }

    @Test
    fun staleMeResponseCannotOverwriteANewerLogin() = runBlocking {
        store.saveSession(domainSession(access = "old-access", userId = "old-user"))
        handler = { method, args ->
            when (method.name) {
                "me" -> {
                    assertNotNull(args[0] as? SessionRequestTag)
                    store.saveSession(domainSession(access = "new-access", userId = "new-user"))
                    MeResponse(data = userDto(id = "old-user", name = "Old"))
                }
                else -> error("unexpected ${method.name}")
            }
        }

        val failure = failureOf { repository.me() }

        assertEquals("SESSION_CHANGED", (failure as AppFailure.Api).code)
        val current = store.readStoredSession()
        assertEquals("new-access", current.accessToken)
        assertEquals(
            "new-user",
            (current.snapshot as SessionSnapshot.Active).userId,
        )
    }

    @Test
    fun meWritesProfileOnlyForTheEpochThatIssuedTheRequest() = runBlocking {
        store.saveSession(domainSession())
        handler = { method, _ ->
            when (method.name) {
                "me" -> MeResponse(data = userDto(name = "Updated Name"))
                else -> error("unexpected ${method.name}")
            }
        }

        val profile = repository.me()

        assertEquals("Updated Name", profile.fullName)
        assertEquals(
            "Updated Name",
            (store.readStoredSession().snapshot as SessionSnapshot.Active).fullName,
        )
    }

    @Test
    fun activeSession401IsTransientAndDoesNotLogOut() = runBlocking {
        store.saveSession(domainSession())
        handler = { method, _ ->
            if (method.name == "me") throw httpError(401) else error("unexpected ${method.name}")
        }

        val failure = failureOf { repository.me() }

        assertEquals(401, (failure as AppFailure.Api).statusCode)
        assertTrue(store.readStoredSession().snapshot is SessionSnapshot.Active)
    }

    @Test
    fun terminal401AfterTheStoreEndedStaysAnApiFailure() = runBlocking {
        store.saveSession(domainSession())
        val epoch = (store.readStoredSession().snapshot as SessionSnapshot.Active).epoch
        handler = { method, _ ->
            if (method.name == "me") {
                store.endSession(epoch, SessionEndReason.SESSION_EXPIRED)
                throw httpError(401)
            } else {
                error("unexpected ${method.name}")
            }
        }

        val failure = failureOf { repository.me() }

        assertEquals(401, (failure as AppFailure.Api).statusCode)
        assertEquals(
            SessionSnapshot.Ended(SessionEndReason.SESSION_EXPIRED),
            store.readStoredSession().snapshot,
        )
    }

    @Test
    fun changePasswordEndsOnlyTheSessionThatStartedIt() = runBlocking {
        store.saveSession(domainSession(access = "old-access"))
        handler = { method, _ ->
            when (method.name) {
                "changePassword" -> {
                    store.saveSession(domainSession(access = "new-access"))
                    RetrofitResponse.success(Unit)
                }
                else -> error("unexpected ${method.name}")
            }
        }

        repository.changePassword("old", "new", "new")

        val remaining = store.readStoredSession().snapshot as SessionSnapshot.Active
        assertEquals("new-access", store.readStoredSession().accessToken)
        assertEquals("new-user", remaining.userId)
    }

    @Test
    fun staleLogoutCannotEndANewerLogin() = runBlocking {
        store.saveSession(domainSession(access = "old-access"))
        handler = { method, _ ->
            when (method.name) {
                "logout" -> {
                    store.saveSession(domainSession(access = "new-access", userId = "new-user"))
                    RetrofitResponse.success(Unit)
                }
                else -> error("unexpected ${method.name}")
            }
        }

        repository.logout()

        assertTrue(store.readStoredSession().snapshot is SessionSnapshot.Active)
        assertEquals("new-access", store.readStoredSession().accessToken)
    }

    @Test
    fun logout401IsNotInferredAsTerminalByTheRepository() = runBlocking {
        store.saveSession(domainSession())
        handler = { method, _ ->
            if (method.name == "logout") throw httpError(401) else error("unexpected ${method.name}")
        }

        val failure = failureOf { repository.logout() }

        assertEquals(401, (failure as AppFailure.Api).statusCode)
        assertTrue(store.readStoredSession().snapshot is SessionSnapshot.Active)
    }

    @Test
    fun selectVarkRejectsAStaleResponseAfterRelogin() = runBlocking {
        store.saveSession(domainSession(access = "old-access"))
        handler = { method, _ ->
            when (method.name) {
                "selectVark" -> {
                    store.saveSession(domainSession(access = "new-access", userId = "new-user"))
                    VarkResponse(data = VarkDataDto(activeVark = "AURAL"))
                }
                else -> error("unexpected ${method.name}")
            }
        }

        val failure = failureOf { repository.selectVark(VarkType.AURAL) }

        assertEquals("SESSION_CHANGED", (failure as AppFailure.Api).code)
        assertEquals(
            VarkType.VISUAL,
            (store.readStoredSession().snapshot as SessionSnapshot.Active).activeVark,
        )
    }

    @Test
    fun selectVarkUpdatesOnlyTheCurrentSession() = runBlocking {
        store.saveSession(domainSession())
        handler = { method, _ ->
            when (method.name) {
                "selectVark" -> VarkResponse(data = VarkDataDto(activeVark = "AURAL"))
                else -> error("unexpected ${method.name}")
            }
        }

        val selected = repository.selectVark(VarkType.AURAL)

        assertEquals(VarkType.AURAL, selected)
        assertEquals(
            VarkType.AURAL,
            (store.readStoredSession().snapshot as SessionSnapshot.Active).activeVark,
        )
    }

    @Test
    fun staleMeResponseDoesNotPublishAnOlderRoleOverANewerContext() = runBlocking {
        store.saveSession(domainSession())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        handler = { method, _ ->
            when (method.name) {
                "me" -> {
                    store.updateUser(
                        active.epoch,
                        0L,
                        UserProfile(
                            id = "student-id",
                            loginId = "student",
                            fullName = "New User",
                            role = UserRole.ADMIN,
                            mustChangePassword = true,
                            activeVark = VarkType.AURAL,
                        ),
                    )
                    MeResponse(data = userDto(name = "Old Response"))
                }
                else -> error("unexpected ${method.name}")
            }
        }

        val profile = repository.me()

        assertEquals(UserRole.ADMIN, profile.role)
        assertEquals("New User", profile.fullName)
        val stored = store.readStoredSession().snapshot as SessionSnapshot.Active
        assertEquals(UserRole.ADMIN, stored.role)
        assertTrue(stored.mustChangePassword)
        assertEquals(VarkType.AURAL, stored.activeVark)
    }

    @Test
    fun explicitVarkSelectionRetriesOnceAfterAConcurrentProfileContextWrite() = runBlocking {
        store.saveSession(domainSession())
        val active = store.readStoredSession().snapshot as SessionSnapshot.Active
        handler = { method, _ ->
            when (method.name) {
                "selectVark" -> {
                    store.updateActiveVark(active.epoch, 0L, VarkType.AURAL)
                    VarkResponse(data = VarkDataDto(activeVark = "KINESTHETIC"))
                }
                else -> error("unexpected ${method.name}")
            }
        }

        val selected = repository.selectVark(VarkType.KINESTHETIC)

        assertEquals(VarkType.KINESTHETIC, selected)
        assertEquals(
            VarkType.KINESTHETIC,
            (store.readStoredSession().snapshot as SessionSnapshot.Active).activeVark,
        )
    }

    @Test
    fun meWithoutAnActiveSessionReturnsNoSession() = runBlocking {
        val failure = failureOf { repository.me() }

        assertEquals("NO_SESSION", (failure as AppFailure.Api).code)
    }

    private var loginCount = 0

    private fun loginDto(access: String, refresh: String): AuthSessionDto {
        return AuthSessionDto(
            accessToken = access,
            refreshToken = refresh,
            expiresIn = 3600,
            user = userDto(id = "student-id", name = "Student"),
            varkRequired = false,
            activeVark = "VISUAL",
        )
    }

    private fun userDto(id: String = "student-id", name: String = "Student"): UserDto = UserDto(
        id = id,
        loginId = "student",
        fullName = name,
        role = "STUDENT",
        mustChangePassword = false,
        activeVark = "VISUAL",
    )

    private fun domainSession(
        access: String = "access-token",
        userId: String = "new-user",
    ) = com.mamay.eduvark_newrepo.domain.model.AuthSession(
        accessToken = access,
        refreshToken = "refresh-token",
        user = UserProfile(
            id = userId,
            loginId = "new-user",
            fullName = "New User",
            role = UserRole.STUDENT,
            mustChangePassword = false,
            activeVark = VarkType.VISUAL,
        ),
        varkRequired = false,
        activeVark = VarkType.VISUAL,
    )

    private fun fakeApi(): EduVarkApi {
        val invocation = InvocationHandler { proxy, method, args ->
            when (method.name) {
                "toString" -> "FakeEduVarkApi"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> runBlocking { handler(method, args ?: emptyArray()) }
            }
        }
        return Proxy.newProxyInstance(
            EduVarkApi::class.java.classLoader,
            arrayOf(EduVarkApi::class.java),
            invocation,
        ) as EduVarkApi
    }

    private suspend fun failureOf(block: suspend () -> Unit): AppFailure = try {
        block()
        throw AssertionError("expected a failure")
    } catch (failure: AppFailure) {
        failure
    }

    private fun httpError(code: Int): HttpException = HttpException(
        RetrofitResponse.error<Unit>(code, "".toResponseBody(null)),
    )
}
