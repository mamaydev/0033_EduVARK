package com.mamay.eduvark_newrepo.data.repository

import com.mamay.eduvark_newrepo.core.network.EduVarkApi
import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.data.remote.dto.CaseDto
import com.mamay.eduvark_newrepo.data.remote.dto.SubmitCaseRequest
import com.mamay.eduvark_newrepo.data.remote.dto.UpsertCaseRequest
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.SubmissionResult
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.model.parseCaseDeadline
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement

@Singleton
class CaseRepositoryImpl @Inject constructor(
    private val api: EduVarkApi,
    private val executor: ApiExecutor,
    private val json: Json,
) : CaseRepository {

    override suspend fun getStudentCase(topicId: String): CaseStudy {
        val response = executor.execute { api.getStudentCase(topicId) }
        val data = response.data ?: throw AppFailure.Unknown
        return data.toDomain()
    }

    override suspend fun submitCase(topicId: String, answerText: String): SubmissionResult {
        val response = executor.execute {
            api.submitCase(topicId, SubmitCaseRequest(answerText))
        }
        val data = response.data ?: throw AppFailure.Unknown
        val status = SubmissionStatus.fromWire(data.status) ?: throw AppFailure.Unknown
        return SubmissionResult(
            submissionId = data.submissionId,
            submittedAt = data.submittedAt,
            status = status,
        )
    }

    override suspend fun getLecturerCase(topicId: String): CaseStudy? = executor.execute {
        val response = api.getLecturerCase(topicId)
        if (response.error != null) throw AppFailure.Unknown
        json.decodeFromJsonElement<CaseDto?>(response.data)?.toLecturerCase(topicId)
    }

    override suspend fun upsertCase(
        topicId: String,
        theory: String?,
        instructions: String,
        deadlineAt: String,
    ): CaseStudy {
        val response = executor.execute {
            api.upsertCase(topicId, UpsertCaseRequest(theory, instructions, deadlineAt))
        }
        if (response.error != null) throw AppFailure.Unknown
        return response.data?.toLecturerCase(topicId) ?: throw AppFailure.Unknown
    }

    private fun CaseDto.toLecturerCase(expectedTopicId: String): CaseStudy {
        if (id.isBlank() || !topicId.equals(expectedTopicId, ignoreCase = true) ||
            instructions.isBlank() || parseCaseDeadline(deadlineAt) == null ||
            submissionCount == null || submissionCount < 0
        ) {
            throw AppFailure.Unknown
        }
        return toDomain()
    }

    private fun CaseDto.toDomain(): CaseStudy {
        val status = SubmissionStatus.fromWire(status) ?: SubmissionStatus.BELUM_MENGUMPULKAN
        return CaseStudy(
            id = id,
            topicId = topicId,
            theory = theory,
            instructions = instructions,
            deadlineAt = deadlineAt,
            deadlineWib = deadlineWib,
            status = status,
            submittedAt = submittedAt,
            score = score,
            comment = comment,
            answer = answer,
            gradedAt = gradedAt,
            gradedBy = gradedBy,
            submissionCount = submissionCount,
        )
    }
}
