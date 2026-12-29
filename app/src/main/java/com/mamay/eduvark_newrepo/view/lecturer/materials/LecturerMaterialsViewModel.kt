package com.mamay.eduvark_newrepo.view.lecturer.materials

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.UploadPayload
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.usecase.CreateLinkMaterialUseCase
import com.mamay.eduvark_newrepo.domain.usecase.DeleteMaterialUseCase
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.model.FileDeletionStatus
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ReplaceMaterialFileUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UploadMaterialUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Pemberitahuan status fisik berkas setelah aksi materi berhasil. Teks berasal
 * dari resource agar setiap status dijelaskan sesuai janjinya: retry otomatis
 * HANYA untuk [FileDeletionStatus.PENDING].
 */
data class FileDeletionNotice(
    val status: FileDeletionStatus,
    @StringRes val titleRes: Int,
    @StringRes val messageRes: Int,
)

enum class FilePickState { IDLE, READING, SELECTED, FAILED }

data class LecturerMaterialsUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val filePick: FilePickState = FilePickState.IDLE,
    val pickedFile: UploadPayload? = null,
    val topic: Topic? = null,
    val materials: List<Material> = emptyList(),
    val lastCreatedId: String? = null,
    val refreshFailed: Boolean = false,
    val error: String? = null,
    val actionError: String? = null,
    /** Status fisik berkas terakhir; tidak pernah berarti aksi materi gagal. */
    val fileDeletionNotice: FileDeletionNotice? = null,
)

private const val MAX_TITLE_LENGTH = 200

private enum class FileDeletionAction { DELETE, REPLACE }

private fun fileDeletionNotice(
    status: FileDeletionStatus,
    action: FileDeletionAction,
): FileDeletionNotice? {
    val delete = action == FileDeletionAction.DELETE
    return when (status) {
        FileDeletionStatus.NONE,
        FileDeletionStatus.COMPLETED,
        -> null

        FileDeletionStatus.PENDING -> if (delete) {
            FileDeletionNotice(
                status = status,
                titleRes = R.string.lec_material_file_pending_title,
                messageRes = R.string.lec_material_file_pending_body,
            )
        } else {
            FileDeletionNotice(
                status = status,
                titleRes = R.string.lec_material_file_replace_pending_title,
                messageRes = R.string.lec_material_file_replace_pending_body,
            )
        }

        FileDeletionStatus.SKIPPED -> if (delete) {
            FileDeletionNotice(
                status = status,
                titleRes = R.string.lec_material_file_skipped_title,
                messageRes = R.string.lec_material_file_skipped_body,
            )
        } else {
            FileDeletionNotice(
                status = status,
                titleRes = R.string.lec_material_file_replace_skipped_title,
                messageRes = R.string.lec_material_file_replace_skipped_body,
            )
        }

        FileDeletionStatus.FAILED -> if (delete) {
            FileDeletionNotice(
                status = status,
                titleRes = R.string.lec_material_file_failed_title,
                messageRes = R.string.lec_material_file_failed_body,
            )
        } else {
            FileDeletionNotice(
                status = status,
                titleRes = R.string.lec_material_file_replace_failed_title,
                messageRes = R.string.lec_material_file_replace_failed_body,
            )
        }

        FileDeletionStatus.UNKNOWN -> if (delete) {
            FileDeletionNotice(
                status = status,
                titleRes = R.string.lec_material_file_unknown_title,
                messageRes = R.string.lec_material_file_unknown_body,
            )
        } else {
            FileDeletionNotice(
                status = status,
                titleRes = R.string.lec_material_file_replace_unknown_title,
                messageRes = R.string.lec_material_file_replace_unknown_body,
            )
        }
    }
}

@HiltViewModel
class LecturerMaterialsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getTopicUseCase: GetLecturerTopicUseCase,
    private val getMaterialsUseCase: GetLecturerMaterialsUseCase,
    private val createLinkMaterialUseCase: CreateLinkMaterialUseCase,
    private val uploadMaterialUseCase: UploadMaterialUseCase,
    private val deleteMaterialUseCase: DeleteMaterialUseCase,
    private val replaceMaterialFileUseCase: ReplaceMaterialFileUseCase,
) : ViewModel() {

    private val topicId: String = savedStateHandle.get<String>("topicId").orEmpty()

    private val _state = MutableStateFlow(LecturerMaterialsUiState())
    val state: StateFlow<LecturerMaterialsUiState> = _state.asStateFlow()
    private var fileRead: Job? = null
    private var refreshJob: Job? = null
    private var selection: PickedMaterialFile? = null

    init {
        load()
    }

    fun load() {
        if (topicId.isBlank()) {
            _state.value = LecturerMaterialsUiState(isLoading = false, error = "Topik tidak valid.")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val topic = getTopicUseCase(topicId)
                val materials = getMaterialsUseCase(topicId)
                _state.value = LecturerMaterialsUiState(
                    isLoading = false,
                    topic = topic,
                    materials = materials,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AppFailure) {
                _state.update { it.copy(isLoading = false, error = error.message) }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, error = "Terjadi kesalahan. Coba lagi.")
                }
            }
        }
    }

    fun addLink(title: String, vark: VarkType, url: String) {
        val cleanTitle = title.trim()
        validateTitle(cleanTitle)?.let { message ->
            _state.update { it.copy(actionError = message) }
            return
        }
        if (url.trim().isEmpty()) {
            _state.update { it.copy(actionError = "Judul dan URL wajib diisi.") }
            return
        }
        if (!url.trim().startsWith("https://")) {
            _state.update { it.copy(actionError = "URL harus menggunakan HTTPS.") }
            return
        }
        if (!beginSave()) return
        viewModelScope.launch {
            val created = try {
                createLinkMaterialUseCase(topicId, cleanTitle, vark, url.trim())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AppFailure) {
                _state.update { it.copy(isSaving = false, actionError = error.message) }
                return@launch
            } catch (error: Exception) {
                _state.update { it.copy(isSaving = false, actionError = "Gagal menambah materi.") }
                return@launch
            }
            onCreated(created)
        }
    }

    internal fun selectFile(read: suspend () -> PickedMaterialFile) {
        if (_state.value.isSaving || _state.value.filePick == FilePickState.READING) return
        fileRead = viewModelScope.launch {
            _state.update { it.copy(filePick = FilePickState.READING) }
            try {
                val file = read()
                selection?.close()
                selection = file
                _state.update { it.copy(filePick = FilePickState.SELECTED, pickedFile = file.payload) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update { it.copy(filePick = FilePickState.FAILED) }
            }
        }
    }

    fun consumeFilePick() {
        _state.update { it.copy(filePick = FilePickState.IDLE) }
    }

    fun clearPickedFile() {
        fileRead?.cancel()
        fileRead = null
        selection?.close()
        selection = null
        _state.update { it.copy(pickedFile = null, filePick = FilePickState.IDLE) }
    }

    override fun onCleared() {
        clearPickedFile()
    }

    fun upload(title: String, vark: VarkType, fileReadError: String) {
        val cleanTitle = title.trim()
        validateTitle(cleanTitle)?.let { message ->
            _state.update { it.copy(actionError = message) }
            return
        }
        if (_state.value.filePick == FilePickState.READING || selection == null || !beginSave()) return
        viewModelScope.launch {
            // Penutupan form tidak boleh mengganggu pengiriman atau retry yang berjalan.
            val file = selection ?: run {
                _state.update { it.copy(isSaving = false) }
                return@launch
            }
            selection = null
            val created = try {
                uploadMaterialUseCase(topicId, cleanTitle, vark, file.payload)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AppFailure) {
                val message = if (error is AppFailure.UploadRead) fileReadError else error.message
                _state.update { it.copy(isSaving = false, actionError = message) }
                return@launch
            } catch (error: Exception) {
                _state.update { it.copy(isSaving = false, actionError = "Gagal mengunggah materi.") }
                return@launch
            } finally {
                if (_state.value.pickedFile === file.payload) selection = file else file.close()
            }
            onCreated(created)
        }
    }

    fun delete(materialId: String) {
        if (!beginSave()) return
        viewModelScope.launch {
            val deletion = try {
                deleteMaterialUseCase(materialId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AppFailure) {
                _state.update { it.copy(isSaving = false, actionError = error.message) }
                return@launch
            } catch (error: Exception) {
                _state.update { it.copy(isSaving = false, actionError = "Gagal menghapus materi.") }
                return@launch
            }
            // Aksi materi sudah commit; hasil ini tidak boleh dibatalkan oleh
            // kegagalan pemuatan ulang daftar di bawah.
            _state.update {
                it.copy(
                    isSaving = false,
                    materials = it.materials.filterNot { item -> item.id == materialId },
                    fileDeletionNotice = fileDeletionNotice(deletion, FileDeletionAction.DELETE),
                )
            }
            refreshAfterCommittedChange()
        }
    }

    /**
     * Ganti berkas pada materi FILE yang sama. Bila penggantian berhasil tetapi
     * objek lama belum terhapus, berkas baru tetap aktif dan UI menjelaskan
     * status fisiknya sesuai hasil backend.
     */
    internal fun replaceFile(
        materialId: String,
        fileReadError: String,
        read: suspend () -> PickedMaterialFile,
    ) {
        if (!beginSave()) return
        viewModelScope.launch {
            val result = try {
                read().use { file -> replaceMaterialFileUseCase(materialId, file.payload) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AppFailure) {
                val message = if (error is AppFailure.UploadRead) fileReadError else error.message
                _state.update { it.copy(isSaving = false, actionError = message) }
                return@launch
            } catch (error: Exception) {
                _state.update { it.copy(isSaving = false, actionError = "Gagal mengganti berkas.") }
                return@launch
            }
            _state.update {
                it.copy(
                    isSaving = false,
                    materials = it.materials.map { item ->
                        val updated = result.material
                        if (item.id == materialId && item.topicId == updated.topicId && item.vark == updated.vark) {
                            updated
                        } else item
                    },
                    fileDeletionNotice = fileDeletionNotice(
                        result.previousFileDeletion,
                        FileDeletionAction.REPLACE,
                    ),
                )
            }
            refreshAfterCommittedChange()
        }
    }

    fun clearFileDeletionNotice() {
        _state.update { it.copy(fileDeletionNotice = null) }
    }

    private fun validateTitle(title: String): String? = when {
        title.isEmpty() -> "Judul materi wajib diisi."
        title.length > MAX_TITLE_LENGTH ->
            "Judul materi maksimal $MAX_TITLE_LENGTH karakter."

        else -> null
    }

    private fun beginSave(): Boolean {
        if (_state.value.isSaving || _state.value.topic == null) return false
        _state.update { it.copy(isSaving = true, actionError = null) }
        return true
    }

    private fun onCreated(material: Material) {
        clearPickedFile()
        _state.update {
            it.copy(
                isSaving = false,
                lastCreatedId = material.id,
                materials = it.materials.filterNot { item -> item.id == material.id } + material,
            )
        }
        refreshAfterCommittedChange()
    }

    fun retryRefresh() {
        if (_state.value.refreshFailed && !_state.value.isSaving) refreshAfterCommittedChange()
    }

    /** Hanya GET daftar. Respons lama tidak boleh menimpa aksi yang lebih baru. */
    private fun refreshAfterCommittedChange() {
        refreshJob?.cancel()
        _state.update { it.copy(refreshFailed = false) }
        refreshJob = viewModelScope.launch {
            try {
                val materials = getMaterialsUseCase(topicId)
                ensureActive()
                _state.update { it.copy(materials = materials) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                if (error is AppFailure.Api && error.accessDeniedOrNotFound) {
                    _state.update { it.copy(topic = null, materials = emptyList(), error = error.message) }
                } else {
                    _state.update { it.copy(refreshFailed = true) }
                }
            }
        }
    }
}
