package com.mamay.eduvark_newrepo.view.admin.users

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import com.mamay.eduvark_newrepo.domain.usecase.ListAdminUsersUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ReactivateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ResetAdminPasswordUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpdateAdminUserUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpdateEnrollmentUseCase
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Focused UI checks for the three Admin bugs:
 *
 * - both self-deactivation entry points (status dropdown and action button) are
 *   closed for the signed-in Admin while another Admin can still be disabled;
 * - an inactive account exposes reactivation with success and retry feedback;
 * - the list renders the membership state (`LEFT`) next to the account status.
 *
 * The screens receive a manually constructed ViewModel with a synthetic
 * repository, so no backend or Hilt graph is involved. Text comes from the
 * resources so the checks do not depend on the device locale.
 */
@RunWith(AndroidJUnit4::class)
class AdminUserScreensInstrumentedTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val actorId = "11111111-1111-4111-8111-111111111111"
    private val otherId = "22222222-2222-4222-8222-222222222222"

    private fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    private val activeLabel = AdminAccountStatus.ACTIVE.label
    private val inactiveLabel = AdminAccountStatus.INACTIVE.label
    private val leftLabel = string(R.string.admin_membership_left)

    @Test
    fun selfAccountHasNoDeactivationPath() {
        val selfRepo = FakeAdminRepository(adminUser(id = actorId))
        launchDetail(selfRepo, actorUserId = actorId)

        compose.onNodeWithText(string(R.string.admin_deactivate_action)).assertDoesNotExist()
        compose.onNodeWithText(activeLabel).assertIsNotEnabled()
        compose.onNodeWithText(string(R.string.admin_self_deactivate_blocked)).assertExists()
    }

    @Test
    fun anotherAccountKeepsBothDeactivationPaths() {
        val otherRepo = FakeAdminRepository(adminUser(id = otherId))
        launchDetail(otherRepo, actorUserId = actorId)

        compose.onNodeWithText(string(R.string.admin_deactivate_action)).assertHasClickAction()
        // Dropdown path: the status menu opens and choosing Nonaktif asks for
        // confirmation instead of acting immediately.
        compose.onNodeWithText(activeLabel).assertHasClickAction()
        compose.onNodeWithText(activeLabel).performClick()
        compose.onNodeWithText(inactiveLabel).performClick()
        compose.onNodeWithText(string(R.string.admin_confirm_headline)).assertExists()
    }

    @Test
    fun deactivationShowsAdminContextState() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        launchDetail(repo, actorUserId = actorId)

        compose.onNodeWithText(string(R.string.admin_deactivate_action))
            .performScrollTo()
            .performClick()
        compose.onNodeWithText(string(R.string.admin_confirm_deactivate))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.admin_deactivated_message)).assertExists()
        compose.onNodeWithTag("admin_inactive_tintbar").assert(
            hasAnyDescendant(
                hasText(
                    string(R.string.admin_inactive_title),
                    substring = true,
                    ignoreCase = true,
                ),
            ),
        )
        compose.onNodeWithText(string(R.string.admin_inactive_headline)).assertExists()
        compose.onNodeWithText(string(R.string.admin_inactive_body)).assertExists()
        compose.onNodeWithText(string(R.string.admin_inactive_help)).assertExists()
        compose.onNodeWithText(string(R.string.admin_reactivate_action)).assertExists()
        compose.onNodeWithText(string(R.string.admin_back_to_accounts)).assertExists()
        compose.onNodeWithText(string(R.string.auth_inactive_tintbar)).assertDoesNotExist()
        compose.onNodeWithText(
            string(R.string.auth_inactive_headline),
            substring = true,
        ).assertDoesNotExist()
    }

    @Test
    fun inactiveTargetShowsAdminContextCopy() {
        val repo = FakeAdminRepository(
            adminUser(id = otherId, status = AdminAccountStatus.INACTIVE),
        )
        launchDetail(repo, actorUserId = actorId)

        compose.onNodeWithTag("admin_inactive_tintbar").assert(
            hasAnyDescendant(
                hasText(
                    string(R.string.admin_inactive_title),
                    substring = true,
                    ignoreCase = true,
                ),
            ),
        )
        compose.onNodeWithText(string(R.string.admin_inactive_headline)).assertExists()
        compose.onNodeWithText(string(R.string.admin_inactive_body)).assertExists()
        compose.onNodeWithText(string(R.string.admin_inactive_help)).assertExists()
        compose.onNodeWithText(string(R.string.admin_reactivate_action)).assertExists()
        compose.onNodeWithText(string(R.string.admin_back_to_accounts)).assertExists()
        compose.onNodeWithText(string(R.string.auth_inactive_tintbar)).assertDoesNotExist()
        compose.onNodeWithText(
            string(R.string.auth_inactive_headline),
            substring = true,
        ).assertDoesNotExist()
    }

    @Test
    fun reactivationSuccessReturnsToTheActiveDetail() {
        val repo = FakeAdminRepository(
            adminUser(
                id = otherId,
                role = UserRole.STUDENT,
                status = AdminAccountStatus.INACTIVE,
                enrollmentStatus = EnrollmentStatus.LEFT,
            ),
        )
        launchDetail(repo, actorUserId = actorId)

        compose.onNodeWithText(leftLabel).assertExists()
        compose.onNodeWithText(string(R.string.admin_membership_left_inactive_help)).assertExists()
        compose.onNodeWithText(string(R.string.admin_membership_left_help)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.admin_reactivate_action)).performClick()
        compose.onNodeWithText(string(R.string.admin_reactivate_confirm_title)).assertExists()
        compose.onNodeWithText(string(R.string.admin_reactivate_confirm_action)).performClick()

        compose.onNodeWithText(string(R.string.admin_reactivated_message)).assertExists()
        compose.onNodeWithTag("admin_full_name_field").assertTextContains("Nama Dari Server")
        compose.onNodeWithText(string(R.string.admin_deactivate_action)).assertExists()
        compose.onNodeWithText(leftLabel).assertExists()
    }

    @Test
    fun reactivationFailureKeepsTheAccountInactiveAndAllowsRetry() {
        val repo = FakeAdminRepository(
            adminUser(id = otherId, status = AdminAccountStatus.INACTIVE),
            failFirstReactivation = true,
        )
        launchDetail(repo, actorUserId = actorId)

        compose.onNodeWithText(string(R.string.admin_reactivate_action)).performClick()
        compose.onNodeWithText(string(R.string.admin_reactivate_confirm_action)).performClick()
        compose.onNodeWithText(AppFailure.Network.message.orEmpty()).assertExists()

        // Still inactive, and the action can be retried.
        compose.onNodeWithText(string(R.string.admin_reactivate_action)).performClick()
        compose.onNodeWithText(string(R.string.admin_reactivate_confirm_action)).performClick()
        compose.onNodeWithText(string(R.string.admin_reactivated_message)).assertExists()
    }

    @Test
    fun reactivationSyncsTheFormAndSavesTheServerValues() {
        val repo = FakeAdminRepository(
            adminUser(
                id = otherId,
                role = UserRole.ADMIN,
                status = AdminAccountStatus.INACTIVE,
            ),
            reactivatedRole = UserRole.STUDENT,
        )
        launchDetail(repo, actorUserId = actorId)

        compose.onNodeWithText(string(R.string.admin_reactivate_action)).performClick()
        compose.onNodeWithText(string(R.string.admin_reactivate_confirm_action)).performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("admin_full_name_field").assertTextContains("Nama Dari Server")
        compose.onNodeWithText(string(R.string.admin_save_changes))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()

        assertEquals("Nama Dari Server", repo.lastUpdateFullName)
        assertEquals(UserRole.STUDENT, repo.lastUpdateRole)
    }

    @Test
    fun ordinaryRefreshKeepsTheDraftName() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        val detail = detailViewModel(repo)
        compose.setContent {
            EduVarkTheme {
                AdminUserDetailScreen(
                    onBack = {},
                    actorUserId = actorId,
                    viewModel = detail,
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("admin_full_name_field").performTextReplacement("Draft Lokal")
        compose.runOnIdle { detail.load() }
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.admin_save_changes))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()

        assertEquals("Draft Lokal", repo.lastUpdateFullName)
    }

    @Test
    fun pendingReactivationShowsProgressAndPreventsDuplicateSubmissions() {
        val gate = CompletableDeferred<Unit>()
        val repo = FakeAdminRepository(
            adminUser(id = otherId, status = AdminAccountStatus.INACTIVE),
            reactivateGate = gate,
        )
        launchDetail(repo, actorUserId = actorId)

        compose.onNodeWithText(string(R.string.admin_reactivate_action)).performClick()
        compose.onNodeWithText(string(R.string.admin_reactivate_confirm_action)).performClick()
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.admin_reactivating)).assertExists()
        assertEquals(1, repo.reactivateCalls)

        gate.complete(Unit)
        compose.waitForIdle()

        assertEquals(1, repo.reactivateCalls)
        compose.onNodeWithText(string(R.string.admin_reactivated_message)).assertExists()
    }

    @Test
    fun removingAStudentUpdatesTheDetailAndTheSharedListSource() {
        val repo = FakeAdminRepository(
            adminUser(
                id = otherId,
                role = UserRole.STUDENT,
                enrollmentStatus = EnrollmentStatus.ACTIVE,
            ),
        )
        val detail = detailViewModel(repo)
        compose.setContent {
            EduVarkTheme {
                AdminUserDetailScreen(
                    onBack = {},
                    actorUserId = actorId,
                    viewModel = detail,
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.admin_enrollment_remove_action))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.admin_enrollment_remove_title)).assertExists()
        compose.onNodeWithText(string(R.string.admin_enrollment_remove_action))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()

        compose.onNodeWithText(leftLabel).assertExists()
        compose.onNodeWithText(string(R.string.admin_enrollment_left_message)).assertExists()

        // The list ViewModel reads the same repository state on its next load.
        val list = AdminUsersViewModel(ListAdminUsersUseCase(repo, SessionDataCache()))
        list.load()
        compose.waitForIdle()
        assertEquals(
            EnrollmentStatus.LEFT,
            list.state.value.users.single().enrollmentStatus,
        )
    }

    @Test
    fun confirmationIsRestoredAndClosedWhenTheActorBecomesTheTarget() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        var actor by mutableStateOf<String?>(actorId)
        val detail = detailViewModel(repo)
        compose.setContent {
            EduVarkTheme {
                AdminUserDetailScreen(
                    onBack = {},
                    actorUserId = actor,
                    viewModel = detail,
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(activeLabel).performClick()
        compose.onNodeWithText(inactiveLabel).performClick()
        compose.onNodeWithText(string(R.string.admin_confirm_headline)).assertExists()

        // Simulate the persisted session/actor changing to the target while a
        // confirmation is still on screen: the gate must close both paths.
        compose.runOnIdle { actor = otherId }
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.admin_confirm_headline)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.admin_deactivate_action)).assertDoesNotExist()
    }

    @Test
    fun listShowsMembershipStateForActiveAndInactiveStudents() {
        val activeLeft = adminUser(
            id = otherId,
            role = UserRole.STUDENT,
            status = AdminAccountStatus.ACTIVE,
            enrollmentStatus = EnrollmentStatus.LEFT,
        )
        val inactiveLeft = adminUser(
            id = "33333333-3333-4333-8333-333333333333",
            role = UserRole.STUDENT,
            status = AdminAccountStatus.INACTIVE,
            enrollmentStatus = EnrollmentStatus.LEFT,
        )
        val activeMember = adminUser(
            id = "44444444-4444-4444-8444-444444444444",
            role = UserRole.STUDENT,
            status = AdminAccountStatus.ACTIVE,
            enrollmentStatus = EnrollmentStatus.ACTIVE,
        )
        val repo = FakeAdminRepository(
            activeLeft,
            users = listOf(activeLeft, inactiveLeft, activeMember),
        )
        val viewModel = AdminUsersViewModel(ListAdminUsersUseCase(repo, SessionDataCache()))
        viewModel.load()
        compose.setContent {
            EduVarkTheme {
                AdminUsersScreen(
                    onBack = {},
                    onOpenUser = {},
                    onCreateUser = {},
                    viewModel = viewModel,
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("$activeLabel • $leftLabel").assertExists()
        compose.onNodeWithText("$inactiveLabel • $leftLabel").assertExists()
        compose.onNodeWithText("$activeLabel • ${string(R.string.admin_membership_active)}")
            .assertExists()
    }

    @Test
    fun returningFromDetailRefreshesTheListWithTheSameQueryAndFilters() {
        val repo = FakeAdminRepository(
            adminUser(
                id = otherId,
                role = UserRole.STUDENT,
                enrollmentStatus = EnrollmentStatus.ACTIVE,
            ),
        )
        val cache = SessionDataCache()
        val list = AdminUsersViewModel(ListAdminUsersUseCase(repo, cache))
        val detail = detailViewModel(repo, cache)
        lateinit var navController: NavHostController
        compose.setContent {
            EduVarkTheme {
                navController = rememberNavController()
                NavHost(navController = navController, startDestination = "list") {
                    composable("list") {
                        AdminUsersScreen(
                            onBack = {},
                            onOpenUser = { navController.navigate("detail") },
                            onCreateUser = {},
                            viewModel = list,
                        )
                    }
                    composable("detail") {
                        AdminUserDetailScreen(
                            onBack = { navController.popBackStack() },
                            actorUserId = actorId,
                            viewModel = detail,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        // Type through the screen so the field state is part of what navigation
        // must preserve, not just the ViewModel state.
        compose.onNodeWithTag("admin_users_search_field").performTextReplacement("budi")
        compose.waitUntil(5_000) { list.state.value.query == "budi" }
        list.setFilters(UserRole.STUDENT, AdminAccountStatus.ACTIVE)
        compose.waitForIdle()
        compose.onNodeWithText("Akun Uji").performClick()
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.admin_enrollment_remove_action))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.admin_enrollment_remove_action))
            .performScrollTo()
            .performClick()
        compose.waitForIdle()

        compose.runOnIdle { navController.popBackStack() }
        compose.waitForIdle()

        assertEquals("budi", list.state.value.query)
        assertEquals(UserRole.STUDENT, list.state.value.roleFilter)
        assertEquals(AdminAccountStatus.ACTIVE, list.state.value.statusFilter)
        assertEquals(EnrollmentStatus.LEFT, list.state.value.users.single().enrollmentStatus)
    }

    @Test
    fun savedConfirmationForAnotherAccountSurvivesStateRestoration() {
        val repo = FakeAdminRepository(adminUser(id = otherId))
        val tester = StateRestorationTester(compose)
        val detail = detailViewModel(repo)
        tester.setContent {
            EduVarkTheme {
                AdminUserDetailScreen(
                    onBack = {},
                    actorUserId = actorId,
                    viewModel = detail,
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(activeLabel).performClick()
        compose.onNodeWithText(inactiveLabel).performClick()
        compose.onNodeWithText(string(R.string.admin_confirm_headline)).assertExists()

        tester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.admin_confirm_headline)).assertExists()
    }

    private fun launchDetail(repo: FakeAdminRepository, actorUserId: String?) {
        val viewModel = detailViewModel(repo)
        compose.setContent {
            EduVarkTheme {
                AdminUserDetailScreen(
                    onBack = {},
                    actorUserId = actorUserId,
                    viewModel = viewModel,
                )
            }
        }
        compose.waitForIdle()
    }

    private fun detailViewModel(
        repo: FakeAdminRepository,
        cache: SessionDataCache = SessionDataCache(),
    ): AdminUserDetailViewModel =
        AdminUserDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("userId" to repo.userId)),
            getAdminUserUseCase = GetAdminUserUseCase(repo),
            updateAdminUserUseCase = UpdateAdminUserUseCase(repo, cache),
            resetAdminPasswordUseCase = ResetAdminPasswordUseCase(repo, cache),
            deactivateAdminUserUseCase = DeactivateAdminUserUseCase(repo, cache),
            reactivateAdminUserUseCase = ReactivateAdminUserUseCase(repo, cache),
            updateEnrollmentUseCase = UpdateEnrollmentUseCase(repo, cache),
        )

    private fun adminUser(
        id: String,
        role: UserRole = UserRole.ADMIN,
        status: AdminAccountStatus = AdminAccountStatus.ACTIVE,
        enrollmentStatus: EnrollmentStatus? = null,
    ) = AdminUser(
        id = id,
        loginId = if (role == UserRole.ADMIN) "01401400001" else "2025000001",
        fullName = "Akun Uji",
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
        private var users: List<AdminUser> = listOf(user),
        private val failFirstReactivation: Boolean = false,
        private val reactivatedRole: UserRole? = null,
        private val reactivateGate: CompletableDeferred<Unit>? = null,
    ) : AdminRepository {
        val userId: String get() = user.id
        var reactivateCalls = 0
        var lastUpdateFullName: String? = null
        var lastUpdateRole: UserRole? = null

        override suspend fun listUsers(
            query: String?,
            role: UserRole?,
            status: AdminAccountStatus?,
            page: Int,
            pageSize: Int,
        ): AdminUserPage = AdminUserPage(users, users.size, page, pageSize)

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
        ): AdminUser {
            lastUpdateFullName = fullName
            lastUpdateRole = role
            user = user.copy(
                fullName = fullName ?: user.fullName,
                role = role ?: user.role,
                loginId = loginId ?: user.loginId,
            )
            return user
        }

        override suspend fun resetPassword(userId: String, temporaryPassword: String) = unexpected()

        override suspend fun deactivateUser(userId: String) {
            user = user.copy(status = AdminAccountStatus.INACTIVE)
        }

        override suspend fun reactivateUser(userId: String): AdminUser {
            reactivateCalls++
            reactivateGate?.await()
            if (failFirstReactivation && reactivateCalls == 1) throw AppFailure.Network
            user = user.copy(
                status = AdminAccountStatus.ACTIVE,
                fullName = "Nama Dari Server",
                role = reactivatedRole ?: user.role,
            )
            return user
        }

        override suspend fun updateEnrollment(
            enrollmentId: String,
            active: Boolean,
        ): EnrollmentResult {
            val status = if (active) EnrollmentStatus.ACTIVE else EnrollmentStatus.LEFT
            user = user.copy(enrollmentStatus = status)
            users = users.map { if (it.id == user.id) user else it }
            return EnrollmentResult(id = enrollmentId, status = status, leftAt = null)
        }

        private fun unexpected(): Nothing = throw AssertionError("Unexpected Admin operation")
    }
}
