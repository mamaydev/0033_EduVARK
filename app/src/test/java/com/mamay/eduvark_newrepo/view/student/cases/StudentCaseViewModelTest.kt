package com.mamay.eduvark_newrepo.view.student.cases

import androidx.lifecycle.SavedStateHandle
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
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
class StudentCaseViewModelTest {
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

    private fun viewModel(
        loadCase: () -> CaseStudy,
        loadMaterials: () -> List<Material>,
    ): StudentCaseViewModel {
        val cases = object : CaseRepository by unused<CaseRepository>() {
            override suspend fun getStudentCase(topicId: String) = loadCase()
        }
        val cache = SessionDataCache()
        val topics = object : TopicRepository by unused<TopicRepository>() {
            override suspend fun getTopic(topicId: String) =
                Topic(topicId, "Topic", null, 1, TopicStatus.PUBLISHED, true)

            override suspend fun listMaterials(topicId: String) = loadMaterials()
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
