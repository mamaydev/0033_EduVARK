package com.mamay.eduvark_newrepo.view.student.archive

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.domain.model.SubmissionDetail
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.ui.components.EduCard
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.EmptyBlock
import com.mamay.eduvark_newrepo.ui.components.ErrorBlock
import com.mamay.eduvark_newrepo.ui.components.Eyebrow
import com.mamay.eduvark_newrepo.ui.components.HeroCard
import com.mamay.eduvark_newrepo.ui.components.LoadingBlock
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.ScrollColumn
import com.mamay.eduvark_newrepo.ui.components.TextLink
import com.mamay.eduvark_newrepo.ui.components.TintBar
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.format.formatDeadline
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.ui.theme.dimen

/**
 * Detail nilai dan komentar yang tersimpan pada topik terarsip. Tidak ada jalur
 * untuk mengirim jawaban baru atau mengubah nilai (FR-028/FR-057/AC-010).
 */
@Composable
fun StudentArchiveResultScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StudentArchiveResultViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val detail = state.detail
    val graded = detail?.status == SubmissionStatus.SUDAH_DINILAI

    EduScreen(
        title = stringResource(
            if (graded) R.string.st_result_title_graded else R.string.st_result_title_waiting,
        ),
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

            detail == null -> Column(
                modifier = Modifier
                    .padding(padding)
                    .padding(dimen(R.dimen.space_24)),
            ) {
                EmptyBlock(
                    title = stringResource(R.string.st_result_unavailable_title),
                    message = stringResource(R.string.st_result_unavailable_message),
                    actionLabel = stringResource(R.string.st_result_reload),
                    onAction = viewModel::load,
                )
            }

            else -> ResultContent(
                detail = detail,
                graded = graded,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun ResultContent(
    detail: SubmissionDetail,
    graded: Boolean,
    modifier: Modifier = Modifier,
) {
    var answerExpanded by rememberSaveable { mutableStateOf(false) }
    val submitted = formatDeadline(detail.submittedAt) ?: detail.submittedAt
    val assessed = detail.assessedAt?.let { formatDeadline(it) } ?: detail.assessedAt

    ScrollColumn(modifier = modifier, spacing = dimen(R.dimen.dimen_0)) {
        TintBar(
            text = stringResource(
                if (graded) R.string.st_result_tintbar_graded else R.string.st_result_tintbar_waiting,
            ),
            tone = if (graded) TintTone.Teal else TintTone.Amber,
            uppercase = true,
        )
        Spacer(Modifier.height(dimen(R.dimen.space_16)))
        Eyebrow(stringResource(R.string.st_result_eyebrow))
        Spacer(Modifier.height(dimen(R.dimen.space_10)))
        Text(
            text = stringResource(
                if (graded) R.string.st_result_headline_graded else R.string.st_result_headline_waiting,
            ),
            style = EduTheme.type.display,
        )
        Spacer(Modifier.height(dimen(R.dimen.space_18)))

        if (graded) {
            HeroCard(modifier = Modifier.fillMaxWidth()) {
                Eyebrow(
                    text = stringResource(R.string.st_result_score_label),
                    color = EduTheme.colors.onBrand.copy(alpha = 0.72f),
                )
                Spacer(Modifier.height(dimen(R.dimen.space_8)))
                Text(
                    text = stringResource(
                        R.string.st_result_score_out_of,
                        detail.score ?: 0,
                    ),
                    style = EduTheme.type.numeralLarge.copy(color = EduTheme.colors.onBrand),
                )
                if (assessed != null) {
                    Spacer(Modifier.height(dimen(R.dimen.space_10)))
                    Text(
                        text = stringResource(R.string.st_result_assessed_at, assessed),
                        style = EduTheme.type.bodySmall.copy(
                            color = EduTheme.colors.onBrand.copy(alpha = 0.8f),
                        ),
                    )
                }
            }
            Spacer(Modifier.height(dimen(R.dimen.space_16)))
            EduCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.st_result_comment_title),
                    style = EduTheme.type.cardTitle,
                )
                Spacer(Modifier.height(dimen(R.dimen.space_8)))
                Text(
                    text = detail.comment?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.st_result_no_comment),
                    style = EduTheme.type.body,
                )
            }
        } else {
            NoticeCard(
                text = stringResource(R.string.st_result_waiting_notice),
                tone = TintTone.Amber,
            )
        }

        Spacer(Modifier.height(dimen(R.dimen.space_16)))
        EduCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.st_result_answer_title),
                style = EduTheme.type.cardTitle,
            )
            Spacer(Modifier.height(dimen(R.dimen.space_6)))
            Text(
                text = stringResource(R.string.st_result_submitted_at, submitted),
                style = EduTheme.type.bodySmall,
            )
            Spacer(Modifier.height(dimen(R.dimen.space_12)))
            Text(
                text = detail.answerText,
                style = EduTheme.type.body,
                maxLines = if (answerExpanded) Int.MAX_VALUE else 6,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.answerText.length > 220) {
                Spacer(Modifier.height(dimen(R.dimen.space_10)))
                TextLink(
                    text = stringResource(
                        if (answerExpanded) {
                            R.string.st_result_answer_collapse
                        } else {
                            R.string.st_result_answer_expand
                        },
                    ),
                    onClick = { answerExpanded = !answerExpanded },
                    color = EduTheme.colors.lavenderDim,
                )
            }
        }

        Spacer(Modifier.height(dimen(R.dimen.space_16)))
        NoticeCard(
            text = stringResource(
                if (graded) R.string.st_result_locked_notice else R.string.st_result_waiting_footer,
            ),
            tone = TintTone.Primary,
        )
        Spacer(Modifier.height(dimen(R.dimen.space_20)))
    }
}
