package com.mamay.eduvark_newrepo.view.student.cases

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.core.text.P5TextRules
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenEvent
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenFailure
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.repository.MaterialFileStore
import com.mamay.eduvark_newrepo.domain.usecase.DownloadMaterialContentUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialLinkTargetUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetStudentCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.SubmitCaseUseCase
import com.mamay.eduvark_newrepo.view.student.materials.deniesTopicAccess
import com.mamay.eduvark_newrepo.view.student.materials.prepareMaterialOpen
import com.mamay.eduvark_newrepo.view.student.materials.toMaterialOpenFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    private var openJob: Job? = null
    private var submissionJob: Job? = null

    init {
        load()
    }

    fun load() {
        if (topicId.isBlank()) {
            _state.value = StudentCaseUiState(isLoading = false, error = "Topik tidak valid.")
            return
        }
        if (loadJob?.isActive == true || _state.value.isSubmitting || _state.value.sessionExpired) return
        openJob?.cancel()
        _state.value = StudentCaseUiState()
        loadJob = viewModelScope.launch {
            val caseStudy = try {
                getStudentCaseUseCase(topicId)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure.Api) {
                if (error.statusCode != 404 || error.code != "CASE_NOT_FOUND") {
                    if (error.accessDeniedOrNotFound) {
                        revokeAccess(error)
                        return@launch
                    }
                    _state.update { it.copy(error = error.message) }
                }
                null
            } catch (error: AppFailure) {
                _state.update { it.copy(error = error.message) }
                null
            } catch (error: Exception) {
                _state.update { it.copy(error = AppFailure.Unknown.message) }
                null
            }

            val topic = try {
                getTopicUseCase(topicId)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure.Api) {
                // A prefetched case cannot override a newer access decision for its topic.
                if (error.accessDeniedOrNotFound) {
                    revokeAccess(error)
                    return@launch
                }
                null
            } catch (error: Exception) {
                null
            }
            // Do not reapply the case after loading materials: a submission may already be final.
            _state.update {
                it.copy(
                    isLoading = topic == null || caseStudy == null,
                    isLoadingMaterials = true,
                    caseStudy = caseStudy,
                    topicTitle = topic?.title,
                    topicOrder = topic?.sortOrder,
                )
            }
            // Materi memiliki endpoint dan otorisasinya sendiri, termasuk jika studi kasus belum dibuat.
            fetchMaterials()
        }
    }

    private fun revokeAccess(error: AppFailure.Api) {
        loadJob?.cancel()
        openJob?.cancel()
        submissionJob?.cancel()
        getStudentCaseUseCase.invalidate(topicId)
        _state.value = StudentCaseUiState(
            isLoading = false,
            error = error.message,
            materialsFailed = true,
            sessionExpired = error.statusCode == 401,
        )
    }

    /** Coba lagi memuat materi pendukung tanpa menyembunyikan studi kasus. */
    fun reloadMaterials() {
        val current = _state.value
        if (current.isLoading || current.isLoadingMaterials || current.sessionExpired || topicId.isBlank()) return
        _state.update { it.copy(isLoadingMaterials = true) }
        loadJob = viewModelScope.launch { fetchMaterials() }
    }

    private suspend fun fetchMaterials() {
        try {
            val materials = getMaterialsUseCase(topicId)
            currentCoroutineContext().ensureActive()
            _state.update { it.copy(materials = materials, materialsFailed = false) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: AppFailure.Api) {
            currentCoroutineContext().ensureActive()
            if (error.statusCode == 401 || error.statusCode == 403 || error.code == "TOPIC_NOT_FOUND") {
                revokeAccess(error)
                return
            }
            _state.update {
                it.copy(
                    materials = emptyList(),
                    materialsFailed = error.statusCode != 404 || error.code != "MATERIAL_NOT_AVAILABLE",
                )
            }
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            _state.update { it.copy(materials = emptyList(), materialsFailed = true) }
        }
        _state.update { it.copy(isLoading = false, isLoadingMaterials = false) }
    }

    /**
     * Buka materi pendukung Kinesthetic dengan alur yang sama seperti layar materi
     * V/A/R: FILE diunduh via alamat tetap terautentikasi lalu dibuka dari berkas
     * sementara; LINK memakai tujuan yang baru diperiksa izinnya.
     */
    fun openMaterial(material: Material) {
        val current = _state.value
        if (current.isLoading || current.sessionExpired || current.openingMaterialId != null ||
            material !in current.materials
        ) return
        _state.update { it.copy(openingMaterialId = material.id, openFailure = null) }
        openJob = viewModelScope.launch {
            try {
                val event = prepareMaterialOpen(
                    material, materialFileStore, downloadMaterialContentUseCase, getMaterialLinkTargetUseCase,
                )
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(
                        openingMaterialId = null,
                        openEvent = event,
                        openFailure = if (event == null) MaterialOpenFailure.FORBIDDEN else null,
                    )
                }
            } catch (cancel: CancellationException) {
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(openingMaterialId = null) }
                throw cancel
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (error is AppFailure.Api && error.deniesTopicAccess) {
                    revokeAccess(error)
                    return@launch
                }
                _state.update { it.copy(openingMaterialId = null, openFailure = error.toMaterialOpenFailure()) }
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
        val current = _state.value
        if (current.isLoading || current.isSubmitting || current.sessionExpired ||
            current.caseStudy?.status != SubmissionStatus.BELUM_MENGUMPULKAN
        ) return
        // C1-04: pembersihan & satuan code point sama dengan backend & PostgreSQL.
        val trimmed = P5TextRules.normalizeAnswerText(answerText)
        if (!P5TextRules.isAnswerLengthValid(trimmed)) {
            _state.update {
                it.copy(submitError = "Jawaban harus 1–10.000 karakter.")
            }
            return
        }
        _state.update { it.copy(isSubmitting = true, submitError = null) }
        submissionJob = viewModelScope.launch {
            try {
                val result = submitCaseUseCase(topicId, trimmed)
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(
                        isSubmitting = false,
                        caseStudy = it.caseStudy?.copy(
                            status = result.status,
                            submittedAt = result.submittedAt,
                        ),
                    )
                }
            } catch (cancel: CancellationException) {
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(isSubmitting = false) }
                throw cancel
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (error is AppFailure.Api && error.accessDeniedOrNotFound) {
                    if (error.code == "CASE_NOT_FOUND" && error.statusCode == 404) {
                        getStudentCaseUseCase.invalidate(topicId)
                        _state.update { it.copy(isSubmitting = false, caseStudy = null) }
                    } else {
                        revokeAccess(error)
                    }
                    return@launch
                }
                _state.update {
                    it.copy(isSubmitting = false, submitError = (error as? AppFailure)?.message ?: "Gagal mengirim jawaban.")
                }
            }
        }
    }
}
