package com.mamay.eduvark_newrepo.view.preparation

import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.EnrollmentResult
import com.mamay.eduvark_newrepo.domain.model.StudentDashboard
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AdminRepository
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetStudentCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetStudentDashboardUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ListAdminUsersUseCase
import com.mamay.eduvark_newrepo.domain.usecase.LogoutUseCase
import com.mamay.eduvark_newrepo.view.account.AccountViewModel
import com.mamay.eduvark_newrepo.view.admin.users.AdminUsersViewModel
import com.mamay.eduvark_newrepo.view.home.AdminSummary
import com.mamay.eduvark_newrepo.view.home.HomeViewModel
import com.mamay.eduvark_newrepo.view.lecturer.hub.LecturerHubMode
import com.mamay.eduvark_newrepo.view.lecturer.hub.LecturerHubViewModel
import com.mamay.eduvark_newrepo.view.student.topics.StudentTopicsViewModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PrefetchedTabsUseCacheTest {

    @Test
    fun homeOpensFromThePrefetchedCacheAndRefreshForcesTheNetwork() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture()
            fixture.warmHome()
            fixture.resetCounters()

            val viewModel = fixture.homeViewModel()
            runCurrent()

            assertEquals(0, fixture.calls.me)
            assertEquals(0, fixture.calls.topics)
            assertEquals(0, fixture.calls.dashboard)
            assertEquals(profile, viewModel.state.value.user)
            assertEquals(listOf(topic), viewModel.state.value.topics)

            viewModel.refresh()
            runCurrent()

            assertEquals(1, fixture.calls.me)
            assertEquals(1, fixture.calls.topics)
            assertEquals(1, fixture.calls.dashboard)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun topicsTabOpensFromThePrefetchedCache() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture()
            fixture.warmTopics()
            fixture.resetCounters()

            val viewModel = StudentTopicsViewModel(
                fixture.getTopicsUseCase(),
                fixture.getMeUseCase(),
            )
            runCurrent()

            assertEquals(0, fixture.calls.me)
            assertEquals(0, fixture.calls.topics)
            assertEquals(listOf(topic), viewModel.state.value.topics)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun lecturerHubTabOpensFromThePrefetchedTopicsAndCases() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture()
            fixture.warmLecturer()
            fixture.resetCounters()

            val viewModel = LecturerHubViewModel(
                fixture.getTopicsUseCase(),
                fixture.getLecturerCaseUseCase(),
            )
            viewModel.start(LecturerHubMode.GRADING)
            runCurrent()

            assertEquals(0, fixture.calls.topics)
            assertEquals(0, fixture.calls.lecturerCases)
            assertEquals(listOf(topic), viewModel.state.value.topics.map { it.topic })
            assertEquals(caseStudy.id, viewModel.state.value.topics.single().caseId)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun accountTabOpensFromThePrefetchedMe() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture()
            fixture.getMeUseCase()(forceRefresh = true)
            fixture.resetCounters()

            val viewModel = AccountViewModel(fixture.getMeUseCase(), fixture.logoutUseCase())
            runCurrent()

            assertEquals(0, fixture.calls.me)
            assertEquals(profile, viewModel.state.value.user)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun adminHomeReusesACompleteListUntilRefreshOrSessionInvalidation() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture(profile.copy(role = UserRole.ADMIN, activeVark = null))
            val listUsers = fixture.listAdminUsersUseCase()
            listUsers(null, null, null, page = 1, pageSize = 20, forceRefresh = true)
            val home = fixture.homeViewModel()
            runCurrent()

            assertEquals(1, fixture.calls.adminLists)
            assertEquals(AdminSummary(1, 1, 0, 0, 0, 1), home.state.value.adminSummary)
            assertEquals(listOf(adminUser), home.state.value.adminUsers)

            home.refresh()
            runCurrent()
            assertEquals(2, fixture.calls.adminLists)

            fixture.cache.invalidateAll()
            home.load()
            runCurrent()
            assertEquals(3, fixture.calls.adminLists)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun filteredUsersCannotSatisfyAnUnfilteredSummary() = runTest {
        val fixture = Fixture()
        val listUsers = fixture.listAdminUsersUseCase()
        listUsers(null, UserRole.ADMIN, null, page = 1, pageSize = 20)
        listUsers(null, null, null, page = 1, pageSize = 100)
        assertEquals(2, fixture.calls.adminLists)
    }

    @Test
    fun adminUsersTabOpensFromTheCachedPageAndPullToRefreshForcesTheNetwork() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture()
            val useCase = fixture.listAdminUsersUseCase()
            useCase(
                query = null,
                role = null,
                status = null,
                page = 1,
                pageSize = 20,
                forceRefresh = true,
            )
            fixture.resetCounters()

            val viewModel = AdminUsersViewModel(useCase)
            viewModel.revalidate()
            runCurrent()

            assertEquals(0, fixture.calls.adminLists)
            assertEquals(listOf(adminUser), viewModel.state.value.users)

            viewModel.refresh()
            runCurrent()

            assertEquals(1, fixture.calls.adminLists)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class Fixture(private val user: UserProfile = profile) {
        val calls = Calls()
        val cache = SessionDataCache()

        private val auth = object : AuthRepository by unused<AuthRepository>() {
            override suspend fun me(): UserProfile {
                calls.me += 1
                return user
            }
        }

        private val topics = object : TopicRepository by unused<TopicRepository>() {
            override suspend fun listTopics(): List<Topic> {
                calls.topics += 1
                return listOf(topic)
            }

            override suspend fun getStudentDashboard(): StudentDashboard {
                calls.dashboard += 1
                return StudentDashboard(VarkType.VISUAL, 4, 1)
            }
        }

        private val cases = object : CaseRepository by unused<CaseRepository>() {
            override suspend fun getLecturerCase(topicId: String): CaseStudy {
                calls.lecturerCases += 1
                return caseStudy
            }
        }

        private val admin = object : AdminRepository by unused<AdminRepository>() {
            override suspend fun listUsers(
                query: String?,
                role: UserRole?,
                status: AdminAccountStatus?,
                page: Int,
                pageSize: Int,
            ): AdminUserPage {
                calls.adminLists += 1
                return AdminUserPage(listOf(adminUser), total = 1, page = 1, pageSize = pageSize)
            }
        }

        fun getMeUseCase() = GetMeUseCase(auth, cache)

        fun getTopicsUseCase() = GetTopicsUseCase(topics, cache)

        fun getLecturerCaseUseCase() = GetLecturerCaseUseCase(cases, cache)

        fun logoutUseCase() = LogoutUseCase(auth, cache)

        fun listAdminUsersUseCase() = ListAdminUsersUseCase(admin, cache)

        suspend fun warmHome() {
            getMeUseCase()(forceRefresh = true)
            getTopicsUseCase()(forceRefresh = true)
            GetStudentDashboardUseCase(topics, cache)(forceRefresh = true)
        }

        suspend fun warmTopics() {
            getMeUseCase()(forceRefresh = true)
            getTopicsUseCase()(forceRefresh = true)
        }

        suspend fun warmLecturer() {
            getTopicsUseCase()(forceRefresh = true)
            getLecturerCaseUseCase()(topic.id, forceRefresh = true)
        }

        fun homeViewModel() = HomeViewModel(
            getMeUseCase(),
            logoutUseCase(),
            getTopicsUseCase(),
            GetStudentDashboardUseCase(topics, cache),
            listAdminUsersUseCase(),
            GetStudentCaseUseCase(unused<CaseRepository>(), cache),
        )

        fun resetCounters() {
            calls.me = 0
            calls.topics = 0
            calls.dashboard = 0
            calls.adminLists = 0
            calls.lecturerCases = 0
        }
    }

    private class Calls {
        var me = 0
        var topics = 0
        var dashboard = 0
        var adminLists = 0
        var lecturerCases = 0
    }

    private companion object {
        val profile = UserProfile(
            id = "student",
            loginId = "student",
            fullName = "Student",
            role = UserRole.STUDENT,
            mustChangePassword = false,
            activeVark = VarkType.VISUAL,
        )

        val topic = Topic(
            id = "topic-1",
            title = "Topic",
            description = null,
            sortOrder = 1,
            status = TopicStatus.PUBLISHED,
            materialAvailable = true,
        )

        val caseStudy = CaseStudy(
            id = "case-topic-1",
            topicId = topic.id,
            theory = null,
            instructions = "Instructions",
            deadlineAt = "2026-12-31T17:00:00.000Z",
            deadlineWib = "2026-12-31 24:00",
            status = SubmissionStatus.BELUM_MENGUMPULKAN,
            submittedAt = null,
            score = null,
            comment = null,
        )

        val adminUser = AdminUser(
            id = "admin-1",
            loginId = "admin-1",
            fullName = "Admin",
            role = UserRole.ADMIN,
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
        )

        inline fun <reified T : Any> unused(): T = requireNotNull(
            T::class.java.cast(
                Proxy.newProxyInstance(
                    T::class.java.classLoader,
                    arrayOf(T::class.java),
                ) { _, method, _ ->
                    error("Unexpected call to ${method.name}")
                },
            ),
        )
    }
}
