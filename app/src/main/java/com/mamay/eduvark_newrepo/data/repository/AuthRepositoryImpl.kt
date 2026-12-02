package com.mamay.eduvark_newrepo.data.repository

import com.mamay.eduvark_newrepo.core.datastore.SessionEndReason
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.core.datastore.SessionStore
import com.mamay.eduvark_newrepo.core.network.EduVarkApi
import com.mamay.eduvark_newrepo.core.network.SessionRequestTag
import com.mamay.eduvark_newrepo.data.remote.ApiException
import com.mamay.eduvark_newrepo.data.remote.dto.ChangePasswordRequest
import com.mamay.eduvark_newrepo.data.remote.dto.LoginRequest
import com.mamay.eduvark_newrepo.data.remote.dto.UserDto
import com.mamay.eduvark_newrepo.data.remote.dto.VarkRequest
import com.mamay.eduvark_newrepo.data.remote.safeApiCall
import com.mamay.eduvark_newrepo.data.remote.toAppFailureOrNull
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.AuthSession
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val api: EduVarkApi,
    private val sessionStore: SessionStore,
    private val json: Json,
) : AuthRepository {

    private suspend fun <T> execute(
        endpoint: String? = null,
        block: suspend () -> T,
    ): T {
        return try {
            safeApiCall(json, block, endpoint)
        } catch (error: CancellationException) {
            throw error
        } catch (error: ApiException) {
            // A generic 401 is never inferred as terminal here. Only the
            // authenticator may end the session, and only after it has
            // confirmed the same epoch and rejected credential.
            throw AppFailure.Api(error.code, error.message, error.statusCode)
        } catch (error: AppFailure) {
            throw error
        } catch (error: Exception) {
            throw AppFailure.Unknown
        }
    }

    override suspend fun login(loginId: String, password: String): AuthSession {
        val response = execute("POST /auth/login") {
            api.login(LoginRequest(loginId = loginId, password = password))
        }
        val data = response.data ?: throw AppFailure.Unknown
        val activeVark = data.activeVark?.let {
            VarkType.fromWire(it) ?: throw AppFailure.Unknown
        }
        val session = AuthSession(
            accessToken = data.accessToken,
            refreshToken = data.refreshToken,
            user = data.user.toDomain(),
            varkRequired = data.varkRequired,
            activeVark = activeVark,
        )
        sessionStore.saveSession(session)
        return session
    }

    override suspend fun logout() {
        // No bound epoch means no active session. Return instead of clearing
        // unconditionally: a login may have completed after this read, and that
        // newer session must not be ended by a stale logout.
        val tag = currentTag() ?: return
        val response = execute("POST /auth/logout") { api.logout(tag) }
        response.toAppFailureOrNull(json)?.let { failure ->
            if (!isActiveSession(tag.epoch)) return
            throw failure
        }
        sessionStore.endSession(tag.epoch, SessionEndReason.LOGGED_OUT)
    }

    override suspend fun me(): UserProfile {
        val tag = requireTag()
        val response = execute { api.me(tag) }
        val data = response.data ?: throw AppFailure.Unknown
        val user = data.toDomain()
        if (!sessionStore.updateUser(tag.epoch, tag.contextVersion, user)) {
            // A newer role/gate/VARK context won the race. Do not publish this
            // older response; return the profile that is already stored.
            return currentProfile(tag.epoch, data.loginId) ?: throw sessionChangedFailure()
        }
        return user
    }

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
        confirmation: String,
    ) {
        val tag = requireTag()
        val response = execute("POST /auth/change-password") {
            api.changePassword(
                ChangePasswordRequest(
                    currentPassword = currentPassword,
                    newPassword = newPassword,
                    confirmPassword = confirmation,
                ),
                tag,
            )
        }
        response.toAppFailureOrNull(json)?.let { throw it }
        // All server sessions are revoked on success. The success stays bound to
        // the originating epoch; if a newer login exists this is a no-op.
        sessionStore.endSession(tag.epoch, SessionEndReason.PASSWORD_CHANGED)
    }

    override suspend fun selectVark(vark: VarkType): VarkType {
        val tag = requireTag()
        val response = execute { api.selectVark(VarkRequest(vark.wireValue), tag) }
        val data = response.data ?: throw AppFailure.Unknown
        val selected = VarkType.fromWire(data.activeVark) ?: throw AppFailure.Unknown
        if (sessionStore.updateActiveVark(tag.epoch, tag.contextVersion, selected)) {
            return selected
        }
        // The explicit selection is the newest user intent. Re-read the profile
        // context once and retry the compare-and-write instead of discarding it
        // because an older profile read committed a different version.
        val latest = sessionStore.readStoredSession()
        val active = latest.snapshot as? SessionSnapshot.Active ?: throw sessionChangedFailure()
        if (active.epoch != tag.epoch) throw sessionChangedFailure()
        if (!sessionStore.updateActiveVark(active.epoch, latest.contextVersion, selected)) {
            throw sessionChangedFailure()
        }
        return selected
    }

    private suspend fun currentTag(): SessionRequestTag? {
        val stored = sessionStore.readStoredSession()
        val active = stored.snapshot as? SessionSnapshot.Active ?: return null
        return SessionRequestTag(
            epoch = active.epoch,
            credentialVersion = stored.credentialVersion,
            contextVersion = stored.contextVersion,
        )
    }

    private suspend fun requireTag(): SessionRequestTag =
        currentTag() ?: throw AppFailure.Api("NO_SESSION", "Sesi tidak aktif.", 401)

    private suspend fun isActiveSession(epoch: Long): Boolean {
        val active = sessionStore.readStoredSession().snapshot as? SessionSnapshot.Active
        return active?.epoch == epoch
    }

    private suspend fun currentProfile(epoch: Long, loginId: String): UserProfile? {
        val active = sessionStore.readStoredSession().snapshot as? SessionSnapshot.Active
            ?: return null
        if (active.epoch != epoch) return null
        return UserProfile(
            id = active.userId,
            loginId = loginId,
            fullName = active.fullName,
            role = active.role,
            mustChangePassword = active.mustChangePassword,
            activeVark = active.activeVark,
        )
    }

    private fun sessionChangedFailure() = AppFailure.Api(
        code = "SESSION_CHANGED",
        message = "Sesi sudah berubah. Muat ulang data.",
        statusCode = 409,
    )

    private fun UserDto.toDomain(): UserProfile {
        val role = UserRole.fromWire(role) ?: throw AppFailure.Unknown
        val vark = activeVark?.let {
            VarkType.fromWire(it) ?: throw AppFailure.Unknown
        }
        return UserProfile(
            id = id,
            loginId = loginId,
            fullName = fullName,
            role = role,
            mustChangePassword = mustChangePassword,
            activeVark = vark,
        )
    }
}
