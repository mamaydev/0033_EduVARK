package com.mamay.eduvark_newrepo.view.admin.users

import androidx.lifecycle.SavedStateHandle
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.EnrollmentResult
import com.mamay.eduvark_newrepo.domain.model.EnrollmentStatus
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.repository.AdminRepository
import com.mamay.eduvark_newrepo.domain.usecase.DeactivateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ReactivateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ResetAdminPasswordUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpdateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpdateEnrollmentUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AdminUserDetailViewModelTest {

    private val actorId = "11111111-1111-4111-8111-111111111111"
    private val otherId = "22222222-2222-4222-8222-222222222222"

    @Test
    fun selfDeactivationIsRefusedWithoutCallingTheApi() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(adminUser(id = actorId))
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.deactivate(actorId)
            runCurrent()

            assertEquals(0, repo.deactivateCalls)
            assertEquals(AdminAccountStatus.ACTIVE, viewModel.state.value.user?.status)
            assertEquals(
                R.string.admin_self_deactivate_blocked,
                viewModel.state.value.actionErrorRes,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun unknownActorCannotDeactivate() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(adminUser(id = otherId))
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.deactivate(null)
            runCurrent()

            assertEquals(0, repo.deactivateCalls)
            assertEquals(AdminAccountStatus.ACTIVE, viewModel.state.value.user?.status)
            assertEquals(
                R.string.admin_deactivate_unavailable,
                viewModel.state.value.actionErrorRes,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun inactiveTargetCannotBeDeactivatedEvenWithAKnownActor() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(
                adminUser(id = otherId, status = AdminAccountStatus.INACTIVE),
            )
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.deactivate(actorId)
            runCurrent()

            assertEquals(0, repo.deactivateCalls)
            assertEquals(
                R.string.admin_deactivate_unavailable,
                viewModel.state.value.actionErrorRes,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun anotherAdminCanStillBeDeactivated() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(adminUser(id = otherId))
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.deactivate(actorId)
            runCurrent()

            assertEquals(1, repo.deactivateCalls)
            assertEquals(AdminAccountStatus.INACTIVE, viewModel.state.value.user?.status)
            assertEquals(
                R.string.admin_deactivated_message,
                viewModel.state.value.actionMessageRes,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun reactivationUsesTheServerResponseAndKeepsMembership() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(
                adminUser(
                    id = otherId,
                    status = AdminAccountStatus.INACTIVE,
                    enrollmentStatus = EnrollmentStatus.LEFT,
                ),
            )
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.reactivate()
            runCurrent()

            assertEquals(1, repo.reactivateCalls)
            assertEquals(AdminAccountStatus.ACTIVE, viewModel.state.value.user?.status)
            assertEquals("Nama Dari Server", viewModel.state.value.user?.fullName)
            assertEquals(EnrollmentStatus.LEFT, viewModel.state.value.user?.enrollmentStatus)
            assertEquals(
                R.string.admin_reactivated_message,
                viewModel.state.value.actionMessageRes,
            )
            assertFalse(viewModel.state.value.isSaving)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedReactivationKeepsInactiveStateAndCanBeRetried() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(
                adminUser(id = otherId, status = AdminAccountStatus.INACTIVE),
                failFirstReactivation = true,
            )
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.reactivate()
            runCurrent()

            assertEquals(1, repo.reactivateCalls)
            assertEquals(AdminAccountStatus.INACTIVE, viewModel.state.value.user?.status)
            assertEquals(AppFailure.Network.message, viewModel.state.value.actionError)

            viewModel.reactivate()
            runCurrent()

            assertEquals(2, repo.reactivateCalls)
            assertEquals(AdminAccountStatus.ACTIVE, viewModel.state.value.user?.status)
            assertFalse(viewModel.state.value.isSaving)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun reactivationKeepsTheProcessStateAndPreventsDuplicateSubmissions() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gate = CompletableDeferred<Unit>()
            val repo = FakeAdminRepository(
                adminUser(id = otherId, status = AdminAccountStatus.INACTIVE),
                reactivateGate = gate,
            )
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.reactivate()
            viewModel.reactivate()
            runCurrent()

            assertEquals(1, repo.reactivateCalls)
            assertTrue(viewModel.state.value.isSaving)
            assertEquals(null, viewModel.state.value.actionMessageRes)

            gate.complete(Unit)
            runCurrent()

            assertEquals(1, repo.reactivateCalls)
            assertFalse(viewModel.state.value.isSaving)
            assertEquals(AdminAccountStatus.ACTIVE, viewModel.state.value.user?.status)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun leftEnrollmentActionUpdatesTheDetailAndPublishesTheResourceMessage() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(
                adminUser(
                    id = otherId,
                    role = UserRole.STUDENT,
                    enrollmentStatus = EnrollmentStatus.ACTIVE,
                ),
            )
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.setEnrollment(false)
            runCurrent()

            assertEquals(1, repo.enrollmentCalls)
            assertEquals(EnrollmentStatus.LEFT, viewModel.state.value.user?.enrollmentStatus)
            assertEquals(
                R.string.admin_enrollment_left_message,
                viewModel.state.value.actionMessageRes,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun invalidUserIdentityUsesTheIndonesianResourceError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(adminUser(id = otherId))
            val viewModel = viewModel(repo, userId = "")
            runCurrent()

            assertEquals(R.string.admin_user_invalid, viewModel.state.value.errorRes)
            assertEquals(null, viewModel.state.value.error)
            assertFalse(viewModel.state.value.isLoading)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun genericLoadFailureUsesTheIndonesianResourceError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(
                adminUser(id = otherId),
                failGetUser = IllegalStateException("boom"),
            )
            val viewModel = viewModel(repo)
            runCurrent()

            assertEquals(R.string.admin_user_load_failed, viewModel.state.value.errorRes)
            assertEquals(null, viewModel.state.value.error)
            assertFalse(viewModel.state.value.isLoading)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun blankNameUsesTheIndonesianResourceValidation() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(adminUser(id = otherId))
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.updateProfile("   ", UserRole.ADMIN)
            runCurrent()

            assertEquals(0, repo.updateCalls)
            assertEquals(R.string.admin_name_required, viewModel.state.value.actionErrorRes)
            assertEquals(null, viewModel.state.value.actionError)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun shortTemporaryPasswordUsesTheIndonesianResourceValidation() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(adminUser(id = otherId))
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.resetPassword("12345")
            runCurrent()

            assertEquals(0, repo.resetCalls)
            assertEquals(
                R.string.admin_password_min_length,
                viewModel.state.value.actionErrorRes,
            )
            assertEquals(null, viewModel.state.value.actionError)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun profileUpdatePublishesTheIndonesianResourceMessage() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(adminUser(id = otherId))
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.updateProfile("Nama Baru", UserRole.ADMIN)
            runCurrent()

            assertEquals(1, repo.updateCalls)
            assertEquals(
                R.string.admin_profile_updated_message,
                viewModel.state.value.actionMessageRes,
            )
            assertEquals(null, viewModel.state.value.actionMessage)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun passwordResetPublishesTheIndonesianResourceMessage() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = FakeAdminRepository(adminUser(id = otherId))
            val viewModel = viewModel(repo)
            runCurrent()

            viewModel.resetPassword("123456")
            runCurrent()

            assertEquals(1, repo.resetCalls)
            assertTrue(viewModel.state.value.user?.mustChangePassword == true)
            assertEquals(
                R.string.admin_password_reset_message,
                viewModel.state.value.actionMessageRes,
            )
            assertEquals(null, viewModel.state.value.actionMessage)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun actionsGateBothDeactivationPathsToAnotherKnownAccount() {
        val active = adminAccountActions(otherId, actorId, AdminAccountStatus.ACTIVE)
        assertFalse(active.isSelf)
        assertTrue(active.canDeactivate)

        val self = adminAccountActions(actorId, actorId, AdminAccountStatus.ACTIVE)
        assertTrue(self.isSelf)
        assertFalse(self.canDeactivate)

        val noActor = adminAccountActions(otherId, null, AdminAccountStatus.ACTIVE)
        assertFalse(noActor.canDeactivate)

        val inactive = adminAccountActions(otherId, actorId, AdminAccountStatus.INACTIVE)
        assertFalse(inactive.canDeactivate)
    }

    @Test
    fun membershipStateOnlyAppliesToStudents() {
        assertEquals(
            AdminMembershipState.LEFT,
            adminMembershipState(UserRole.STUDENT, EnrollmentStatus.LEFT),
        )
        assertEquals(
            AdminMembershipState.ACTIVE,
            adminMembershipState(UserRole.STUDENT, EnrollmentStatus.ACTIVE),
        )
        assertEquals(
            AdminMembershipState.NONE,
            adminMembershipState(UserRole.STUDENT, null),
        )
        assertEquals(
            AdminMembershipState.NONE,
            adminMembershipState(UserRole.ADMIN, EnrollmentStatus.LEFT),
        )
    }

    private fun viewModel(
        repository: FakeAdminRepository,
        userId: String = repository.userId,
    ): AdminUserDetailViewModel {
        val cache = SessionDataCache()
        return AdminUserDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("userId" to userId)),
            getAdminUserUseCase = GetAdminUserUseCase(repository),
            updateAdminUserUseCase = UpdateAdminUserUseCase(repository, cache),
            resetAdminPasswordUseCase = ResetAdminPasswordUseCase(repository, cache),
            deactivateAdminUserUseCase = DeactivateAdminUserUseCase(repository, cache),
            reactivateAdminUserUseCase = ReactivateAdminUserUseCase(repository, cache),
            updateEnrollmentUseCase = UpdateEnrollmentUseCase(repository, cache),
        )
    }

    private fun adminUser(
        id: String,
        role: UserRole = UserRole.ADMIN,
        status: AdminAccountStatus = AdminAccountStatus.ACTIVE,
        enrollmentStatus: EnrollmentStatus? = null,
    ) = AdminUser(
        id = id,
        loginId = "01401400001",
        fullName = "Admin Uji",
        role = role,
        status = status,
        mustChangePassword = false,
        createdAt = "2026-12-03T00:00:00.000Z",
        enrollmentId = enrollmentStatus?.let { "55555555-5555-4555-8555-555555555555" },
        enrollmentStatus = enrollmentStatus,
        classCode = "IBD-01",
        className = "Implementasi Basis Data",
        teachingAssignmentId = null,
        teachingClassCode = null,
        teachingClassName = null,
    )

    private class FakeAdminRepository(
        var user: AdminUser,
        private val failFirstReactivation: Boolean = false,
        private val reactivateGate: CompletableDeferred<Unit>? = null,
        private val failGetUser: Throwable? = null,
    ) : AdminRepository {
        val userId: String get() = user.id
        var deactivateCalls = 0
        var reactivateCalls = 0
        var enrollmentCalls = 0
        var updateCalls = 0
        var resetCalls = 0

        override suspend fun listUsers(
            query: String?,
            role: UserRole?,
            status: AdminAccountStatus?,
            page: Int,
            pageSize: Int,
        ): AdminUserPage = unexpected()

        override suspend fun getUser(userId: String): AdminUser {
            failGetUser?.let { throw it }
            return user
        }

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
        ): AdminUser {
            updateCalls++
            user = user.copy(
                fullName = fullName ?: user.fullName,
                role = role ?: user.role,
                loginId = loginId ?: user.loginId,
            )
            return user
        }

        override suspend fun resetPassword(userId: String, temporaryPassword: String) {
            resetCalls++
        }

        override suspend fun deactivateUser(userId: String) {
            deactivateCalls++
            user = user.copy(status = AdminAccountStatus.INACTIVE)
        }

        override suspend fun reactivateUser(userId: String): AdminUser {
            reactivateCalls++
            reactivateGate?.await()
            if (failFirstReactivation && reactivateCalls == 1) throw AppFailure.Network
            user = user.copy(status = AdminAccountStatus.ACTIVE, fullName = "Nama Dari Server")
            return user
        }

        override suspend fun updateEnrollment(
            enrollmentId: String,
            active: Boolean,
        ): EnrollmentResult {
            enrollmentCalls++
            return EnrollmentResult(
                id = enrollmentId,
                status = if (active) EnrollmentStatus.ACTIVE else EnrollmentStatus.LEFT,
                leftAt = null,
            )
        }

        private fun unexpected(): Nothing = throw AssertionError("Unexpected Admin operation")
    }
}
