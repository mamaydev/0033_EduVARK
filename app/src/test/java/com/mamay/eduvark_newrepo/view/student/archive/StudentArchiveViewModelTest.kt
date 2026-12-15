package com.mamay.eduvark_newrepo.view.student.archive

import androidx.lifecycle.SavedStateHandle
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.ArchivedCaseSummary
import com.mamay.eduvark_newrepo.domain.model.ArchivedSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.AssessmentResult
import com.mamay.eduvark_newrepo.domain.model.CaseSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.SubmissionDetail
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.repository.AssessmentRepository
import com.mamay.eduvark_newrepo.domain.usecase.GetSubmissionUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ListStudentArchiveUseCase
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
class StudentArchiveViewModelTest {

    @Test
    fun loadShowsOwnArchivedSubmissionsWithGrade() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakeStudentArchiveRepository(
                archivedSubmissions = {
                    listOf(
                        ArchivedSubmissionSummary(
                            submissionId = "submission-1",
                            caseStudyId = "case-1",
                            topicId = "topic-1",
                            topicTitle = "Topik Terarsip",
                            submittedAt = "2026-12-15T02:00:00.000Z",
                            status = SubmissionStatus.SUDAH_DINILAI,
                            score = 88,
                            comment = "Riwayat terbaca",
                            assessedAt = "2026-12-15T03:00:00.000Z",
                        ),
                    )
                },
            )
            val viewModel = viewModel(repository)
            runCurrent()

            assertFalse(viewModel.state.value.isLoading)
            assertNull(viewModel.state.value.error)
            assertEquals(1, viewModel.state.value.items.size)
            assertEquals(88, viewModel.state.value.items.first().score)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun loadFailureSurfacesMessageWithoutItems() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakeStudentArchiveRepository(
                archivedSubmissions = { throw AppFailure.Network },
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
    fun refreshFailureKeepsLoadedHistory() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var calls = 0
            val repository = FakeStudentArchiveRepository(
                archivedSubmissions = {
                    calls += 1
                    if (calls == 1) {
                        listOf(submission("submission-1"))
                    } else {
                        throw AppFailure.Network
                    }
                },
            )
            val viewModel = viewModel(repository)
            runCurrent()
            viewModel.refresh()
            runCurrent()

            assertEquals(1, viewModel.state.value.items.size)
            assertEquals(AppFailure.Network.message, viewModel.state.value.refreshError)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun viewModel(repository: AssessmentRepository): StudentArchiveViewModel =
        StudentArchiveViewModel(ListStudentArchiveUseCase(repository))

    private fun submission(id: String) = ArchivedSubmissionSummary(
        submissionId = id,
        caseStudyId = "case-$id",
        topicId = "topic-$id",
        topicTitle = "Topik $id",
        submittedAt = "2026-12-15T02:00:00.000Z",
        status = SubmissionStatus.MENUNGGU_PENILAIAN,
        score = null,
        comment = null,
        assessedAt = null,
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class StudentArchiveResultViewModelTest {

    @Test
    fun loadReadsSubmissionDetail() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakeStudentArchiveRepository(
                submission = { id ->
                    SubmissionDetail(
                        id = id,
                        caseStudyId = "case-1",
                        topicId = "topic-1",
                        studentId = "student-1",
                        studentName = "Mahasiswa Pemilik",
                        answerText = "Jawaban uji",
                        submittedAt = "2026-12-15T02:00:00.000Z",
                        status = SubmissionStatus.SUDAH_DINILAI,
                        score = 90,
                        comment = "Analisis tepat",
                        assessedAt = "2026-12-15T03:00:00.000Z",
                    )
                },
            )
            val viewModel = StudentArchiveResultViewModel(
                SavedStateHandle(mapOf("submissionId" to "submission-1")),
                GetSubmissionUseCase(repository),
            )
            runCurrent()

            assertFalse(viewModel.state.value.isLoading)
            assertEquals("submission-1", viewModel.state.value.detail?.id)
            assertEquals(90, viewModel.state.value.detail?.score)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun forbiddenSubmissionShowsFailureMessage() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakeStudentArchiveRepository(
                submission = {
                    throw AppFailure.Api("SUBMISSION_FORBIDDEN", "Bukan milikmu.", 403)
                },
            )
            val viewModel = StudentArchiveResultViewModel(
                SavedStateHandle(mapOf("submissionId" to "submission-1")),
                GetSubmissionUseCase(repository),
            )
            runCurrent()

            assertEquals("Bukan milikmu.", viewModel.state.value.error)
            assertNull(viewModel.state.value.detail)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun missingSubmissionIdDoesNotCallRepository() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var calls = 0
            val repository = FakeStudentArchiveRepository(
                submission = {
                    calls += 1
                    error("tidak boleh dipanggil")
                },
            )
            val viewModel = StudentArchiveResultViewModel(
                SavedStateHandle(),
                GetSubmissionUseCase(repository),
            )
            runCurrent()

            assertEquals(0, calls)
            assertFalse(viewModel.state.value.isLoading)
            assertEquals("Submission tidak valid.", viewModel.state.value.error)
        } finally {
            Dispatchers.resetMain()
        }
    }
}

private class FakeStudentArchiveRepository(
    private val archivedSubmissions: suspend () -> List<ArchivedSubmissionSummary> =
        { emptyList() },
    private val submission: suspend (String) -> SubmissionDetail = { error("tidak dipakai") },
) : AssessmentRepository {
    override suspend fun listCaseSubmissions(caseId: String): List<CaseSubmissionSummary> =
        emptyList()

    override suspend fun listArchivedCases(): List<ArchivedCaseSummary> = emptyList()

    override suspend fun listArchivedSubmissions(): List<ArchivedSubmissionSummary> =
        archivedSubmissions()

    override suspend fun getSubmission(submissionId: String): SubmissionDetail =
        submission(submissionId)

    override suspend fun createAssessment(
        submissionId: String,
        score: Int,
        comment: String?,
    ): AssessmentResult = error("tidak dipakai")
}
