package com.mamay.eduvark_newrepo.domain.repository

import com.mamay.eduvark_newrepo.domain.model.ArchivedCaseSummary
import com.mamay.eduvark_newrepo.domain.model.ArchivedSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.AssessmentResult
import com.mamay.eduvark_newrepo.domain.model.CaseSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.SubmissionDetail

interface AssessmentRepository {
    suspend fun listCaseSubmissions(caseId: String): List<CaseSubmissionSummary>
    suspend fun listArchivedCases(): List<ArchivedCaseSummary>
    suspend fun listArchivedSubmissions(): List<ArchivedSubmissionSummary>
    suspend fun getSubmission(submissionId: String): SubmissionDetail
    suspend fun createAssessment(
        submissionId: String,
        score: Int,
        comment: String?,
    ): AssessmentResult
}
