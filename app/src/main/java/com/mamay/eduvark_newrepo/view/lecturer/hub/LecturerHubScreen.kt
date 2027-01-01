package com.mamay.eduvark_newrepo.view.lecturer.hub

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.ui.components.EduPullToRefresh
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.EmptyBlock
import com.mamay.eduvark_newrepo.ui.components.ErrorBlock
import com.mamay.eduvark_newrepo.ui.components.Eyebrow
import com.mamay.eduvark_newrepo.ui.components.LoadingBlock
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.TextLink
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.components.TopicCard
import com.mamay.eduvark_newrepo.ui.components.TopicList
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.ui.theme.dimen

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
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var selectedTopic by remember(viewModel) { mutableStateOf<String?>(null) }

    LaunchedEffect(mode) {
        viewModel.start(mode)
    }

    // One navigation intent per selection. The ViewModel keeps resolving other cards.
    LaunchedEffect(selectedTopic) {
        val id = selectedTopic ?: return@LaunchedEffect
        try {
            val target = viewModel.resolveGradingTarget(id)
            if (selectedTopic != id || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                return@LaunchedEffect
            }
            when (target) {
                is GradingNavigation.OpenCase -> onOpenCase(target.topicId)
                is GradingNavigation.OpenSubmissions -> onOpenSubmissions(target.caseId)
                GradingNavigation.Unavailable -> Unit
            }
        } finally {
            if (selectedTopic == id) selectedTopic = null
        }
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
                TopicList {
                    item(contentType = "heading") {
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
                    }
                    if (state.topics.isEmpty()) {
                        item(contentType = "empty") {
                            EmptyBlock(
                                title = stringResource(R.string.lec_hub_empty_title),
                                message = stringResource(R.string.lec_hub_empty_body),
                                actionLabel = stringResource(R.string.lec_hub_empty_action),
                                onAction = viewModel::retry,
                            )
                        }
                    } else {
                        items(state.topics, key = { it.topic.id }) { item ->
                            HubTopicCard(item, mode, courseName) {
                                if (mode == LecturerHubMode.ANALYTICS) {
                                    onOpenAnalytics(item.topic.id)
                                } else {
                                    selectedTopic = item.topic.id
                                }
                            }
                            Spacer(Modifier.height(dimen(R.dimen.space_12)))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubTopicCard(
    item: HubTopic,
    mode: LecturerHubMode,
    courseName: String,
    onClick: () -> Unit,
) {
    val hasCase = item.caseId != null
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

                count != null && count > 0 -> pluralStringResource(
                    R.plurals.lec_hub_status_submissions,
                    count,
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
        onClick = onClick,
    )
}
