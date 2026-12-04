package com.mamay.eduvark_newrepo.view.lecturer.topics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.CreateTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.DeleteTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.PublishTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ReorderTopicsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UnpublishTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpdateTopicUseCase
import java.lang.reflect.Proxy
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
class LecturerTopicsSessionIsolationTest {

    @Test
    fun lateNonCooperativeMutationFailureAfterStoreClearedIsNotPublished() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val createResponse = CompletableDeferred<Unit>()
            val oldRepository = object : TopicRepository by unused<TopicRepository>() {
                override suspend fun listTopics(): List<Topic> = listOf(topic("old"))
                override suspend fun createTopic(title: String, description: String?): Topic =
                    suspendCoroutine { continuation ->
                        createResponse.invokeOnCompletion {
                            continuation.resumeWithException(AppFailure.Network)
                        }
                    }
            }
            val oldStore = ViewModelStore()
            val oldViewModel = attach(oldStore, oldRepository)
            runCurrent()
            assertEquals(listOf(topic("old")), oldViewModel.state.value.topics)

            oldViewModel.create("Baru", "Deskripsi")
            runCurrent()
            assertTrue(oldViewModel.state.value.isSaving)

            // Navigation clears the old entry's ViewModelStore on session exit;
            // the mutation is still suspended in a non-cooperative fake.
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

            createResponse.complete(Unit)
            runCurrent()

            assertNull("cleared session must not publish a late mutation error", oldViewModel.state.value.actionError)
            assertEquals(listOf(freshTopic), newViewModel.state.value.topics)
            newStore.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun activeMutationFailureStillPublishesTheSameError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = object : TopicRepository by unused<TopicRepository>() {
                override suspend fun listTopics(): List<Topic> = listOf(topic("old"))
                override suspend fun createTopic(title: String, description: String?): Topic =
                    throw AppFailure.Network
            }
            val store = ViewModelStore()
            val viewModel = attach(store, repository)
            runCurrent()

            viewModel.create("Baru", "Deskripsi")
            runCurrent()

            assertEquals(AppFailure.Network.message, viewModel.state.value.actionError)
            store.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun attach(store: ViewModelStore, repository: TopicRepository): LecturerTopicsViewModel {
        val cache = SessionDataCache()
        val viewModel = LecturerTopicsViewModel(
            GetTopicsUseCase(repository, cache),
            CreateTopicUseCase(repository, cache),
            UpdateTopicUseCase(repository, cache),
            PublishTopicUseCase(repository, cache),
            UnpublishTopicUseCase(repository, cache),
            DeleteTopicUseCase(repository, cache),
            ReorderTopicsUseCase(repository, cache),
        )
        ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
            },
        ).get(LecturerTopicsViewModel::class.java)
        return viewModel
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
}
