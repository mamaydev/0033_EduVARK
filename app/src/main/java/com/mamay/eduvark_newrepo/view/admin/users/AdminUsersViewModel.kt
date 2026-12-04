package com.mamay.eduvark_newrepo.view.admin.users

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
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

private const val DEFAULT_PAGE_SIZE = 20
private const val MAX_PAGE_CLAMP_ATTEMPTS = 3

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
    private var loadedGeneration: Long = -1L

    fun load(page: Int = _state.value.page) =
        fetch(page, showFullLoading = true, forceRefresh = false)

    fun retry() = fetch(_state.value.page, showFullLoading = true, forceRefresh = true)

    fun refresh() = fetch(_state.value.page, showFullLoading = false, forceRefresh = true)

    /**
     * Resume hook: reload only when the list has never loaded or a mutation has
     * advanced the cache generation. A plain detail visit must not reload.
     */
    fun revalidate() {
        if (request?.isActive == true) return
        val generation = listAdminUsersUseCase.currentGeneration()
        if (_state.value.users.isEmpty() || loadedGeneration != generation) {
            fetch(
                page = _state.value.page,
                showFullLoading = _state.value.users.isEmpty(),
                forceRefresh = false,
            )
        }
    }

    private fun fetch(page: Int, showFullLoading: Boolean, forceRefresh: Boolean) {
        request?.cancel()
        val generationAtStart = listAdminUsersUseCase.currentGeneration()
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
                var targetPage = page.coerceAtLeast(1)
                var result = fetchPage(criteria, targetPage, forceRefresh)
                var attempts = 0

                // Deactivating/reactivating can shrink the last page while the
                // Admin is on a detail screen. Refetch the last valid page
                // instead of publishing an empty page and losing the filters.
                // The loop is bounded: a server that keeps shrinking must not
                // trap the UI in an endless refetch.
                while (attempts < MAX_PAGE_CLAMP_ATTEMPTS) {
                    ensureActive()
                    val pageSize = effectivePageSize(result.pageSize, criteria.pageSize)
                    val lastPage = lastPageFor(result.total, pageSize)
                    if (targetPage <= lastPage) break
                    targetPage = lastPage
                    result = fetchPage(criteria, targetPage, forceRefresh)
                    attempts += 1
                }

                // After the bounded attempts, page 1 is the safe landing when
                // the metadata is still inconsistent.
                ensureActive()
                val finalPageSize = effectivePageSize(result.pageSize, criteria.pageSize)
                if (targetPage > lastPageFor(result.total, finalPageSize)) {
                    targetPage = 1
                    result = fetchPage(criteria, targetPage, forceRefresh)
                }

                ensureActive()
                loadedGeneration = generationAtStart
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        users = result.items,
                        total = result.total,
                        page = result.page.takeIf { value -> value > 0 } ?: targetPage,
                        pageSize = effectivePageSize(result.pageSize, criteria.pageSize),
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

    private suspend fun fetchPage(
        criteria: AdminUsersUiState,
        page: Int,
        forceRefresh: Boolean,
    ): AdminUserPage = listAdminUsersUseCase(
        query = criteria.query.trim().ifBlank { null },
        role = criteria.roleFilter,
        status = criteria.statusFilter,
        page = page,
        pageSize = criteria.pageSize,
        forceRefresh = forceRefresh,
    )

    private fun effectivePageSize(resultPageSize: Int, requestedPageSize: Int): Int =
        when {
            resultPageSize > 0 -> resultPageSize
            requestedPageSize > 0 -> requestedPageSize
            else -> DEFAULT_PAGE_SIZE
        }

    private fun lastPageFor(total: Int, pageSize: Int): Int =
        if (total <= 0) 1 else ((total - 1) / pageSize) + 1

    fun search(query: String) {
        if (_state.value.query == query) return
        loadedGeneration = -1L
        _state.update { it.copy(query = query, page = 1, users = emptyList(), total = 0) }
        load(1)
    }

    fun setFilters(role: UserRole?, status: AdminAccountStatus?) {
        val current = _state.value
        if (current.roleFilter == role && current.statusFilter == status) return
        loadedGeneration = -1L
        _state.update {
            it.copy(roleFilter = role, statusFilter = status, page = 1, users = emptyList(), total = 0)
        }
        load(1)
    }

    fun nextPage() {
        val current = _state.value
        if (current.pageSize <= 0) return
        if (current.page * current.pageSize < current.total) load(current.page + 1)
    }

    fun previousPage() {
        val current = _state.value
        if (current.page > 1) load(current.page - 1)
    }
}
