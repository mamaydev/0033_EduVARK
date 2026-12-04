package com.mamay.eduvark_newrepo.view.admin.users

import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.EnrollmentResult
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.repository.AdminRepository
import com.mamay.eduvark_newrepo.domain.usecase.ListAdminUsersUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AdminUsersViewModelTest {

    private val user = AdminUser(
        id = "22222222-2222-4222-8222-222222222222",
        loginId = "2025000001",
        fullName = "Mahasiswa Uji",
        role = UserRole.STUDENT,
        status = AdminAccountStatus.ACTIVE,
        mustChangePassword = false,
        createdAt = "2026-12-03T00:00:00.000Z",
        enrollmentId = "55555555-5555-4555-8555-555555555555",
        enrollmentStatus = com.mamay.eduvark_newrepo.domain.model.EnrollmentStatus.LEFT,
        classCode = "IBD-01",
        className = "Implementasi Basis Data",
        teachingAssignmentId = null,
        teachingClassCode = null,
        teachingClassName = null,
    )

    @Test
    fun loadClampsAShrunkenLastPageAndKeepsQueryAndFilters() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeListRepository(total = 1)
            val viewModel = AdminUsersViewModel(ListAdminUsersUseCase(repo, SessionDataCache()))
            runCurrent()

            viewModel.search("budi")
            runCurrent()
            viewModel.setFilters(UserRole.STUDENT, AdminAccountStatus.ACTIVE)
            runCurrent()

            viewModel.load(3)
            runCurrent()

            assertEquals(1, viewModel.state.value.page)
            assertEquals("budi", viewModel.state.value.query)
            assertEquals(UserRole.STUDENT, viewModel.state.value.roleFilter)
            assertEquals(AdminAccountStatus.ACTIVE, viewModel.state.value.statusFilter)
            assertTrue(viewModel.state.value.users.isNotEmpty())

            // Page 1 is served from the session cache written by setFilters, so
            // the last network call stays page 3 while the UI lands on page 1.
            assertEquals(listOf(1, 1, 3), repo.calls.map { it.page })
            val last = repo.calls.last()
            assertEquals(3, last.page)
            assertEquals("budi", last.query)
            assertEquals(UserRole.STUDENT, last.role)
            assertEquals(AdminAccountStatus.ACTIVE, last.status)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun loadKeepsTheRequestedPageWhenItStillHasRows() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeListRepository(total = 21)
            val viewModel = AdminUsersViewModel(ListAdminUsersUseCase(repo, SessionDataCache()))
            runCurrent()

            viewModel.load(2)
            runCurrent()

            assertEquals(2, viewModel.state.value.page)
            assertEquals(21, viewModel.state.value.total)
            assertEquals(2, repo.calls.last().page)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun loadFollowsTwoSuccessivePageShrinksAndLandsOnTheLastValidPage() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = PageAwareRepository { page ->
                when (page) {
                    5 -> adminPage(page = 5, total = 25, items = emptyList())
                    2 -> adminPage(page = 2, total = 5, items = emptyList())
                    else -> adminPage(page = 1, total = 5, items = listOf(user))
                }
            }
            val viewModel = AdminUsersViewModel(ListAdminUsersUseCase(repo, SessionDataCache()))
            runCurrent()

            viewModel.search("budi")
            runCurrent()
            viewModel.setFilters(UserRole.STUDENT, AdminAccountStatus.ACTIVE)
            runCurrent()
            repo.calls.clear()
            viewModel.load(5)
            runCurrent()

            assertEquals(1, viewModel.state.value.page)
            assertEquals(5, viewModel.state.value.total)
            assertEquals("budi", viewModel.state.value.query)
            assertEquals(UserRole.STUDENT, viewModel.state.value.roleFilter)
            assertEquals(AdminAccountStatus.ACTIVE, viewModel.state.value.statusFilter)
            // The final fallback to page 1 is served from the cache written by
            // setFilters, so only the two shrinking pages hit the network.
            assertEquals(listOf(5, 2), repo.calls.map { it.page })
            assertTrue(viewModel.state.value.users.isNotEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun loadHandlesZeroTotalByFallingBackToPageOne() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = PageAwareRepository { page ->
                adminPage(page = page, total = 0, items = emptyList())
            }
            val viewModel = AdminUsersViewModel(ListAdminUsersUseCase(repo, SessionDataCache()))
            runCurrent()

            repo.calls.clear()
            viewModel.load(3)
            runCurrent()

            assertEquals(1, viewModel.state.value.page)
            assertEquals(0, viewModel.state.value.total)
            assertEquals(listOf(3, 1), repo.calls.map { it.page })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun loadIgnoresInvalidPageSizeMetadataAndUsesTheRequestedPageSize() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = PageAwareRepository { page ->
                adminPage(
                    page = page,
                    total = 10,
                    pageSize = 0,
                    items = if (page == 1) listOf(user) else emptyList(),
                )
            }
            val viewModel = AdminUsersViewModel(ListAdminUsersUseCase(repo, SessionDataCache()))
            runCurrent()

            repo.calls.clear()
            viewModel.load(3)
            runCurrent()

            assertEquals(1, viewModel.state.value.page)
            assertEquals(20, viewModel.state.value.pageSize)
            assertEquals(listOf(3, 1), repo.calls.map { it.page })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun changingTheQueryCancelsTheOldRequestAndPublishesOnlyTheNewResult() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = GatedListRepository(user)
            val viewModel = AdminUsersViewModel(ListAdminUsersUseCase(repo, SessionDataCache()))
            runCurrent()

            viewModel.load(1)
            runCurrent()
            viewModel.search("budi")
            runCurrent()

            repo.firstGate.complete(Unit)
            runCurrent()

            assertEquals("budi", viewModel.state.value.query)
            assertEquals(listOf("budi"), viewModel.state.value.users.map { it.fullName })
            assertEquals(listOf<String?>(null, "budi"), repo.calls.map { it.query })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun loadPublishesTheServerOrderUnchanged() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val ordered = listOf(
                user.copy(id = "33333333-3333-4333-8333-333333333333", fullName = "C"),
                user.copy(id = "11111111-1111-4111-8111-111111111111", fullName = "A"),
                user.copy(id = "22222222-2222-4222-8222-222222222222", fullName = "B"),
            )
            val repo = PageAwareRepository { page ->
                adminPage(page = page, total = ordered.size, items = ordered)
            }
            val viewModel = AdminUsersViewModel(ListAdminUsersUseCase(repo, SessionDataCache()))
            runCurrent()

            viewModel.load(1)
            runCurrent()

            assertEquals(listOf("C", "A", "B"), viewModel.state.value.users.map { it.fullName })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun resumeRevalidatesOnlyAfterAMutation() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = PageAwareRepository { page ->
                adminPage(page = page, total = 1, items = listOf(user))
            }
            val cache = SessionDataCache()
            val viewModel = AdminUsersViewModel(ListAdminUsersUseCase(repo, cache))

            viewModel.revalidate()
            runCurrent()
            assertEquals(1, repo.calls.size)

            // Returning from a detail screen that changed nothing must not
            // reload the whole list.
            viewModel.revalidate()
            runCurrent()
            assertEquals(1, repo.calls.size)

            // create/edit/deactivate invalidate the session cache; the next
            // resume reloads once with the current query and filters.
            cache.invalidateAll()
            viewModel.revalidate()
            runCurrent()
            assertEquals(2, repo.calls.size)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun adminPage(
        page: Int,
        total: Int,
        items: List<AdminUser>,
        pageSize: Int = 20,
    ) = AdminUserPage(
        items = items,
        total = total,
        page = page,
        pageSize = pageSize,
    )

    private data class ListCall(
        val query: String?,
        val role: UserRole?,
        val status: AdminAccountStatus?,
        val page: Int,
    )

    private class FakeListRepository(private val total: Int) : AdminRepository {
        val calls = mutableListOf<ListCall>()

        override suspend fun listUsers(
            query: String?,
            role: UserRole?,
            status: AdminAccountStatus?,
            page: Int,
            pageSize: Int,
        ): AdminUserPage {
            calls += ListCall(query, role, status, page)
            val pageSizeInResult = 20
            val lastPage = if (total == 0) 1 else (total + pageSizeInResult - 1) / pageSizeInResult
            val items = if (page == 1 && total > 0) {
                listOf(
                    AdminUser(
                        id = "22222222-2222-4222-8222-222222222222",
                        loginId = "2025000001",
                        fullName = "Mahasiswa Uji",
                        role = UserRole.STUDENT,
                        status = AdminAccountStatus.ACTIVE,
                        mustChangePassword = false,
                        createdAt = null,
                        enrollmentId = null,
                        enrollmentStatus = null,
                        classCode = null,
                        className = null,
                        teachingAssignmentId = null,
                        teachingClassCode = null,
                        teachingClassName = null,
                    ),
                )
            } else {
                emptyList()
            }
            return AdminUserPage(
                items = items,
                total = total,
                page = page.coerceAtMost(lastPage),
                pageSize = pageSizeInResult,
            )
        }

        override suspend fun getUser(userId: String): AdminUser = unexpected()

        override suspend fun createUser(
            loginId: String?,
            fullName: String,
            role: UserRole,
            temporaryPassword: String,
        ): AdminUser = unexpected()

        override suspend fun updateUser(
            userId: String,
            fullName: String?,
            role: UserRole?,
            loginId: String?,
        ): AdminUser = unexpected()

        override suspend fun resetPassword(userId: String, temporaryPassword: String) = unexpected()

        override suspend fun deactivateUser(userId: String) = unexpected()

        override suspend fun reactivateUser(userId: String): AdminUser = unexpected()

        override suspend fun updateEnrollment(
            enrollmentId: String,
            active: Boolean,
        ): EnrollmentResult = unexpected()

        private fun unexpected(): Nothing = throw AssertionError("Unexpected Admin operation")
    }

    private class PageAwareRepository(
        private val responder: (Int) -> AdminUserPage,
    ) : AdminRepository {
        val calls = mutableListOf<ListCall>()

        override suspend fun listUsers(
            query: String?,
            role: UserRole?,
            status: AdminAccountStatus?,
            page: Int,
            pageSize: Int,
        ): AdminUserPage {
            calls += ListCall(query, role, status, page)
            return responder(page)
        }

        override suspend fun getUser(userId: String): AdminUser = unexpected()

        override suspend fun createUser(
            loginId: String?,
            fullName: String,
            role: UserRole,
            temporaryPassword: String,
        ): AdminUser = unexpected()

        override suspend fun updateUser(
            userId: String,
            fullName: String?,
            role: UserRole?,
            loginId: String?,
        ): AdminUser = unexpected()

        override suspend fun resetPassword(userId: String, temporaryPassword: String) = unexpected()

        override suspend fun deactivateUser(userId: String) = unexpected()

        override suspend fun reactivateUser(userId: String): AdminUser = unexpected()

        override suspend fun updateEnrollment(
            enrollmentId: String,
            active: Boolean,
        ): EnrollmentResult = unexpected()

        private fun unexpected(): Nothing = throw AssertionError("Unexpected Admin operation")
    }

    private class GatedListRepository(
        private val template: AdminUser,
    ) : AdminRepository {
        val calls = mutableListOf<ListCall>()
        val firstGate = CompletableDeferred<Unit>()

        override suspend fun listUsers(
            query: String?,
            role: UserRole?,
            status: AdminAccountStatus?,
            page: Int,
            pageSize: Int,
        ): AdminUserPage {
            calls += ListCall(query, role, status, page)
            if (calls.size == 1) firstGate.await()
            return AdminUserPage(
                items = listOf(template.copy(fullName = query ?: "all")),
                total = 1,
                page = page,
                pageSize = pageSize,
            )
        }

        override suspend fun getUser(userId: String): AdminUser = unexpected()

        override suspend fun createUser(
            loginId: String?,
            fullName: String,
            role: UserRole,
            temporaryPassword: String,
        ): AdminUser = unexpected()

        override suspend fun updateUser(
            userId: String,
            fullName: String?,
            role: UserRole?,
            loginId: String?,
        ): AdminUser = unexpected()

        override suspend fun resetPassword(userId: String, temporaryPassword: String) = unexpected()

        override suspend fun deactivateUser(userId: String) = unexpected()

        override suspend fun reactivateUser(userId: String): AdminUser = unexpected()

        override suspend fun updateEnrollment(
            enrollmentId: String,
            active: Boolean,
        ): EnrollmentResult = unexpected()

        private fun unexpected(): Nothing = throw AssertionError("Unexpected Admin operation")
    }
}
