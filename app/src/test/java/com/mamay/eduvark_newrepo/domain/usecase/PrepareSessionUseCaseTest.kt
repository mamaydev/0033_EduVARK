package com.mamay.eduvark_newrepo.domain.usecase

import com.mamay.eduvark_newrepo.core.session.AdminUsersCacheKey
import com.mamay.eduvark_newrepo.core.session.CacheLookup
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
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
import java.lang.reflect.Proxy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PrepareSessionUseCaseTest {

    @Test
    fun studentPrefetchesHomeDataWithoutCasePreviewsOutsideKinesthetic() = runTest {
        val fixture = Fixture()

        val result = fixture.useCase(
            role = UserRole.STUDENT,
            activeVark = VarkType.VISUAL,
        )

        assertFalse(result.timedOut)
        assertTrue(result.failures.isEmpty())
        assertEquals(1, fixture.calls.me)
        assertEquals(1, fixture.calls.topics)
        assertEquals(1, fixture.calls.dashboard)
        assertEquals(0, fixture.calls.studentCases)
        assertTrue(fixture.cache.lookupMe() is CacheLookup.Present)
        assertTrue(fixture.cache.lookupTopics() is CacheLookup.Present)
        assertTrue(fixture.cache.lookupStudentDashboard() is CacheLookup.Present)
    }

    @Test
    fun kinestheticStudentPrefetchesAtMostTwoPublishedCasesInTopicOrder() = runTest {
        val fixture = Fixture()
        fixture.calls.topicsResponse = listOf(
            topic("draft", sortOrder = 0, status = TopicStatus.DRAFT),
            topic("second", sortOrder = 2),
            topic("first", sortOrder = 1),
            topic("third", sortOrder = 3),
            topic("no-case", sortOrder = 4, caseAvailable = false),
        )

        val result = fixture.useCase(
            role = UserRole.STUDENT,
            activeVark = VarkType.KINESTHETIC,
        )

        assertTrue(result.failures.isEmpty())
        assertEquals(listOf("first", "second"), fixture.calls.studentCaseTopics)
        assertTrue(fixture.cache.lookupStudentCase("first") is CacheLookup.Present)
        assertTrue(fixture.cache.lookupStudentCase("second") is CacheLookup.Present)
        assertSame(CacheLookup.Missing, fixture.cache.lookupStudentCase("third"))
    }

    @Test
    fun unavailableCasesOnBothHomeCardsDoNotTriggerRequestsForLowerCards() = runTest {
        val fixture = Fixture()
        fixture.calls.topicsResponse = listOf(
            topic("first", sortOrder = 1, caseAvailable = false),
            topic("second", sortOrder = 2, caseAvailable = false),
            topic("third", sortOrder = 3),
            topic("fourth", sortOrder = 4),
        )

        fixture.useCase(role = UserRole.STUDENT, activeVark = VarkType.KINESTHETIC)

        assertEquals(0, fixture.calls.studentCases)
        assertSame(CacheLookup.Missing, fixture.cache.lookupStudentCase("third"))
    }

    @Test
    fun unknownAvailabilityIsCheckedOnlyWithinTheFirstTwoPublishedCards() = runTest {
        val fixture = Fixture()
        fixture.calls.topicsResponse = listOf(
            topic("draft", sortOrder = 0, status = TopicStatus.DRAFT),
            topic("third", sortOrder = 3),
            topic("second", sortOrder = 2).copy(caseAvailable = null),
            topic("first", sortOrder = 1, caseAvailable = false),
        )

        fixture.useCase(role = UserRole.STUDENT, activeVark = VarkType.KINESTHETIC)

        assertEquals(listOf("second"), fixture.calls.studentCaseTopics)
        assertTrue(fixture.cache.lookupStudentCase("second") is CacheLookup.Present)
    }

    @Test
    fun lecturerPrefetchesOneCasePerTopicIncludingTheNullCase() = runTest {
        val fixture = Fixture()
        fixture.calls.topicsResponse = listOf(topic("with-case"), topic("without-case"))
        fixture.calls.lecturerCaseResponse = { topicId ->
            if (topicId == "with-case") caseStudy(topicId) else null
        }

        val result = fixture.useCase(role = UserRole.LECTURER, activeVark = null)

        assertTrue(result.failures.isEmpty())
        assertEquals(
            setOf("with-case", "without-case"),
            fixture.calls.lecturerCaseTopics.toSet(),
        )
        assertTrue(fixture.cache.lookupLecturerCase("with-case") is CacheLookup.Present)
        val missingCase = fixture.cache.lookupLecturerCase("without-case")
        assertTrue(missingCase is CacheLookup.Present)
        assertEquals(null, (missingCase as CacheLookup.Present).value)
    }

    @Test
    fun stalledLecturerPreparationOnlyTakesFourTopicsFromALargeList() = runTest {
        val fixture = Fixture()
        val scheduled = mutableListOf<Int>()
        fixture.calls.topicsResponse = object : AbstractList<Topic>() {
            override val size = 10_000
            override fun get(index: Int): Topic {
                // putTopics first snapshots the entire list. Only reads after
                // that snapshot belong to the case workers.
                if (fixture.cache.lookupTopics() is CacheLookup.Present) scheduled += index
                return topic("topic-$index")
            }
        }
        fixture.calls.meDelayMs = 25_000
        fixture.calls.lecturerCaseDelayMs = 25_000

        val result = fixture.useCase(role = UserRole.LECTURER, activeVark = null)

        assertTrue(result.timedOut)
        assertEquals(20_000L, testScheduler.currentTime)
        val snapshot = fixture.cache.lookupTopics() as CacheLookup.Present
        assertEquals(10_000, snapshot.value.size)
        assertEquals(listOf(0, 1, 2, 3), scheduled)
        // One of the four shared permits is still held by the profile request.
        assertEquals(listOf("topic-0", "topic-1", "topic-2"), fixture.calls.lecturerCaseTopics)
    }

    @Test
    fun lecturerWorkersContinueInOrderDespiteASlowCaseAndAnIsolatedFailure() = runTest {
        val fixture = Fixture()
        val topics = (1..12).map { topic("topic-$it") }
        fixture.calls.topicsResponse = topics
        fixture.calls.lecturerCaseResponse = { id ->
            delay(if (id == "topic-1") 1_000L else 10L)
            if (id == "topic-2") throw AppFailure.Network
            caseStudy(id)
        }

        val result = fixture.useCase(role = UserRole.LECTURER, activeVark = null)

        assertEquals(1_000L, testScheduler.currentTime)
        assertEquals(topics.map { it.id }, fixture.calls.lecturerCaseTopics)
        assertEquals(listOf("lecturer-case:topic-2"), result.failures.map { it.task })
        assertSame(CacheLookup.Missing, fixture.cache.lookupLecturerCase("topic-2"))
        assertTrue(fixture.cache.lookupLecturerCase("topic-12") is CacheLookup.Present)
    }

    @Test
    fun completeUsersTabAlsoCoversTheAdminSummary() = runTest {
        val fixture = Fixture()
        fixture.calls.usersPage = AdminUserPage(users(1, 20), total = 20, page = 1, pageSize = 20)

        val result = fixture.useCase(role = UserRole.ADMIN, activeVark = null)

        assertTrue(result.failures.isEmpty())
        assertEquals(listOf(1 to 20), fixture.calls.adminPages)
    }

    @Test
    fun emptyUsersWithoutTotalMetadataStillRequestSummaryPages() = runTest {
        val fixture = Fixture()
        fixture.calls.usersPage = AdminUserPage(emptyList(), total = 0, page = 1, pageSize = 20)

        val result = fixture.useCase(role = UserRole.ADMIN, activeVark = null)

        assertTrue(result.failures.isEmpty())
        assertEquals(listOf(1 to 20, 1 to 100, 2 to 100, 3 to 100), fixture.calls.adminPages)
    }

    @Test
    fun duplicatedIdsInTheUsersTabDoNotQualifyAsACompleteSummary() = runTest {
        val fixture = Fixture()
        val user = users(1, 1).single()
        fixture.calls.usersPage = AdminUserPage(listOf(user, user), total = 2, page = 1, pageSize = 20)

        val result = fixture.useCase(role = UserRole.ADMIN, activeVark = null)

        assertTrue(result.failures.isEmpty())
        assertEquals(listOf(1 to 20, 1 to 100, 2 to 100, 3 to 100), fixture.calls.adminPages)
    }

    @Test
    fun failedAdminListStillWarmsTheCompleteHomeSummary() = runTest {
        val fixture = Fixture()
        val summary = AdminUserPage(users(1, 24), total = 24, page = 1, pageSize = 100)
        fixture.calls.adminResponse = { page, size ->
            when (page to size) {
                1 to 20 -> throw AppFailure.Network
                1 to 100 -> summary
                else -> error("Unexpected admin page $page/$size")
            }
        }

        val result = fixture.useCase(role = UserRole.ADMIN, activeVark = null)

        assertFalse(result.timedOut)
        assertEquals(listOf("admin-users:list"), result.failures.map { it.task })
        assertSame(
            CacheLookup.Missing,
            fixture.cache.lookupAdminUsers(AdminUsersCacheKey(null, null, null, 1, 20)),
        )
        assertEquals(listOf(1 to 20, 1 to 100), fixture.calls.adminPages)

        val homePage = fixture.listUsers(null, null, null, page = 1, pageSize = 100)
        assertEquals(summary, homePage)
        assertEquals(2, fixture.calls.adminPages.size)
    }

    @Test
    fun adminPrefetchesTheUsersTabAndEverySummaryPage() = runTest {
        val fixture = Fixture()

        val result = fixture.useCase(role = UserRole.ADMIN, activeVark = null)

        assertTrue(result.failures.isEmpty())
        assertTrue(fixture.calls.adminPages.contains(1 to 20))
        assertTrue(fixture.calls.adminPages.contains(1 to 100))
        assertTrue(fixture.calls.adminPages.contains(2 to 100))
        assertTrue(fixture.calls.adminPages.contains(3 to 100))
        assertEquals(4, fixture.calls.adminPages.size)
        assertTrue(
            fixture.cache.lookupAdminUsers(
                AdminUsersCacheKey(null, null, null, 1, 20),
            ) is CacheLookup.Present,
        )
        assertTrue(
            fixture.cache.lookupAdminUsers(
                AdminUsersCacheKey(null, null, null, 3, 100),
            ) is CacheLookup.Present,
        )
    }

    @Test
    fun aFailingTabIsIsolatedAndTheRestStayCached() = runTest {
        val fixture = Fixture()
        fixture.calls.dashboardFailure = AppFailure.Network

        val result = fixture.useCase(
            role = UserRole.STUDENT,
            activeVark = VarkType.VISUAL,
        )

        assertFalse(result.timedOut)
        assertEquals(listOf("student-dashboard"), result.failures.map { it.task })
        assertTrue(fixture.cache.lookupMe() is CacheLookup.Present)
        assertTrue(fixture.cache.lookupTopics() is CacheLookup.Present)
        assertSame(CacheLookup.Missing, fixture.cache.lookupStudentDashboard())
    }

    @Test
    fun theWholePreparationStopsAfterTheTimeout() = runTest {
        val fixture = Fixture()
        fixture.calls.meDelayMs = 25_000

        val result = fixture.useCase(
            role = UserRole.STUDENT,
            activeVark = VarkType.VISUAL,
        )

        assertTrue(result.timedOut)
        assertTrue(testScheduler.currentTime >= 20_000)
        assertSame(CacheLookup.Missing, fixture.cache.lookupMe())
    }

    @Test
    fun atMostFourTasksRunAtTheSameTime() = runTest {
        val fixture = Fixture()
        fixture.calls.topicsResponse = (1..8).map { topic("topic-$it") }
        fixture.calls.lecturerCaseDelayMs = 100

        fixture.useCase(role = UserRole.LECTURER, activeVark = null)

        assertEquals(4, fixture.calls.maxActive)
    }

    private class Fixture {
        val calls = Calls()
        val cache = SessionDataCache()

        private val auth = object : AuthRepository by unused<AuthRepository>() {
            override suspend fun me(): UserProfile {
                calls.me += 1
                if (calls.meDelayMs > 0) delay(calls.meDelayMs)
                return profile
            }
        }

        private val topics = object : TopicRepository by unused<TopicRepository>() {
            override suspend fun listTopics(): List<Topic> {
                calls.topics += 1
                return calls.topicsResponse
            }

            override suspend fun getStudentDashboard(): StudentDashboard {
                calls.dashboard += 1
                calls.dashboardFailure?.let { throw it }
                return StudentDashboard(VarkType.VISUAL, 5, 2)
            }
        }

        private val cases = object : CaseRepository by unused<CaseRepository>() {
            override suspend fun getStudentCase(topicId: String): CaseStudy {
                calls.studentCases += 1
                calls.studentCaseTopics += topicId
                return caseStudy(topicId)
            }

            override suspend fun getLecturerCase(topicId: String): CaseStudy? {
                calls.lecturerCaseTopics += topicId
                calls.activeCases += 1
                calls.maxActive = maxOf(calls.maxActive, calls.activeCases)
                if (calls.lecturerCaseDelayMs > 0) delay(calls.lecturerCaseDelayMs)
                calls.activeCases -= 1
                return calls.lecturerCaseResponse(topicId)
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
                calls.adminPages += page to pageSize
                calls.adminResponse?.let { return it(page, pageSize) }
                return when (pageSize) {
                    20 -> calls.usersPage
                    100 -> when (page) {
                        1 -> AdminUserPage(users(1, 100), total = 205, page = 1, pageSize = 100)
                        2 -> AdminUserPage(users(101, 200), total = 205, page = 2, pageSize = 100)
                        3 -> AdminUserPage(users(201, 205), total = 205, page = 3, pageSize = 100)
                        else -> error("Unexpected summary page $page")
                    }
                    else -> error("Unexpected page size $pageSize")
                }
            }
        }

        val listUsers = ListAdminUsersUseCase(admin, cache)
        val useCase = PrepareSessionUseCase(
            getMeUseCase = GetMeUseCase(auth, cache),
            getTopicsUseCase = GetTopicsUseCase(topics, cache),
            getStudentDashboardUseCase = GetStudentDashboardUseCase(topics, cache),
            getStudentCaseUseCase = GetStudentCaseUseCase(cases, cache),
            getLecturerCaseUseCase = GetLecturerCaseUseCase(cases, cache),
            listAdminUsersUseCase = listUsers,
        )
    }

    private class Calls {
        var me = 0
        var topics = 0
        var dashboard = 0
        var studentCases = 0
        var meDelayMs = 0L
        var lecturerCaseDelayMs = 0L
        var activeCases = 0
        var maxActive = 0
        var dashboardFailure: Exception? = null
        val studentCaseTopics = mutableListOf<String>()
        val lecturerCaseTopics = mutableListOf<String>()
        val adminPages = mutableListOf<Pair<Int, Int>>()
        var adminResponse: ((Int, Int) -> AdminUserPage)? = null
        var usersPage = AdminUserPage(users(1, 20), total = 25, page = 1, pageSize = 20)
        var topicsResponse: List<Topic> = listOf(topic("topic-1"))
        var lecturerCaseResponse: suspend (String) -> CaseStudy? = { caseStudy(it) }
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

        fun users(from: Int, to: Int) = (from..to).map { index ->
            AdminUser(
                id = "user-$index",
                loginId = "user-$index",
                fullName = "User $index",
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
            )
        }

        fun topic(
            id: String,
            sortOrder: Int = 1,
            status: TopicStatus = TopicStatus.PUBLISHED,
            caseAvailable: Boolean = true,
        ) = Topic(
            id = id,
            title = id,
            description = null,
            sortOrder = sortOrder,
            status = status,
            materialAvailable = true,
            caseAvailable = caseAvailable,
        )

        fun caseStudy(topicId: String) = CaseStudy(
            id = "case-$topicId",
            topicId = topicId,
            theory = null,
            instructions = "Instructions",
            deadlineAt = "2026-12-31T17:00:00.000Z",
            deadlineWib = "2026-12-31 24:00",
            status = SubmissionStatus.BELUM_MENGUMPULKAN,
            submittedAt = null,
            score = null,
            comment = null,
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
