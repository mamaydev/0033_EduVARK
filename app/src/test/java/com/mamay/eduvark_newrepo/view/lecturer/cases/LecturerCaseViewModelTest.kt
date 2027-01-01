package com.mamay.eduvark_newrepo.view.lecturer.cases

import androidx.lifecycle.SavedStateHandle
import com.mamay.eduvark_newrepo.core.session.CacheLookup
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpsertCaseUseCase
import java.lang.reflect.Proxy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LecturerCaseViewModelTest {
    private val cache = SessionDataCache()
    private val savedDeadlines = mutableListOf<String>()
    private val existing = CaseStudy(
        "case", "topic", null, "Instructions", "2030-10-02T17:04:39.725Z", "3 Oktober 2030, 00.04",
        SubmissionStatus.BELUM_MENGUMPULKAN, null, null, null, submissionCount = 0,
    )

    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun failedReadBlocksSavingAndRetryChecksTheServerOnceEvenWithCachedAbsence() = runTest {
        var reads = 0
        val vm = viewModel {
            if (++reads == 1) throw AppFailure.Network
            existing
        }
        runCurrent()
        assertEquals(AppFailure.Network.message, vm.state.value.error)
        assertFalse(vm.state.value.isLoading)
        vm.save("", "New instructions", existing.deadlineAt)
        runCurrent()
        assertTrue(savedDeadlines.isEmpty())

        cache.putLecturerCase("topic", null)
        vm.load()
        vm.load()
        runCurrent()
        assertEquals(2, reads)
        assertEquals(existing, vm.state.value.caseStudy)
        assertNull(vm.state.value.error)
    }

    @Test
    fun onlyAConfirmedEmptyReadEnablesCreation() = runTest {
        val result = CompletableDeferred<CaseStudy?>()
        val vm = viewModel { result.await() }
        runCurrent()
        vm.save("", "First case", existing.deadlineAt)
        runCurrent()
        assertTrue(savedDeadlines.isEmpty())
        result.complete(null)
        runCurrent()
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.error)
        assertNull(vm.state.value.caseStudy)
        assertEquals(emptyList<Material>(), vm.state.value.materials)

        vm.save("", "First case", existing.deadlineAt)
        runCurrent()
        assertEquals(listOf(existing.deadlineAt), savedDeadlines)
    }

    @Test
    fun cancelledReadDoesNotOpenAnEmptyEditor() = runTest {
        val vm = viewModel { throw CancellationException() }
        runCurrent()
        vm.save("", "New instructions", existing.deadlineAt)
        runCurrent()
        assertTrue(savedDeadlines.isEmpty())
        assertNull(vm.state.value.error)
    }

    @Test
    fun failedSupportingMaterialsAreDistinctFromEmptyAndDoNotHideTheCase() = runTest {
        val vm = viewModel(loadMaterials = { throw AppFailure.Network }) { existing }
        runCurrent()
        assertEquals(existing, vm.state.value.caseStudy)
        assertNull(vm.state.value.error)
        assertNull(vm.state.value.materials)
    }

    @Test
    fun deniedTopicAccessCannotExposeAPrefetchedCaseOrEnableSaving() = runTest {
        val denied = AppFailure.Api("TOPIC_NOT_FOUND", "Topic unavailable", 404)
        cache.putLecturerCase("topic", existing)
        cache.putLecturerCase("other", null)
        val vm = viewModel(loadMaterials = { throw denied }) { error("Expected cached case") }
        runCurrent()
        assertEquals(denied.message, vm.state.value.error)
        assertNull(vm.state.value.caseStudy)
        assertEquals(CacheLookup.Missing, cache.lookupLecturerCase("topic"))
        assertEquals(CacheLookup.Present(null), cache.lookupLecturerCase("other"))
        vm.save("", "Change", existing.deadlineAt)
        runCurrent()
        assertTrue(savedDeadlines.isEmpty())
        val reopened = viewModel(loadMaterials = { throw AppFailure.Network }) { throw AppFailure.Network }
        runCurrent()
        assertEquals(AppFailure.Network.message, reopened.state.value.error)
        assertNull(reopened.state.value.caseStudy)
    }

    @Test
    fun revokedCaseReadClearsAPreviouslyConfirmedAbsence() = runTest {
        val denied = AppFailure.Api("CLASS_FORBIDDEN", "Class unavailable", 403)
        val vm = viewModel { throw denied }
        runCurrent()
        cache.putLecturerCase("topic", null)
        vm.load()
        runCurrent()
        assertEquals(denied.message, vm.state.value.error)
        assertEquals(CacheLookup.Missing, cache.lookupLecturerCase("topic"))
    }

    @Test
    fun accessWithdrawnDuringSaveRequiresANewRead() = runTest {
        val denied = AppFailure.Api("TOPIC_NOT_FOUND", "Topic unavailable", 404)
        val vm = viewModel(saveFailure = denied) { existing }
        runCurrent()
        vm.save("", "Change", existing.deadlineAt)
        runCurrent()
        assertEquals(denied.message, vm.state.value.error)
        assertNull(vm.state.value.caseStudy)
        assertEquals(CacheLookup.Missing, cache.lookupLecturerCase("topic"))
    }

    @Test
    fun sameWibMinutePreservesSecondsAndMillisecondsButAnEditedMinuteIsAccepted() = runTest {
        val vm = viewModel { existing }
        runCurrent()
        vm.save("", "Edited instructions", "2030-10-02T17:04:00Z")
        runCurrent()
        vm.save("", "Edited deadline", "2030-10-02T17:15:00Z")
        runCurrent()
        assertEquals(listOf(existing.deadlineAt, "2030-10-02T17:15:00Z"), savedDeadlines)
    }

    @Test
    fun lockedDeadlineUsesOriginalInstantEvenIfThePickerHasAStaleValue() = runTest {
        val vm = viewModel { existing.copy(submissionCount = 1) }
        runCurrent()
        vm.save("", "Edited instructions", "2030-10-02T18:00:00Z")
        runCurrent()
        assertEquals(listOf(existing.deadlineAt), savedDeadlines)
    }

    @Test
    fun aFirstSubmissionDuringEditingRefreshesTheLockWithoutResendingTheSave() = runTest {
        var reads = 0
        val locked = existing.copy(submissionCount = 1)
        val conflict = AppFailure.Api("DEADLINE_LOCKED", "Deadline locked", 409)
        val vm = viewModel(saveFailure = conflict) {
            if (++reads == 1) existing else locked
        }
        runCurrent()
        vm.save("", "New instructions", "2030-10-02T17:15:00Z")
        runCurrent()

        assertEquals(2, reads)
        assertEquals(listOf("2030-10-02T17:15:00Z"), savedDeadlines)
        assertEquals(locked, vm.state.value.caseStudy)
        assertEquals(conflict.message, vm.state.value.saveError)
        assertFalse(vm.state.value.isSaving)
    }

    @Test
    fun failedLockRefreshKeepsExistingCaseAndTheOriginalConflict() = runTest {
        var reads = 0
        val conflict = AppFailure.Api("DEADLINE_LOCKED", "Deadline locked", 409)
        val vm = viewModel(saveFailure = conflict) {
            if (++reads == 1) existing else throw AppFailure.Network
        }
        runCurrent()
        vm.save("", "New instructions", "2030-10-02T17:15:00Z")
        runCurrent()
        assertEquals(2, reads)
        assertEquals(1, savedDeadlines.size)
        assertEquals(existing, vm.state.value.caseStudy)
        assertEquals(conflict.message, vm.state.value.saveError)
        assertTrue(vm.state.value.deadlineLocked)
        assertFalse(vm.state.value.isSaving)
        // Losing the follow-up GET cannot undo an authoritative lock or leave
        // an unlocked cached copy available when the screen is reopened.
        vm.save("", "Only change the instructions", "2030-10-02T17:15:00Z")
        runCurrent()
        assertEquals(existing.deadlineAt, savedDeadlines.last())
        assertEquals(CacheLookup.Missing, cache.lookupLecturerCase("topic"))
    }

    @Test
    fun conflictOnFirstCreationCannotTurnIntoAnUpdateOfAnotherCase() = runTest {
        var reads = 0
        val conflict = AppFailure.Api("DEADLINE_LOCKED", "Deadline locked", 409)
        val vm = viewModel(saveFailure = conflict) {
            if (++reads == 1) null else existing.copy(submissionCount = 1)
        }
        runCurrent()
        vm.save("", "First case", "2030-10-02T17:15:00Z")
        runCurrent()
        assertEquals(conflict.message, vm.state.value.error)
        vm.save("", "Retry", existing.deadlineAt)
        runCurrent()
        assertEquals(1, savedDeadlines.size)
        vm.load()
        runCurrent()
        assertEquals(existing.copy(submissionCount = 1), vm.state.value.caseStudy)
    }

    private fun viewModel(
        loadMaterials: () -> List<Material> = { emptyList() },
        saveFailure: AppFailure? = null,
        loadCase: suspend () -> CaseStudy?,
    ): LecturerCaseViewModel {
        val cases = object : CaseRepository by unused<CaseRepository>() {
            override suspend fun getLecturerCase(topicId: String) = loadCase()

            override suspend fun upsertCase(
                topicId: String,
                theory: String?,
                instructions: String,
                deadlineAt: String,
            ): CaseStudy {
                savedDeadlines += deadlineAt
                saveFailure?.let { throw it }
                return existing.copy(theory = theory, instructions = instructions, deadlineAt = deadlineAt)
            }
        }
        val topics = object : TopicRepository by unused<TopicRepository>() {
            override suspend fun getLecturerTopic(topicId: String) =
                Topic(topicId, "Topic", null, 1, TopicStatus.PUBLISHED, true)

            override suspend fun listLecturerMaterials(topicId: String) = loadMaterials()
        }
        return LecturerCaseViewModel(
            SavedStateHandle(mapOf("topicId" to "topic")),
            GetLecturerCaseUseCase(cases, cache),
            GetLecturerTopicUseCase(topics),
            GetLecturerMaterialsUseCase(topics),
            UpsertCaseUseCase(cases, cache),
        )
    }

    private inline fun <reified T : Any> unused(): T = requireNotNull(T::class.java.cast(
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("Unexpected call to ${method.name}")
        },
    ))
}
