package com.mamay.eduvark_newrepo.view.lecturer.materials

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.FileDeletionStatus
import com.mamay.eduvark_newrepo.domain.model.FileReplacementResult
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UploadPayload
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.CreateLinkMaterialUseCase
import com.mamay.eduvark_newrepo.domain.usecase.DeleteMaterialUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ReplaceMaterialFileUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UploadMaterialUseCase
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LecturerUploadTest {
    @get:Rule
    val directory = TemporaryFolder()
    private val store = ViewModelStore()
    private val sent = mutableListOf<UploadPayload>()
    private var refreshFailure: AppFailure? = null
    private var listGate: CompletableDeferred<Unit>? = null
    private var topicCalls = 0
    private var listCalls = 0
    private var linkCalls = 0
    private var linkFailure: AppFailure? = null
    private val material = Material(
        "m1", "topic", VarkType.VISUAL, "Materi", MaterialKind.FILE,
        "application/pdf", 3, null, null, null, null,
    )
    private val link = material.copy(
        id = "link", vark = VarkType.READ_WRITE, kind = MaterialKind.LINK,
        mime = null, sizeBytes = null, url = "https://example.org/modul",
    )
    private var stored = listOf(material)
    private var replacement = material.copy(sizeBytes = 42)
    private val unused = Proxy.newProxyInstance(
        TopicRepository::class.java.classLoader,
        arrayOf(TopicRepository::class.java),
    ) { _, method, _ -> error("Unexpected call to ${method.name}") } as TopicRepository

    private val repository = object : TopicRepository by unused {
        override suspend fun getLecturerTopic(topicId: String): Topic {
            topicCalls++
            return Topic("topic", "IBD", null, 1, TopicStatus.PUBLISHED, true)
        }

        override suspend fun listLecturerMaterials(topicId: String): List<Material> {
            listCalls++
            refreshFailure?.let { throw it }
            val snapshot = stored
            listGate?.let { gate -> withContext(NonCancellable) { gate.await() } }
            return snapshot
        }

        override suspend fun createLinkMaterial(
            topicId: String, title: String, vark: VarkType, url: String,
        ): Material {
            linkCalls++
            linkFailure?.let { throw it }
            stored = stored + link
            return link
        }

        override suspend fun uploadFileMaterial(
            topicId: String, title: String, vark: VarkType, payload: UploadPayload,
        ): Material {
            sent.add(payload)
            if (sent.size == 1) throw AppFailure.Network
            stored = stored + material
            return material
        }

        override suspend fun replaceMaterialFile(materialId: String, payload: UploadPayload): FileReplacementResult {
            assertEquals(material.id, materialId)
            sent.add(payload)
            stored = listOf(replacement)
            return FileReplacementResult(replacement, FileDeletionStatus.PENDING)
        }

        override suspend fun deleteMaterial(materialId: String): FileDeletionStatus {
            stored = stored.filterNot { it.id == materialId }
            return FileDeletionStatus.COMPLETED
        }
    }

    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    private fun viewModel() = ViewModelProvider(store, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val cache = SessionDataCache()
            return LecturerMaterialsViewModel(
                SavedStateHandle(mapOf("topicId" to "topic")),
                GetLecturerTopicUseCase(repository),
                GetLecturerMaterialsUseCase(repository),
                CreateLinkMaterialUseCase(repository, cache),
                UploadMaterialUseCase(repository, cache),
                DeleteMaterialUseCase(repository, cache),
                ReplaceMaterialFileUseCase(repository, cache),
            ) as T
        }
    }).get(LecturerMaterialsViewModel::class.java)

    private suspend fun pick() = snapshotUpload(directory.root, "modul.pdf", "application/pdf") {
        byteArrayOf(1, 2, 3).inputStream()
    }

    @Test
    fun rejectedUploadKeepsSnapshotButConfirmedUploadReleasesItEvenWhenRefreshFails() = runTest {
        stored = emptyList()
        val vm = viewModel()
        vm.selectFile { pick() }
        runCurrent()
        vm.upload("Materi", VarkType.VISUAL, "read")
        runCurrent()
        val retained = viewModel()
        assertSame(sent.single(), retained.state.value.pickedFile)
        assertEquals(AppFailure.Network.message, retained.state.value.actionError)
        assertEquals(1, sent.single().openStream().use { it.read() })
        assertEquals(1, listCalls)
        refreshFailure = AppFailure.Network
        retained.upload("Materi", VarkType.VISUAL, "read")
        runCurrent()
        assertEquals(listOf(material), retained.state.value.materials)
        assertEquals(2, listCalls)
        assertSame(sent.first(), sent.last())
        assertEquals(2, sent.size)
        assertNull(vm.state.value.actionError)
        assertNull(vm.state.value.pickedFile)
        assertThrows(IllegalStateException::class.java) { sent.first().openStream() }
        assertTrue(vm.state.value.refreshFailed)
        assertEquals(material.id, vm.state.value.lastCreatedId)
        refreshFailure = null
        retained.retryRefresh()
        runCurrent()
        assertFalse(vm.state.value.refreshFailed)
        assertEquals(listOf(material), retained.state.value.materials)
        assertEquals(1, topicCalls)
        assertEquals(3, listCalls)
        assertEquals(2, sent.size)
    }

    @Test
    fun confirmedLinkIsVisibleOnceAlongsideSameTitleWhenRefreshFails() = runTest {
        val previous = link.copy(id = "existing")
        stored = listOf(previous)
        val vm = viewModel()
        runCurrent()
        refreshFailure = AppFailure.Network
        val url = requireNotNull(link.url)
        vm.addLink(link.title, link.vark, url)
        vm.addLink(link.title, link.vark, url)
        runCurrent()
        assertEquals(listOf(previous, link), vm.state.value.materials)
        assertNull(vm.state.value.actionError)
        assertFalse(vm.state.value.isSaving)
        assertEquals(1, linkCalls)
        assertEquals(2, listCalls)
        assertTrue(vm.state.value.refreshFailed)
        assertEquals(link.id, vm.state.value.lastCreatedId)

        refreshFailure = null
        stored = listOf(link)
        vm.retryRefresh()
        vm.retryRefresh()
        runCurrent()
        assertEquals(listOf(link), vm.state.value.materials)
        assertFalse(vm.state.value.refreshFailed)
        assertEquals(1, topicCalls)
        assertEquals(3, listCalls)
        assertEquals(1, linkCalls)
    }

    @Test
    fun unconfirmedLinkDoesNotTriggerARefreshOrReportSuccess() = runTest {
        val vm = viewModel()
        runCurrent()
        linkFailure = AppFailure.Network
        vm.addLink(link.title, link.vark, requireNotNull(link.url))
        runCurrent()
        vm.retryRefresh()
        runCurrent()
        assertEquals(AppFailure.Network.message, vm.state.value.actionError)
        assertNull(vm.state.value.lastCreatedId)
        assertFalse(vm.state.value.refreshFailed)
        assertEquals(listOf(material), vm.state.value.materials)
        assertEquals(1, listCalls)
        assertEquals(1, linkCalls)
    }

    @Test
    fun lostAccessAfterCreateHidesTheListAndDoesNotRepeatThePost() = runTest {
        val vm = viewModel()
        runCurrent()
        refreshFailure = AppFailure.Api("FORBIDDEN", "Akses ditolak", 403)
        vm.addLink(link.title, link.vark, requireNotNull(link.url))
        runCurrent()
        assertNull(vm.state.value.topic)
        assertTrue(vm.state.value.materials.isEmpty())
        assertEquals("Akses ditolak", vm.state.value.error)
        assertFalse(vm.state.value.refreshFailed)
        assertEquals(1, linkCalls)
    }

    @Test
    fun delayedRefreshCannotRestoreAnItemDeletedAfterCreation() = runTest {
        val vm = viewModel()
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        listGate = gate
        vm.addLink(link.title, link.vark, requireNotNull(link.url))
        runCurrent()
        assertEquals(listOf(material, link), vm.state.value.materials)
        listGate = null
        refreshFailure = AppFailure.Network
        vm.delete(material.id)
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(link), vm.state.value.materials)
        assertTrue(vm.state.value.refreshFailed)
        assertEquals(3, listCalls)
    }

    @Test
    fun failedReselectionKeepsPreviousSelectionAndLeavingScreenReleasesCurrentFile() = runTest {
        val vm = viewModel()
        vm.selectFile { pick() }
        runCurrent()
        val old = requireNotNull(vm.state.value.pickedFile)
        vm.selectFile { throw AppFailure.UploadRead }
        runCurrent()
        assertEquals(FilePickState.FAILED, vm.state.value.filePick)
        assertNull(vm.state.value.actionError)
        assertSame(old, vm.state.value.pickedFile)
        assertEquals(1, old.openStream().use { it.read() })
        assertTrue(sent.isEmpty())
        vm.selectFile { pick() }
        runCurrent()
        assertEquals(FilePickState.SELECTED, vm.state.value.filePick)
        assertThrows(IllegalStateException::class.java) { old.openStream() }
        val selected = requireNotNull(vm.state.value.pickedFile)
        store.clear()
        assertThrows(IllegalStateException::class.java) { selected.openStream() }
    }

    @Test
    fun closingFormCancelsTheReadReleasesPriorFileAndDiscardsPickerErrors() = runTest {
        val vm = viewModel()
        vm.selectFile { pick() }
        runCurrent()
        val previous = requireNotNull(vm.state.value.pickedFile)
        vm.consumeFilePick()
        val gate = CompletableDeferred<Unit>()
        vm.selectFile {
            gate.await()
            pick()
        }
        runCurrent()
        assertEquals(FilePickState.READING, vm.state.value.filePick)
        vm.upload("Materi", VarkType.VISUAL, "read")
        vm.clearPickedFile()
        gate.complete(Unit)
        runCurrent()
        assertTrue(sent.isEmpty())
        assertThrows(IllegalStateException::class.java) { previous.openStream() }
        assertNull(vm.state.value.pickedFile)
        assertNull(vm.state.value.actionError)
        assertEquals(FilePickState.IDLE, vm.state.value.filePick)
    }

    @Test
    fun replacementForAnUnrelatedTopicIsNeverShownAfterARefreshFailure() = runTest {
        val vm = viewModel()
        runCurrent()
        replacement = material.copy(topicId = "other", sizeBytes = 42)
        refreshFailure = AppFailure.Network
        vm.replaceFile(material.id, "read") { pick() }
        runCurrent()
        assertEquals(listOf(material), vm.state.value.materials)
        assertEquals(1, sent.size)
    }

    @Test
    fun replacementIsSavingFromSelectionToCommitAndSendsOnlyOnce() = runTest {
        val vm = viewModel()
        runCurrent()
        val ready = CompletableDeferred<Unit>()
        vm.replaceFile(material.id, "read") {
            ready.await()
            pick()
        }
        runCurrent()
        assertTrue(viewModel().state.value.isSaving)
        vm.replaceFile(material.id, "read") { error("duplicate read") }
        refreshFailure = AppFailure.Network
        ready.complete(Unit)
        runCurrent()
        assertFalse(vm.state.value.isSaving)
        assertEquals(material.copy(sizeBytes = 42), vm.state.value.materials.single())
        assertTrue(vm.state.value.refreshFailed)
        assertNull(vm.state.value.actionError)
        assertEquals(FileDeletionStatus.PENDING, vm.state.value.fileDeletionNotice?.status)
        assertThrows(IllegalStateException::class.java) { sent.single().openStream() }
        refreshFailure = null
        vm.retryRefresh()
        runCurrent()
        assertFalse(vm.state.value.refreshFailed)
        assertEquals(FileDeletionStatus.PENDING, vm.state.value.fileDeletionNotice?.status)
        assertEquals(1, sent.size)
        assertEquals(3, listCalls)
    }
}
