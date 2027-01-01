package com.mamay.eduvark_newrepo.view.lecturer

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.core.network.NetworkModule
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.data.remote.ApiExecutor
import com.mamay.eduvark_newrepo.data.remote.dto.UpsertCaseRequest
import com.mamay.eduvark_newrepo.data.repository.CaseRepositoryImpl
import com.mamay.eduvark_newrepo.data.repository.TopicRepositoryImpl
import com.mamay.eduvark_newrepo.domain.usecase.CreateLinkMaterialUseCase
import com.mamay.eduvark_newrepo.domain.usecase.DeleteMaterialUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerMaterialsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerTopicUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ReplaceMaterialFileUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UploadMaterialUseCase
import com.mamay.eduvark_newrepo.domain.usecase.UpsertCaseUseCase
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import com.mamay.eduvark_newrepo.view.lecturer.cases.LecturerCaseScreen
import com.mamay.eduvark_newrepo.view.lecturer.cases.LecturerCaseViewModel
import com.mamay.eduvark_newrepo.view.lecturer.materials.LecturerMaterialsScreen
import com.mamay.eduvark_newrepo.view.lecturer.materials.LecturerMaterialsViewModel
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LecturerSaveInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val restoration = StateRestorationTester(compose)
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val cache = SessionDataCache()
    private val json = NetworkModule.provideJson()
    private val executor = ApiExecutor(json)
    private val handle = SavedStateHandle(mapOf("topicId" to "topic"))
    private val deadline = "2030-10-02T17:04:39.725Z"
    private val requests = CopyOnWriteArrayList<String>()
    private val saves = CopyOnWriteArrayList<UpsertCaseRequest>()
    private fun label(id: Int) = context.getString(id)

    // Run the screens through Retrofit and both repositories without contacting a server.
    private fun api(reply: (String) -> Pair<Int, String>) = NetworkModule.provideEduVarkApi(
        NetworkModule.provideRetrofit(json, OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath.substringAfter("/lecturer/topics/")
            val action = "${request.method} $path"
            requests += action
            if (action == "PUT topic/case") {
                val body = Buffer().also { requireNotNull(request.body).writeTo(it) }
                saves += json.decodeFromString<UpsertCaseRequest>(body.readUtf8())
            }
            val (code, body) = when (action) {
                "GET topic" -> 200 to """{"data":{"id":"topic","title":"IBD","sortOrder":1}}"""
                else -> reply(action)
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("Local response")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()),
    )

    private fun showCase(count: Int, failFirst: Boolean = false): LecturerCaseViewModel {
        val api = api { action ->
            when {
                action == "GET topic/materials" -> 200 to """{"data":[]}"""
                action == "GET topic/case" && failFirst && requests.size == 1 -> 503 to "{}"
                action == "GET topic/case" || action == "PUT topic/case" -> 200 to """
                    {"data":{"id":"case","topicId":"topic","theory":"Teori","instructions":"Soal",
                     "deadlineAt":"$deadline","submissionCount":$count}}
                """.trimIndent()
                else -> error("Unexpected request $action")
            }
        }
        val cases = CaseRepositoryImpl(api, executor, json)
        val topics = TopicRepositoryImpl(api, executor, json)
        val model = LecturerCaseViewModel(
            handle, GetLecturerCaseUseCase(cases, cache), GetLecturerTopicUseCase(topics),
            GetLecturerMaterialsUseCase(topics), UpsertCaseUseCase(cases, cache),
        )
        restoration.setContent {
            EduVarkTheme { LecturerCaseScreen(onBack = {}, onOpenSubmissions = {}, viewModel = model) }
        }
        compose.waitUntil(5_000) { !model.state.value.isLoading }
        return model
    }

    @Test
    fun failedReadNeverOffersCreationAndRetryRestoresTheLockedEditor() {
        val model = showCase(count = 1, failFirst = true)
        compose.onNodeWithText(label(R.string.lec_case_save)).assertDoesNotExist()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        compose.onNodeWithText(label(R.string.common_retry)).performClick()
        compose.waitUntil(5_000) { model.state.value.caseStudy != null }
        compose.onNodeWithText("00.04").assertIsNotEnabled()
        compose.onNodeWithText("3 Oktober 2030").assertIsNotEnabled()
        compose.onNodeWithText("Soal").performScrollTo().performTextReplacement("Koreksi")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Koreksi").assertExists()
        compose.onNodeWithText(label(R.string.lec_case_save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { saves.isNotEmpty() && !model.state.value.isSaving }
        assertEquals(UpsertCaseRequest("Teori", "Koreksi", deadline), saves.single())
        assertEquals(2, requests.count { it == "GET topic/case" })
    }

    @Test
    fun originalNonQuarterHourCanBeReselectedWithoutLosingPrecision() {
        val model = showCase(count = 0)
        compose.onNodeWithText("00.04").performScrollTo().performClick()
        compose.onNodeWithText("00.15").performScrollTo().performClick()
        compose.onNodeWithText("00.15").performScrollTo().performClick()
        compose.onNodeWithText("00.04").performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.lec_case_save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { saves.isNotEmpty() && !model.state.value.isSaving }
        assertEquals(deadline, saves.single().deadlineAt)
    }

    @Test
    fun anEditedWibTimeIsConvertedToUtcAcrossMidnight() {
        val model = showCase(count = 0)
        compose.onNodeWithText("00.04").performScrollTo().performClick()
        compose.onNodeWithText("00.15").performScrollTo().performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("00.15").assertExists()
        compose.onNodeWithText(label(R.string.lec_case_save)).performScrollTo().performClick()
        compose.waitUntil(5_000) { saves.isNotEmpty() && !model.state.value.isSaving }
        assertEquals("2030-10-02T17:15:00Z", saves.single().deadlineAt)
    }

    @Test
    fun confirmedLinkClosesTheFormAndOnlyTheListIsRetried() {
        val row = """{"id":"m1","topicId":"topic","vark":"VISUAL","title":"Diagram ER","kind":"LINK","url":"https://example.org/erd"}"""
        val api = api { action ->
            when (action) {
                "POST topic/materials/link" -> 201 to """{"data":$row}"""
                "GET topic/materials" -> when (requests.count { it == action }) {
                    1 -> 200 to """{"data":[]}"""
                    2 -> 503 to "{}"
                    else -> 200 to """{"data":[$row]}"""
                }
                else -> error("Unexpected request $action")
            }
        }
        val topics = TopicRepositoryImpl(api, executor, json)
        val model = LecturerMaterialsViewModel(
            handle, GetLecturerTopicUseCase(topics), GetLecturerMaterialsUseCase(topics),
            CreateLinkMaterialUseCase(topics, cache), UploadMaterialUseCase(topics, cache),
            DeleteMaterialUseCase(topics, cache), ReplaceMaterialFileUseCase(topics, cache),
        )
        restoration.setContent {
            EduVarkTheme { LecturerMaterialsScreen(onBack = {}, viewModel = model) }
        }
        compose.waitUntil(5_000) { !model.state.value.isLoading }
        val add = label(R.string.lec_material_link_add)
        compose.onAllNodesWithText(add)[0].performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.lec_material_source_upload)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.lec_material_source_link)).performClick()
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("Diagram ER")
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("https://example.org/erd")
        val save = label(R.string.lec_material_form_save_link)
        compose.onNodeWithText(save).performScrollTo().performClick()
        compose.waitUntil(5_000) { model.state.value.refreshFailed }
        compose.onNodeWithText(save).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.lec_material_saved_refresh_failed)).assertExists()
        compose.onAllNodesWithText("Diagram ER").assertCountEquals(1)
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(label(R.string.lec_material_retry)).performScrollTo().performClick()
        compose.waitUntil(5_000) { requests.size >= 5 }
        compose.onAllNodesWithText("Diagram ER").assertCountEquals(1)
        assertEquals(
            listOf("GET topic", "GET topic/materials", "POST topic/materials/link",
                "GET topic/materials", "GET topic/materials"),
            requests.toList(),
        )
        compose.onAllNodesWithText(add)[0].performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.lec_material_form_save_file)).assertExists()
    }
}
