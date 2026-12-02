package com.mamay.eduvark_newrepo.core.network

/**
 * Local-only metadata attached to an OkHttp request for the whole lifetime of
 * its call. It is never serialised or sent to the server.
 *
 * [epoch] identifies the session. [credentialVersion] identifies one access /
 * refresh credential pair; a successful rotation bumps it. [contextVersion]
 * identifies the profile context (role, password gate, VARK) read by the
 * repository before a profile-writing operation. [authRetryCount] counts how
 * many times this request has already been retried by the authenticator, so a
 * redirect cannot spend more than the single authentication retry budget.
 * [authenticatedOrigin] is the origin whose interceptor attached the credential;
 * a redirect to another origin must not receive that credential again.
 */
data class SessionRequestTag(
    val epoch: Long,
    val credentialVersion: Long = 0L,
    val contextVersion: Long = 0L,
    val authRetryCount: Int = 0,
    val authenticatedOrigin: String? = null,
) {
    fun afterAuthenticationRetry(credentialVersion: Long, origin: String?): SessionRequestTag =
        copy(
            credentialVersion = credentialVersion,
            authRetryCount = authRetryCount + 1,
            authenticatedOrigin = origin ?: authenticatedOrigin,
        )
}
