package com.mamay.eduvark_newrepo.data.repository

import com.mamay.eduvark_newrepo.core.network.EduVarkApi
import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.data.remote.dto.CreateAssessmentRequest
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.ArchivedCaseSummary
import com.mamay.eduvark_newrepo.domain.model.ArchivedSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.AssessmentResult
import com.mamay.eduvark_newrepo.domain.model.CaseSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.SubmissionDetail
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.repository.AssessmentRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AssessmentRepositoryImpl @Inject constructor(
    private val api: EduVarkApi,
    private val executor: ApiExecutor,
) : AssessmentRepository {

    override suspend fun listCaseSubmissions(caseId: String): List<CaseSubmissionSummary> {
        val response = executor.execute { api.listCaseSubmissions(caseId) }
        return response.data.orEmpty().map { row ->
            CaseSubmissionSummary(
                studentId = row.studentId,
                fullName = row.fullName,
                loginId = row.loginId,
                submissionId = row.submissionId,
                submittedAt = row.submittedAt,
                status = SubmissionStatus.fromWire(row.status)
                    ?: SubmissionStatus.BELUM_MENGUMPULKAN,
                score = row.score,
            )
        }
    }

    override suspend fun listArchivedCases(): List<ArchivedCaseSummary> {
        val response = executor.execute { api.listArchivedCases() }
        return response.data.orEmpty().map { row ->
            ArchivedCaseSummary(
                topicId = row.topicId,
                title = row.title,
                archivedAt = row.archivedAt,
                caseId = row.caseId,
                submissionCount = row.submissionCount,
            )
        }
    }

    override suspend fun listArchivedSubmissions(): List<ArchivedSubmissionSummary> {
        val response = executor.execute { api.listArchivedSubmissions() }
        return response.data.orEmpty().map { row ->
            ArchivedSubmissionSummary(
                submissionId = row.submissionId,
                caseStudyId = row.caseStudyId,
                topicId = row.topicId,
                topicTitle = row.topicTitle,
                submittedAt = row.submittedAt,
                status = SubmissionStatus.fromWire(row.status)
                    ?: SubmissionStatus.MENUNGGU_PENILAIAN,
                score = row.score,
                comment = row.comment,
                assessedAt = row.assessedAt,
            )
        }
    }

    override suspend fun getSubmission(submissionId: String): SubmissionDetail {
        val response = executor.execute { api.getSubmission(submissionId) }
        val data = response.data ?: throw AppFailure.Unknown
        return SubmissionDetail(
            id = data.id,
            caseStudyId = data.caseStudyId,
            topicId = data.topicId,
            studentId = data.studentId,
            studentName = data.studentName,
            answerText = data.answerText,
            submittedAt = data.submittedAt,
            status = SubmissionStatus.fromWire(data.status)
                ?: SubmissionStatus.MENUNGGU_PENILAIAN,
            score = data.score,
            comment = data.comment,
            assessedAt = data.assessedAt,
        )
    }

    override suspend fun createAssessment(
        submissionId: String,
        score: Int,
        comment: String?,
    ): AssessmentResult {
        val response = executor.execute {
            api.createAssessment(
                submissionId,
                CreateAssessmentRequest(score = score, comment = comment),
            )
        }
        val data = response.data ?: throw AppFailure.Unknown
        return AssessmentResult(
            id = data.id,
            submissionId = data.submissionId,
            score = data.score,
            comment = data.comment,
            assessedAt = data.assessedAt,
        )
    }
}
