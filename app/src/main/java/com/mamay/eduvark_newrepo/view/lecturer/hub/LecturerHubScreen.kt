package com.mamay.eduvark_newrepo.view.lecturer.hub

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.ui.components.EduPullToRefresh
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.EmptyBlock
import com.mamay.eduvark_newrepo.ui.components.ErrorBlock
import com.mamay.eduvark_newrepo.ui.components.Eyebrow
import com.mamay.eduvark_newrepo.ui.components.LoadingBlock
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.ScrollColumn
import com.mamay.eduvark_newrepo.ui.components.TextLink
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.components.TopicCard
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.ui.theme.dimen
import kotlinx.coroutines.launch

/** Which flow the shared lecturer hub is showing. */
enum class LecturerHubMode { GRADING, ANALYTICS }

@Composable
fun LecturerHubScreen(
    mode: LecturerHubMode,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSubmissions: (String) -> Unit = {},
    onOpenAnalytics: (String) -> Unit = {},
    onOpenCase: (String) -> Unit = {},
    onOpenArchive: () -> Unit = {},
    viewModel: LecturerHubViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(mode) {
        viewModel.start(mode)
    }

    val title = when (mode) {
        LecturerHubMode.GRADING -> stringResource(R.string.lec_hub_title_grading)
        LecturerHubMode.ANALYTICS -> stringResource(R.string.lec_hub_title_analytics)
    }
    val headline = when (mode) {
        LecturerHubMode.GRADING -> stringResource(R.string.lec_hub_headline_grading)
        LecturerHubMode.ANALYTICS -> stringResource(R.string.lec_hub_headline_analytics)
    }
    val body = when (mode) {
        LecturerHubMode.GRADING -> stringResource(R.string.lec_hub_body_grading)
        LecturerHubMode.ANALYTICS -> stringResource(R.string.lec_hub_body_analytics)
    }
    val courseName = stringResource(R.string.lec_hub_eyebrow)

    EduScreen(title = title, onBack = onBack, modifier = modifier) { padding ->
        when {
            state.isLoading -> LoadingBlock(Modifier.padding(padding))

            state.error != null -> Column(Modifier.padding(padding).padding(dimen(R.dimen.space_24))) {
                ErrorBlock(message = state.error.orEmpty(), onRetry = viewModel::retry)
            }

            else -> EduPullToRefresh(
                isRefreshing = state.isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.padding(padding),
            ) {
                ScrollColumn(spacing = dimen(R.dimen.space_0)) {
                if (state.refreshError != null) {
                    NoticeCard(text = state.refreshError.orEmpty(), tone = TintTone.Danger)
                    Spacer(Modifier.height(dimen(R.dimen.space_16)))
                }
                Eyebrow(courseName)
                Spacer(Modifier.height(dimen(R.dimen.space_10)))
                Text(text = headline, style = EduTheme.type.display)
                Spacer(Modifier.height(dimen(R.dimen.space_12)))
                Text(text = body, style = EduTheme.type.body)
                if (mode == LecturerHubMode.GRADING) {
                    Spacer(Modifier.height(dimen(R.dimen.space_12)))
                    TextLink(
                        text = stringResource(R.string.lec_archive_open_link),
                        onClick = onOpenArchive,
                    )
                }
                Spacer(Modifier.height(dimen(R.dimen.space_18)))

                if (state.topics.isEmpty()) {
                    EmptyBlock(
                        title = stringResource(R.string.lec_hub_empty_title),
                        message = stringResource(R.string.lec_hub_empty_body),
                        actionLabel = stringResource(R.string.lec_hub_empty_action),
                        onAction = viewModel::retry,
                    )
                } else {
                    state.topics.forEach { item ->
                        key(item.topic.id) {
                            val hasCase = item.caseId != null
                            val caseId = item.caseId
                            val card = when (mode) {
                                LecturerHubMode.GRADING -> {
                                    val count = item.submissionCount
                                    when {
                                        item.caseLoading -> stringResource(
                                            R.string.lec_hub_status_case_loading,
                                        ) to TintTone.Neutral

                                        item.caseError != null -> stringResource(
                                            R.string.lec_hub_status_case_error,
                                        ) to TintTone.Danger

                                        !hasCase -> stringResource(
                                            R.string.lec_hub_status_create_case,
                                        ) to TintTone.Neutral

                                        count != null && count > 0 -> stringResource(
                                            R.string.lec_hub_status_submissions,
                                            count,
                                        ) to TintTone.Teal

                                        else -> stringResource(
                                            R.string.lec_hub_status_no_submissions,
                                        ) to TintTone.Neutral
                                    }
                                }

                                LecturerHubMode.ANALYTICS ->
                                    stringResource(R.string.lec_hub_status_analytics) to TintTone.Teal
                            }
                            TopicCard(
                                orderLabel = stringResource(
                                    R.string.lec_hub_order,
                                    item.topic.sortOrder.toString().padStart(2, '0'),
                                    courseName,
                                ),
                                title = item.topic.title,
                                meta = when (mode) {
                                    LecturerHubMode.GRADING -> when {
                                        item.caseLoading ->
                                            stringResource(R.string.lec_hub_meta_case_loading)

                                        item.caseError != null ->
                                            stringResource(R.string.lec_hub_meta_case_error)

                                        hasCase -> stringResource(R.string.lec_hub_meta_case)
                                        else -> stringResource(R.string.lec_hub_meta_no_case)
                                    }

                                    LecturerHubMode.ANALYTICS ->
                                        stringResource(R.string.lec_hub_meta_analytics)
                                },
                                status = card.first,
                                statusTone = card.second,
                                onClick = {
                                    when {
                                        mode == LecturerHubMode.ANALYTICS ->
                                            onOpenAnalytics(item.topic.id)

                                        caseId != null -> onOpenSubmissions(caseId)

                                        !item.caseLoading && item.caseError == null ->
                                            onOpenCase(item.topic.id)

                                        else -> scope.launch {
                                            when (
                                                val target = viewModel.resolveGradingTarget(
                                                    item.topic.id,
                                                )
                                            ) {
                                                is GradingNavigation.OpenCase ->
                                                    onOpenCase(target.topicId)

                                                is GradingNavigation.OpenSubmissions ->
                                                    onOpenSubmissions(target.caseId)

                                                GradingNavigation.Unavailable -> Unit
                                            }
                                        }
                                    }
                                },
                            )
                            Spacer(Modifier.height(dimen(R.dimen.space_12)))
                        }
                    }
                }
                }
            }
        }
    }
}
