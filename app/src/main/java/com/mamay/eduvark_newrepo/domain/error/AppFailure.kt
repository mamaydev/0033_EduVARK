package com.mamay.eduvark_newrepo.domain.error

sealed class AppFailure(message: String) : Exception(message) {
    data object Network : AppFailure("Tidak dapat terhubung ke server. Periksa koneksi.")
    data object UploadRead : AppFailure("Gagal membaca file.")
    data class Api(
        val code: String,
        override val message: String,
        val statusCode: Int,
    ) : AppFailure(message) {
        internal val accessDeniedOrNotFound: Boolean
            get() = statusCode == 401 || statusCode == 403 || statusCode == 404
    }
    data object Unknown : AppFailure("Terjadi kesalahan. Coba lagi.")
}
