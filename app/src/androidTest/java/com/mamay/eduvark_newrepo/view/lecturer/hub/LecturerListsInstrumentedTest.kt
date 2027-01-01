package com.mamay.eduvark_newrepo.view.lecturer.hub

import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.CaseSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.KinestheticAnalytics
import com.mamay.eduvark_newrepo.domain.model.StudentFeedback
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicAnalytics
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AnalyticsRepository
import com.mamay.eduvark_newrepo.domain.repository.AssessmentRepository
import com.mamay.eduvark_newrepo.domain.repository.CaseRepository
import com.mamay.eduvark_newrepo.domain.repository.TopicRepository
import com.mamay.eduvark_newrepo.domain.usecase.GetLecturerCaseUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicAnalyticsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.GetTopicsUseCase
import com.mamay.eduvark_newrepo.domain.usecase.ListCaseSubmissionsUseCase
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import com.mamay.eduvark_newrepo.view.lecturer.analytics.LecturerAnalyticsScreen
import com.mamay.eduvark_newrepo.view.lecturer.analytics.LecturerAnalyticsViewModel
import com.mamay.eduvark_newrepo.view.lecturer.assessments.LecturerSubmissionsScreen
import com.mamay.eduvark_newrepo.view.lecturer.assessments.LecturerSubmissionsViewModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LecturerListsInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun label(id: Int) = context.getString(id)
    private fun list() = compose.onNode(hasScrollToIndexAction())

    @Test
    fun gradingWaitsForTheLastTopicBeforeOpeningItsEditor() {
        val gate = CompletableDeferred<Unit>()
        val cache = SessionDataCache()
        cache.putTopics((1..500).map {
            Topic("topic-$it", "IBD $it", null, it, TopicStatus.PUBLISHED, true)
        })
        val cases = object : CaseRepository by unused<CaseRepository>() {
            override suspend fun getLecturerCase(topicId: String): CaseStudy? {
                if (topicId == "topic-500") gate.await()
                return null
            }
        }
        val model = LecturerHubViewModel(
            GetTopicsUseCase(unused<TopicRepository>(), cache),
            GetLecturerCaseUseCase(cases, cache),
        )
        val opened = mutableListOf<String>()
        compose.setContent {
            EduVarkTheme {
                LecturerHubScreen(
                    mode = LecturerHubMode.GRADING,
                    onBack = {},
                    onOpenCase = { opened.add(it) },
                    viewModel = model,
                )
            }
        }
        try {
            compose.onNodeWithText(label(R.string.lec_hub_headline_grading)).assertExists()
            compose.onNodeWithText("IBD 500").assertDoesNotExist()
            list().performScrollToKey("topic-500")
            compose.onNodeWithText("IBD 500").assertIsDisplayed().performClick()
            compose.onNodeWithText("IBD 500").performClick()
            compose.runOnIdle { assertEquals(emptyList<String>(), opened) }
        } finally {
            gate.complete(Unit)
        }
        compose.runOnIdle { assertEquals(listOf("topic-500"), opened) }
        compose.onNodeWithText(label(R.string.lec_hub_status_case_loading)).assertDoesNotExist()
    }

    @Test
    fun submissionsKeepMissingStudentsSeparateFromZeroGradesWhenFiltered() {
        val repository = object : AssessmentRepository by unused<AssessmentRepository>() {
            override suspend fun listCaseSubmissions(caseId: String) = (1..500).map {
                val graded = it == 500
                CaseSubmissionSummary(
                    studentId = "student-$it",
                    fullName = "IBD $it",
                    loginId = it.toString().padStart(10, '0'),
                    submissionId = if (graded) "submission-500" else null,
                    submittedAt = if (graded) "2026-12-31T17:00:00Z" else null,
                    status = if (graded) SubmissionStatus.SUDAH_DINILAI else SubmissionStatus.BELUM_MENGUMPULKAN,
                    score = if (graded) 0 else null,
                )
            }
        }
        val model = LecturerSubmissionsViewModel(
            SavedStateHandle(mapOf("caseId" to "case")),
            ListCaseSubmissionsUseCase(repository),
        )
        var submission: String? = null
        compose.setContent {
            EduVarkTheme { LecturerSubmissionsScreen({}, { submission = it }, viewModel = model) }
        }
        compose.onNodeWithText(label(R.string.lec_assess_filter_all)).assertExists()
        compose.onNodeWithText("IBD 500").assertDoesNotExist()
        list().performScrollToKey("student-1")
        compose.onNodeWithText("IBD 1").assertIsDisplayed().assertHasNoClickAction()
        list().performScrollToIndex(0)
        compose.onNodeWithText(label(R.string.lec_assess_filter_all)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.lec_assess_filter_graded)).performClick()
        list().performScrollToKey("student-500")
        compose.onNodeWithText("IBD 1").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.lec_assess_status_graded_scored, 0)).assertExists()
        compose.onNodeWithText("IBD 500").performClick()
        compose.runOnIdle { assertEquals("submission-500", submission) }
    }

    @Test
    fun submissionCardsShowFourStatusesAndKeepTimesOnFinalGrades() {
        val repository = object : AssessmentRepository by unused<AssessmentRepository>() {
            override suspend fun listCaseSubmissions(caseId: String) = listOf(
                CaseSubmissionSummary(
                    "s1", "Satu", "0000000001", null, null, SubmissionStatus.BELUM_MENGUMPULKAN, null,
                ),
                CaseSubmissionSummary(
                    "s2", "Dua", "0000000002", null, null, SubmissionStatus.TIDAK_MENGUMPULKAN, null,
                ),
                CaseSubmissionSummary(
                    "s3", "Tiga", "0000000003", "a3", "2026-12-31T17:12:00.000Z",
                    SubmissionStatus.MENUNGGU_PENILAIAN, null,
                ),
                CaseSubmissionSummary(
                    "s4", "Empat", "0000000004", "a4", "2026-12-31T17:36:00.000Z",
                    SubmissionStatus.SUDAH_DINILAI, 0,
                ),
            )
        }
        val model = LecturerSubmissionsViewModel(
            SavedStateHandle(mapOf("caseId" to "case")),
            ListCaseSubmissionsUseCase(repository),
        )
        compose.setContent {
            EduVarkTheme { LecturerSubmissionsScreen({}, {}, viewModel = model) }
        }
        compose.onNodeWithText(context.getString(R.string.lec_assess_hero_graded, 1, 2)).assertExists()
        list().performScrollToKey("s1")
        compose.onNodeWithText(label(R.string.home_case_status_pending)).assertIsDisplayed()
        list().performScrollToKey("s2")
        compose.onNodeWithText(label(R.string.lec_assess_status_missing)).assertIsDisplayed()
        list().performScrollToKey("s3")
        compose.onNode(
            hasText("Tiga") and hasText(label(R.string.lec_assess_status_waiting)) and
                hasText("00.12", substring = true),
        ).assertIsDisplayed()
        list().performScrollToKey("s4")
        compose.onNode(
            hasText("Empat") and hasText(context.getString(R.string.lec_assess_status_graded_scored, 0)) and
                hasText("00.36", substring = true) and hasText(label(R.string.lec_assess_meta_locked)),
        ).assertIsDisplayed()
    }

    @Test
    fun feedbackListKeepsZeroPercentAndFiltersByOriginCategory() {
        val students = (1..500).map {
            val origin = VarkType.VISUAL.takeIf { _ -> it == 499 }
            StudentFeedback(
                "student-$it", "IBD $it", it.toString().padStart(10, '0'), origin,
                listOfNotNull(origin), mapOf(VarkType.VISUAL to origin?.let { 0 }),
            )
        }
        val repository = object : AnalyticsRepository {
            override suspend fun getTopicAnalytics(topicId: String, category: VarkType?, studentId: String?) =
                TopicAnalytics(
                    topicId, category, studentId, 1, 0.0, emptyList(), 499, "MEAN",
                    KinestheticAnalytics(0, null, 0), students,
                )
        }
        val model = LecturerAnalyticsViewModel(
            SavedStateHandle(mapOf("topicId" to "topic")),
            GetTopicAnalyticsUseCase(repository),
        )
        compose.setContent {
            EduVarkTheme { LecturerAnalyticsScreen(onBack = {}, viewModel = model) }
        }
        compose.onNodeWithText(label(R.string.lec_analytics_feedback_link)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.lec_analytics_filter_all)).assertExists()
        compose.onNodeWithText("IBD 500").assertDoesNotExist()
        list().performScrollToKey("student-500")
        compose.onNodeWithText("IBD 500").assertIsDisplayed()
        list().performScrollToIndex(0)
        compose.onNodeWithText(label(R.string.lec_analytics_filter_all)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.lec_analytics_vark_visual)).performClick()
        list().performScrollToKey("student-499")
        compose.onNodeWithText("IBD 499").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.lec_analytics_percent, 0)).assertExists()
        compose.onNodeWithText("IBD 500").assertDoesNotExist()
        compose.onNodeWithText(label(R.string.lec_analytics_no_respond)).assertDoesNotExist()
    }
}

private inline fun <reified T : Any> unused(): T = requireNotNull(T::class.java.cast(
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        error("Unexpected call to ${method.name}")
    },
))
