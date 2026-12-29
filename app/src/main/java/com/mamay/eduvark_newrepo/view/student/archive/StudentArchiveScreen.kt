package com.mamay.eduvark_newrepo.view.student.archive

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.domain.model.ArchivedSubmissionSummary
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.ui.components.EduPullToRefresh
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.EmptyBlock
import com.mamay.eduvark_newrepo.ui.components.ErrorBlock
import com.mamay.eduvark_newrepo.ui.components.LoadingBlock
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.StatusPill
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.components.TopicList
import com.mamay.eduvark_newrepo.ui.components.TopicRow
import com.mamay.eduvark_newrepo.ui.format.formatDateTime
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.ui.theme.dimen

/**
 * Riwayat nilai mahasiswa pada topik yang sudah diarsipkan. Setiap item membuka
 * detail submission yang tersimpan; tidak ada jalur untuk mengirim jawaban baru
 * (FR-028/FR-057/AC-010).
 */
@Composable
fun StudentArchiveScreen(
    onBack: () -> Unit,
    onOpenResult: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StudentArchiveViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    EduScreen(
        title = stringResource(R.string.st_archive_title),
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
                ErrorBlock(message = error, onRetry = viewModel::retry)
            }

            else -> EduPullToRefresh(
                isRefreshing = state.isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.padding(padding),
            ) {
                TopicList {
                    item(contentType = "heading") {
                        if (state.refreshError != null) {
                            NoticeCard(text = state.refreshError.orEmpty(), tone = TintTone.Danger)
                            Spacer(Modifier.height(dimen(R.dimen.space_16)))
                        }
                        Text(
                            text = stringResource(R.string.st_archive_headline),
                            style = EduTheme.type.display,
                        )
                        Spacer(Modifier.height(dimen(R.dimen.space_10)))
                        Text(
                            text = stringResource(R.string.st_archive_body),
                            style = EduTheme.type.body,
                        )
                        Spacer(Modifier.height(dimen(R.dimen.space_18)))
                    }
                    if (state.items.isEmpty()) {
                        item(contentType = "empty") {
                            EmptyBlock(
                                title = stringResource(R.string.st_archive_empty_title),
                                message = stringResource(R.string.st_archive_empty_body),
                                actionLabel = stringResource(R.string.st_archive_reload),
                                onAction = viewModel::retry,
                            )
                        }
                    } else {
                        items(state.items, key = { it.submissionId }) { item ->
                            ArchiveCard(item = item, onClick = { onOpenResult(item.submissionId) })
                        }
                        item(contentType = "notice") {
                            Spacer(Modifier.height(dimen(R.dimen.space_16)))
                            NoticeCard(
                                text = stringResource(R.string.st_archive_notice),
                                tone = TintTone.Neutral,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveCard(item: ArchivedSubmissionSummary, onClick: () -> Unit) {
    val submittedAt = remember(item.submittedAt) { formatDateTime(item.submittedAt) ?: item.submittedAt }
    val graded = item.status == SubmissionStatus.SUDAH_DINILAI
    val score = item.score
    TopicRow(onClick = onClick) {
        Text(text = item.topicTitle, style = EduTheme.type.cardTitle)
        Text(
            text = stringResource(R.string.st_archive_submitted_at, submittedAt),
            style = EduTheme.type.bodySmall,
        )
        StatusPill(
            text = when {
                graded && score != null ->
                    stringResource(R.string.st_archive_status_graded, score)

                graded -> stringResource(R.string.st_archive_status_graded_no_score)
                else -> stringResource(R.string.st_archive_status_waiting)
            },
            tone = if (graded) TintTone.Teal else TintTone.Amber,
        )
        Text(
            text = stringResource(
                if (graded) R.string.st_archive_open_result else R.string.st_archive_open_status,
            ),
            style = EduTheme.type.bodySmall,
        )
    }
}
