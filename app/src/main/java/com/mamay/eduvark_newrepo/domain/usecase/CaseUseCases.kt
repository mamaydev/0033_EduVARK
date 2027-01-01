package com.mamay.eduvark_newrepo.domain.usecase

import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.SubmissionResult
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import javax.inject.Inject

class GetStudentCaseUseCase @Inject constructor(
    private val repository: CaseRepository,
    private val cache: SessionDataCache,
) {
    internal fun invalidate(topicId: String) = cache.invalidateStudentCase(topicId)

    suspend operator fun invoke(
        topicId: String,
        forceRefresh: Boolean = false,
    ): CaseStudy = cache.getOrLoad(
        key = cache.studentCaseKey(topicId),
        forceRefresh = forceRefresh,
        lookup = { cache.lookupStudentCase(topicId) },
        store = { cache.putStudentCase(topicId, it) },
        loader = {
            try {
                repository.getStudentCase(topicId)
            } catch (failure: AppFailure.Api) {
                if (failure.accessDeniedOrNotFound) invalidate(topicId)
                throw failure
            }
        },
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
    internal fun invalidate(topicId: String) = cache.invalidateLecturerCase(topicId)

    suspend operator fun invoke(
        topicId: String,
        forceRefresh: Boolean = false,
    ): CaseStudy? = cache.getOrLoad(
        key = cache.lecturerCaseKey(topicId),
        forceRefresh = forceRefresh,
        lookup = { cache.lookupLecturerCase(topicId) },
        store = { cache.putLecturerCase(topicId, it) },
        loader = {
            try {
                repository.getLecturerCase(topicId)
            } catch (failure: AppFailure.Api) {
                if (failure.accessDeniedOrNotFound) invalidate(topicId)
                throw failure
            }
        },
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
    ): CaseStudy = try {
        repository.upsertCase(topicId, theory, instructions, deadlineAt).also { cache.invalidateAll() }
    } catch (failure: AppFailure.Api) {
        // A first submission made the cached case stale even if the next GET fails.
        if (failure.code == "DEADLINE_LOCKED" || failure.accessDeniedOrNotFound) {
            cache.invalidateLecturerCase(topicId)
        }
        throw failure
    }
}
