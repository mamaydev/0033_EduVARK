package com.mamay.eduvark_newrepo.view.student.materials

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.Feedback
import com.mamay.eduvark_newrepo.domain.model.Material
import com.mamay.eduvark_newrepo.domain.model.MaterialKind
import com.mamay.eduvark_newrepo.domain.model.MaterialOpenFailure
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.repository.FeedbackRepository
import com.mamay.eduvark_newrepo.domain.repository.MaterialContentSource
import com.mamay.eduvark_newrepo.domain.repository.MaterialFileStore
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.DownloadMaterialContentUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetFeedbackUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialLinkTargetUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.SaveFeedbackUseCase
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StudentMaterialCardInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val videoAction get() = context.getString(R.string.st_material_video_play)
    private val opened = mutableListOf<String>()
    private val image = Material(
        "image", "topic", VarkType.VISUAL, "Diagram ERD", MaterialKind.FILE,
        "image/png", 42L * 1024, null, null, null, null,
    )
    private val link = image.copy(
        id = "reference", title = "Referensi", kind = MaterialKind.LINK, mime = null, sizeBytes = null,
    )

    @Test
    fun materialActionRemainsUsableBeforeTheStoredZeroArrives() {
        val feedback = CompletableDeferred<Feedback>()
        try {
            val model = show(image, loadFeedback = { feedback.await() })
            clickAndCheckAccess(model, context.getString(R.string.st_material_image_view), "file:image")
            compose.onNodeWithText(context.getString(R.string.st_material_feedback_title)).assertDoesNotExist()

            feedback.complete(Feedback(0, "recent"))
            compose.waitUntil(5_000) { model.state.value.feedback == 0 }
            val saved = context.getString(R.string.st_material_feedback_stored, 0)
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(saved))
            compose.onNodeWithText(saved).assertExists()
            assertEquals(MaterialOpenFailure.FORBIDDEN, model.state.value.openFailure)
        } finally {
            feedback.cancel()
        }
    }

    @Test
    fun failedFeedbackReadRequiresRetryBeforeTheStoredValueCanBeEdited() {
        var firstRead = true
        val model = show(image, loadFeedback = {
            if (firstRead) {
                firstRead = false
                throw AppFailure.Network
            }
            Feedback(71, "stored")
        })
        val retry = context.getString(R.string.common_retry)
        val save = context.getString(R.string.st_material_feedback_save)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(retry))
        compose.onNodeWithText(save).assertDoesNotExist()
        compose.onNodeWithText(retry).performClick()

        compose.waitUntil(5_000) { model.state.value.feedback == 71 }
        val stored = context.getString(R.string.st_material_feedback_stored, 71)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(stored))
        compose.onNodeWithText(stored).assertExists()
        compose.onNodeWithText(save).assertHasClickAction()
    }

    @Test
    fun primaryPngUsesTheImageActionAndKeepsTheFileAccessCheck() = checkImage(VarkType.VISUAL)

    @Test
    fun auralPngUsesTheImageAction() = checkImage(VarkType.AURAL)

    @Test
    fun readWritePngUsesTheImageAction() = checkImage(VarkType.READ_WRITE)

    @Test
    fun kinestheticPngUsesTheImageActionWithoutFeedback() {
        checkImage(VarkType.KINESTHETIC)
        compose.onNodeWithText(context.getString(R.string.st_material_feedback_title)).assertDoesNotExist()
    }

    private fun checkImage(vark: VarkType) {
        val model = show(link.copy(vark = vark), image.copy(vark = vark))
        checkNonPlaybackCard(vark, image.title)
        compose.onNodeWithText(context.getString(R.string.st_material_image_eyebrow)).assertExists()
        if (vark == VarkType.AURAL) {
            compose.onNodeWithText("image/png", substring = true).assertExists()
        }
        clickAndCheckAccess(model, context.getString(R.string.st_material_image_view), "file:image")
    }

    @Test
    fun externalLinkNeverOffersPlaybackAndKeepsTheLinkAccessCheck() = checkLink(VarkType.VISUAL)

    @Test
    fun auralLinkUsesTheLinkAction() = checkLink(VarkType.AURAL)

    @Test
    fun readWriteLinkUsesTheLinkAction() = checkLink(VarkType.READ_WRITE)

    private fun checkLink(vark: VarkType) {
        val model = show(link.copy(vark = vark))
        checkNonPlaybackCard(vark, link.title)
        compose.onNodeWithText(context.getString(R.string.st_material_video_meta_default)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.st_material_link_eyebrow)).assertExists()
        clickAndCheckAccess(model, context.getString(R.string.st_material_link_open), "link:reference")
    }

    private fun checkNonPlaybackCard(vark: VarkType, title: String) {
        compose.onNodeWithText(videoAction).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.st_material_video_eyebrow)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.st_material_audio_play)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.st_material_read_link)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.st_material_section_default)).assertExists()
        if (vark == VarkType.AURAL) {
            val category = context.getString(R.string.st_material_vark_aural)
            val topicBar = context.getString(R.string.st_material_topic_bar, "01", category)
            compose.onNodeWithText(topicBar.uppercase()).assertExists()
        }
        if (vark == VarkType.READ_WRITE) {
            compose.onNodeWithText(title).assertHasNoClickAction()
        } else {
            compose.onNodeWithText(title).assertHasClickAction()
        }
    }

    @Test
    fun auralAudioKeepsTheRecordingCard() {
        val model = show(image.copy(vark = VarkType.AURAL, id = "audio", mime = "audio/mpeg"))
        compose.onNodeWithText(context.getString(R.string.st_material_section_audio)).assertExists()
        clickAndCheckAccess(model, context.getString(R.string.st_material_audio_play), "file:audio")
    }

    @Test
    fun readWritePdfKeepsTheModuleLink() {
        val model = show(image.copy(vark = VarkType.READ_WRITE, id = "module", mime = "application/pdf"))
        compose.onNodeWithText(context.getString(R.string.st_material_section_read)).assertExists()
        compose.onNodeWithText(image.title).assertHasNoClickAction()
        clickAndCheckAccess(model, context.getString(R.string.st_material_read_link), "file:module")
    }

    @Test
    fun pdfOffersTheDocumentAction() {
        show(image.copy(mime = "application/pdf"))
        compose.onNodeWithText(videoAction).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.st_material_document_open)).assertHasClickAction()
    }

    @Test
    fun videoStillOffersPlayback() {
        show(image.copy(mime = "video/mp4"))
        compose.onNodeWithText(videoAction).assertHasClickAction()
    }

    @Test
    fun audioUsesTheAudioActionEvenOnAVisualTopic() {
        show(image.copy(mime = "audio/ogg"))
        compose.onNodeWithText(context.getString(R.string.st_material_audio_play)).assertHasClickAction()
    }

    @Test
    fun missingMimeUsesANeutralFileAction() {
        show(image.copy(mime = null))
        compose.onNodeWithText(context.getString(R.string.st_material_file_open)).assertHasClickAction()
    }

    private fun clickAndCheckAccess(model: StudentMaterialsViewModel, action: String, expected: String) {
        compose.onNodeWithText(action).performScrollTo().performClick()
        compose.waitUntil(5_000) { model.state.value.openFailure == MaterialOpenFailure.FORBIDDEN }
        assertEquals(listOf(expected), opened)
    }

    private fun show(
        vararg materials: Material,
        loadFeedback: suspend () -> Feedback = { Feedback(null, null) },
    ): StudentMaterialsViewModel {
        // Stop at the access check so a test never launches a viewer or browser.
        fun deny(request: String): Nothing {
            opened += request
            throw AppFailure.Api("FORBIDDEN", "Access denied", 403)
        }
        val topics = object : TopicRepository by unused<TopicRepository>() {
            override suspend fun getTopic(topicId: String) = Topic(topicId, "IBD", null, 1, TopicStatus.PUBLISHED, true)
            override suspend fun listMaterials(topicId: String) = materials.toList()
            override suspend fun getMaterialLinkTarget(materialId: String): String = deny("link:$materialId")
        }
        val auth = object : AuthRepository by unused<AuthRepository>() {
            override suspend fun me() =
                UserProfile("student", "123", "Student", UserRole.STUDENT, false, materials.first().vark)
        }
        val feedback = object : FeedbackRepository by unused<FeedbackRepository>() {
            override suspend fun getFeedback(topicId: String) = loadFeedback()
        }
        val content = object : MaterialContentSource {
            override suspend fun stream(materialId: String, target: OutputStream): Unit = deny("file:$materialId")
        }
        val store = object : MaterialFileStore {
            override suspend fun saveTempFile(
                materialId: String,
                fileName: String,
                mime: String,
                writeContent: suspend (OutputStream) -> Unit,
            ): String {
                writeContent(ByteArrayOutputStream())
                error("Access denial must prevent opening a file")
            }
        }
        val model = StudentMaterialsViewModel(
            SavedStateHandle(mapOf("topicId" to "topic")),
            GetTopicUseCase(topics), GetMaterialsUseCase(topics), GetMeUseCase(auth, SessionDataCache()),
            GetFeedbackUseCase(feedback), SaveFeedbackUseCase(feedback), DownloadMaterialContentUseCase(content),
            GetMaterialLinkTargetUseCase(topics), store,
        )
        compose.setContent {
            EduVarkTheme {
                StudentMaterialsScreen(onBack = {}, onOpenTopics = {}, onSessionExpired = {}, viewModel = model)
            }
        }
        compose.waitUntil(5_000) { !model.state.value.isLoading }
        return model
    }

    private inline fun <reified T : Any> unused(): T = requireNotNull(T::class.java.cast(
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("Unexpected call to ${method.name}")
        },
    ))
}
