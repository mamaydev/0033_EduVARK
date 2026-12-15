package com.mamay.eduvark_newrepo.view.lecturer.archive

import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.ArchivedCaseSummary
import com.mamay.eduvark_newrepo.domain.model.ArchivedSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.AssessmentResult
import com.mamay.eduvark_newrepo.domain.model.CaseSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.SubmissionDetail
import com.mamay.eduvark_newrepo.domain.repository.AssessmentRepository
import com.mamay.eduvark_newrepo.domain.usecase.ListLecturerArchiveUseCase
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
class LecturerArchiveViewModelTest {

    @Test
    fun loadShowsArchivedCasesWithCaseId() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var calls = 0
            val repository = FakeAssessmentRepository(
                archivedCases = {
                    calls += 1
                    listOf(
                        ArchivedCaseSummary(
                            topicId = "topic-1",
                            title = "Topik Terarsip",
                            archivedAt = "2026-12-15T04:00:00.000Z",
                            caseId = "case-1",
                            submissionCount = 1,
                        ),
                    )
                },
            )
            val viewModel = viewModel(repository)
            runCurrent()

            assertEquals(1, calls)
            assertFalse(viewModel.state.value.isLoading)
            assertNull(viewModel.state.value.error)
            assertEquals(listOf("case-1"), viewModel.state.value.items.map { it.caseId })
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun emptyArchiveShowsNoItemsAndNoError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val viewModel = viewModel(FakeAssessmentRepository())
            runCurrent()

            assertTrue(viewModel.state.value.items.isEmpty())
            assertNull(viewModel.state.value.error)
            assertFalse(viewModel.state.value.isLoading)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun loadFailureSurfacesMessage() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakeAssessmentRepository(
                archivedCases = { throw AppFailure.Network },
            )
            val viewModel = viewModel(repository)
            runCurrent()

            assertEquals(AppFailure.Network.message, viewModel.state.value.error)
            assertTrue(viewModel.state.value.items.isEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun refreshFailureKeepsLoadedItems() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var calls = 0
            val repository = FakeAssessmentRepository(
                archivedCases = {
                    calls += 1
                    if (calls == 1) {
                        listOf(caseSummary("case-1"))
                    } else {
                        throw AppFailure.Network
                    }
                },
            )
            val viewModel = viewModel(repository)
            runCurrent()
            viewModel.refresh()
            runCurrent()

            assertEquals(2, calls)
            assertEquals(1, viewModel.state.value.items.size)
            assertEquals(AppFailure.Network.message, viewModel.state.value.refreshError)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun viewModel(repository: AssessmentRepository): LecturerArchiveViewModel =
        LecturerArchiveViewModel(ListLecturerArchiveUseCase(repository))

    private fun caseSummary(caseId: String) = ArchivedCaseSummary(
        topicId = "topic-$caseId",
        title = "Topik $caseId",
        archivedAt = "2026-12-15T04:00:00.000Z",
        caseId = caseId,
        submissionCount = 0,
    )
}

private class FakeAssessmentRepository(
    private val archivedCases: suspend () -> List<ArchivedCaseSummary> = { emptyList() },
    private val archivedSubmissions: suspend () -> List<ArchivedSubmissionSummary> =
        { emptyList() },
) : AssessmentRepository {
    override suspend fun listCaseSubmissions(caseId: String): List<CaseSubmissionSummary> =
        emptyList()

    override suspend fun listArchivedCases(): List<ArchivedCaseSummary> = archivedCases()

    override suspend fun listArchivedSubmissions(): List<ArchivedSubmissionSummary> =
        archivedSubmissions()

    override suspend fun getSubmission(submissionId: String): SubmissionDetail =
        error("tidak dipakai")

    override suspend fun createAssessment(
        submissionId: String,
        score: Int,
        comment: String?,
    ): AssessmentResult = error("tidak dipakai")
}
