package com.mamay.eduvark_newrepo.view.lecturer.hub

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Compose observes the lookup on this card, independently of the list. */
class HubTopic(val topic: Topic, caseLoading: Boolean = false) {
    internal var outcome by mutableStateOf<CaseOutcome>(
        if (caseLoading) CaseOutcome.Loading else CaseOutcome.Absent,
    )
    val caseId: String? get() = (outcome as? CaseOutcome.Present)?.caseId
    val submissionCount: Int? get() = (outcome as? CaseOutcome.Present)?.submissionCount
    val caseLoading: Boolean get() = outcome == CaseOutcome.Loading
    val caseError: String? get() = (outcome as? CaseOutcome.Failed)?.message
}

/** Where a Penilaian card may navigate after its case lookup is settled. */
sealed interface GradingNavigation {
    data class OpenCase(val topicId: String) : GradingNavigation
    data class OpenSubmissions(val caseId: String) : GradingNavigation
    data object Unavailable : GradingNavigation
}

internal sealed interface CaseOutcome {
    data object Loading : CaseOutcome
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

    private data class Lookup(val card: HubTopic, val forceRefresh: Boolean)

    // Only the main dispatcher touches the queue. A cancelled network request
    // may finish late, so the permit limit also applies across refreshes.
    private val caseSemaphore = Semaphore(MAX_CONCURRENT_CASE_REQUESTS)
    private val pending = ArrayDeque<Lookup>()
    private val workers = mutableListOf<Job>()
    private val taps = mutableMapOf<String, CompletableDeferred<CaseOutcome>>()
    private var cardsById: Map<String, HubTopic> = emptyMap()
    private var topicsLoading = false
    private var mode: LecturerHubMode? = null

    /**
     * Starts the first load only after the screen supplies its mode. Each
     * NavHost destination owns one ViewModel instance, so the mode is fixed
     * for the lifetime of this instance.
     */
    fun start(mode: LecturerHubMode) {
        if (this.mode != null) return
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
        val card = cardsById[topicId] ?: return GradingNavigation.Unavailable
        val outcome = if (card.caseLoading || card.caseError != null) {
            if (topicsLoading) return GradingNavigation.Unavailable
            // Allocate a waiter only when a user taps a pending or failed card.
            val result = taps.getOrPut(topicId) { CompletableDeferred() }
            if (card.caseError != null) {
                card.outcome = CaseOutcome.Loading
                pending.addFirst(Lookup(card, forceRefresh = true))
                startWorkers()
            } else {
                // Move a queued tap into the next free slot. An active lookup
                // is no longer in the queue, so a tap cannot start it twice.
                val index = pending.indexOfFirst { it.card === card }
                if (index > 0) pending.addFirst(pending.removeAt(index))
            }
            result.await()
        } else {
            card.outcome
        }
        if (cardsById[topicId] !== card) return GradingNavigation.Unavailable
        return when (outcome) {
            is CaseOutcome.Present -> GradingNavigation.OpenSubmissions(outcome.caseId)
            CaseOutcome.Absent -> GradingNavigation.OpenCase(topicId)
            is CaseOutcome.Failed, CaseOutcome.Loading -> GradingNavigation.Unavailable
        }
    }

    private fun fetch(showFullLoading: Boolean, forceRefresh: Boolean) {
        val activeMode = mode ?: return
        if (topicsLoading) return
        topicsLoading = true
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
                ensureActive()
                val grading = activeMode == LecturerHubMode.GRADING
                val cards = topics.map { HubTopic(it, caseLoading = grading) }
                if (grading) {
                    cardsById = cards.associateBy { it.topic.id }
                    cards.forEach { pending.addLast(Lookup(it, forceRefresh)) }
                }
                _state.value = LecturerHubUiState(isLoading = false, topics = cards)
                if (grading) startWorkers()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = (error as? AppFailure)?.message ?: GENERIC_CASE_ERROR
                val current = _state.value
                if (current.topics.isEmpty()) {
                    _state.value = LecturerHubUiState(isLoading = false, error = message)
                } else {
                    // The refresh cancelled pending lookups. Keep resolved cards
                    // and make unfinished ones retryable instead of waiting forever.
                    current.topics.forEach { card ->
                        if (card.caseLoading) card.outcome = CaseOutcome.Failed(message)
                    }
                    _state.value = current.copy(
                        isLoading = false,
                        isRefreshing = false,
                        refreshError = message,
                    )
                }
            } finally {
                topicsLoading = false
            }
        }
    }

    private fun startWorkers() {
        workers.removeAll { it.isCompleted }
        while (workers.size < MAX_CONCURRENT_CASE_REQUESTS && pending.isNotEmpty()) {
            val worker = viewModelScope.launch(start = CoroutineStart.LAZY) {
                while (isActive) {
                    val (card, forceRefresh) = pending.removeFirstOrNull() ?: break
                    val id = card.topic.id
                    val result = loadCase(id, forceRefresh)
                    ensureActive()
                    card.outcome = result
                    taps.remove(id)?.complete(result)
                }
            }
            workers.add(worker)
            worker.start()
        }
    }

    private suspend fun loadCase(topicId: String, forceRefresh: Boolean): CaseOutcome {
        return try {
            caseSemaphore.withPermit {
                val case = getLecturerCaseUseCase(topicId, forceRefresh = forceRefresh)
                if (case == null) {
                    CaseOutcome.Absent
                } else {
                    CaseOutcome.Present(case.id, case.submissionCount ?: 0)
                }
            }
        } catch (error: CancellationException) {
            // A cancelled screen must stop its workers. If only the request
            // was cancelled, unblock the tap and continue with the next card.
            currentCoroutineContext().ensureActive()
            taps.remove(topicId)?.cancel(error)
            CaseOutcome.Failed(GENERIC_CASE_ERROR)
        } catch (error: AppFailure) {
            CaseOutcome.Failed(error.message ?: GENERIC_CASE_ERROR)
        } catch (error: Exception) {
            CaseOutcome.Failed(GENERIC_CASE_ERROR)
        }
    }

    private fun cancelCaseJobs() {
        workers.forEach { it.cancel() }
        workers.clear()
        pending.clear()
        taps.values.forEach { it.cancel() }
        taps.clear()
    }

    override fun onCleared() {
        cardsById = emptyMap()
        cancelCaseJobs()
    }
}
