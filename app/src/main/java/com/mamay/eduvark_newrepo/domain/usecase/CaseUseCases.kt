package com.mamay.eduvark_newrepo.domain.usecase

import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.SubmissionResult
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import javax.inject.Inject

class GetStudentCaseUseCase @Inject constructor(
    private val repository: CaseRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        topicId: String,
        forceRefresh: Boolean = false,
    ): CaseStudy = cache.getOrLoad(
        key = "student-case:$topicId",
        forceRefresh = forceRefresh,
        lookup = { cache.lookupStudentCase(topicId) },
        store = { cache.putStudentCase(topicId, it) },
        loader = { repository.getStudentCase(topicId) },
    )
}

class SubmitCaseUseCase @Inject constructor(
    private val repository: CaseRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(topicId: String, answerText: String): SubmissionResult =
        repository.submitCase(topicId, answerText).also { cache.invalidateAll() }
}

class GetLecturerCaseUseCase @Inject constructor(
    private val repository: CaseRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        topicId: String,
        forceRefresh: Boolean = false,
    ): CaseStudy? = cache.getOrLoad(
        key = "lecturer-case:$topicId",
        forceRefresh = forceRefresh,
        lookup = { cache.lookupLecturerCase(topicId) },
        store = { cache.putLecturerCase(topicId, it) },
        loader = { repository.getLecturerCase(topicId) },
    )
}

class UpsertCaseUseCase @Inject constructor(
    private val repository: CaseRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        topicId: String,
        theory: String?,
        instructions: String,
        deadlineAt: String,
    ): CaseStudy = repository.upsertCase(topicId, theory, instructions, deadlineAt)
        .also { cache.invalidateAll() }
}
