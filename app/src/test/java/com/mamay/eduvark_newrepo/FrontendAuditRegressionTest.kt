package com.mamay.eduvark_newrepo

import com.mamay.eduvark_newrepo.core.network.EduVarkApi
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.data.repository.AdminRepositoryImpl
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.repository.AdminRepository
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetStudentCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetStudentDashboardUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ListAdminUsersUseCase
import com.mamay.eduvark_newrepo.domain.usecase.LogoutUseCase
import com.mamay.eduvark_newrepo.view.admin.users.AdminUsersViewModel
import com.mamay.eduvark_newrepo.view.home.AdminSummary
import com.mamay.eduvark_newrepo.view.home.HomeViewModel
import java.io.IOException
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class FrontendAuditRegressionTest {
    @Test
    fun rejectedAdminActionsPropagateServerFailure() = runTest {
        val api = stub<EduVarkApi> { method ->
            val code = when (method) {
                "resetAdminPassword" -> 404
                "deactivateAdminUser" -> 409
                else -> error("Unexpected call to $method")
            }
            Response.error<Unit>(code, """{"error":{"code":"REJECTED","message":"Rejected"}}""".toResponseBody())
        }
        val repository = adminRepository(api)
        val reset = runCatching { repository.resetPassword("target", "test-fixture") }.exceptionOrNull()
        val deactivate = runCatching { repository.deactivateUser("target") }.exceptionOrNull()

        assertEquals(AppFailure.Api("REJECTED", "Rejected", 404), reset)
        assertEquals(AppFailure.Api("REJECTED", "Rejected", 409), deactivate)
    }

    @Test
    fun adminActionsAcceptNoContent() = runTest {
        val api = stub<EduVarkApi> { method ->
            when (method) {
                "resetAdminPassword", "deactivateAdminUser" -> Response.success<Unit>(204, null)
                else -> error("Unexpected call to $method")
            }
        }
        val repository = adminRepository(api)

        repository.resetPassword("target", "test-fixture")
        repository.deactivateUser("target")
    }

    @Test
    fun transportIOExceptionReachesUiAsNetworkFailure() = runTest {
        val executor = ApiExecutor(Json)
        val result = runCatching { executor.execute { throw IOException("Test IO failure") } }

        assertEquals(AppFailure.Network, result.exceptionOrNull())
    }

    @Test
    fun latestSearchAndFiltersWinEvenIfEarlierResponseFinishesLast() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            lateinit var earlier: Continuation<AdminUserPage>
            val repository = adminPages { query, role, status, _, _ ->
                if (query == null) {
                    suspendCoroutine { earlier = it }
                } else {
                    val result = user(
                        id = "current",
                        role = role ?: UserRole.STUDENT,
                        status = status ?: AdminAccountStatus.ACTIVE,
                    )
                    AdminUserPage(listOf(result), 1, 1, 20)
                }
            }
            val viewModel = AdminUsersViewModel(
                ListAdminUsersUseCase(repository, SessionDataCache()),
            )
            viewModel.load()
            runCurrent()
            viewModel.search("current")
            viewModel.setFilters(UserRole.LECTURER, AdminAccountStatus.INACTIVE)
            runCurrent()
            earlier.resume(AdminUserPage(listOf(user("old")), 1, 1, 20))
            runCurrent()

            val state = viewModel.state.value
            assertEquals("current", state.query)
            assertEquals(listOf(user("current", UserRole.LECTURER, AdminAccountStatus.INACTIVE)), state.users)
            assertNull(state.error)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun dashboardCountsIncludeAccountsFromLaterPages() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val firstPage = (1..100).map { user("student-$it") }
            val lastAccount = user("admin", UserRole.ADMIN, AdminAccountStatus.INACTIVE)
            val repository = adminPages { _, _, _, page, pageSize ->
                val items = when (page) {
                    1 -> firstPage
                    2 -> listOf(lastAccount)
                    else -> error("Unexpected page $page")
                }
                AdminUserPage(items, 101, page, pageSize)
            }
            val viewModel = adminHome(repository)
            runCurrent()

            assertEquals(AdminSummary(101, 100, 1, 100, 0, 1), viewModel.state.value.adminSummary)
            assertEquals(firstPage.take(4), viewModel.state.value.adminUsers)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun dashboardDoesNotPublishCountsFromIncompletePagination() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = adminPages { _, _, _, page, pageSize ->
                val items = if (page == 1) (1..100).map { user("student-$it") } else emptyList()
                AdminUserPage(items, 101, page, pageSize)
            }
            val viewModel = adminHome(repository)
            runCurrent()

            assertNull(viewModel.state.value.adminSummary)
            assertTrue(viewModel.state.value.refreshError != null)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun adminHome(repository: AdminRepository): HomeViewModel {
        val auth = stub<AuthRepository> { method ->
            check(method == "me")
            UserProfile("admin", "admin-fixture", "Admin", UserRole.ADMIN, false, null)
        }
        val topics = stub<TopicRepository>()
        val cache = SessionDataCache()
        return HomeViewModel(
            GetMeUseCase(auth, cache),
            LogoutUseCase(auth, cache),
            GetTopicsUseCase(topics, cache),
            GetStudentDashboardUseCase(topics, cache),
            ListAdminUsersUseCase(repository, cache),
            GetStudentCaseUseCase(stub<CaseRepository>(), cache),
        )
    }

    private fun user(
        id: String,
        role: UserRole = UserRole.STUDENT,
        status: AdminAccountStatus = AdminAccountStatus.ACTIVE,
    ) = AdminUser(id, id, id, role, status, false, null, null, null, null, null, null, null, null)

    private fun adminPages(
        list: suspend (String?, UserRole?, AdminAccountStatus?, Int, Int) -> AdminUserPage,
    ): AdminRepository = object : AdminRepository by stub<AdminRepository>() {
        override suspend fun listUsers(
            query: String?,
            role: UserRole?,
            status: AdminAccountStatus?,
            page: Int,
            pageSize: Int,
        ) = list(query, role, status, page, pageSize)
    }

    private inline fun <reified T : Any> stub(
        crossinline response: (String) -> Any? = { error("Unexpected call to $it") },
    ): T = requireNotNull(T::class.java.cast(
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            response(method.name)
        },
    ))

    private fun adminRepository(api: EduVarkApi) = AdminRepositoryImpl(api, ApiExecutor(Json), Json)
}
