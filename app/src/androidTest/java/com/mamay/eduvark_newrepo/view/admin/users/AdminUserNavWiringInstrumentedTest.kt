package com.mamay.eduvark_newrepo.view.admin.users

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.EnrollmentResult
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.repository.AdminRepository
import com.mamay.eduvark_newrepo.domain.usecase.DeactivateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ReactivateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ResetAdminPasswordUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpdateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpdateEnrollmentUseCase
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import com.mamay.eduvark_newrepo.view.navigation.AdminUserDetailDestination
import com.mamay.eduvark_newrepo.view.navigation.Routes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies the production Admin detail route: the route pattern and back stack
 * come from [Routes], the actor UUID comes from the persisted session, and both
 * deactivation entry points still reach the repository. The ViewModel is
 * injected manually so the test does not construct the full Hilt graph.
 */
@RunWith(AndroidJUnit4::class)
class AdminUserNavWiringInstrumentedTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val actorId = "11111111-1111-4111-8111-111111111111"
    private val otherId = "22222222-2222-4222-8222-222222222222"

    private val activeLabel = AdminAccountStatus.ACTIVE.label
    private val inactiveLabel = AdminAccountStatus.INACTIVE.label

    @Test
    fun productionRoutePassesTheActiveUserUuidToAnOtherwiseValidDetail() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        launchWith(session = session(actorId), targetId = otherId, repo = repo)

        compose.onNodeWithText(context.getString(R.string.admin_deactivate_action)).assertExists()
    }

    @Test
    fun productionRouteBlocksSelfDeactivation() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        launchWith(session = session(otherId), targetId = otherId, repo = repo)

        compose.onNodeWithText(context.getString(R.string.admin_deactivate_action))
            .assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.admin_self_deactivate_blocked))
            .assertExists()
        assertEquals(0, repo.deactivateCalls)
    }

    @Test
    fun productionRouteOffersNoDeactivationWithoutAnActorIdentity() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        launchWith(session = null, targetId = otherId, repo = repo)

        compose.onNodeWithText(context.getString(R.string.admin_deactivate_action))
            .assertDoesNotExist()
        assertEquals(0, repo.deactivateCalls)
    }

    @Test
    fun productionRouteDeactivatesThroughTheActionButton() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        launchWith(session = session(actorId), targetId = otherId, repo = repo)

        compose.onNodeWithText(context.getString(R.string.admin_deactivate_action)).performClick()
        compose.onNodeWithText(context.getString(R.string.admin_confirm_deactivate)).performClick()
        compose.waitForIdle()

        assertEquals(1, repo.deactivateCalls)
        assertEquals(AdminAccountStatus.INACTIVE, repo.user.status)
    }

    @Test
    fun productionRouteDeactivatesThroughTheStatusDropdown() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        launchWith(session = session(actorId), targetId = otherId, repo = repo)

        compose.onNodeWithText(activeLabel).performClick()
        compose.onNodeWithText(inactiveLabel).performClick()
        compose.onNodeWithText(context.getString(R.string.admin_confirm_deactivate)).performClick()
        compose.waitForIdle()

        assertEquals(1, repo.deactivateCalls)
        assertEquals(AdminAccountStatus.INACTIVE, repo.user.status)
    }

    @Test
    fun productionRouteClosesAConfirmationWhenTheTargetBecomesTheActor() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        var session by mutableStateOf<SessionSnapshot.Active?>(session(actorId))
        launchWith(sessionProvider = { session }, targetId = otherId, repo = repo)

        compose.onNodeWithText(activeLabel).performClick()
        compose.onNodeWithText(inactiveLabel).performClick()
        compose.onNodeWithText(context.getString(R.string.admin_confirm_headline)).assertExists()

        compose.runOnIdle { session = session(otherId) }
        compose.waitForIdle()

        compose.onNodeWithText(context.getString(R.string.admin_confirm_headline))
            .assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.admin_deactivate_action))
            .assertDoesNotExist()
    }

    private fun launchWith(
        session: SessionSnapshot.Active? = null,
        sessionProvider: (() -> SessionSnapshot.Active?)? = null,
        targetId: String,
        repo: FakeAdminRepository,
    ) {
        val cache = SessionDataCache()
        val viewModel = AdminUserDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("userId" to targetId)),
            getAdminUserUseCase = GetAdminUserUseCase(repo),
            updateAdminUserUseCase = UpdateAdminUserUseCase(repo, cache),
            resetAdminPasswordUseCase = ResetAdminPasswordUseCase(repo, cache),
            deactivateAdminUserUseCase = DeactivateAdminUserUseCase(repo, cache),
            reactivateAdminUserUseCase = ReactivateAdminUserUseCase(repo, cache),
            updateEnrollmentUseCase = UpdateEnrollmentUseCase(repo, cache),
        )
        compose.setContent {
            EduVarkTheme {
                val nav = rememberNavController()
                NavHost(navController = nav, startDestination = "home") {
                    composable("home") {
                        Button(onClick = { nav.navigate(Routes.adminUserDetail(targetId)) }) {
                            Text("open-admin-detail")
                        }
                    }
                    composable(
                        route = Routes.ADMIN_USER_DETAIL,
                        arguments = listOf(navArgument("userId") { type = NavType.StringType }),
                    ) {
                        AdminUserDetailDestination(
                            navController = nav,
                            session = sessionProvider?.invoke() ?: session,
                            viewModel = viewModel,
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("open-admin-detail").performClick()
    }

    private fun session(userId: String) = SessionSnapshot.Active(
        epoch = 1L,
        role = UserRole.ADMIN,
        userId = userId,
        fullName = "Admin Uji",
        mustChangePassword = false,
        varkRequired = false,
        activeVark = null,
    )

    private fun adminUser(id: String) = AdminUser(
        id = id,
        loginId = "01401400001",
        fullName = "Akun Uji",
        role = UserRole.ADMIN,
        status = AdminAccountStatus.ACTIVE,
        mustChangePassword = false,
        createdAt = "2026-12-03T00:00:00.000Z",
        enrollmentId = null,
        enrollmentStatus = null,
        classCode = null,
        className = null,
        teachingAssignmentId = null,
        teachingClassCode = null,
        teachingClassName = null,
    )

    private class FakeAdminRepository(var user: AdminUser) : AdminRepository {
        var deactivateCalls = 0

        override suspend fun listUsers(
            query: String?,
            role: UserRole?,
            status: AdminAccountStatus?,
            page: Int,
            pageSize: Int,
        ): AdminUserPage = unexpected()

        override suspend fun getUser(userId: String): AdminUser = user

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

        override suspend fun deactivateUser(userId: String) {
            deactivateCalls += 1
            user = user.copy(status = AdminAccountStatus.INACTIVE)
        }

        override suspend fun reactivateUser(userId: String): AdminUser = unexpected()

        override suspend fun updateEnrollment(
            enrollmentId: String,
            active: Boolean,
        ): EnrollmentResult = unexpected()

        private fun unexpected(): Nothing = throw AssertionError("Unexpected Admin operation")
    }
}
