package com.mamay.eduvark_newrepo.domain.usecase

import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.UploadPayload
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.MaterialContentSource
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import java.io.OutputStream
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

class GetStudentDashboardUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(forceRefresh: Boolean = false) = cache.getOrLoad(
        key = "student-dashboard",
        forceRefresh = forceRefresh,
        lookup = cache::lookupStudentDashboard,
        store = cache::putStudentDashboard,
        loader = { repository.getStudentDashboard() },
    )
}

class GetTopicsUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(forceRefresh: Boolean = false): List<Topic> = cache.getOrLoad(
        key = "topics",
        forceRefresh = forceRefresh,
        lookup = cache::lookupTopics,
        store = cache::putTopics,
        loader = { repository.listTopics() },
    )
}

class GetTopicUseCase @Inject constructor(
    private val repository: TopicRepository,
) {
    suspend operator fun invoke(topicId: String): Topic = repository.getTopic(topicId)
}

class GetLecturerTopicUseCase @Inject constructor(
    private val repository: TopicRepository,
) {
    suspend operator fun invoke(topicId: String): Topic =
        repository.getLecturerTopic(topicId)
}

class GetMaterialsUseCase @Inject constructor(
    private val repository: TopicRepository,
) {
    suspend operator fun invoke(topicId: String): List<Material> =
        repository.listMaterials(topicId)
}

class GetLecturerMaterialsUseCase @Inject constructor(
    private val repository: TopicRepository,
) {
    suspend operator fun invoke(topicId: String): List<Material> =
        repository.listLecturerMaterials(topicId)
}

class DownloadMaterialContentUseCase @Inject constructor(
    private val source: MaterialContentSource,
) {
    /** Streaming isi materi ke [target] tanpa menampung seluruh byte di memori. */
    suspend operator fun invoke(materialId: String, target: OutputStream) =
        source.stream(materialId, target)
}

class GetMaterialLinkTargetUseCase @Inject constructor(
    private val repository: TopicRepository,
) {
    suspend operator fun invoke(materialId: String): String =
        repository.getMaterialLinkTarget(materialId)
}

class CreateTopicUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(title: String, description: String?): Topic =
        repository.createTopic(title, description).also { cache.invalidateAll() }
}

class UpdateTopicUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        topicId: String,
        title: String?,
        description: String?,
    ): Topic = repository.updateTopic(topicId, title, description)
        .also { cache.invalidateAll() }
}

class PublishTopicUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(topicId: String): Topic =
        repository.publishTopic(topicId).also { cache.invalidateAll() }
}

class UnpublishTopicUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(topicId: String): Topic =
        repository.unpublishTopic(topicId).also { cache.invalidateAll() }
}

class DeleteTopicUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(topicId: String) =
        repository.deleteTopic(topicId).also { cache.invalidateAll() }
}

class ReorderTopicsUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(topicIds: List<String>) {
        try {
            repository.reorderTopics(topicIds)
        } finally {
            // A conflict or a lost response also leaves the cached order unconfirmed.
            if (currentCoroutineContext().isActive) cache.invalidateAll()
        }
    }
}

class CreateLinkMaterialUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        topicId: String,
        title: String,
        vark: VarkType,
        url: String,
    ): Material = repository.createLinkMaterial(topicId, title, vark, url)
        .also { cache.invalidateAll() }
}

class UploadMaterialUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(
        topicId: String,
        title: String,
        vark: VarkType,
        payload: UploadPayload,
    ): Material = repository.uploadFileMaterial(topicId, title, vark, payload)
        .also { cache.invalidateAll() }
}

class DeleteMaterialUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(materialId: String) =
        repository.deleteMaterial(materialId).also { cache.invalidateAll() }
}

class ReplaceMaterialFileUseCase @Inject constructor(
    private val repository: TopicRepository,
    private val cache: SessionDataCache,
) {
    suspend operator fun invoke(materialId: String, payload: UploadPayload) =
        repository.replaceMaterialFile(materialId, payload).also { cache.invalidateAll() }
}
