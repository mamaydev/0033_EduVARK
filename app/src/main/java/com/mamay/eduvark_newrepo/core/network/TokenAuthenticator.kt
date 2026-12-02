package com.mamay.eduvark_newrepo.core.network

import com.mamay.eduvark_newrepo.core.datastore.SessionEndReason
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.core.datastore.SessionStore
import com.mamay.eduvark_newrepo.data.remote.dto.RefreshRequest
import java.io.IOException
import java.io.InterruptedIOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import retrofit2.HttpException

@Singleton
class TokenAuthenticator @Inject constructor(
    private val sessionStore: SessionStore,
    private val refreshApi: RefreshApi,
) : Authenticator {

    /** Serialises refreshes so parallel 401s cannot consume a rotated refresh token twice. */
    private val refreshMutex = Mutex()

    override fun authenticate(route: Route?, response: Response): Request? {
        val request = response.request
        val path = request.url.encodedPath
        if (path.endsWith("/auth/login") || path.endsWith("/auth/refresh")) {
            return null
        }
        val tag = request.tag(SessionRequestTag::class.java) ?: return null

        // A redirect must never receive the credential of another origin. The
        // original 401 is returned without retrying or ending the session.
        if (tag.authenticatedOrigin != null && tag.authenticatedOrigin != request.url.originValue()) {
            return null
        }

        return try {
            runBlocking {
                refreshMutex.withLock { refreshFor(tag, response, request) }
            }
        } catch (error: CancellationException) {
            // OkHttp calls this hook synchronously from its worker thread. A
            // CancellationException is unchecked and would escape Call.execute
            // as an exception the repository cannot classify, so cancellation
            // is mapped to a retryable I/O failure at this boundary only. The
            // suspend refresh path still propagates cancellation unchanged.
            throw InterruptedIOException("Authentication refresh cancelled").apply {
                initCause(error)
            }
        } catch (error: IOException) {
            // Transient refresh failures must reach the repository as a
            // sanitised retryable network error, not as null/terminal.
            throw IOException("Authentication refresh temporarily unavailable")
        }
    }

    internal suspend fun refreshFor(
        tag: SessionRequestTag,
        response: Response,
        request: Request,
    ): Request? {
        val stored = sessionStore.readStoredSession()
        val active = stored.snapshot as? SessionSnapshot.Active ?: return null
        if (active.epoch != tag.epoch) return null

        val currentToken = stored.accessToken.orEmpty()
        val currentCredential = stored.credentialVersion
        val failedToken = request.header("Authorization")
            ?.removePrefix("Bearer ")
            ?.trim()
            .orEmpty()

        // The request already spent its single authentication retry. A 401 for
        // the same credential is terminal and confirmed; a 401 for a credential
        // that has since been replaced is stale and must not end the session.
        if (tag.authRetryCount >= 1) {
            if (tag.credentialVersion == currentCredential && failedToken == currentToken) {
                sessionStore.endSession(
                    expectedEpoch = tag.epoch,
                    reason = SessionEndReason.SESSION_EXPIRED,
                    expectedCredentialVersion = tag.credentialVersion,
                )
            }
            return null
        }

        // A parallel call rotated the credential after this request was sent.
        // The credential version, not the token string, proves the rotation:
        // a server may legitimately issue the same access-token value with a
        // new version. Retry once with the current credential in that case.
        if (tag.credentialVersion != currentCredential) {
            return if (currentToken.isNotBlank()) {
                retryWith(request, tag, currentToken, currentCredential)
            } else {
                null
            }
        }

        // Another parallel call already refreshed while this request was in
        // flight; reuse its access token.
        if (failedToken.isNotBlank() && currentToken.isNotBlank() && currentToken != failedToken) {
            return retryWith(request, tag, currentToken, currentCredential)
        }

        val refreshToken = stored.refreshToken
        if (refreshToken.isNullOrBlank()) {
            sessionStore.endSession(
                expectedEpoch = tag.epoch,
                reason = SessionEndReason.SESSION_EXPIRED,
                expectedCredentialVersion = tag.credentialVersion,
            )
            return null
        }

        val refreshed = try {
            refreshApi.refresh(RefreshRequest(refreshToken)).data
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpException) {
            if (isDefinitiveRefreshRejection(error.code())) {
                sessionStore.endSession(
                    expectedEpoch = tag.epoch,
                    reason = SessionEndReason.REFRESH_REJECTED,
                    expectedCredentialVersion = tag.credentialVersion,
                )
                return null
            }
            throw IOException("Authentication refresh temporarily unavailable")
        } catch (error: IOException) {
            throw IOException("Authentication refresh temporarily unavailable")
        } catch (error: Exception) {
            throw IOException("Authentication refresh temporarily unavailable")
        } ?: run {
            sessionStore.endSession(
                expectedEpoch = tag.epoch,
                reason = SessionEndReason.REFRESH_REJECTED,
                expectedCredentialVersion = tag.credentialVersion,
            )
            return null
        }

        val saved = sessionStore.saveRefreshedTokens(
            expectedEpoch = tag.epoch,
            expectedRefreshToken = refreshToken,
            expectedCredentialVersion = tag.credentialVersion,
            accessToken = refreshed.accessToken,
            refreshToken = refreshed.refreshToken,
        )
        if (!saved) return null

        val updated = sessionStore.readStoredSession()
        return retryWith(
            request = request,
            tag = tag,
            accessToken = refreshed.accessToken,
            credentialVersion = updated.credentialVersion,
        )
    }

    private fun retryWith(
        request: Request,
        tag: SessionRequestTag,
        accessToken: String,
        credentialVersion: Long,
    ): Request = request.newBuilder()
        .header("Authorization", "Bearer $accessToken")
        .tag(
            SessionRequestTag::class.java,
            tag.afterAuthenticationRetry(
                credentialVersion = credentialVersion,
                origin = request.url.originValue(),
            ),
        )
        .build()

    private fun isDefinitiveRefreshRejection(statusCode: Int): Boolean =
        statusCode == 400 || statusCode == 401 || statusCode == 403
}
