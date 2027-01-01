package com.mamay.eduvark_newrepo.data.repository

import com.mamay.eduvark_newrepo.core.network.EduVarkApi
import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.data.remote.dto.CreateTopicRequest
import com.mamay.eduvark_newrepo.data.remote.dto.LinkMaterialRequest
import com.mamay.eduvark_newrepo.data.remote.dto.MaterialDto
import com.mamay.eduvark_newrepo.data.remote.dto.MaterialResponse
import com.mamay.eduvark_newrepo.data.remote.dto.ReorderTopicsRequest
import com.mamay.eduvark_newrepo.data.remote.dto.TopicDto
import com.mamay.eduvark_newrepo.data.remote.dto.UpdateTopicRequest
import com.mamay.eduvark_newrepo.data.remote.toAppFailureOrNull
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.FileDeletionStatus
import com.mamay.eduvark_newrepo.domain.model.FileReplacementResult
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
import com.mamay.eduvark_newrepo.domain.model.StudentDashboard
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UploadPayload
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

@Singleton
class TopicRepositoryImpl @Inject constructor(
    private val api: EduVarkApi,
    private val executor: ApiExecutor,
    private val json: Json,
) : TopicRepository {

    override suspend fun getStudentDashboard(): StudentDashboard {
        val response = executor.execute { api.getStudentDashboard() }
        val data = response.data ?: throw AppFailure.Unknown
        val vark = VarkType.fromWire(data.vark) ?: throw AppFailure.Unknown
        return StudentDashboard(
            vark = vark,
            availableMaterials = data.availableMaterials,
            notCompletedMaterials = data.notCompletedMaterials,
        )
    }

    /**
     * FR-017: backend memakai pagination (default 20, maksimum 100 per halaman).
     * Dosen wajib melihat seluruh topik agar urutan yang dikirim saat reorder
     * memuat semua topik aktif (`TOPIC_ORDER_INCOMPLETE` bila tidak), dan
     * mahasiswa harus melihat urutan yang sama. Jadi ambil semua halaman
     * berurutan memakai `meta.total` sebagai batas.
     */
    override suspend fun listTopics(): List<Topic> {
        val topics = mutableListOf<Topic>()
        val seen = HashSet<String>()
        var total: Int? = null
        for (page in 1..MAX_TOPIC_PAGES) {
            val response = executor.execute {
                api.listTopics(page = page, pageSize = TOPIC_PAGE_SIZE)
            }
            val data = response.data ?: throw AppFailure.Unknown
            val meta = response.meta ?: throw AppFailure.Unknown
            val reportedTotal = meta.total ?: throw AppFailure.Unknown
            if (response.error != null || meta.page != page || meta.pageSize != TOPIC_PAGE_SIZE ||
                reportedTotal !in 0..(MAX_TOPIC_PAGES * TOPIC_PAGE_SIZE) ||
                (total != null && total != reportedTotal)
            ) throw AppFailure.Unknown
            total = reportedTotal
            if (data.size != minOf(TOPIC_PAGE_SIZE, total - topics.size)) throw AppFailure.Unknown
            for (row in data) {
                if (row.id.isBlank() || !seen.add(row.id.lowercase())) throw AppFailure.Unknown
                topics.add(row.toDomain())
            }
            if (topics.size == total) return topics
        }
        throw AppFailure.Unknown
    }

    override suspend fun getTopic(topicId: String): Topic {
        val response = executor.execute { api.getTopic(topicId) }
        val data = response.data ?: throw AppFailure.Unknown
        return data.toDomain()
    }

    override suspend fun getLecturerTopic(topicId: String): Topic {
        val response = executor.execute { api.getLecturerTopic(topicId) }
        val data = response.data ?: throw AppFailure.Unknown
        return data.toDomain()
    }

    override suspend fun listMaterials(topicId: String): List<Material> {
        val response = executor.execute { api.listMaterials(topicId) }
        return response.data.orEmpty().map { it.toDomain() }
    }

    override suspend fun listLecturerMaterials(topicId: String): List<Material> {
        val response = executor.execute { api.listLecturerMaterials(topicId) }
        if (response.error != null) throw AppFailure.Unknown
        return response.data?.map { it.toDomain(topicId) } ?: throw AppFailure.Unknown
    }

    override suspend fun downloadMaterialContent(materialId: String): ByteArray {
        return executor.execute { api.downloadMaterialContent(materialId).bytes() }
    }

    override suspend fun getMaterialLinkTarget(materialId: String): String {
        val response = executor.execute { api.getMaterialLinkTarget(materialId) }
        return response.data?.url?.takeIf { it.isNotBlank() } ?: throw AppFailure.Unknown
    }

    override suspend fun createTopic(title: String, description: String?): Topic {
        val response = executor.execute {
            api.createTopic(CreateTopicRequest(title = title, description = description))
        }
        val data = response.data ?: throw AppFailure.Unknown
        return data.toDomain()
    }

    override suspend fun updateTopic(
        topicId: String,
        title: String?,
        description: String?,
    ): Topic {
        val response = executor.execute {
            api.updateTopic(
                topicId = topicId,
                request = UpdateTopicRequest(
                    title = title,
                    // JsonNull (bukan null Kotlin) agar JSON memuat "description": null
                    // dan dosen dapat mengosongkan deskripsi secara eksplisit.
                    description = description?.let { JsonPrimitive(it) } ?: JsonNull,
                ),
            )
        }
        val data = response.data ?: throw AppFailure.Unknown
        return data.toDomain()
    }

    override suspend fun publishTopic(topicId: String): Topic {
        val response = executor.execute { api.publishTopic(topicId) }
        val data = response.data ?: throw AppFailure.Unknown
        return data.toDomain()
    }

    override suspend fun unpublishTopic(topicId: String): Topic {
        val response = executor.execute { api.unpublishTopic(topicId) }
        val data = response.data ?: throw AppFailure.Unknown
        return data.toDomain()
    }

    override suspend fun deleteTopic(topicId: String) {
        // Retrofit tidak melempar HttpException untuk Response<Unit>; non-2xx harus
        // diperiksa eksplisit agar penolakan (mis. TOPIC_HAS_ACADEMIC_DATA) tidak
        // tampak sukses di UI (FR-009 / perlindungan arsip).
        val response = executor.execute { api.deleteTopic(topicId) }
        response.toAppFailureOrNull(json)?.let { throw it }
    }

    override suspend fun reorderTopics(topicIds: List<String>) {
        // Sama seperti deleteTopic: kegagalan reorder tidak boleh ditelan diam-diam,
        // karena UI melakukan reorder optimistis dan harus memulihkan urutan server.
        val response = executor.execute {
            api.reorderTopics(ReorderTopicsRequest(topicIds))
        }
        response.toAppFailureOrNull(json)?.let { throw it }
    }

    override suspend fun createLinkMaterial(
        topicId: String,
        title: String,
        vark: VarkType,
        url: String,
    ): Material {
        val response = executor.execute {
            api.createLinkMaterial(
                topicId,
                LinkMaterialRequest(title = title, vark = vark.wireValue, url = url),
            )
        }
        return response.createdMaterial(topicId, vark, MaterialKind.LINK)
    }

    override suspend fun uploadFileMaterial(
        topicId: String,
        title: String,
        vark: VarkType,
        payload: UploadPayload,
    ): Material {
        val filePart = payload.toFilePart()
        val titleBody = title.toRequestBody("text/plain".toMediaType())
        val varkBody = vark.wireValue.toRequestBody("text/plain".toMediaType())

        val response = executor.executeUpload {
            api.uploadFileMaterial(topicId, filePart, titleBody, varkBody)
        }
        return response.createdMaterial(topicId, vark, MaterialKind.FILE)
    }

    private fun MaterialResponse.createdMaterial(topicId: String, vark: VarkType, kind: MaterialKind): Material {
        if (error != null) throw AppFailure.Unknown
        val material = data?.toDomain(topicId) ?: throw AppFailure.Unknown
        if (material.vark != vark || material.kind != kind) throw AppFailure.Unknown
        return material
    }

    override suspend fun deleteMaterial(materialId: String): FileDeletionStatus {
        val response = executor.execute { api.deleteMaterial(materialId) }
        response.toAppFailureOrNull(json)?.let { throw it }
        // Backend lama membalas 204 tanpa body: aksi hapus berhasil, tetapi status
        // fisik objek tidak dikirim sehingga diperlakukan UNKNOWN (bukan PENDING,
        // agar klien tidak menjanjikan percobaan ulang yang belum tentu ada).
        val wire = response.body()?.data?.fileDeletion
        return FileDeletionStatus.fromWire(wire)
    }

    override suspend fun replaceMaterialFile(
        materialId: String,
        payload: UploadPayload,
    ): FileReplacementResult {
        val response = executor.executeUpload {
            api.replaceMaterialFile(materialId, payload.toFilePart())
        }
        val data = response.data ?: throw AppFailure.Unknown
        if (response.error != null || !data.material.id.equals(materialId, ignoreCase = true) ||
            data.material.kind != MaterialKind.FILE.wireValue
        ) {
            throw AppFailure.Unknown
        }
        return FileReplacementResult(
            material = data.material.toDomain(),
            previousFileDeletion = FileDeletionStatus.fromWire(data.previousFileDeletion),
        )
    }

    private fun TopicDto.toDomain(): Topic {
        val status = TopicStatus.fromWire(status) ?: TopicStatus.DRAFT
        return Topic(
            id = id,
            title = title,
            description = description,
            sortOrder = sortOrder,
            status = status,
            materialAvailable = materialAvailable,
            caseAvailable = caseAvailable,
            availableVarkTypes = availableVarkTypes?.mapNotNull { VarkType.fromWire(it) },
        )
    }

    private fun MaterialDto.toDomain(expectedTopicId: String? = null): Material {
        if (expectedTopicId != null && (id.isBlank() || !topicId.equals(expectedTopicId, ignoreCase = true))) {
            throw AppFailure.Unknown
        }
        val parsedVark = VarkType.fromWire(vark) ?: throw AppFailure.Unknown
        val parsedKind = MaterialKind.fromWire(kind) ?: throw AppFailure.Unknown
        return Material(
            id = id,
            topicId = topicId,
            vark = parsedVark,
            title = title,
            kind = parsedKind,
            mime = mime,
            sizeBytes = sizeBytes,
            url = url,
            signedUrl = signedUrl,
            expiresAt = expiresAt,
            uploadedAt = uploadedAt,
            contentUrl = contentUrl,
            linkTargetUrl = linkTargetUrl,
        )
    }

    private companion object {
        const val TOPIC_PAGE_SIZE = 100
        const val MAX_TOPIC_PAGES = 100
    }
}
