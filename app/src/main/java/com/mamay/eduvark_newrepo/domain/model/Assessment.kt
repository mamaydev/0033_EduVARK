package com.mamay.eduvark_newrepo.domain.model

data class CaseSubmissionSummary(
    val studentId: String,
    val fullName: String,
    val loginId: String,
    val submissionId: String?,
    val submittedAt: String?,
    val status: SubmissionStatus,
    val score: Int?,
)

data class SubmissionDetail(
    val id: String,
    val caseStudyId: String,
    val topicId: String,
    val studentId: String,
    val studentName: String,
    val answerText: String,
    val submittedAt: String,
    val status: SubmissionStatus,
    val score: Int?,
    val comment: String?,
    val assessedAt: String?,
)

data class AssessmentResult(
    val id: String,
    val submissionId: String,
    val score: Int,
    val comment: String?,
    val assessedAt: String,
)

/** Topik terarsip yang masih memiliki studi kasus pada kelas dosen. */
data class ArchivedCaseSummary(
    val topicId: String,
    val title: String,
    val archivedAt: String,
    val caseId: String,
    val submissionCount: Int,
)

/** Riwayat submission mahasiswa pada topik yang sudah diarsipkan. */
data class ArchivedSubmissionSummary(
    val submissionId: String,
    val caseStudyId: String,
    val topicId: String,
    val topicTitle: String,
    val submittedAt: String,
    val status: SubmissionStatus,
    val score: Int?,
    val comment: String?,
    val assessedAt: String?,
)
