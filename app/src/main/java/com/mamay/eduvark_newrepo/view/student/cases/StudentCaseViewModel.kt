package com.mamay.eduvark_newrepo.view.student.cases

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.core.text.P5TextRules
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenEvent
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenFailure
import com.mamay.eduvark_newrepo.domain.repository.MaterialFileStore
import com.mamay.eduvark_newrepo.domain.usecase.DownloadMaterialContentUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialLinkTargetUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetStudentCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.SubmitCaseUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StudentCaseUiState(
    val isLoading: Boolean = true,
    val caseStudy: CaseStudy? = null,
    val topicTitle: String? = null,
    val topicOrder: Int? = null,
    val materials: List<Material> = emptyList(),
    val isLoadingMaterials: Boolean = false,
    /**
     * C1-03: kegagalan memuat materi pendukung harus bisa dibedakan dari
     * kondisi "materi memang belum tersedia". Jangan digabung jadi empty list.
     */
    val materialsFailed: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: String? = null,
    val submitError: String? = null,
    /** ID materi pendukung yang sedang diunduh/dibuka. */
    val openingMaterialId: String? = null,
    /** Aksi buka materi yang menunggu dieksekusi UI. */
    val openEvent: MaterialOpenEvent? = null,
    /** Kegagalan membuka materi pendukung (403/404 take-down, jaringan, server). */
    val openFailure: MaterialOpenFailure? = null,
    /** Sesi berakhir saat membuka materi: UI harus kembali ke Login. */
    val sessionExpired: Boolean = false,
)

@HiltViewModel
class StudentCaseViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getStudentCaseUseCase: GetStudentCaseUseCase,
    private val getTopicUseCase: GetTopicUseCase,
    private val getMaterialsUseCase: GetMaterialsUseCase,
    private val submitCaseUseCase: SubmitCaseUseCase,
    private val downloadMaterialContentUseCase: DownloadMaterialContentUseCase,
    private val getMaterialLinkTargetUseCase: GetMaterialLinkTargetUseCase,
    private val materialFileStore: MaterialFileStore,
) : ViewModel() {

    private val topicId: String = savedStateHandle.get<String>("topicId").orEmpty()

    private val _state = MutableStateFlow(StudentCaseUiState())
    val state: StateFlow<StudentCaseUiState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        if (topicId.isBlank()) {
            _state.value = StudentCaseUiState(isLoading = false, error = "Topik tidak valid.")
            return
        }
        if (loadJob?.isActive == true || _state.value.isLoadingMaterials) return
        _state.update { it.copy(isLoading = true, caseStudy = null, error = null, submitError = null) }
        loadJob = viewModelScope.launch {
            val caseStudy = try {
                getStudentCaseUseCase(topicId)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure.Api) {
                if (error.statusCode != 404 || error.code != "CASE_NOT_FOUND") {
                    _state.update {
                        it.copy(error = error.message, sessionExpired = error.statusCode == 401)
                    }
                }
                null
            } catch (error: AppFailure) {
                _state.update { it.copy(error = error.message) }
                null
            } catch (error: Exception) {
                _state.update { it.copy(error = AppFailure.Unknown.message) }
                null
            }

            if (_state.value.sessionExpired) {
                _state.update { it.copy(isLoading = false, materials = emptyList()) }
                return@launch
            }
            val topic = try {
                getTopicUseCase(topicId)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                null
            }
            // Materi memiliki endpoint dan otorisasinya sendiri, termasuk jika studi kasus belum dibuat.
            fetchMaterials()
            _state.update {
                it.copy(
                    isLoading = false,
                    caseStudy = if (it.sessionExpired) null else caseStudy,
                    topicTitle = topic?.title,
                    topicOrder = topic?.sortOrder,
                )
            }
        }
    }

    /** Coba lagi memuat materi pendukung tanpa menyembunyikan studi kasus. */
    fun reloadMaterials() {
        val current = _state.value
        if (current.isLoading || current.isLoadingMaterials || topicId.isBlank()) return
        _state.update { it.copy(isLoadingMaterials = true) }
        viewModelScope.launch { fetchMaterials() }
    }

    private suspend fun fetchMaterials() {
        try {
            val materials = getMaterialsUseCase(topicId)
            _state.update { it.copy(materials = materials, materialsFailed = false) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: AppFailure.Api) {
            _state.update {
                it.copy(
                    materials = emptyList(),
                    materialsFailed = error.statusCode != 404 || error.code != "MATERIAL_NOT_AVAILABLE",
                    sessionExpired = it.sessionExpired || error.statusCode == 401,
                )
            }
        } catch (error: Exception) {
            _state.update { it.copy(materials = emptyList(), materialsFailed = true) }
        } finally {
            _state.update { it.copy(isLoadingMaterials = false) }
        }
    }

    /**
     * Buka materi pendukung Kinesthetic dengan alur yang sama seperti layar materi
     * V/A/R: FILE diunduh via alamat tetap terautentikasi lalu dibuka dari berkas
     * sementara; LINK memakai tujuan yang baru diperiksa izinnya.
     */
    fun openMaterial(material: Material) {
        if (_state.value.openingMaterialId != null) return
        viewModelScope.launch {
            _state.update {
                it.copy(openingMaterialId = material.id, openFailure = null)
            }
            try {
                when (material.kind) {
                    MaterialKind.FILE -> {
                        val mime = material.mime ?: DEFAULT_MIME
                        val contentUri = materialFileStore.saveTempFile(
                            materialId = material.id,
                            fileName = tempFileName(material, mime),
                            mime = mime,
                        ) { output ->
                            downloadMaterialContentUseCase(material.id, output)
                        }
                        _state.update {
                            it.copy(
                                openingMaterialId = null,
                                openEvent = MaterialOpenEvent.OpenFile(contentUri, mime),
                            )
                        }
                    }

                    MaterialKind.LINK -> {
                        val url = getMaterialLinkTargetUseCase(material.id)
                        _state.update {
                            if (url.startsWith("https://", ignoreCase = true)) {
                                it.copy(
                                    openingMaterialId = null,
                                    openEvent = MaterialOpenEvent.OpenExternal(url),
                                )
                            } else {
                                it.copy(
                                    openingMaterialId = null,
                                    openFailure = MaterialOpenFailure.FORBIDDEN,
                                )
                            }
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                _state.update { it.copy(openingMaterialId = null) }
                throw cancel
            } catch (error: AppFailure.Api) {
                _state.update {
                    it.copy(
                        openingMaterialId = null,
                        sessionExpired = error.statusCode == 401 || it.sessionExpired,
                        openFailure = if (error.statusCode == 401) {
                            null
                        } else if (error.statusCode == 403 || error.statusCode == 404) {
                            MaterialOpenFailure.FORBIDDEN
                        } else {
                            MaterialOpenFailure.GENERIC
                        },
                    )
                }
            } catch (error: AppFailure.Network) {
                _state.update {
                    it.copy(
                        openingMaterialId = null,
                        openFailure = MaterialOpenFailure.NETWORK,
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        openingMaterialId = null,
                        openFailure = MaterialOpenFailure.GENERIC,
                    )
                }
            }
        }
    }

    fun onOpenEventConsumed() {
        _state.update { it.copy(openEvent = null) }
    }

    fun onOpenDispatchFailed() {
        _state.update { it.copy(openFailure = MaterialOpenFailure.GENERIC) }
    }

    fun onSessionExpiredHandled() {
        _state.update { it.copy(sessionExpired = false) }
    }

    fun submit(answerText: String) {
        // C1-04: pembersihan & satuan code point sama dengan backend & PostgreSQL.
        val trimmed = P5TextRules.normalizeAnswerText(answerText)
        if (!P5TextRules.isAnswerLengthValid(trimmed)) {
            _state.update {
                it.copy(submitError = "Jawaban harus 1–10.000 karakter.")
            }
            return
        }
        if (_state.value.isSubmitting) return

        viewModelScope.launch {
            _state.update { it.copy(isSubmitting = true, submitError = null) }
            try {
                val result = submitCaseUseCase(topicId, trimmed)
                val current = _state.value.caseStudy
                _state.update {
                    it.copy(
                        isSubmitting = false,
                        caseStudy = current?.copy(
                            status = result.status,
                            submittedAt = result.submittedAt,
                        ),
                    )
                }
            } catch (error: AppFailure) {
                _state.update {
                    it.copy(isSubmitting = false, submitError = error.message)
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isSubmitting = false, submitError = "Gagal mengirim jawaban.")
                }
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

    private companion object {
        const val DEFAULT_MIME = "application/octet-stream"
        const val MAX_FILE_NAME_BASE = 60
    }
}
