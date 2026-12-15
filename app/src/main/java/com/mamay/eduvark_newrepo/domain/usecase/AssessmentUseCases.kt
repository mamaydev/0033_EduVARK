package com.mamay.eduvark_newrepo.domain.usecase

import com.mamay.eduvark_newrepo.domain.model.ArchivedCaseSummary
import com.mamay.eduvark_newrepo.domain.model.ArchivedSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.AssessmentResult
import com.mamay.eduvark_newrepo.domain.model.CaseSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.SubmissionDetail
import com.mamay.eduvark_newrepo.domain.repository.AssessmentRepository
import javax.inject.Inject

class ListCaseSubmissionsUseCase @Inject constructor(
    private val repository: AssessmentRepository,
) {
    suspend operator fun invoke(caseId: String): List<CaseSubmissionSummary> =
        repository.listCaseSubmissions(caseId)
}

/** Daftar topik terarsip untuk membuka riwayat penilaian dosen. */
class ListLecturerArchiveUseCase @Inject constructor(
    private val repository: AssessmentRepository,
) {
    suspend operator fun invoke(): List<ArchivedCaseSummary> =
        repository.listArchivedCases()
}

/** Daftar riwayat nilai mahasiswa pada topik terarsip. */
class ListStudentArchiveUseCase @Inject constructor(
    private val repository: AssessmentRepository,
) {
    suspend operator fun invoke(): List<ArchivedSubmissionSummary> =
        repository.listArchivedSubmissions()
}

class GetSubmissionUseCase @Inject constructor(
    private val repository: AssessmentRepository,
) {
    suspend operator fun invoke(submissionId: String): SubmissionDetail =
        repository.getSubmission(submissionId)
}

class CreateAssessmentUseCase @Inject constructor(
    private val repository: AssessmentRepository,
) {
    suspend operator fun invoke(
        submissionId: String,
        score: Int,
        comment: String?,
    ): AssessmentResult = repository.createAssessment(submissionId, score, comment)
}
