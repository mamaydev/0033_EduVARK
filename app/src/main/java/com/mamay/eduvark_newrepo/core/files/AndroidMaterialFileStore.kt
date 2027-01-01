package com.mamay.eduvark_newrepo.core.files

import android.content.Context
import androidx.core.content.FileProvider
import com.mamay.eduvark_newrepo.domain.repository.MaterialFileStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class AndroidMaterialFileStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : MaterialFileStore {
    // Only directory changes are serialized. Network transfers run independently.
    private val activeDownloads = mutableSetOf<File>()

    override suspend fun saveTempFile(
        materialId: String,
        fileName: String,
        mime: String,
        writeContent: suspend (OutputStream) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val root = File(context.cacheDir, CACHE_DIRECTORY)

        // Direktori unik per unduhan: dua materi dengan judul sama tidak berbagi URI,
        // dan unduhan baru tidak menimpa berkas yang mungkin masih dibuka viewer.
        val downloadDirectory = File(root, materialId + "-" + UUID.randomUUID())
        val file = File(downloadDirectory, safeFileName(fileName))
        synchronized(activeDownloads) {
            if (!downloadDirectory.mkdirs()) throw IOException("Direktori materi tidak tersedia")
            activeDownloads.add(downloadDirectory)
        }
        try {
            FileOutputStream(file).use { output ->
                writeContent(output)
                output.flush()
            }
            if (file.length() <= 0L) {
                throw IOException("Isi materi kosong")
            }
            val uri = FileProvider.getUriForFile(
                context,
                context.packageName + FILE_PROVIDER_SUFFIX,
                file,
            ).toString()
            synchronized(activeDownloads) {
                downloadDirectory.setLastModified(System.currentTimeMillis())
                pruneOldEntries(root)
                activeDownloads.remove(downloadDirectory)
            }
            uri
        } catch (error: Throwable) {
            // Unduhan gagal/dibatalkan: jangan tinggalkan berkas parsial.
            runCatching { file.delete() }
            runCatching { downloadDirectory.delete() }
            synchronized(activeDownloads) { activeDownloads.remove(downloadDirectory) }
            throw error
        }
    }

    /**
     * Reserve one slot for the completed download. Never remove a partial file
     * while another coroutine is writing it, even if its directory is old.
     */
    private fun pruneOldEntries(root: File) {
        val entries = root.listFiles()?.filter { it.isDirectory && it !in activeDownloads } ?: return
        val now = System.currentTimeMillis()
        entries
            .sortedByDescending { it.lastModified() }
            .forEachIndexed { index, directory ->
                val tooOld = now - directory.lastModified() > MAX_AGE_MILLIS
                if (tooOld || index >= MAX_ENTRIES - 1) {
                    directory.deleteRecursively()
                }
            }
    }

    private fun safeFileName(fileName: String): String = fileName
        .replace(Regex("[^A-Za-z0-9._ -]"), "_")
        .trim()
        .ifBlank { "materi" }
        .take(MAX_FILE_NAME)

    private companion object {
        const val CACHE_DIRECTORY = "materials"
        const val FILE_PROVIDER_SUFFIX = ".fileprovider"
        const val MAX_FILE_NAME = 64
        const val MAX_ENTRIES = 10
        const val MAX_AGE_MILLIS = 24L * 60L * 60L * 1000L
    }
}
