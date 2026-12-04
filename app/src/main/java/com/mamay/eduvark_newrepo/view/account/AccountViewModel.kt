package com.mamay.eduvark_newrepo.view.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.LogoutUseCase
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

data class AccountUiState(
    val isLoading: Boolean = true,
    val user: UserProfile? = null,
    val error: String? = null,
    val loggedOut: Boolean = false,
)

@HiltViewModel
class AccountViewModel @Inject constructor(
    private val getMeUseCase: GetMeUseCase,
    private val logoutUseCase: LogoutUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(AccountUiState())
    val state: StateFlow<AccountUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null, loggedOut = false) }
            try {
                val user = getMeUseCase(forceRefresh = forceRefresh)
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(isLoading = false, user = user) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure) {
                currentCoroutineContext().ensureActive()
                if (error is AppFailure.Api && error.statusCode == 401) {
                    _state.update { it.copy(isLoading = false, loggedOut = true) }
                } else {
                    _state.update { it.copy(isLoading = false, error = error.message) }
                }
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(isLoading = false, error = "Terjadi kesalahan. Coba lagi.")
                }
            }
        }
    }

    fun retry() = load(forceRefresh = true)

    fun logout() {
        viewModelScope.launch {
            _state.update { it.copy(error = null) }
            try {
                logoutUseCase()
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(loggedOut = true) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure) {
                currentCoroutineContext().ensureActive()
                // The server session could not be revoked; keep the user signed
                // in and surface the failure instead of pretending to log out.
                _state.update { it.copy(error = error.message) }
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(error = "Terjadi kesalahan. Coba lagi.")
                }
            }
        }
    }

    fun consumeLoggedOut() {
        _state.update { it.copy(loggedOut = false) }
    }
}
