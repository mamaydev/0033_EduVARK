package com.mamay.eduvark_newrepo.core.network

import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.core.datastore.SessionStore
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

@Singleton
class AuthInterceptor @Inject constructor(
    private val sessionStore: SessionStore,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.isPublicAuthEndpoint()) return chain.proceed(request)

        val expected = request.tag(SessionRequestTag::class.java)
        val stored = runBlocking { sessionStore.readStoredSession() }
        val active = stored.snapshot as? SessionSnapshot.Active
            ?: run {
                if (expected != null) {
                    throw IOException("Session ended before request dispatch")
                }
                return chain.proceed(request)
            }

        if (expected != null && expected.epoch != active.epoch) {
            throw IOException("Session changed before request dispatch")
        }
        val token = stored.accessToken
        if (token.isNullOrBlank()) {
            if (expected != null) throw IOException("Session has no access token")
            return chain.proceed(request)
        }

        // The tag is local metadata attached while the credential is installed.
        // Versions always come from the same Preferences read as the token; the
        // retry marker and origin of an authenticator retry are preserved.
        val tag = (expected ?: SessionRequestTag(active.epoch)).copy(
            epoch = active.epoch,
            credentialVersion = stored.credentialVersion,
            contextVersion = expected?.contextVersion ?: stored.contextVersion,
            authenticatedOrigin = request.url.originValue(),
        )

        return chain.proceed(
            request.newBuilder()
                .header("Authorization", "Bearer $token")
                .tag(SessionRequestTag::class.java, tag)
                .build(),
        )
    }
}

internal fun HttpUrl.originValue(): String = "$scheme://$host:$port"

private fun okhttp3.Request.isPublicAuthEndpoint(): Boolean {
    val path = url.encodedPath.trimEnd('/')
    return path.endsWith("/auth/login") ||
        path.endsWith("/auth/refresh") ||
        path.endsWith("/health")
}
