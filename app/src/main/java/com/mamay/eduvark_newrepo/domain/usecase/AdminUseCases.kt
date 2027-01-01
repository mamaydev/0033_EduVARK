package com.mamay.eduvark_newrepo.domain.usecase

import com.mamay.eduvark_newrepo.core.session.AdminUsersCacheKey
import com.mamay.eduvark_newrepo.core.session.CacheLookup
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.EnrollmentResult
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.repository.AdminRepository
import javax.inject.Inject

internal const val ADMIN_LIST_PAGE_SIZE = 20
internal const val ADMIN_SUMMARY_PAGE_SIZE = 100
private val usersFirstPage = AdminUsersCacheKey(null, null, null, 1, ADMIN_LIST_PAGE_SIZE)
private val summaryFirstPage = usersFirstPage.copy(pageSize = ADMIN_SUMMARY_PAGE_SIZE)

// The repository maps missing total metadata to zero. An unfiltered list
// must include at least the signed-in admin before it can cover Home.
internal fun AdminUserPage.coversAdminSummary(): Boolean =
    page == 1 && pageSize == ADMIN_LIST_PAGE_SIZE && total in 1..pageSize &&
        items.size == total && items.distinctBy { it.id }.size == total

class ListAdminUsersUseCase @Inject constructor(
    private val repository: AdminRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        query: String?,
        role: UserRole?,
        status: AdminAccountStatus?,
        page: Int,
        pageSize: Int,
        forceRefresh: Boolean = false,
    ): AdminUserPage {
        val key = AdminUsersCacheKey(
            query = query,
            role = role,
            status = status,
            page = page,
            pageSize = pageSize,
        )
        return cache.getOrLoad(
            key = "admin-users:$key",
            forceRefresh = forceRefresh,
            lookup = { lookupPage(key) },
            store = { cache.putAdminUsers(key, it) },
            loader = { repository.listUsers(query, role, status, page, pageSize) },
        )
    }

    private fun lookupPage(key: AdminUsersCacheKey): CacheLookup<AdminUserPage> {
        val exact = cache.lookupAdminUsers(key)
        if (exact is CacheLookup.Present || key != summaryFirstPage) return exact

        // Only the unfiltered first page can stand in for Home's larger page.
        val list = cache.lookupAdminUsers(usersFirstPage)
        if (list is CacheLookup.Present && list.value.coversAdminSummary()) {
            return CacheLookup.Present(list.value.copy(pageSize = key.pageSize))
        }
        return CacheLookup.Missing
    }

    /** Generation observed by list screens to detect a mutation while paused. */
    fun currentGeneration(): Long = cache.currentGeneration()
}

class GetAdminUserUseCase @Inject constructor(
    private val repository: AdminRepository,
) {
    suspend operator fun invoke(userId: String): AdminUser = repository.getUser(userId)
}

class CreateAdminUserUseCase @Inject constructor(
    private val repository: AdminRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        loginId: String?,
        fullName: String,
        role: UserRole,
        temporaryPassword: String,
    ): AdminUser = repository.createUser(loginId, fullName, role, temporaryPassword)
        .also { cache.invalidateAll() }
}

class UpdateAdminUserUseCase @Inject constructor(
    private val repository: AdminRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        userId: String,
        fullName: String?,
        role: UserRole?,
        loginId: String? = null,
    ): AdminUser = repository.updateUser(userId, fullName, role, loginId)
        .also { cache.invalidateAll() }
}

class ResetAdminPasswordUseCase @Inject constructor(
    private val repository: AdminRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(userId: String, temporaryPassword: String) =
        repository.resetPassword(userId, temporaryPassword).also { cache.invalidateAll() }
}

class DeactivateAdminUserUseCase @Inject constructor(
    private val repository: AdminRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(userId: String) =
        repository.deactivateUser(userId).also { cache.invalidateAll() }
}

class ReactivateAdminUserUseCase @Inject constructor(
    private val repository: AdminRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(userId: String): AdminUser =
        repository.reactivateUser(userId).also { cache.invalidateAll() }
}

class UpdateEnrollmentUseCase @Inject constructor(
    private val repository: AdminRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(enrollmentId: String, active: Boolean): EnrollmentResult =
        repository.updateEnrollment(enrollmentId, active).also { cache.invalidateAll() }
}
