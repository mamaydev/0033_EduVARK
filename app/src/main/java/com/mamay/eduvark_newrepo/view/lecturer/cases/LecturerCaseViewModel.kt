package com.mamay.eduvark_newrepo.view.lecturer.cases

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.parseCaseDeadline
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpsertCaseUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LecturerCaseUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val caseStudy: CaseStudy? = null,
    val topicId: String = "",
    val topicTitle: String? = null,
    val materials: List<Material>? = null,
    val error: String? = null,
    val saveError: String? = null,
    val lockConfirmedByServer: Boolean = false,
) {
    val deadlineLocked: Boolean get() = lockConfirmedByServer || (caseStudy?.submissionCount ?: 0) > 0
}

@HiltViewModel
class LecturerCaseViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getLecturerCaseUseCase: GetLecturerCaseUseCase,
    private val getTopicUseCase: GetLecturerTopicUseCase,
    private val getMaterialsUseCase: GetLecturerMaterialsUseCase,
    private val upsertCaseUseCase: UpsertCaseUseCase,
) : ViewModel() {

    private val topicId: String = savedStateHandle.get<String>("topicId").orEmpty()

    private val _state = MutableStateFlow(LecturerCaseUiState())
    val state: StateFlow<LecturerCaseUiState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        if (topicId.isBlank()) {
            _state.value = LecturerCaseUiState(isLoading = false, error = "Topik tidak valid.")
            return
        }
        if (loadJob?.isActive == true || _state.value.isSaving) return
        val forceRefresh = loadJob != null
        _state.update { it.copy(isLoading = true, error = null, saveError = null) }
        loadJob = viewModelScope.launch {
            try {
                // Only a successful null result permits creating the first case.
                val caseStudy = getLecturerCaseUseCase(topicId, forceRefresh = forceRefresh)
                val topicTitle = optionalContext { getTopicUseCase(topicId).title }
                val materials = optionalContext { getMaterialsUseCase(topicId) }
                _state.update {
                    it.copy(
                        isLoading = false,
                        caseStudy = caseStudy,
                        lockConfirmedByServer = false,
                        topicId = topicId,
                        topicTitle = topicTitle,
                        materials = materials,
                        error = null,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure) {
                _state.update { it.copy(isLoading = false, caseStudy = null, error = error.message) }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, error = "Terjadi kesalahan. Coba lagi.")
                }
            }
        }
    }

    private suspend fun <T> optionalContext(load: suspend () -> T): T? = try {
        load()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (failure: AppFailure.Api) {
        if (failure.accessDeniedOrNotFound) {
            getLecturerCaseUseCase.invalidate(topicId)
            throw failure
        }
        null
    } catch (_: Exception) {
        null
    }

    fun save(theory: String, instructions: String, deadlineAt: String) {
        val current = _state.value
        if (current.isLoading || current.error != null || current.isSaving) return
        if (instructions.trim().isEmpty()) {
            _state.update { it.copy(saveError = "Instruksi wajib diisi.") }
            return
        }
        if (deadlineAt.trim().isEmpty()) {
            _state.update { it.copy(saveError = "Deadline wajib diisi (ISO UTC).") }
            return
        }
        _state.update { it.copy(isSaving = true, saveError = null) }
        viewModelScope.launch {
            try {
                val caseStudy = upsertCaseUseCase(
                    topicId,
                    theory.trim().ifBlank { null },
                    instructions.trim(),
                    deadlineForSave(current, deadlineAt.trim()),
                )
                _state.update {
                    it.copy(isSaving = false, caseStudy = caseStudy, saveError = null, lockConfirmedByServer = false)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure) {
                when {
                    error is AppFailure.Api && error.accessDeniedOrNotFound ->
                        _state.update { it.copy(isSaving = false, caseStudy = null, error = error.message) }
                    error is AppFailure.Api && error.code == "DEADLINE_LOCKED" ->
                        handleDeadlineLock(current.caseStudy, error.message)
                    else -> _state.update { it.copy(isSaving = false, saveError = error.message) }
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isSaving = false, saveError = "Gagal menyimpan studi kasus.")
                }
            }
        }
    }

    private suspend fun handleDeadlineLock(previous: CaseStudy?, message: String) {
        val refreshed = try {
            getLecturerCaseUseCase(topicId, forceRefresh = true)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            // A failed refresh cannot undo the server's lock. Never reuse a case after loss of access.
            if (failure is AppFailure.Api && failure.accessDeniedOrNotFound) null else previous
        }
        _state.update {
            if (refreshed == null || refreshed.id != previous?.id) {
                // A new or replaced case must be read before its contents can be edited.
                it.copy(isSaving = false, caseStudy = null, error = message)
            } else {
                it.copy(isSaving = false, caseStudy = refreshed, lockConfirmedByServer = true, saveError = message)
            }
        }
    }

    private fun deadlineForSave(state: LecturerCaseUiState, selected: String): String {
        val study = state.caseStudy ?: return selected
        if (state.deadlineLocked) return study.deadlineAt
        // The picker only exposes minutes. Retain finer server precision for unchanged values.
        val original = parseCaseDeadline(study.deadlineAt) ?: return selected
        val requested = parseCaseDeadline(selected) ?: return selected
        return if (TimeUnit.MILLISECONDS.toMinutes(original.time) == TimeUnit.MILLISECONDS.toMinutes(requested.time)) {
            study.deadlineAt
        } else {
            selected
        }
    }
}
