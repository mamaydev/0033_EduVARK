package com.mamay.eduvark_newrepo.view.lecturer.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** A topic plus the optional case study that grading needs. */
data class HubTopic(
    val topic: Topic,
    val caseId: String? = null,
    val submissionCount: Int? = null,
    val caseLoading: Boolean = false,
    val caseError: String? = null,
)

/** Where a Penilaian card may navigate after its case lookup is settled. */
sealed interface GradingNavigation {
    data class OpenCase(val topicId: String) : GradingNavigation
    data class OpenSubmissions(val caseId: String) : GradingNavigation
    data object Unavailable : GradingNavigation
}

private sealed interface CaseOutcome {
    data class Present(val caseId: String, val submissionCount: Int) : CaseOutcome
    data object Absent : CaseOutcome
    data class Failed(val message: String) : CaseOutcome
}

data class LecturerHubUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val topics: List<HubTopic> = emptyList(),
    val error: String? = null,
    val refreshError: String? = null,
)

/**
 * Shared state for the "Penilaian" and "Analitik" tabs: both start by picking a
 * topic. Grading resolves the case study progressively so the topic list is
 * usable before every case lookup finishes; Analytics never loads case details.
 */
@HiltViewModel
class LecturerHubViewModel @Inject constructor(
    private val getTopicsUseCase: GetTopicsUseCase,
    private val getLecturerCaseUseCase: GetLecturerCaseUseCase,
) : ViewModel() {

    private companion object {
        /**
         * Small ceiling derived from the previous sequential behavior: enough
         * to overlap the usual one or two Fly requests, low enough to avoid a
         * burst when a class has many topics.
         */
        const val MAX_CONCURRENT_CASE_REQUESTS = 3
        const val GENERIC_CASE_ERROR = "Terjadi kesalahan. Coba lagi."
    }

    private val _state = MutableStateFlow(LecturerHubUiState())
    val state: StateFlow<LecturerHubUiState> = _state.asStateFlow()

    private val caseSemaphore = Semaphore(MAX_CONCURRENT_CASE_REQUESTS)
    private var caseJobs: Map<String, Deferred<CaseOutcome>> = emptyMap()
    private var topicsLoading = false
    private var generation = 0L
    private var started = false
    private var mode: LecturerHubMode? = null

    /**
     * Starts the first load only after the screen supplies its mode. Each
     * NavHost destination owns one ViewModel instance, so the mode is fixed
     * for the lifetime of this instance.
     */
    fun start(mode: LecturerHubMode) {
        if (started) return
        started = true
        this.mode = mode
        fetch(showFullLoading = true, forceRefresh = false)
    }

    fun load() = fetch(showFullLoading = true, forceRefresh = false)

    fun refresh() = fetch(showFullLoading = false, forceRefresh = true)

    fun retry() = fetch(showFullLoading = true, forceRefresh = true)

    /**
     * Settles the case lookup for one Penilaian card before navigation. A card
     * whose case is already known returns immediately; a loading card waits for
     * its single in-flight request; a failed card retries once. Callers must
     * let [CancellationException] propagate so leaving the screen never opens
     * an editor from a cancelled lookup.
     */
    suspend fun resolveGradingTarget(topicId: String): GradingNavigation {
        if (mode != LecturerHubMode.GRADING) return GradingNavigation.Unavailable
        val item = _state.value.topics.firstOrNull { it.topic.id == topicId }
            ?: return GradingNavigation.Unavailable
        item.caseId?.let { return GradingNavigation.OpenSubmissions(it) }
        if (!item.caseLoading && item.caseError == null) {
            return GradingNavigation.OpenCase(topicId)
        }
        return when (val outcome = ensureCaseJob(topicId).await()) {
            is CaseOutcome.Present -> GradingNavigation.OpenSubmissions(outcome.caseId)
            CaseOutcome.Absent -> GradingNavigation.OpenCase(topicId)
            is CaseOutcome.Failed -> GradingNavigation.Unavailable
        }
    }

    private fun fetch(showFullLoading: Boolean, forceRefresh: Boolean) {
        val activeMode = mode ?: return
        if (topicsLoading) return
        topicsLoading = true
        val requestGeneration = ++generation
        cancelCaseJobs()
        viewModelScope.launch {
            _state.update {
                if (showFullLoading) {
                    it.copy(isLoading = true, error = null)
                } else {
                    it.copy(isRefreshing = true, error = null, refreshError = null)
                }
            }
            try {
                val topics = getTopicsUseCase(forceRefresh = forceRefresh)
                if (requestGeneration != generation) return@launch
                val hubTopics = when (activeMode) {
                    LecturerHubMode.ANALYTICS -> topics.map { HubTopic(topic = it) }
                    LecturerHubMode.GRADING -> topics.map {
                        HubTopic(topic = it, caseLoading = true)
                    }
                }
                _state.update {
                    it.copy(isLoading = false, isRefreshing = false, topics = hubTopics)
                }
                topicsLoading = false
                if (activeMode == LecturerHubMode.GRADING && requestGeneration == generation) {
                    resolveCases(hubTopics, forceRefresh, requestGeneration)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: AppFailure) {
                _state.update {
                    if (it.topics.isEmpty()) {
                        it.copy(isLoading = false, isRefreshing = false, error = error.message)
                    } else {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            refreshError = error.message,
                        )
                    }
                }
            } catch (error: Exception) {
                _state.update {
                    if (it.topics.isEmpty()) {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = GENERIC_CASE_ERROR,
                        )
                    } else {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            refreshError = GENERIC_CASE_ERROR,
                        )
                    }
                }
            } finally {
                if (requestGeneration == generation) topicsLoading = false
            }
        }
    }

    private fun resolveCases(
        topics: List<HubTopic>,
        forceRefresh: Boolean,
        requestGeneration: Long,
    ) {
        val jobs = topics.associate { item ->
            item.topic.id to viewModelScope.async(start = CoroutineStart.LAZY) {
                loadCase(item.topic.id, forceRefresh, requestGeneration)
            }
        }
        caseJobs = jobs
        jobs.values.forEach { it.start() }
    }

    private fun ensureCaseJob(topicId: String): Deferred<CaseOutcome> {
        caseJobs[topicId]?.takeIf { it.isActive }?.let { return it }
        val requestGeneration = generation
        _state.update { state ->
            state.copy(
                topics = state.topics.map { item ->
                    if (item.topic.id == topicId) {
                        item.copy(caseLoading = true, caseError = null)
                    } else {
                        item
                    }
                },
            )
        }
        val job = viewModelScope.async(start = CoroutineStart.LAZY) {
            loadCase(topicId, forceRefresh = true, requestGeneration)
        }
        caseJobs = caseJobs + (topicId to job)
        job.start()
        return job
    }

    private suspend fun loadCase(
        topicId: String,
        forceRefresh: Boolean,
        requestGeneration: Long,
    ): CaseOutcome {
        val outcome = try {
            caseSemaphore.withPermit {
                val case = getLecturerCaseUseCase(topicId, forceRefresh = forceRefresh)
                if (case == null) {
                    CaseOutcome.Absent
                } else {
                    CaseOutcome.Present(case.id, case.submissionCount ?: 0)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: AppFailure) {
            CaseOutcome.Failed(error.message ?: GENERIC_CASE_ERROR)
        } catch (error: Exception) {
            CaseOutcome.Failed(GENERIC_CASE_ERROR)
        }
        if (requestGeneration == generation) {
            applyCaseOutcome(topicId, outcome)
        }
        return outcome
    }

    private fun applyCaseOutcome(topicId: String, outcome: CaseOutcome) {
        _state.update { state ->
            state.copy(
                topics = state.topics.map { item ->
                    if (item.topic.id != topicId) {
                        item
                    } else {
                        when (outcome) {
                            is CaseOutcome.Present -> item.copy(
                                caseId = outcome.caseId,
                                submissionCount = outcome.submissionCount,
                                caseLoading = false,
                                caseError = null,
                            )

                            CaseOutcome.Absent -> item.copy(
                                caseId = null,
                                submissionCount = null,
                                caseLoading = false,
                                caseError = null,
                            )

                            is CaseOutcome.Failed -> item.copy(
                                caseId = null,
                                submissionCount = null,
                                caseLoading = false,
                                caseError = outcome.message,
                            )
                        }
                    }
                },
            )
        }
    }

    private fun cancelCaseJobs() {
        caseJobs.values.forEach { it.cancel() }
        caseJobs = emptyMap()
    }
}
