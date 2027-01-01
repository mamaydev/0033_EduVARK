package com.mamay.eduvark_newrepo.view.lecturer.assessments

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.domain.model.CaseSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.ui.components.ArrowTitle
import com.mamay.eduvark_newrepo.ui.components.EduDropdown
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.EmptyBlock
import com.mamay.eduvark_newrepo.ui.components.ErrorBlock
import com.mamay.eduvark_newrepo.ui.components.FieldLabel
import com.mamay.eduvark_newrepo.ui.components.HeroCard
import com.mamay.eduvark_newrepo.ui.components.ListCard
import com.mamay.eduvark_newrepo.ui.components.LoadingBlock
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.TintBar
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.components.TopicList
import com.mamay.eduvark_newrepo.ui.format.formatDeadline
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.ui.theme.dimen

private const val FILTER_ALL = "ALL"
private const val FILTER_WAITING = "WAITING"
private const val FILTER_GRADED = "GRADED"
private const val FILTER_MISSING = "MISSING"

private fun CaseSubmissionSummary.isMissing(): Boolean =
    submissionId == null ||
        status == SubmissionStatus.TIDAK_MENGUMPULKAN ||
        status == SubmissionStatus.BELUM_MENGUMPULKAN

@Composable
fun LecturerSubmissionsScreen(
    onBack: () -> Unit,
    onOpenSubmission: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LecturerSubmissionsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }

    // Reload on entry and whenever the lecturer returns from grading a submission.
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose { }
    }

    val rows = state.submissions
    val total = rows.size
    val submitted = remember(rows) { rows.count { it.submissionId != null } }
    val waiting = remember(rows) { rows.count { it.status == SubmissionStatus.MENUNGGU_PENILAIAN } }
    val graded = remember(rows) { rows.count { it.status == SubmissionStatus.SUDAH_DINILAI } }
    val notSubmitted = remember(rows) { rows.count { it.isMissing() } }
    val visible = remember(rows, filter) {
        when (filter) {
            FILTER_WAITING -> rows.filter { it.status == SubmissionStatus.MENUNGGU_PENILAIAN }
            FILTER_GRADED -> rows.filter { it.status == SubmissionStatus.SUDAH_DINILAI }
            FILTER_MISSING -> rows.filter { it.isMissing() }
            else -> rows
        }
    }

    EduScreen(
        title = stringResource(R.string.lec_assess_submissions_title),
        onBack = onBack,
        modifier = modifier,
    ) { padding ->
        val error = state.error
        when {
            state.isLoading -> LoadingBlock(Modifier.padding(padding))

            error != null -> Column(
                modifier = Modifier
                    .padding(padding)
                    .padding(dimen(R.dimen.space_24)),
            ) {
                ErrorBlock(message = error, onRetry = viewModel::load)
            }

            else -> TopicList(modifier = Modifier.padding(padding)) {
                item(contentType = "heading") {
                    TintBar(
                        text = stringResource(R.string.lec_assess_submissions_tintbar),
                        tone = TintTone.Primary,
                        uppercase = true,
                    )
                    Spacer(Modifier.height(dimen(R.dimen.space_16)))
                    Text(
                        text = stringResource(R.string.lec_assess_submissions_headline),
                        style = EduTheme.type.display,
                    )
                    Spacer(Modifier.height(dimen(R.dimen.space_10)))
                    Text(
                        text = stringResource(R.string.lec_assess_submissions_body),
                        style = EduTheme.type.body,
                    )

                    if (rows.isEmpty()) {
                        Spacer(Modifier.height(dimen(R.dimen.space_18)))
                        EmptyBlock(
                            title = stringResource(R.string.lec_assess_submissions_empty_title),
                            message = stringResource(R.string.lec_assess_submissions_empty_message),
                            actionLabel = stringResource(R.string.lec_assess_action_reload),
                            onAction = viewModel::load,
                        )
                    } else {
                        Spacer(Modifier.height(dimen(R.dimen.space_18)))
                        HeroCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.lec_assess_hero_ratio, submitted, total),
                                style = EduTheme.type.numeralLarge.copy(color = EduTheme.colors.onBrand),
                            )
                            Spacer(Modifier.height(dimen(R.dimen.space_10)))
                            Text(
                                text = stringResource(R.string.lec_assess_hero_collected, waiting),
                                style = EduTheme.type.bodySmall.copy(
                                    color = EduTheme.colors.onBrand.copy(alpha = 0.9f),
                                ),
                            )
                            Spacer(Modifier.height(dimen(R.dimen.space_6)))
                            Text(
                                text = stringResource(
                                    R.string.lec_assess_hero_graded,
                                    graded,
                                    notSubmitted,
                                ),
                                style = EduTheme.type.bodySmall.copy(
                                    color = EduTheme.colors.onBrand.copy(alpha = 0.75f),
                                ),
                            )
                        }

                        Spacer(Modifier.height(dimen(R.dimen.space_18)))
                        FieldLabel(stringResource(R.string.lec_assess_filter_label))
                        val filterOptions = listOf(
                            FILTER_ALL to stringResource(R.string.lec_assess_filter_all),
                            FILTER_WAITING to stringResource(R.string.lec_assess_filter_waiting),
                            FILTER_GRADED to stringResource(R.string.lec_assess_filter_graded),
                            FILTER_MISSING to stringResource(R.string.lec_assess_filter_missing),
                        )
                        EduDropdown(
                            value = filterOptions.firstOrNull { it.first == filter }?.second.orEmpty(),
                            options = filterOptions.map { it.second },
                            onSelect = { selected ->
                                filter = filterOptions
                                    .firstOrNull { it.second == selected }
                                    ?.first
                                    ?: FILTER_ALL
                            },
                        )
                        Spacer(Modifier.height(dimen(R.dimen.space_16)))
                    }
                }
                if (rows.isNotEmpty()) {
                    if (visible.isEmpty()) {
                        item(contentType = "empty") {
                            NoticeCard(
                                text = stringResource(R.string.lec_assess_filter_empty_notice),
                                tone = TintTone.Neutral,
                            )
                        }
                    } else {
                        items(visible, key = { it.studentId }) { row ->
                            SubmissionCard(
                                row = row,
                                onClick = { row.submissionId?.let(onOpenSubmission) },
                            )
                            Spacer(Modifier.height(dimen(R.dimen.space_12)))
                        }
                    }

                    item(contentType = "footer") {
                        Spacer(Modifier.height(dimen(R.dimen.space_4)))
                        Text(
                            text = stringResource(R.string.lec_assess_list_footer),
                            style = EduTheme.type.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubmissionCard(row: CaseSubmissionSummary, onClick: () -> Unit) {
    val tone = when (row.status) {
        SubmissionStatus.SUDAH_DINILAI -> TintTone.Teal
        SubmissionStatus.MENUNGGU_PENILAIAN -> TintTone.Amber
        SubmissionStatus.BELUM_MENGUMPULKAN -> TintTone.Neutral
        SubmissionStatus.TIDAK_MENGUMPULKAN -> TintTone.Danger
    }
    val statusText = when (row.status) {
        SubmissionStatus.SUDAH_DINILAI -> {
            val score = row.score
            if (score == null) {
                stringResource(R.string.lec_assess_status_graded)
            } else {
                stringResource(R.string.lec_assess_status_graded_scored, score)
            }
        }

        SubmissionStatus.MENUNGGU_PENILAIAN ->
            stringResource(R.string.lec_assess_status_waiting)

        SubmissionStatus.BELUM_MENGUMPULKAN -> stringResource(R.string.home_case_status_pending)
        SubmissionStatus.TIDAK_MENGUMPULKAN -> stringResource(R.string.lec_assess_status_missing)
    }
    val submittedAt = remember(row.submittedAt) {
        row.submittedAt?.let { formatDeadline(it) ?: it }
    }

    ListCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = if (row.submissionId != null) onClick else null,
    ) {
        ArrowTitle(text = row.fullName)
        Spacer(Modifier.height(dimen(R.dimen.space_6)))
        Text(text = row.loginId, style = EduTheme.type.bodySmall)
        Spacer(Modifier.height(dimen(R.dimen.space_12)))
        TintBar(text = statusText, tone = tone)
        Spacer(Modifier.height(dimen(R.dimen.space_10)))
        if (submittedAt != null) {
            Text(
                text = stringResource(R.string.lec_assess_submitted_at, submittedAt),
                style = EduTheme.type.bodySmall,
            )
        }
        val note = when {
            row.status == SubmissionStatus.SUDAH_DINILAI -> R.string.lec_assess_meta_locked
            submittedAt != null -> null
            row.status == SubmissionStatus.MENUNGGU_PENILAIAN -> R.string.lec_assess_meta_waiting
            else -> R.string.lec_assess_meta_no_submission
        }
        if (note != null) Text(text = stringResource(note), style = EduTheme.type.bodySmall)
    }
}

