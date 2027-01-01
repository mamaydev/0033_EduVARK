package com.mamay.eduvark_newrepo.view.lecturer.materials

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.UploadPayload
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.FileHandle
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.buffer

internal suspend fun Context.readUpload(uri: Uri, defaultName: String): PickedMaterialFile {
    var result: PickedMaterialFile? = null
    try {
        return withContext(Dispatchers.IO) {
            val resolver = contentResolver
            val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            var name = defaultName
            var declaredSize: Long? = null
            resolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex >= 0) {
                        cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }?.let { name = it }
                    }
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) declaredSize = cursor.getLong(sizeIndex)
                }
            }
            snapshotUpload(cacheDir, name, resolver.getType(uri) ?: "application/octet-stream", declaredSize) {
                resolver.openInputStream(uri) ?: throw IOException()
            }.also { result = it }
        }
    } catch (cancelled: CancellationException) {
        // withContext dapat dibatalkan sesudah salinan selesai tetapi sebelum diterima ViewModel.
        result?.close()
        throw cancelled
    } catch (_: Exception) {
        result?.close()
        throw AppFailure.UploadRead
    }
}

internal class PickedMaterialFile(
    name: String,
    mime: String,
    size: Long,
    private val handle: FileHandle?,
) : Closeable {
    val payload = UploadPayload(name, mime, size) {
        // Setiap percobaan mulai dari byte nol, termasuk setelah refresh sesi.
        checkNotNull(handle).source().buffer().inputStream()
    }

    override fun close() {
        try {
            handle?.close()
        } catch (_: IOException) {
            // Nama sudah dihapus. Galat pelepasan setelah submit tidak boleh
            // mengubah hasil operasi server yang telah berhasil.
        }
    }
}

internal suspend fun snapshotUpload(
    cacheDir: File,
    name: String,
    mime: String,
    declaredSize: Long? = null,
    open: () -> InputStream,
): PickedMaterialFile {
    val temp = File.createTempFile("upload-", ".tmp", cacheDir)
    var file: FileHandle? = null
    try {
        val handle = FileSystem.SYSTEM.openReadWrite(temp.toOkioPath(), mustExist = true)
        file = handle
        // Hapus nama sebelum menulis. Di Android hanya descriptor privat ini yang
        // dapat membaca berkas, dan OS membebaskan data saat descriptor terakhir tutup.
        if (!temp.delete()) throw IOException()
        var size = 0L
        open().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val limit = minOf(buffer.size.toLong(), UploadPayload.MAX_BYTES + 1 - size)
                val count = input.read(buffer, 0, limit.toInt())
                if (count < 0) break
                if (count == 0) throw IOException()
                if (size + count > UploadPayload.MAX_BYTES) {
                    // Pertahankan penolakan FILE_TOO_LARGE saat submit tanpa menyimpan berkas.
                    val oversized = maxOf(declaredSize ?: 0L, size + count)
                    return PickedMaterialFile(name, mime, oversized, null)
                }
                handle.write(size, buffer, 0, count)
                size += count
            }
        }
        currentCoroutineContext().ensureActive()
        return PickedMaterialFile(name, mime, size, handle).also { file = null }
    } finally {
        file?.close()
        if (temp.exists()) temp.delete()
    }
}
