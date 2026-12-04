package com.mamay.eduvark_newrepo.domain.usecase

import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.AuthSession
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import javax.inject.Inject

class LoginUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(loginId: String, password: String): AuthSession =
        authRepository.login(loginId, password).also { cache.invalidateAll() }
}

class LogoutUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke() = authRepository.logout().also { cache.invalidateAll() }
}

class GetMeUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(forceRefresh: Boolean = false) = cache.getOrLoad(
        key = "me",
        forceRefresh = forceRefresh,
        lookup = cache::lookupMe,
        store = cache::putMe,
        loader = { authRepository.me() },
    )
}

class ChangePasswordUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        currentPassword: String,
        newPassword: String,
        confirmation: String,
    ) = authRepository.changePassword(currentPassword, newPassword, confirmation)
        .also { cache.invalidateAll() }
}

class SelectVarkUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(vark: com.mamay.eduvark_newrepo.domain.model.VarkType) =
        authRepository.selectVark(vark).also { cache.invalidateAll() }
}
