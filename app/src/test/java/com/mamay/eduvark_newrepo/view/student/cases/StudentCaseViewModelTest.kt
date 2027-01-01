package com.mamay.eduvark_newrepo.view.student.cases

import androidx.lifecycle.SavedStateHandle
import com.mamay.eduvark_newrepo.core.session.CacheLookup
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenEvent
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenFailure
import com.mamay.eduvark_newrepo.domain.model.SubmissionResult
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.DownloadMaterialContentUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialLinkTargetUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetStudentCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.SubmitCaseUseCase
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudentCaseViewModelTest {
    private val pendingCase = CaseStudy(
        "case", "topic", null, "Instructions", "", "",
        SubmissionStatus.BELUM_MENGUMPULKAN, null, null, null,
    )

    @Test
    fun missingCaseStillShowsAvailableMaterials() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = viewModel(
                loadCase = { throw AppFailure.Api("CASE_NOT_FOUND", "No case", 404) },
                loadMaterials = { listOf(material) },
            )
            runCurrent()

            assertFalse(viewModel.state.value.isLoading)
            assertNull(viewModel.state.value.caseStudy)
            assertNull(viewModel.state.value.error)
            assertEquals("Topic", viewModel.state.value.topicTitle)
            assertEquals(listOf(material), viewModel.state.value.materials)
            assertFalse(viewModel.state.value.materialsFailed)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun caseTransportFailureDoesNotBecomeCaseEmptyOrHideAuthorizedMaterials() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = viewModel(
                loadCase = { throw AppFailure.Network },
                loadMaterials = { listOf(material) },
            )
            runCurrent()

            assertEquals(AppFailure.Network.message, viewModel.state.value.error)
            assertEquals(listOf(material), viewModel.state.value.materials)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun inactiveEnrollmentIsNotShownAsAnEmptyCaseOrEmptyMaterials() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val forbidden = AppFailure.Api("TOPIC_NOT_FOUND", "Topic unavailable", 404)
            val viewModel = viewModel(
                loadCase = { throw forbidden },
                loadMaterials = { throw forbidden },
            )
            runCurrent()

            assertEquals(forbidden.message, viewModel.state.value.error)
            assertTrue(viewModel.state.value.materialsFailed)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun materialsCanBeRetriedWhenCaseIsMissing() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var failMaterials = true
            val viewModel = viewModel(
                loadCase = { throw AppFailure.Api("CASE_NOT_FOUND", "No case", 404) },
                loadMaterials = {
                    if (failMaterials) throw AppFailure.Network
                    listOf(material)
                },
            )
            runCurrent()
            assertTrue(viewModel.state.value.materialsFailed)

            failMaterials = false
            viewModel.reloadMaterials()
            runCurrent()

            assertFalse(viewModel.state.value.materialsFailed)
            assertEquals(listOf(material), viewModel.state.value.materials)
            assertNull(viewModel.state.value.caseStudy)
            assertNull(viewModel.state.value.error)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun missingSupportingMaterialsDoNotHideCase() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val case = CaseStudy(
                "case", "topic", null, "Instructions", "", "",
                SubmissionStatus.BELUM_MENGUMPULKAN, null, null, null,
            )
            val viewModel = viewModel(
                loadCase = { case },
                loadMaterials = { throw AppFailure.Api("MATERIAL_NOT_AVAILABLE", "No materials", 404) },
            )
            runCurrent()

            assertEquals(case, viewModel.state.value.caseStudy)
            assertEquals(emptyList<Material>(), viewModel.state.value.materials)
            assertFalse(viewModel.state.value.materialsFailed)
            assertNull(viewModel.state.value.error)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun slowSupportingMaterialsDoNotDelayOrUndoAFinalSubmission() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = viewModel(
                loadCase = { pendingCase },
                loadMaterials = { delay(1_000); listOf(material) },
            )
            runCurrent()
            val initial = viewModel.state.value
            if (!initial.isLoading) viewModel.submit("Jawaban final")
            runCurrent()
            val submitted = viewModel.state.value

            advanceUntilIdle()
            assertEquals(pendingCase, initial.caseStudy)
            assertFalse(initial.isLoading)
            assertTrue(initial.isLoadingMaterials)
            assertEquals(SubmissionStatus.MENUNGGU_PENILAIAN, submitted.caseStudy?.status)
            assertFalse(viewModel.state.value.isLoadingMaterials)
            assertEquals(listOf(material), viewModel.state.value.materials)
            assertEquals(SubmissionStatus.MENUNGGU_PENILAIAN, viewModel.state.value.caseStudy?.status)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun latestTopicDenialTakesPriorityOverAPreviouslyLoadedCase() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = viewModel(
                loadCase = { pendingCase },
                loadTopic = { throw AppFailure.Api("TOPIC_NOT_FOUND", "Topic unavailable", 404) },
                loadMaterials = { emptyList() },
            )
            runCurrent()
            assertNull(viewModel.state.value.caseStudy)
            assertEquals("Topic unavailable", viewModel.state.value.error)
            assertTrue(viewModel.state.value.materials.isEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun archivedTopicDuringMaterialLoadDoesNotLeaveTheOldCaseOpen() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = viewModel(
                loadCase = { pendingCase },
                loadMaterials = {
                    delay(500)
                    throw AppFailure.Api("TOPIC_NOT_FOUND", "Topic unavailable", 404)
                },
            )
            advanceUntilIdle()
            assertNull(viewModel.state.value.caseStudy)
            assertEquals("Topic unavailable", viewModel.state.value.error)
            assertTrue(viewModel.state.value.materialsFailed)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun lateSessionExpiryHidesTheCaseAndMaterials() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = viewModel(
                loadCase = { pendingCase },
                loadMaterials = {
                    delay(1_000)
                    throw AppFailure.Api("UNAUTHORIZED", "Session expired", 401)
                },
            )
            advanceUntilIdle()
            assertTrue(viewModel.state.value.sessionExpired)
            assertNull(viewModel.state.value.caseStudy)
            assertTrue(viewModel.state.value.materials.isEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun revokedTopicCannotRestoreAPreviouslyGradedCaseOnOfflineRetry() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val cache = SessionDataCache()
            cache.putStudentCase("topic", pendingCase.copy(status = SubmissionStatus.SUDAH_DINILAI, score = 85))
            cache.putStudentCase("other", pendingCase.copy(topicId = "other"))
            var online = true
            val model = viewModel(
                cache = cache,
                loadCase = { throw AppFailure.Network },
                loadTopic = {
                    if (online) throw AppFailure.Api("TOPIC_NOT_FOUND", "Removed", 404)
                    throw AppFailure.Network
                },
                loadMaterials = { throw AppFailure.Network },
            )
            runCurrent()
            assertEquals("Removed", model.state.value.error)
            online = false
            model.load()
            advanceUntilIdle()
            assertNull(model.state.value.caseStudy)
            assertEquals(CacheLookup.Missing, cache.lookupStudentCase("topic"))
            assertTrue(cache.lookupStudentCase("other") is CacheLookup.Present)
            assertEquals(AppFailure.Network.message, model.state.value.error)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aDeniedCaseRefreshDropsTheCachedCopy() = runTest {
        val cache = SessionDataCache()
        val cases = object : CaseRepository by unused<CaseRepository>() {
            override suspend fun getStudentCase(topicId: String): CaseStudy =
                throw AppFailure.Api("CASE_NOT_FOUND", "Case unavailable", 404)
        }
        val getCase = GetStudentCaseUseCase(cases, cache)
        cache.putStudentCase("topic", pendingCase)
        val failure = runCatching { getCase("topic", forceRefresh = true) }.exceptionOrNull()
        assertEquals("CASE_NOT_FOUND", (failure as AppFailure.Api).code)
        assertEquals(CacheLookup.Missing, cache.lookupStudentCase("topic"))
    }

    @Test
    fun expiredMaterialAccessCancelsThePendingSubmissionAndInvalidatesTheCase() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val cache = SessionDataCache()
            val model = viewModel(
                cache = cache,
                loadCase = { pendingCase },
                loadMaterials = { delay(100); throw AppFailure.Api("UNAUTHORIZED", "Expired", 401) },
                send = { withContext(NonCancellable) { delay(300) }; throw AppFailure.Network },
            )
            runCurrent()
            model.submit("Jawaban final")
            runCurrent()
            assertTrue(model.state.value.isSubmitting)
            advanceUntilIdle()
            assertTrue(model.state.value.sessionExpired)
            assertNull(model.state.value.caseStudy)
            assertNull(model.state.value.submitError)
            assertEquals(CacheLookup.Missing, cache.lookupStudentCase("topic"))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun deniedSubmissionDoesNotAllowLateMaterialsOrResubmission() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var attempts = 0
            val cache = SessionDataCache()
            val model = viewModel(
                cache = cache,
                loadCase = { pendingCase },
                loadMaterials = { withContext(NonCancellable) { delay(100) }; listOf(material) },
                send = {
                    attempts++
                    throw AppFailure.Api("UNAUTHORIZED", "Expired", 401)
                },
            )
            runCurrent()
            model.submit("Jawaban")
            advanceUntilIdle()
            model.submit("Jawaban")
            advanceUntilIdle()
            assertEquals(1, attempts)
            assertTrue(model.state.value.sessionExpired)
            assertTrue(model.state.value.materials.isEmpty())
            assertNull(model.state.value.caseStudy)
            assertEquals(CacheLookup.Missing, cache.lookupStudentCase("topic"))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun unavailableCaseOnSubmitClearsTheCaseWithoutHidingIndependentMaterials() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val cache = SessionDataCache()
            val model = viewModel(
                cache = cache,
                loadCase = { pendingCase },
                loadMaterials = { listOf(material) },
                send = { throw AppFailure.Api("CASE_NOT_FOUND", "Case unavailable", 404) },
            )
            runCurrent()
            model.submit("Jawaban")
            advanceUntilIdle()
            assertNull(model.state.value.caseStudy)
            assertFalse(model.state.value.isSubmitting)
            assertEquals(listOf(material), model.state.value.materials)
            assertEquals(CacheLookup.Missing, cache.lookupStudentCase("topic"))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun lateLinkDoesNotOpenOnceTheCaseSessionExpires() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var reads = 0
            val model = viewModel(
                loadCase = { pendingCase },
                loadMaterials = {
                    if (reads++ == 0) listOf(material)
                    else throw AppFailure.Api("UNAUTHORIZED", "Expired", 401)
                },
                openLink = { withContext(NonCancellable) { delay(300) }; "https://example.org/material" },
            )
            runCurrent()
            model.openMaterial(material)
            runCurrent()
            assertEquals(material.id, model.state.value.openingMaterialId)
            model.reloadMaterials()
            advanceUntilIdle()
            assertTrue(model.state.value.sessionExpired)
            assertNull(model.state.value.openEvent)
            assertNull(model.state.value.caseStudy)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun supportingLinkDenialRevokesOnlyTheAffectedTopicAndOnly401EndsTheSession() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for (failure in listOf(
                AppFailure.Api("UNAUTHORIZED", "Expired", 401),
                AppFailure.Api("NOT_ENROLLED", "Enrollment ended", 403),
                AppFailure.Api("TOPIC_NOT_FOUND", "Topic removed", 404),
            )) {
                val cache = SessionDataCache()
                val model = viewModel(
                    cache = cache,
                    loadCase = { pendingCase },
                    loadMaterials = { listOf(material) },
                    openLink = { throw failure },
                )
                runCurrent()
                model.openMaterial(material)
                advanceUntilIdle()
                val state = model.state.value
                assertEquals(failure.message, state.error)
                assertEquals(failure.statusCode == 401, state.sessionExpired)
                assertTrue(state.materials.isEmpty())
                assertNull(state.caseStudy)
                assertNull(state.openEvent)
                assertEquals(CacheLookup.Missing, cache.lookupStudentCase("topic"))
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun supportingLinksRecheckAccessAndAnIndividualDenialKeepsTheCaseAvailable() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var checks = 0
            val url = "https://example.org/material"
            val model = viewModel(
                loadCase = { pendingCase },
                loadMaterials = { listOf(material) },
                openLink = {
                    when (++checks) {
                        1 -> url
                        2 -> throw AppFailure.Api("MATERIAL_VARK_FORBIDDEN", "Denied", 403)
                        3 -> throw AppFailure.Api("MATERIAL_NOT_FOUND", "Removed", 404)
                        else -> "http://example.org/material"
                    }
                },
            )
            runCurrent()
            val before = model.state.value
            model.openMaterial(material)
            advanceUntilIdle()
            assertEquals(MaterialOpenEvent.OpenExternal(url), model.state.value.openEvent)
            model.onOpenEventConsumed()
            repeat(3) {
                model.openMaterial(material)
                advanceUntilIdle()
                assertEquals(before.copy(openFailure = MaterialOpenFailure.FORBIDDEN), model.state.value)
            }
            assertEquals(4, checks)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun viewModel(
        loadCase: () -> CaseStudy,
        loadMaterials: suspend () -> List<Material>,
        loadTopic: (String) -> Topic = { Topic(it, "Topic", null, 1, TopicStatus.PUBLISHED, true) },
        cache: SessionDataCache = SessionDataCache(),
        send: suspend () -> SubmissionResult = {
            SubmissionResult("submission", "2027-01-01T00:00:00Z", SubmissionStatus.MENUNGGU_PENILAIAN)
        },
        openLink: suspend () -> String = { "https://example.org/material" },
    ): StudentCaseViewModel {
        val cases = object : CaseRepository by unused<CaseRepository>() {
            override suspend fun getStudentCase(topicId: String) = loadCase()
            override suspend fun submitCase(topicId: String, answerText: String) = send()
        }
        val topics = object : TopicRepository by unused<TopicRepository>() {
            override suspend fun getTopic(topicId: String) = loadTopic(topicId)

            override suspend fun listMaterials(topicId: String) = loadMaterials()
            override suspend fun getMaterialLinkTarget(materialId: String) = openLink()
        }
        return StudentCaseViewModel(
            SavedStateHandle(mapOf("topicId" to "topic")),
            GetStudentCaseUseCase(cases, cache),
            GetTopicUseCase(topics),
            GetMaterialsUseCase(topics),
            SubmitCaseUseCase(cases, cache),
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

    private val material = Material(
        id = "material",
        topicId = "topic",
        vark = VarkType.KINESTHETIC,
        title = "Instructions",
        kind = MaterialKind.LINK,
        mime = null,
        sizeBytes = null,
        url = null,
        signedUrl = null,
        expiresAt = null,
        uploadedAt = null,
    )
}
