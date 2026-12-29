package com.mamay.eduvark_newrepo.view.student.materials

import androidx.lifecycle.SavedStateHandle
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Feedback
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.repository.FeedbackRepository
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.DownloadMaterialContentUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetFeedbackUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialLinkTargetUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.SaveFeedbackUseCase
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudentMaterialsViewModelTest {
    private val topic = Topic("topic", "Topic", null, 1, TopicStatus.PUBLISHED, true)
    private val material = Material(
        "material", topic.id, VarkType.VISUAL, "Slides", MaterialKind.FILE,
        "application/pdf", 42L, null, null, null, null,
    )
    private var feedbackCalls = 0

    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun readsOverlapAndFeedbackWaitsForBothResults() = runTest {
        var feedbackStartedAt: Long? = null
        val viewModel = viewModel(
            loadTopic = {
                delay(150)
                topic
            },
            loadMaterials = {
                delay(100)
                listOf(material)
            },
            loadFeedback = {
                feedbackStartedAt = currentTime
                Feedback(0, "recent")
            },
        )
        advanceUntilIdle()

        assertEquals(150L, feedbackStartedAt)
        val state = viewModel.state.value
        assertEquals(topic, state.topic)
        assertEquals(listOf(material), state.materials)
        assertEquals(0, state.feedback)
        assertEquals("recent", state.feedbackUpdatedAt)
        assertFalse(state.isLoading)
        assertNull(state.error)
    }

    @Test
    fun topicFailureWinsEvenWhenMaterialsFailFirst() = runTest {
        val viewModel = viewModel(
            loadTopic = {
                delay(100)
                throw AppFailure.Api("TOPIC_NOT_FOUND", "Topic unavailable", 404)
            },
            loadMaterials = { throw AppFailure.Network },
        )
        advanceUntilIdle()

        assertEquals("Topic unavailable", viewModel.state.value.error)
        assertEquals(0, feedbackCalls)
    }

    @Test
    fun deniedTopicCancelsPendingMaterialsWithoutPublishingThem() = runTest {
        val viewModel = viewModel(
            loadTopic = {
                delay(50)
                throw AppFailure.Api("TOPIC_NOT_FOUND", "Topic unavailable", 404)
            },
            loadMaterials = {
                delay(1_000)
                listOf(material)
            },
        )
        advanceUntilIdle()

        assertEquals(50L, currentTime)
        assertEquals("Topic unavailable", viewModel.state.value.error)
        assertEquals(emptyList<Material>(), viewModel.state.value.materials)
        assertEquals(0, feedbackCalls)
    }

    @Test
    fun unavailableMaterialsRemainAnEmptyStateWithoutFeedback() = runTest {
        val viewModel = viewModel(
            loadMaterials = { throw AppFailure.Api("MATERIAL_NOT_AVAILABLE", "Unavailable", 404) },
        )
        advanceUntilIdle()

        assertEquals(topic, viewModel.state.value.topic)
        assertEquals(emptyList<Material>(), viewModel.state.value.materials)
        assertNull(viewModel.state.value.error)
        assertEquals(0, feedbackCalls)
    }

    @Test
    fun kinestheticMaterialsDoNotTriggerFeedback() = runTest {
        val viewModel = viewModel(
            vark = VarkType.KINESTHETIC,
            loadMaterials = { listOf(material.copy(vark = VarkType.KINESTHETIC)) },
        )
        advanceUntilIdle()

        assertNull(viewModel.state.value.error)
        assertEquals(0, feedbackCalls)
    }

    @Test
    fun feedbackFailureKeepsMaterialsAndDoesNotInventZero() = runTest {
        val viewModel = viewModel(loadFeedback = { throw AppFailure.Network })
        advanceUntilIdle()

        assertEquals(listOf(material), viewModel.state.value.materials)
        assertNull(viewModel.state.value.feedback)
        assertEquals(AppFailure.Network.message, viewModel.state.value.feedbackError)
        assertNull(viewModel.state.value.error)
    }

    private fun viewModel(
        vark: VarkType = VarkType.VISUAL,
        loadTopic: suspend () -> Topic = { topic },
        loadMaterials: suspend () -> List<Material> = { listOf(material) },
        loadFeedback: suspend () -> Feedback = { Feedback(null, null) },
    ): StudentMaterialsViewModel {
        val topics = object : TopicRepository by unused<TopicRepository>() {
            override suspend fun getTopic(topicId: String) = loadTopic()
            override suspend fun listMaterials(topicId: String) = loadMaterials()
        }
        val auth = object : AuthRepository by unused<AuthRepository>() {
            override suspend fun me() =
                UserProfile("student", "123", "Student", UserRole.STUDENT, false, vark)
        }
        val feedback = object : FeedbackRepository by unused<FeedbackRepository>() {
            override suspend fun getFeedback(topicId: String): Feedback {
                feedbackCalls++
                return loadFeedback()
            }
        }
        return StudentMaterialsViewModel(
            SavedStateHandle(mapOf("topicId" to topic.id)),
            GetTopicUseCase(topics),
            GetMaterialsUseCase(topics),
            GetMeUseCase(auth, SessionDataCache()),
            GetFeedbackUseCase(feedback),
            SaveFeedbackUseCase(feedback),
            DownloadMaterialContentUseCase(unused()),
            GetMaterialLinkTargetUseCase(topics),
            unused(),
        )
    }

    private inline fun <reified T : Any> unused(): T = requireNotNull(T::class.java.cast(
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("Unexpected call to ${method.name}")
        },
    ))
}
