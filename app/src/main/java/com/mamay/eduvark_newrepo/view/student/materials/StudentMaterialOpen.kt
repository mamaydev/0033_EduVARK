package com.mamay.eduvark_newrepo.view.student.materials

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenEvent
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenFailure
import com.mamay.eduvark_newrepo.domain.repository.MaterialFileStore
import com.mamay.eduvark_newrepo.domain.usecase.DownloadMaterialContentUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialLinkTargetUseCase

private const val DEFAULT_MIME = "application/octet-stream"
private const val MAX_FILE_NAME_BASE = 60

/** FR-015: setiap percobaan harus meminta berkas atau tujuan tautan baru melalui API. */
internal suspend fun prepareMaterialOpen(
    material: Material,
    fileStore: MaterialFileStore,
    download: DownloadMaterialContentUseCase,
    getLink: GetMaterialLinkTargetUseCase,
): MaterialOpenEvent? = when (material.kind) {
    MaterialKind.FILE -> {
        val mime = material.mime ?: DEFAULT_MIME
        val contentUri = fileStore.saveTempFile(
            materialId = material.id,
            fileName = tempFileName(material, mime),
            mime = mime,
        ) { output -> download(material.id, output) }
        MaterialOpenEvent.OpenFile(contentUri, mime)
    }
    MaterialKind.LINK -> {
        val url = getLink(material.id)
        if (url.startsWith("https://", ignoreCase = true)) MaterialOpenEvent.OpenExternal(url) else null
    }
}

// Penolakan satu berkas atau tautan tidak selalu mencabut akses ke seluruh topik.
internal val AppFailure.Api.deniesTopicAccess: Boolean
    get() = statusCode == 401 || code == "TOPIC_NOT_FOUND" || (statusCode == 403 && code == "NOT_ENROLLED")

internal fun Exception.toMaterialOpenFailure(): MaterialOpenFailure = when {
    this is AppFailure.Api && accessDeniedOrNotFound -> MaterialOpenFailure.FORBIDDEN
    this is AppFailure.Network -> MaterialOpenFailure.NETWORK
    else -> MaterialOpenFailure.GENERIC
}

@Composable
internal fun MaterialOpenEffect(
    event: MaterialOpenEvent?,
    currentEvent: () -> MaterialOpenEvent?,
    onDispatchFailed: () -> Unit,
    onConsumed: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(event) {
        if (event == null || currentEvent() !== event) return@LaunchedEffect
        try {
            val intent = when (event) {
                is MaterialOpenEvent.OpenFile -> Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(event.contentUri.toUri(), event.mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                is MaterialOpenEvent.OpenExternal -> Intent(Intent.ACTION_VIEW, event.url.toUri())
            }
            context.startActivity(intent)
        } catch (error: ActivityNotFoundException) {
            onDispatchFailed()
        } finally {
            onConsumed()
        }
    }
}

private fun tempFileName(material: Material, mime: String): String {
    val base = material.title
        .trim()
        .take(MAX_FILE_NAME_BASE)
        .ifBlank { "materi" }
        .trimEnd('.')
    return base + "." + extensionFor(mime)
}

private fun extensionFor(mime: String): String = when (mime) {
    "application/pdf" -> "pdf"
    "image/png" -> "png"
    "image/jpeg" -> "jpg"
    "image/gif" -> "gif"
    "audio/mpeg" -> "mp3"
    "audio/mp4" -> "m4a"
    "audio/wav" -> "wav"
    "audio/ogg" -> "ogg"
    "video/mp4" -> "mp4"
    "video/webm" -> "webm"
    else -> "bin"
}
