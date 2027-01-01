package com.mamay.eduvark_newrepo.view.student.materials

import androidx.lifecycle.SavedStateHandle
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Feedback
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenEvent
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenFailure
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.repository.FeedbackRepository
import com.mamay.eduvark_newrepo.domain.repository.MaterialContentSource
import com.mamay.eduvark_newrepo.domain.repository.MaterialFileStore
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.DownloadMaterialContentUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetFeedbackUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialLinkTargetUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.SaveFeedbackUseCase
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private val notEnrolled = AppFailure.Api("NOT_ENROLLED", "Enrollment ended", 403)
    private val savedValues = mutableListOf<Int>()
    private val storedFiles = mutableListOf<Pair<String, String>>()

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
    fun slowFeedbackDoesNotBlockMaterialsOrPermitOverwritingAnUnreadValue() = runTest {
        val viewModel = viewModel(
            loadTopic = { delay(150); topic },
            loadMaterials = { delay(100); listOf(material) },
            loadFeedback = { delay(1_000); Feedback(0, "stored") },
        )
        delay(151)
        val initial = viewModel.state.value
        assertFalse(initial.isLoading)
        assertEquals(listOf(material), initial.materials)
        assertNull(initial.feedback)
        viewModel.saveFeedback(85)
        runCurrent()
        assertTrue(savedValues.isEmpty())

        advanceUntilIdle()
        assertEquals(1_150L, currentTime)
        assertEquals(0, viewModel.state.value.feedback)
        assertEquals("stored", viewModel.state.value.feedbackUpdatedAt)
        viewModel.saveFeedback(85)
        runCurrent()
        assertEquals(listOf(85), savedValues)
        assertEquals(85, viewModel.state.value.feedback)
    }

    @Test
    fun retryWhileFeedbackIsPendingDoesNotLaunchARacingRead() = runTest {
        val viewModel = viewModel(loadFeedback = {
            delay(250)
            Feedback(46, "stored")
        })
        runCurrent()
        viewModel.load()
        advanceUntilIdle()

        assertEquals(1, feedbackCalls)
        assertEquals(46, viewModel.state.value.feedback)
    }

    @Test
    fun archivedTopicDuringFeedbackLoadClearsPreviouslyVisibleMaterials() = runTest {
        val viewModel = viewModel(loadFeedback = {
            delay(500)
            throw AppFailure.Api("TOPIC_NOT_FOUND", "Topic unavailable", 404)
        })
        advanceUntilIdle()

        assertEquals("Topic unavailable", viewModel.state.value.error)
        assertNull(viewModel.state.value.topic)
        assertTrue(viewModel.state.value.materials.isEmpty())
        assertFalse(viewModel.state.value.isLoadingFeedback)
    }

    @Test
    fun expiredSessionWhileReadingFeedbackDoesNotKeepMaterialsVisible() = runTest {
        val viewModel = viewModel(loadFeedback = {
            delay(500)
            throw AppFailure.Api("UNAUTHORIZED", "Session expired", 401)
        })
        advanceUntilIdle()

        assertTrue(viewModel.state.value.sessionExpired)
        assertTrue(viewModel.state.value.materials.isEmpty())
        assertNull(viewModel.state.value.feedback)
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

    @Test
    fun failedReadBlocksWritesUntilRetryReadsTheStoredScore() = runTest {
        val model = viewModel(loadFeedback = {
            if (feedbackCalls == 1) throw AppFailure.Network
            Feedback(71, "stored")
        })
        advanceUntilIdle()
        model.saveFeedback(0)
        advanceUntilIdle()
        assertTrue(savedValues.isEmpty())
        assertEquals(listOf(material), model.state.value.materials)
        model.openMaterial(material)
        advanceUntilIdle()
        assertTrue(model.state.value.openEvent is MaterialOpenEvent.OpenFile)
        model.onOpenEventConsumed()

        model.load()
        advanceUntilIdle()
        assertEquals(71, model.state.value.feedback)
        assertNull(model.state.value.feedbackError)
        model.saveFeedback(0)
        advanceUntilIdle()
        assertEquals(listOf(0), savedValues)
        assertEquals(0, model.state.value.feedback)
    }

    @Test
    fun aSuccessfulEmptyReadAndAFailedWriteStillAllowAnExplicitRetry() = runTest {
        val model = viewModel(persistFeedback = {
            if (savedValues.size == 1) throw AppFailure.Network
            Feedback(it, "saved")
        })
        advanceUntilIdle()
        model.saveFeedback(47)
        advanceUntilIdle()
        assertNull(model.state.value.feedback)
        assertEquals(AppFailure.Network.message, model.state.value.feedbackError)
        model.saveFeedback(47)
        advanceUntilIdle()
        assertEquals(1, feedbackCalls)
        assertEquals(47, model.state.value.feedback)
        assertNull(model.state.value.feedbackError)
    }

    @Test
    fun topicRevocationPreventsALateLinkFromOpening() = runTest {
        val link = material.copy(kind = MaterialKind.LINK, mime = null, sizeBytes = null)
        val model = viewModel(
            loadMaterials = { listOf(link) },
            loadFeedback = { delay(50); throw AppFailure.Api("TOPIC_NOT_FOUND", "Removed", 404) },
            open = { withContext(NonCancellable) { delay(100) } },
        )
        runCurrent()
        model.openMaterial(link)
        runCurrent()
        assertEquals(link.id, model.state.value.openingMaterialId)
        advanceUntilIdle()

        assertEquals("Removed", model.state.value.error)
        assertNull(model.state.value.openEvent)
        assertNull(model.state.value.openingMaterialId)
    }

    @Test
    fun lateFileIsDiscardedAfterSessionExpiryEvenIfTheDownloadIgnoresCancellation() = runTest {
        val model = viewModel(
            loadFeedback = { delay(50); throw AppFailure.Api("UNAUTHORIZED", "Expired", 401) },
            open = { withContext(NonCancellable) { delay(100) } },
        )
        runCurrent()
        model.openMaterial(material)
        runCurrent()
        assertEquals(material.id, model.state.value.openingMaterialId)
        advanceUntilIdle()

        assertTrue(model.state.value.sessionExpired)
        assertNull(model.state.value.openEvent)
        assertNull(model.state.value.openingMaterialId)
        model.onSessionExpiredHandled()
        model.openMaterial(material)
        advanceUntilIdle()
        assertNull(model.state.value.openEvent)
    }

    @Test
    fun materialRemovedDuringFeedbackReadClearsActionsAndShowsTheEmptyTopic() = runTest {
        val model = viewModel(
            loadFeedback = { delay(50); throw AppFailure.Api("MATERIAL_NOT_AVAILABLE", "Empty", 404) },
            open = { withContext(NonCancellable) { delay(100) } },
        )
        runCurrent()
        model.openMaterial(material)
        advanceUntilIdle()

        assertEquals(topic, model.state.value.topic)
        assertTrue(model.state.value.materials.isEmpty())
        assertNull(model.state.value.openEvent)
        assertNull(model.state.value.feedbackError)
        assertNull(model.state.value.error)
        model.saveFeedback(50)
        advanceUntilIdle()
        assertTrue(savedValues.isEmpty())
    }

    @Test
    fun removalWhileSavingClearsTheSliderAndMaterials() = runTest {
        val model = viewModel(
            loadFeedback = { Feedback(61, "stored") },
            persistFeedback = { throw AppFailure.Api("MATERIAL_NOT_AVAILABLE", "Empty", 404) },
        )
        runCurrent()
        model.saveFeedback(81)
        advanceUntilIdle()
        assertEquals(topic, model.state.value.topic)
        assertTrue(model.state.value.materials.isEmpty())
        assertNull(model.state.value.feedback)
        assertNull(model.state.value.error)
        model.saveFeedback(62)
        advanceUntilIdle()
        assertEquals(listOf(81), savedValues)
    }

    @Test
    fun sessionExpiryDuringOpenBlocksLateReadsOfStoredFeedback() = runTest {
        val model = viewModel(
            loadFeedback = { withContext(NonCancellable) { delay(300) }; Feedback(71, "stored") },
            open = { throw AppFailure.Api("UNAUTHORIZED", "Expired", 401) },
        )
        runCurrent()
        model.openMaterial(material)
        advanceUntilIdle()
        assertTrue(model.state.value.sessionExpired)
        assertTrue(model.state.value.materials.isEmpty())
        assertNull(model.state.value.feedback)
    }

    @Test
    fun everyFileOpenChecksAccessAndPreservesTheTemporaryFileNameAndMime() = runTest {
        var checks = 0
        val image = material.copy(id = "image", title = "  Diagram... ", mime = "image/png")
        val unknown = material.copy(id = "unknown", title = " ", mime = null)
        val model = viewModel(loadMaterials = { listOf(image, unknown) }, open = { checks++ })
        runCurrent()
        for (file in listOf(image, image, unknown)) {
            model.openMaterial(file)
            advanceUntilIdle()
            val mime = file.mime ?: "application/octet-stream"
            assertEquals(MaterialOpenEvent.OpenFile("content://test/${file.id}", mime), model.state.value.openEvent)
            model.onOpenEventConsumed()
        }
        assertEquals(3, checks)
        assertEquals(
            listOf("Diagram.png" to "image/png", "Diagram.png" to "image/png", "materi.bin" to "application/octet-stream"),
            storedFiles,
        )
    }

    @Test
    fun enrollmentLossDuringDownloadDiscardsLateFeedbackWithoutEndingTheSession() = runTest {
        val model = viewModel(
            loadFeedback = { withContext(NonCancellable) { delay(300) }; Feedback(71, "stored") },
            open = { throw notEnrolled },
        )
        runCurrent()
        model.openMaterial(material)
        advanceUntilIdle()
        assertEquals(StudentMaterialsUiState(isLoading = false, error = notEnrolled.message), model.state.value)
    }

    @Test
    fun enrollmentLossDuringLinkCheckDiscardsALateFeedbackSave() = runTest {
        val link = material.copy(kind = MaterialKind.LINK, mime = null, sizeBytes = null)
        val model = viewModel(
            loadMaterials = { listOf(link) },
            persistFeedback = { withContext(NonCancellable) { delay(100) }; Feedback(it, "saved") },
            open = { throw notEnrolled },
        )
        runCurrent()
        model.saveFeedback(87)
        runCurrent()
        assertTrue(model.state.value.isSavingFeedback)
        model.openMaterial(link)
        advanceUntilIdle()
        assertEquals(StudentMaterialsUiState(isLoading = false, error = notEnrolled.message), model.state.value)
        model.saveFeedback(90)
        advanceUntilIdle()
        assertEquals(listOf(87), savedValues)
    }

    @Test
    fun enrollmentLossDuringFeedbackReadDiscardsAPendingFile() = runTest {
        val model = viewModel(
            loadFeedback = { delay(50); throw notEnrolled },
            open = { withContext(NonCancellable) { delay(100) } },
        )
        runCurrent()
        model.openMaterial(material)
        advanceUntilIdle()
        assertEquals(StudentMaterialsUiState(isLoading = false, error = notEnrolled.message), model.state.value)
    }

    @Test
    fun enrollmentLossDuringFeedbackSaveDiscardsAPendingLink() = runTest {
        val link = material.copy(kind = MaterialKind.LINK, mime = null, sizeBytes = null)
        val model = viewModel(
            loadMaterials = { listOf(link) },
            loadFeedback = { Feedback(0, "stored") },
            persistFeedback = { throw notEnrolled },
            open = { withContext(NonCancellable) { delay(100) } },
        )
        runCurrent()
        model.openMaterial(link)
        runCurrent()
        assertEquals(link.id, model.state.value.openingMaterialId)
        model.saveFeedback(84)
        advanceUntilIdle()
        assertEquals(StudentMaterialsUiState(isLoading = false, error = notEnrolled.message), model.state.value)
    }

    @Test
    fun aSingleDeniedOrRemovedFileDoesNotRevokeTheTopicOrSession() = runTest {
        for (denial in listOf(
            AppFailure.Api("MATERIAL_VARK_FORBIDDEN", "Denied", 403),
            AppFailure.Api("MATERIAL_NOT_FOUND", "Removed", 404),
        )) {
            val model = viewModel(loadFeedback = { Feedback(70, "stored") }, open = { throw denial })
            runCurrent()
            val before = model.state.value
            model.openMaterial(material)
            advanceUntilIdle()
            assertEquals(before.copy(openFailure = MaterialOpenFailure.FORBIDDEN), model.state.value)
        }
    }

    @Test
    fun reloadDiscardsThePreviousOpeningEvenWhenTheSameMaterialRemains() = runTest {
        val model = viewModel(open = { withContext(NonCancellable) { delay(100) } })
        advanceUntilIdle()
        model.openMaterial(material)
        runCurrent()
        model.load()
        advanceUntilIdle()
        assertNull(model.state.value.openEvent)
        assertEquals(listOf(material), model.state.value.materials)
    }

    private fun viewModel(
        vark: VarkType = VarkType.VISUAL,
        loadTopic: suspend () -> Topic = { topic },
        loadMaterials: suspend () -> List<Material> = { listOf(material) },
        loadFeedback: suspend () -> Feedback = { Feedback(null, null) },
        persistFeedback: suspend (Int) -> Feedback = { Feedback(it, "saved") },
        open: suspend () -> Unit = {},
    ): StudentMaterialsViewModel {
        val topics = object : TopicRepository by unused<TopicRepository>() {
            override suspend fun getTopic(topicId: String) = loadTopic()
            override suspend fun listMaterials(topicId: String) = loadMaterials()
            override suspend fun getMaterialLinkTarget(materialId: String): String {
                open()
                return "https://example.org/material"
            }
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

            override suspend fun saveFeedback(topicId: String, value: Int): Feedback {
                savedValues.add(value)
                return persistFeedback(value)
            }
        }
        val source = object : MaterialContentSource {
            override suspend fun stream(materialId: String, target: OutputStream) {
                open()
                target.write(1)
            }
        }
        val store = object : MaterialFileStore {
            override suspend fun saveTempFile(
                materialId: String,
                fileName: String,
                mime: String,
                writeContent: suspend (OutputStream) -> Unit,
            ): String {
                writeContent(ByteArrayOutputStream())
                storedFiles += fileName to mime
                return "content://test/$materialId"
            }
        }
        return StudentMaterialsViewModel(
            SavedStateHandle(mapOf("topicId" to topic.id)),
            GetTopicUseCase(topics),
            GetMaterialsUseCase(topics),
            GetMeUseCase(auth, SessionDataCache()),
            GetFeedbackUseCase(feedback),
            SaveFeedbackUseCase(feedback),
            DownloadMaterialContentUseCase(source),
            GetMaterialLinkTargetUseCase(topics),
            store,
        )
    }

    private inline fun <reified T : Any> unused(): T = requireNotNull(T::class.java.cast(
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("Unexpected call to ${method.name}")
        },
    ))
}
