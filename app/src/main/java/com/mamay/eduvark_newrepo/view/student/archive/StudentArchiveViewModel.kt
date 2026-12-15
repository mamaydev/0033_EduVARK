package com.mamay.eduvark_newrepo.view.student.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.ArchivedSubmissionSummary
import com.mamay.eduvark_newrepo.domain.usecase.ListStudentArchiveUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StudentArchiveUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val items: List<ArchivedSubmissionSummary> = emptyList(),
    val error: String? = null,
    val refreshError: String? = null,
)

/**
 * Riwayat nilai mahasiswa pada topik terarsip. Backend hanya mengembalikan
 * submission milik mahasiswa dengan enrollment ACTIVE (FR-028/FR-057/AC-010).
 */
@HiltViewModel
class StudentArchiveViewModel @Inject constructor(
    private val listStudentArchiveUseCase: ListStudentArchiveUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(StudentArchiveUiState())
    val state: StateFlow<StudentArchiveUiState> = _state.asStateFlow()

    private var requestInFlight = false

    init {
        load()
    }

    fun load() = fetch(showFullLoading = true)

    fun refresh() = fetch(showFullLoading = false)

    fun retry() = fetch(showFullLoading = true)

    private fun fetch(showFullLoading: Boolean) {
        if (requestInFlight) return
        requestInFlight = true
        viewModelScope.launch {
            _state.update {
                if (showFullLoading) {
                    it.copy(isLoading = true, error = null, refreshError = null)
                } else {
                    it.copy(isRefreshing = true, refreshError = null)
                }
            }
            try {
                val items = listStudentArchiveUseCase()
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        items = items,
                        error = null,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure) {
                _state.update {
                    if (it.items.isEmpty()) {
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
                val message = "Terjadi kesalahan. Coba lagi."
                _state.update {
                    if (it.items.isEmpty()) {
                        it.copy(isLoading = false, isRefreshing = false, error = message)
                    } else {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            refreshError = message,
                        )
                    }
                }
            } finally {
                requestInFlight = false
            }
        }
    }
}
