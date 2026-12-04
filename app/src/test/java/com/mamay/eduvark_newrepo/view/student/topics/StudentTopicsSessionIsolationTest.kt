package com.mamay.eduvark_newrepo.view.student.topics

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
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudentTopicsSessionIsolationTest {

    @Test
    fun lateNonCooperativeResponseAfterViewModelStoreClearedIsNotPublished() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val oldResponse = CompletableDeferred<Unit>()
            var oldRequests = 0
            val oldTopics = object : TopicRepository by unused<TopicRepository>() {
                override suspend fun listTopics(): List<Topic> {
                    oldRequests += 1
                    // Models a repository that resumes with data even though the
                    // session scope has already been invalidated.
                    return suspendCoroutine { continuation ->
                        oldResponse.invokeOnCompletion {
                            continuation.resume(listOf(topic("stale")))
                        }
                    }
                }
            }
            val oldStore = ViewModelStore()
            val oldViewModel = attach(oldStore, oldTopics)
            runCurrent()
            assertEquals(1, oldRequests)

            // Navigation's clearBackStack/popUpTo(0) ultimately clears the entry's
            // ViewModelStore; use the same lifecycle operation here.
            oldStore.clear()

            var newRequests = 0
            val freshTopic = topic("fresh")
            val newTopics = object : TopicRepository by unused<TopicRepository>() {
                override suspend fun listTopics(): List<Topic> {
                    newRequests += 1
                    return listOf(freshTopic)
                }
            }
            val newStore = ViewModelStore()
            val newViewModel = attach(newStore, newTopics)
            runCurrent()
            assertEquals(1, newRequests)

            // A late result from the old session arrives after the new session is live.
            oldResponse.complete(Unit)
            runCurrent()

            assertEquals(listOf(freshTopic), newViewModel.state.value.topics)
            assertTrue("cleared session must not adopt late content", oldViewModel.state.value.topics.isEmpty())
            assertNull("cleared session must not publish an error", oldViewModel.state.value.error)

            newStore.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun lateNonCooperativeFailureAfterViewModelStoreClearedIsNotPublished() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val oldResponse = CompletableDeferred<Unit>()
            val oldTopics = object : TopicRepository by unused<TopicRepository>() {
                override suspend fun listTopics(): List<Topic> = suspendCoroutine { continuation ->
                    oldResponse.invokeOnCompletion {
                        continuation.resumeWithException(AppFailure.Network)
                    }
                }
            }
            val oldStore = ViewModelStore()
            val oldViewModel = attach(oldStore, oldTopics)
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
            assertEquals(listOf(freshTopic), newViewModel.state.value.topics)

            oldResponse.complete(Unit)
            runCurrent()

            assertNull("cleared session must not publish a late error", oldViewModel.state.value.error)
            assertNull(oldViewModel.state.value.refreshError)
            assertTrue(oldViewModel.state.value.topics.isEmpty())
            assertEquals(listOf(freshTopic), newViewModel.state.value.topics)
            newStore.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun activeSessionFailureStillPublishesTheSameError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val topics = object : TopicRepository by unused<TopicRepository>() {
                override suspend fun listTopics(): List<Topic> = throw AppFailure.Network
            }
            val store = ViewModelStore()
            val viewModel = attach(store, topics)
            runCurrent()

            assertEquals(AppFailure.Network.message, viewModel.state.value.error)
            store.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun attach(store: ViewModelStore, topics: TopicRepository): StudentTopicsViewModel {
        val viewModel = studentTopicsViewModel(topics)
        ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
            },
        ).get(StudentTopicsViewModel::class.java)
        return viewModel
    }

    private fun studentTopicsViewModel(topics: TopicRepository): StudentTopicsViewModel {
        val auth = object : AuthRepository by unused<AuthRepository>() {
            override suspend fun me(): UserProfile = profile
        }
        val cache = SessionDataCache()
        return StudentTopicsViewModel(
            GetTopicsUseCase(topics, cache),
            GetMeUseCase(auth, cache),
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
