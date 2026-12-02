package com.mamay.eduvark_newrepo.view.admin.users

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.usecase.ListAdminUsersUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AdminUsersUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val users: List<AdminUser> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 20,
    val query: String = "",
    val roleFilter: UserRole? = null,
    val statusFilter: AdminAccountStatus? = null,
    val error: String? = null,
    val refreshError: String? = null,
)

@HiltViewModel
class AdminUsersViewModel @Inject constructor(
    private val listAdminUsersUseCase: ListAdminUsersUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(AdminUsersUiState())
    val state: StateFlow<AdminUsersUiState> = _state.asStateFlow()

    private var request: Job? = null

    fun load(page: Int = _state.value.page) = fetch(page, showFullLoading = true)

    fun refresh() = fetch(_state.value.page, showFullLoading = false)

    private fun fetch(page: Int, showFullLoading: Boolean) {
        request?.cancel()
        val criteria = _state.value
        _state.update {
            it.copy(
                isLoading = showFullLoading,
                isRefreshing = !showFullLoading,
                error = null,
                refreshError = null,
            )
        }
        request = viewModelScope.launch {
            try {
                val result = listAdminUsersUseCase(
                    query = criteria.query.trim().ifBlank { null },
                    role = criteria.roleFilter,
                    status = criteria.statusFilter,
                    page = page,
                    pageSize = criteria.pageSize,
                )
                ensureActive()
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        users = result.items,
                        total = result.total,
                        page = result.page,
                        pageSize = result.pageSize,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                ensureActive()
                val message = if (error is AppFailure) error.message else "Gagal memuat pengguna."
                _state.update {
                    if (!showFullLoading && it.users.isNotEmpty()) {
                        it.copy(isRefreshing = false, refreshError = message)
                    } else {
                        it.copy(isLoading = false, isRefreshing = false, error = message)
                    }
                }
            }
        }
    }

    fun search(query: String) {
        if (_state.value.query == query) return
        _state.update { it.copy(query = query, page = 1, users = emptyList(), total = 0) }
        load(1)
    }

    fun setFilters(role: UserRole?, status: AdminAccountStatus?) {
        val current = _state.value
        if (current.roleFilter == role && current.statusFilter == status) return
        _state.update {
            it.copy(roleFilter = role, statusFilter = status, page = 1, users = emptyList(), total = 0)
        }
        load(1)
    }

    fun nextPage() {
        val current = _state.value
        if (current.page * current.pageSize < current.total) load(current.page + 1)
    }

    fun previousPage() {
        val current = _state.value
        if (current.page > 1) load(current.page - 1)
    }
}
