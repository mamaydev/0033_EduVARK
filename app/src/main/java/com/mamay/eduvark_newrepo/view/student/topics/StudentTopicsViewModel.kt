package com.mamay.eduvark_newrepo.view.student.topics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StudentTopicsUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val topics: List<Topic> = emptyList(),
    val activeVark: VarkType? = null,
    val error: String? = null,
    val refreshError: String? = null,
)
@HiltViewModel
class StudentTopicsViewModel @Inject constructor(
    private val getTopicsUseCase: GetTopicsUseCase,
    private val getMeUseCase: GetMeUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(StudentTopicsUiState())
    val state: StateFlow<StudentTopicsUiState> = _state.asStateFlow()

    private var requestInFlight = false

    init {
        load()
    }

    fun load() = fetch(showFullLoading = true, forceRefresh = false)

    fun refresh() = fetch(showFullLoading = false, forceRefresh = true)

    fun retry() = fetch(showFullLoading = true, forceRefresh = true)

    private fun fetch(showFullLoading: Boolean, forceRefresh: Boolean) {
        if (requestInFlight) return
        requestInFlight = true
        viewModelScope.launch {
            _state.update {
                if (showFullLoading) {
                    it.copy(isLoading = true, error = null, refreshError = null)
                } else {
                    it.copy(isRefreshing = true, error = null, refreshError = null)
                }
            }
            try {
                val topics = getTopicsUseCase(forceRefresh = forceRefresh)
                currentCoroutineContext().ensureActive()
                val user = getMeUseCase(forceRefresh = forceRefresh)
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        topics = topics,
                        activeVark = user.activeVark,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure) {
                currentCoroutineContext().ensureActive()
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
                currentCoroutineContext().ensureActive()
                _state.update {
                    if (it.topics.isEmpty()) {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = "Terjadi kesalahan. Coba lagi.",
                        )
                    } else {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            refreshError = "Terjadi kesalahan. Coba lagi.",
                        )
                    }
                }
            } finally {
                requestInFlight = false
            }
        }
    }
}
