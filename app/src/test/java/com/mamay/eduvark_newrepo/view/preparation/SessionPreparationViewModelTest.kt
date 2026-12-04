package com.mamay.eduvark_newrepo.view.preparation

import com.mamay.eduvark_newrepo.core.session.CacheLookup
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.StudentDashboard
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetStudentCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetStudentDashboardUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ListAdminUsersUseCase
import com.mamay.eduvark_newrepo.domain.usecase.PrepareSessionUseCase
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionPreparationViewModelTest {

    @Test
    fun preparationHoldsTheScreenForTheConfiguredMinimum() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            assertEquals(1_000L, SESSION_PREPARATION_MIN_DISPLAY_MS)
            val fixture = Fixture()
            val viewModel = fixture.viewModel

            viewModel.prepare("owner-a", UserRole.STUDENT, VarkType.VISUAL)
            runCurrent()
            assertEquals(
                SessionPreparationUiState.Preparing("owner-a"),
                viewModel.state.value,
            )

            advanceTimeBy(500)
            runCurrent()
            assertEquals(
                SessionPreparationUiState.Preparing("owner-a"),
                viewModel.state.value,
            )

            advanceTimeBy(600)
            runCurrent()
            assertEquals(
                SessionPreparationUiState.Ready("owner-a"),
                viewModel.state.value,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun theSameOwnerIsPreparedOnlyOnce() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture()
            val viewModel = fixture.viewModel

            viewModel.prepare("owner-a", UserRole.STUDENT, VarkType.VISUAL)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(
                SessionPreparationUiState.Ready("owner-a"),
                viewModel.state.value,
            )
            assertEquals(1, fixture.calls.me)

            viewModel.prepare("owner-a", UserRole.STUDENT, VarkType.VISUAL)
            runCurrent()

            assertEquals(1, fixture.calls.me)
            assertEquals(
                SessionPreparationUiState.Ready("owner-a"),
                viewModel.state.value,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aNewOwnerCancelsTheOldPreparationAndStartsAgain() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture()
            fixture.calls.meDelayMs = 10_000
            val viewModel = fixture.viewModel

            viewModel.prepare("owner-a", UserRole.STUDENT, VarkType.VISUAL)
            runCurrent()
            viewModel.prepare("owner-b", UserRole.STUDENT, VarkType.VISUAL)
            runCurrent()
            assertEquals(
                SessionPreparationUiState.Preparing("owner-b"),
                viewModel.state.value,
            )

            advanceTimeBy(10_000)
            runCurrent()
            advanceTimeBy(1_000)
            runCurrent()

            assertEquals(2, fixture.calls.me)
            assertEquals(
                SessionPreparationUiState.Ready("owner-b"),
                viewModel.state.value,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun sessionEndClearsTheCacheAndReturnsToIdle() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture()
            val viewModel = fixture.viewModel

            viewModel.prepare("owner-a", UserRole.STUDENT, VarkType.VISUAL)
            advanceTimeBy(1_000)
            runCurrent()
            assertTrue(fixture.cache.lookupMe() is CacheLookup.Present)

            viewModel.onSessionEnded()

            assertEquals(SessionPreparationUiState.Idle, viewModel.state.value)
            assertSame(CacheLookup.Missing, fixture.cache.lookupMe())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aFailedTabStillAllowsHomeToOpen() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val fixture = Fixture()
            fixture.calls.dashboardFailure = AppFailure.Network
            val viewModel = fixture.viewModel

            viewModel.prepare("owner-a", UserRole.STUDENT, VarkType.VISUAL)
            advanceTimeBy(1_000)
            runCurrent()

            assertEquals(
                SessionPreparationUiState.Ready("owner-a"),
                viewModel.state.value,
            )
            assertTrue(fixture.cache.lookupTopics() is CacheLookup.Present)
            assertSame(CacheLookup.Missing, fixture.cache.lookupStudentDashboard())
        } finally {
            Dispatchers.resetMain()
        }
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
            override suspend fun listTopics(): List<Topic> = listOf(topic)

            override suspend fun getStudentDashboard(): StudentDashboard {
                calls.dashboard += 1
                calls.dashboardFailure?.let { throw it }
                return StudentDashboard(VarkType.VISUAL, 3, 1)
            }
        }

        val viewModel = SessionPreparationViewModel(
            prepareSessionUseCase = PrepareSessionUseCase(
                getMeUseCase = GetMeUseCase(auth, cache),
                getTopicsUseCase = GetTopicsUseCase(topics, cache),
                getStudentDashboardUseCase = GetStudentDashboardUseCase(topics, cache),
                getStudentCaseUseCase = GetStudentCaseUseCase(unused<CaseRepository>(), cache),
                getLecturerCaseUseCase = GetLecturerCaseUseCase(unused<CaseRepository>(), cache),
                listAdminUsersUseCase = ListAdminUsersUseCase(unused(), cache),
            ),
            cache = cache,
        )
    }

    private class Calls {
        var me = 0
        var dashboard = 0
        var meDelayMs = 0L
        var dashboardFailure: Exception? = null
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
