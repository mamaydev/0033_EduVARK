package com.mamay.eduvark_newrepo.view.student.materials

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenEvent
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenFailure
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.MaterialFileStore
import com.mamay.eduvark_newrepo.domain.usecase.DownloadMaterialContentUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetFeedbackUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialLinkTargetUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.SaveFeedbackUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

data class StudentMaterialsUiState(
    val isLoading: Boolean = true,
    val topic: Topic? = null,
    val materials: List<Material> = emptyList(),
    val activeVark: VarkType? = null,
    val isLoadingFeedback: Boolean = false,
    /** A successful read with no prior value still allows the first submission. */
    val feedbackLoaded: Boolean = false,
    val feedback: Int? = null,
    val feedbackUpdatedAt: String? = null,
    val isSavingFeedback: Boolean = false,
    val feedbackError: String? = null,
    val error: String? = null,
    /** ID materi yang sedang diunduh/dibuka; null berarti tidak ada proses. */
    val openingMaterialId: String? = null,
    /** Aksi buka materi yang menunggu dieksekusi UI. */
    val openEvent: MaterialOpenEvent? = null,
    /** Kegagalan membuka materi yang perlu ditampilkan ke pengguna. */
    val openFailure: MaterialOpenFailure? = null,
    /** Sesi berakhir saat membuka materi: UI harus kembali ke Login. */
    val sessionExpired: Boolean = false,
)

@HiltViewModel
class StudentMaterialsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getTopicUseCase: GetTopicUseCase,
    private val getMaterialsUseCase: GetMaterialsUseCase,
    private val getMeUseCase: GetMeUseCase,
    private val getFeedbackUseCase: GetFeedbackUseCase,
    private val saveFeedbackUseCase: SaveFeedbackUseCase,
    private val downloadMaterialContentUseCase: DownloadMaterialContentUseCase,
    private val getMaterialLinkTargetUseCase: GetMaterialLinkTargetUseCase,
    private val materialFileStore: MaterialFileStore,
) : ViewModel() {

    private val topicId: String = savedStateHandle.get<String>("topicId").orEmpty()

    private val _state = MutableStateFlow(StudentMaterialsUiState())
    val state: StateFlow<StudentMaterialsUiState> = _state.asStateFlow()
    private var loadJob: Job? = null
    private var openJob: Job? = null
    private var saveJob: Job? = null

    init {
        load()
    }

    fun load() {
        if (topicId.isBlank()) {
            _state.value = StudentMaterialsUiState(isLoading = false, error = "Topik tidak valid.")
            return
        }
        if (loadJob?.isActive == true || _state.value.isSavingFeedback) return
        openJob?.cancel()
        _state.value = StudentMaterialsUiState()
        loadJob = viewModelScope.launch {
            try {
                // Both endpoints enforce topic access. Resolve topic errors first and
                // cancel the materials request if the topic cannot be opened.
                val (topic, materials) = supervisorScope {
                    val pendingMaterials = async {
                        try {
                            getMaterialsUseCase(topicId)
                        } catch (error: AppFailure.Api) {
                            if (error.code == "MATERIAL_NOT_AVAILABLE") emptyList() else throw error
                        }
                    }
                    getTopicUseCase(topicId) to pendingMaterials.await()
                }
                val vark = getMeUseCase().activeVark
                val needsFeedback = vark != null && vark != VarkType.KINESTHETIC && materials.isNotEmpty()
                currentCoroutineContext().ensureActive()
                _state.value = StudentMaterialsUiState(
                    isLoading = false,
                    topic = topic,
                    materials = materials,
                    activeVark = vark,
                    isLoadingFeedback = needsFeedback,
                )
                if (needsFeedback) loadFeedback()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure) {
                currentCoroutineContext().ensureActive()
                _state.value = StudentMaterialsUiState(
                    isLoading = false,
                    error = error.message,
                    sessionExpired = error is AppFailure.Api && error.statusCode == 401,
                )
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                _state.value = StudentMaterialsUiState(isLoading = false, error = AppFailure.Unknown.message)
            }
        }
    }

    private suspend fun loadFeedback() {
        try {
            val stored = getFeedbackUseCase(topicId)
            currentCoroutineContext().ensureActive()
            _state.update {
                it.copy(
                    isLoadingFeedback = false,
                    feedbackLoaded = true,
                    feedback = stored.value,
                    feedbackUpdatedAt = stored.updatedAt,
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            feedbackFailed(error as? AppFailure ?: AppFailure.Unknown)
        }
    }

    private fun revokeAccess(error: AppFailure.Api) {
        loadJob?.cancel()
        openJob?.cancel()
        saveJob?.cancel()
        _state.value = StudentMaterialsUiState(
            isLoading = false,
            error = error.message,
            sessionExpired = error.statusCode == 401,
        )
    }

    private fun feedbackFailed(error: AppFailure) {
        when {
            error is AppFailure.Api && error.deniesTopicAccess -> revokeAccess(error)
            error is AppFailure.Api && error.code == "MATERIAL_NOT_AVAILABLE" -> {
                openJob?.cancel()
                _state.update { StudentMaterialsUiState(isLoading = false, topic = it.topic, activeVark = it.activeVark) }
            }
            else -> _state.update {
                it.copy(isLoadingFeedback = false, isSavingFeedback = false, feedbackError = error.message)
            }
        }
    }

    /**
     * Buka materi: berkas diunduh ulang lewat alamat tetap terautentikasi lalu
     * dibuka dari berkas sementara; tautan eksternal memakai tujuan yang baru
     * diperiksa izinnya. Tidak ada isi materi yang dipakai ulang antar-percobaan.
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

    /** Aplikasi penampil tidak tersedia/gagal dibuka setelah unduhan berhasil. */
    fun onOpenDispatchFailed() {
        _state.update {
            it.copy(openFailure = MaterialOpenFailure.GENERIC)
        }
    }

    fun onOpenFailureDismissed() {
        _state.update { it.copy(openFailure = null) }
    }

    fun onSessionExpiredHandled() {
        _state.update { it.copy(sessionExpired = false) }
    }

    fun saveFeedback(value: Int) {
        val current = _state.value
        if (current.isLoading || current.isLoadingFeedback || current.isSavingFeedback || current.sessionExpired) return
        val vark = current.activeVark
        if (vark == null || vark == VarkType.KINESTHETIC) {
            _state.update {
                it.copy(feedbackError = "Feedback hanya tersedia untuk Visual, Audio, dan Read/Write.")
            }
            return
        }
        if (!current.feedbackLoaded || current.materials.isEmpty()) return
        _state.update { it.copy(isSavingFeedback = true, feedbackError = null) }
        saveJob = viewModelScope.launch {
            try {
                val feedback = saveFeedbackUseCase(topicId, value.coerceIn(0, 100))
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(
                        isSavingFeedback = false,
                        feedback = feedback.value,
                        feedbackUpdatedAt = feedback.updatedAt,
                        feedbackError = null,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: AppFailure) {
                currentCoroutineContext().ensureActive()
                feedbackFailed(error)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(
                        isSavingFeedback = false,
                        feedbackError = "Gagal menyimpan feedback.",
                    )
                }
            }
        }
    }
}
