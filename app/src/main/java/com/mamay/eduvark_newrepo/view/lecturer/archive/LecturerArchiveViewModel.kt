package com.mamay.eduvark_newrepo.view.lecturer.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.ArchivedCaseSummary
import com.mamay.eduvark_newrepo.domain.usecase.ListLecturerArchiveUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LecturerArchiveUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val items: List<ArchivedCaseSummary> = emptyList(),
    val error: String? = null,
    val refreshError: String? = null,
)

/**
 * Daftar topik terarsip pada kelas dosen. Setiap item membawa `caseId` sehingga
 * daftar pengumpulan dan penilaian tetap dapat dibuka setelah topik hilang dari
 * daftar aktif (FR-009/FR-027/AC-009).
 */
@HiltViewModel
class LecturerArchiveViewModel @Inject constructor(
    private val listLecturerArchiveUseCase: ListLecturerArchiveUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(LecturerArchiveUiState())
    val state: StateFlow<LecturerArchiveUiState> = _state.asStateFlow()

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
                val items = listLecturerArchiveUseCase()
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
