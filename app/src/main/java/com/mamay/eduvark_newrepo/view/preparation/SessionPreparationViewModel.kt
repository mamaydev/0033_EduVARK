package com.mamay.eduvark_newrepo.view.preparation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.usecase.PrepareSessionUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal const val SESSION_PREPARATION_MIN_DISPLAY_MS = 1_000L

sealed interface SessionPreparationUiState {
    data object Idle : SessionPreparationUiState
    data class Preparing(val ownerKey: String) : SessionPreparationUiState
    data class Ready(val ownerKey: String) : SessionPreparationUiState
}

/**
 * Activity-scoped coordinator for the one preparation per session owner.
 *
 * A configuration change keeps this ViewModel, so a completed preparation is not
 * repeated. An owner change cancels the old job and clears the previous
 * session's cache before starting again. A session end returns to [Idle] and
 * clears the cache so the next account cannot see the previous account's data.
 */
@HiltViewModel
class SessionPreparationViewModel @Inject constructor(
    private val prepareSessionUseCase: PrepareSessionUseCase,
    private val cache: SessionDataCache,
) : ViewModel() {

    private val _state = MutableStateFlow<SessionPreparationUiState>(
        SessionPreparationUiState.Idle,
    )
    val state: StateFlow<SessionPreparationUiState> = _state.asStateFlow()

    private var job: Job? = null

    fun prepare(
        ownerKey: String,
        role: UserRole,
        activeVark: VarkType?,
    ) {
        when (val current = _state.value) {
            is SessionPreparationUiState.Ready -> if (current.ownerKey == ownerKey) return
            is SessionPreparationUiState.Preparing -> {
                if (current.ownerKey == ownerKey && job?.isActive == true) return
            }
            SessionPreparationUiState.Idle -> Unit
        }

        job?.cancel()
        job = viewModelScope.launch {
            _state.value = SessionPreparationUiState.Preparing(ownerKey)
            // A new owner means the previous snapshot is no longer valid. The
            // generation bump also makes paused list screens revalidate.
            cache.invalidateAll()
            val startedAtNanos = System.nanoTime()
            try {
                prepareSessionUseCase(role = role, activeVark = activeVark)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Preparation is best-effort. Home still opens and the failed
                // tab retries through its normal loading path.
            }

            val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000L
            val remainingMs = SESSION_PREPARATION_MIN_DISPLAY_MS - elapsedMs
            if (remainingMs > 0) delay(remainingMs)
            _state.value = SessionPreparationUiState.Ready(ownerKey)
        }
    }

    fun onSessionEnded() {
        job?.cancel()
        job = null
        cache.invalidateAll()
        _state.value = SessionPreparationUiState.Idle
    }

    override fun onCleared() {
        job?.cancel()
    }
}
