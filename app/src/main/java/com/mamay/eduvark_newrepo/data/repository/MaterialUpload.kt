package com.mamay.eduvark_newrepo.data.repository

import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.UploadPayload
import java.io.Closeable
import java.net.ProtocolException
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink

// OkHttp tidak perlu mencoba ulang bila berkas lokal berubah atau tidak bisa dibaca.
private class UploadReadException : ProtocolException()

internal suspend fun <T> ApiExecutor.executeUpload(block: suspend () -> T): T = execute {
    try {
        block()
    } catch (_: UploadReadException) {
        throw AppFailure.UploadRead
    }
}

internal fun UploadPayload.toFilePart(): MultipartBody.Part {
    val mediaType = mime.toMediaTypeOrNull()
        ?: throw AppFailure.Api("INVALID_FILE_TYPE", "Tipe file tidak dikenali.", 422)
    if (sizeBytes > UploadPayload.MAX_BYTES) {
        throw AppFailure.Api("FILE_TOO_LARGE", "Ukuran file melebihi batas.", 413)
    }
    val body = object : RequestBody() {
        override fun contentType() = mediaType
        override fun contentLength() = sizeBytes

        override fun writeTo(sink: BufferedSink) {
            val input = readFromFile { openStream() }
            Closeable { readFromFile { input.close() } }.use {
                val buffer = ByteArray(16 * 1024)
                var remaining = sizeBytes
                while (true) {
                    val read = readFromFile { input.read(buffer) }
                    if (read < 0) break
                    if (read == 0 || read > remaining) throw UploadReadException()
                    // Kegagalan jaringan tetap dipetakan oleh ApiExecutor.
                    sink.write(buffer, 0, read)
                    remaining -= read
                }
                if (remaining != 0L) throw UploadReadException()
            }
        }
    }
    return MultipartBody.Part.createFormData("file", fileName, body)
}

private inline fun <T> readFromFile(read: () -> T): T = try {
    read()
} catch (_: Exception) {
    throw UploadReadException()
}
