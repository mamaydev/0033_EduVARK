package com.mamay.eduvark_newrepo.view.lecturer.archive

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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.domain.model.ArchivedCaseSummary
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
 * Riwayat penilaian dosen untuk topik yang sudah diarsipkan. Daftar ini menjadi
 * pintu masuk `LecturerSubmissionsScreen` ketika topik tidak lagi muncul pada
 * daftar topik aktif (FR-009/FR-027/AC-009).
 */
@Composable
fun LecturerArchiveScreen(
    onBack: () -> Unit,
    onOpenSubmissions: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LecturerArchiveViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    EduScreen(
        title = stringResource(R.string.lec_archive_title),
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
                            text = stringResource(R.string.lec_archive_headline),
                            style = EduTheme.type.display,
                        )
                        Spacer(Modifier.height(dimen(R.dimen.space_10)))
                        Text(
                            text = stringResource(R.string.lec_archive_body),
                            style = EduTheme.type.body,
                        )
                        Spacer(Modifier.height(dimen(R.dimen.space_18)))
                    }
                    if (state.items.isEmpty()) {
                        item(contentType = "empty") {
                            EmptyBlock(
                                title = stringResource(R.string.lec_archive_empty_title),
                                message = stringResource(R.string.lec_archive_empty_body),
                                actionLabel = stringResource(R.string.lec_archive_reload),
                                onAction = viewModel::retry,
                            )
                        }
                    } else {
                        items(state.items, key = { it.caseId }) { item ->
                            ArchiveCard(item = item, onClick = { onOpenSubmissions(item.caseId) })
                        }
                        item(contentType = "notice") {
                            Spacer(Modifier.height(dimen(R.dimen.space_16)))
                            NoticeCard(
                                text = stringResource(R.string.lec_archive_notice),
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
private fun ArchiveCard(item: ArchivedCaseSummary, onClick: () -> Unit) {
    val archivedAt = remember(item.archivedAt) { formatDateTime(item.archivedAt) ?: item.archivedAt }
    TopicRow(onClick = onClick) {
        Text(text = item.title, style = EduTheme.type.cardTitle)
        Text(
            text = stringResource(R.string.lec_archive_archived_at, archivedAt),
            style = EduTheme.type.bodySmall,
        )
        StatusPill(
            text = pluralStringResource(R.plurals.lec_archive_count, item.submissionCount, item.submissionCount),
            tone = if (item.submissionCount > 0) TintTone.Teal else TintTone.Neutral,
        )
        Text(
            text = stringResource(R.string.lec_archive_open),
            style = EduTheme.type.bodySmall,
        )
    }
}
