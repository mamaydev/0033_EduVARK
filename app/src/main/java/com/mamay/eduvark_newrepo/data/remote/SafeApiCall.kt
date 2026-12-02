package com.mamay.eduvark_newrepo.data.remote

import com.mamay.eduvark_newrepo.domain.error.AppFailure
import java.io.IOException
import java.util.logging.Logger
import kotlinx.serialization.json.Json
import retrofit2.HttpException

private val networkLogger = Logger.getLogger("EduVARK-NET")

suspend fun <T> safeApiCall(
    json: Json,
    block: suspend () -> T,
    endpoint: String? = null,
): T {
    try {
        return block()
    } catch (error: HttpException) {
        val rawBody = error.response()?.errorBody()?.string()
        val parsed = rawBody?.let {
            runCatching {
                json.decodeFromString<com.mamay.eduvark_newrepo.data.remote.dto.ApiErrorResponse>(it)
            }.getOrNull()
        }
        throw ApiException(
            code = parsed?.error?.code ?: "HTTP_" + error.code(),
            message = parsed?.error?.message ?: "Permintaan gagal.",
            statusCode = error.code(),
        )
    } catch (error: IOException) {
        // Safe diagnostic: exception type and endpoint only; never credentials/tokens.
        networkLogger.warning("IOException ${error.javaClass.simpleName} at ${endpoint ?: "request"}")
        throw AppFailure.Network
    }
}
