package com.mamay.eduvark_newrepo.domain.usecase

import com.mamay.eduvark_newrepo.core.session.AdminUsersCacheKey
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.AdminUser
import com.mamay.eduvark_newrepo.domain.model.AdminUserPage
import com.mamay.eduvark_newrepo.domain.model.EnrollmentResult
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.repository.AdminRepository
import javax.inject.Inject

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
            lookup = { cache.lookupAdminUsers(key) },
            store = { cache.putAdminUsers(key, it) },
            loader = { repository.listUsers(query, role, status, page, pageSize) },
        )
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
