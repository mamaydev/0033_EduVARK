package com.mamay.eduvark_newrepo.view.student.archive

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.SubmissionDetail
import com.mamay.eduvark_newrepo.domain.usecase.GetSubmissionUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StudentArchiveResultUiState(
    val isLoading: Boolean = true,
    val detail: SubmissionDetail? = null,
    val error: String? = null,
)

/**
 * Detail riwayat nilai milik mahasiswa. Backend menegakkan kepemilikan dan
 * enrollment ACTIVE; layar ini tidak menyediakan aksi pengiriman atau
 * perubahan nilai (FR-028/FR-057/AC-010).
 */
@HiltViewModel
class StudentArchiveResultViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getSubmissionUseCase: GetSubmissionUseCase,
) : ViewModel() {

    private val submissionId: String =
        savedStateHandle.get<String>("submissionId").orEmpty()

    private val _state = MutableStateFlow(StudentArchiveResultUiState())
    val state: StateFlow<StudentArchiveResultUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        if (submissionId.isBlank()) {
            _state.value = StudentArchiveResultUiState(
                isLoading = false,
                error = "Submission tidak valid.",
            )
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val detail = getSubmissionUseCase(submissionId)
                _state.value = StudentArchiveResultUiState(isLoading = false, detail = detail)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure) {
                _state.update { it.copy(isLoading = false, error = error.message) }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, error = "Terjadi kesalahan. Coba lagi.")
                }
            }
        }
    }
}
