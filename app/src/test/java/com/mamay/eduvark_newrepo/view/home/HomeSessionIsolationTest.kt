package com.mamay.eduvark_newrepo.view.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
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
import java.lang.reflect.Proxy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeSessionIsolationTest {

    @Test
    fun lateNonCooperativeDashboardResultAfterViewModelStoreClearedIsNotPublished() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val staleResponse = CompletableDeferred<Unit>()
            val staleTopics = object : TopicRepository by unused<TopicRepository>() {
                override suspend fun listTopics(): List<Topic> = suspendCoroutine { continuation ->
                    staleResponse.invokeOnCompletion {
                        continuation.resume(listOf(topic("stale")))
                    }
                }
            }
            val oldStore = ViewModelStore()
            val oldViewModel = attach(oldStore, staleTopics)
            runCurrent()
            assertEquals(profile, oldViewModel.state.value.user)

            // Mirrors Navigation clearing the entry ViewModelStore on session exit.
            oldStore.clear()

            val freshTopic = topic("fresh")
            val freshTopics = object : TopicRepository by unused<TopicRepository>() {
                override suspend fun listTopics(): List<Topic> = listOf(freshTopic)
            }
            val newStore = ViewModelStore()
            val newViewModel = attach(newStore, freshTopics)
            runCurrent()
            assertEquals(listOf(freshTopic), newViewModel.state.value.topics)

            staleResponse.complete(Unit)
            runCurrent()

            assertTrue("old session must not publish dashboard topics", oldViewModel.state.value.topics.isEmpty())
            assertNull("cancellation must not become a user-visible error", oldViewModel.state.value.error)
            assertEquals(listOf(freshTopic), newViewModel.state.value.topics)

            newStore.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun lateNonCooperativeAuthFailureAfterStoreClearedDoesNotPublishLoggedOutOrError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val staleResponse = CompletableDeferred<Unit>()
            val staleAuth = object : AuthRepository by unused<AuthRepository>() {
                override suspend fun me(): UserProfile = suspendCoroutine { continuation ->
                    staleResponse.invokeOnCompletion {
                        continuation.resumeWithException(
                            AppFailure.Api("expired", "Sesi berakhir.", 401),
                        )
                    }
                }
            }
            val oldStore = ViewModelStore()
            val oldViewModel = attach(oldStore, unused<TopicRepository>(), staleAuth)
            runCurrent()

            oldStore.clear()

            val freshTopic = topic("fresh")
            val newStore = ViewModelStore()
            val newViewModel = attach(
                newStore,
                object : TopicRepository by unused<TopicRepository>() {
                    override suspend fun listTopics(): List<Topic> = listOf(freshTopic)
                },
            )
            runCurrent()
            assertEquals(profile, newViewModel.state.value.user)

            staleResponse.complete(Unit)
            runCurrent()

            assertFalse("cleared session must not publish a terminal 401", oldViewModel.state.value.loggedOut)
            assertNull("cleared session must not publish an error", oldViewModel.state.value.error)
            assertNull(oldViewModel.state.value.refreshError)
            assertEquals(listOf(freshTopic), newViewModel.state.value.topics)
            newStore.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun activeSessionTerminalFailureStillPublishesLoggedOut() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val auth = object : AuthRepository by unused<AuthRepository>() {
                override suspend fun me(): UserProfile =
                    throw AppFailure.Api("expired", "Sesi berakhir.", 401)
            }
            val store = ViewModelStore()
            val viewModel = attach(store, unused<TopicRepository>(), auth)
            runCurrent()

            assertTrue("an active session still has to surface a terminal 401", viewModel.state.value.loggedOut)
            assertNull(viewModel.state.value.error)
            store.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun attach(
        store: ViewModelStore,
        topics: TopicRepository,
        auth: AuthRepository = successfulAuth(),
    ): HomeViewModel {
        val viewModel = homeViewModel(topics, auth)
        ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
            },
        ).get(HomeViewModel::class.java)
        return viewModel
    }

    private fun successfulAuth(): AuthRepository =
        object : AuthRepository by unused<AuthRepository>() {
            override suspend fun me(): UserProfile = profile
        }

    private fun homeViewModel(topics: TopicRepository, auth: AuthRepository): HomeViewModel {
        val cache = SessionDataCache()
        return HomeViewModel(
            GetMeUseCase(auth, cache),
            LogoutUseCase(auth, cache),
            GetTopicsUseCase(topics, cache),
            GetStudentDashboardUseCase(topics, cache),
            ListAdminUsersUseCase(unused<AdminRepository>(), cache),
            GetStudentCaseUseCase(unused<CaseRepository>(), cache),
        )
    }

    private inline fun <reified T : Any> unused(): T = requireNotNull(
        T::class.java.cast(
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                error("Unexpected call to ${method.name}")
            },
        ),
    )

    private fun topic(id: String) = Topic(
        id = id,
        title = id,
        description = null,
        sortOrder = 1,
        status = TopicStatus.PUBLISHED,
        materialAvailable = true,
    )

    private val profile = UserProfile(
        id = "student",
        loginId = "student",
        fullName = "Student",
        role = UserRole.STUDENT,
        mustChangePassword = false,
        activeVark = VarkType.VISUAL,
    )
}
