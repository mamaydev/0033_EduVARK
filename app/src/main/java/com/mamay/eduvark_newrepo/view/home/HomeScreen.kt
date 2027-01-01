package com.mamay.eduvark_newrepo.view.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.domain.model.CaseStudy
import com.mamay.eduvark_newrepo.domain.model.SubmissionStatus
import com.mamay.eduvark_newrepo.domain.model.Topic
import com.mamay.eduvark_newrepo.domain.model.TopicStatus
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.ui.components.EduCard
import com.mamay.eduvark_newrepo.ui.components.EduIcons
import com.mamay.eduvark_newrepo.ui.components.EduPullToRefresh
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.ErrorBlock
import com.mamay.eduvark_newrepo.ui.components.LightButton
import com.mamay.eduvark_newrepo.ui.components.LoadingBlock
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.PrimaryButton
import com.mamay.eduvark_newrepo.ui.components.RowChevron
import com.mamay.eduvark_newrepo.ui.components.ScrollColumn
import com.mamay.eduvark_newrepo.ui.components.SectionHeader
import com.mamay.eduvark_newrepo.ui.components.StatCard
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.components.TopicCard
import com.mamay.eduvark_newrepo.ui.components.TopicNumber
import com.mamay.eduvark_newrepo.ui.components.TopicRow
import com.mamay.eduvark_newrepo.ui.components.content
import com.mamay.eduvark_newrepo.ui.components.tint
import com.mamay.eduvark_newrepo.ui.format.formatCounter
import com.mamay.eduvark_newrepo.ui.format.formatDeadline
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.ui.theme.dimen
import java.util.Calendar

@Composable
fun HomeScreen(
    onOpenStudentTopics: () -> Unit,
    onOpenLecturerTopics: () -> Unit,
    onOpenAccount: () -> Unit,
    onLoggedOut: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenAnalytics: () -> Unit = {},
    onCreateTopic: () -> Unit = {},
    onOpenAdminAccounts: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmLogout by remember { mutableStateOf(false) }

    LaunchedEffect(state.loggedOut) {
        if (state.loggedOut) {
            viewModel.consumeLoggedOut()
            onLoggedOut()
        }
    }

    val role = state.user?.role
    EduScreen(
        modifier = modifier,
        brand = true,
        title = when (role) {
            UserRole.STUDENT -> stringResource(R.string.home_title_student)
            UserRole.LECTURER -> stringResource(R.string.home_title_lecturer)
            UserRole.ADMIN -> stringResource(R.string.home_title_admin)
            null -> stringResource(R.string.home_title_student)
        },
        topBarAction = {
            state.user?.let { currentUser ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AccountShortcut(currentUser.fullName, onOpenAccount)
                    TopBarIcon(
                        icon = EduIcons.Logout,
                        description = stringResource(R.string.home_top_bar_logout_desc),
                        onClick = { confirmLogout = true },
                    )
                }
            }
        },
    ) { padding ->
        val user = state.user
        when {
            state.isLoading && user == null -> LoadingBlock(Modifier.padding(padding))

            user == null -> Column(
                modifier = Modifier
                    .padding(padding)
                    .padding(dimen(R.dimen.space_24)),
            ) {
                ErrorBlock(
                    message = state.error ?: stringResource(R.string.home_error_session_missing),
                    onRetry = viewModel::retry,
                )
            }

            else -> EduPullToRefresh(
                isRefreshing = state.isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.padding(padding),
            ) {
                ScrollColumn {
                    if (state.refreshError != null) {
                        NoticeCard(text = state.refreshError.orEmpty(), tone = TintTone.Danger)
                    }
                    when (user.role) {
                        UserRole.STUDENT -> StudentHome(state, onOpenStudentTopics)
                        UserRole.LECTURER -> LecturerHome(
                            state = state,
                            onOpenTopics = onOpenLecturerTopics,
                            onOpenAnalytics = onOpenAnalytics,
                            onCreateTopic = onCreateTopic,
                        )

                        UserRole.ADMIN -> AdminHome(
                            state = state,
                            onOpenAccounts = onOpenAdminAccounts,
                        )
                    }
                }
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            containerColor = EduTheme.colors.surface,
            title = { Text(text = stringResource(R.string.home_logout_dialog_title), style = EduTheme.type.headline) },
            text = {
                Text(
                    text = stringResource(R.string.home_logout_dialog_message),
                    style = EduTheme.type.body,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLogout = false
                        viewModel.logout()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.home_logout_confirm),
                        style = EduTheme.type.button.copy(color = EduTheme.colors.danger),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) {
                    Text(text = stringResource(R.string.home_cancel), style = EduTheme.type.button.copy(color = EduTheme.colors.muted))
                }
            },
        )
    }
}

@Composable
private fun Welcome(fullName: String, fallback: String, subtitle: String) {
    val firstName = remember(fullName, fallback) { displayFirstName(fullName, fallback) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = stringResource(R.string.home_greeting, greeting(), firstName), style = EduTheme.type.display)
        Text(text = subtitle, style = EduTheme.type.body)
    }
}

@Composable
private fun HomeHero(
    label: String,
    labelIcon: ImageVector,
    icon: ImageVector,
    title: String,
    background: Color = EduTheme.colors.brand,
    caption: String? = null,
    onContinue: (() -> Unit)? = null,
) {
    val white = EduTheme.colors.onBrand
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background, RoundedCornerShape(22.dp))
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(labelIcon, contentDescription = null, tint = EduTheme.colors.gold, modifier = Modifier.size(16.dp))
                Text(text = label, style = EduTheme.type.bodySmall, color = white, fontWeight = FontWeight.Bold)
            }
            Text(text = title, style = EduTheme.type.display, color = white)
            if (caption != null) {
                Text(text = caption, style = EduTheme.type.bodySmall, color = white)
            }
            if (onContinue != null) {
                LightButton(
                    text = stringResource(R.string.home_continue_learning),
                    modifier = Modifier.widthIn(max = 156.dp),
                    onClick = onContinue,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(if (LocalDensity.current.fontScale > 1.15f) 48.dp else 64.dp)
                .background(white.copy(alpha = .11f), RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = white, modifier = Modifier.fillMaxSize(.6f))
        }
    }
}

@Composable
private fun SummaryRow(
    title: String,
    icon: ImageVector,
    tone: TintTone,
    detail: String? = null,
    value: Int? = null,
    onClick: (() -> Unit)? = null,
) {
    val action = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Row(
        modifier = Modifier.fillMaxWidth().then(action).padding(vertical = if (onClick == null) 6.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(44.dp).background(tone.tint(), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tone.content(), modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = title, style = EduTheme.type.cardTitle)
            if (detail != null) {
                Text(text = detail, style = EduTheme.type.bodySmall)
            }
        }
        if (value != null) {
            Text(text = value.toString(), style = EduTheme.type.cardTitle)
        }
        if (onClick != null) {
            RowChevron()
        }
    }
}

@Composable
private fun StudentHome(state: HomeUiState, onOpenTopics: () -> Unit) {
    val user = state.user ?: return
    val vark = user.activeVark
    val kinesthetic = vark == VarkType.KINESTHETIC
    Welcome(
        fullName = user.fullName,
        fallback = stringResource(R.string.home_first_name_fallback_student),
        subtitle = stringResource(if (kinesthetic) R.string.home_display_kinesthetic else R.string.home_display_student),
    )
    HomeHero(
        label = vark?.label ?: stringResource(R.string.home_vark_not_selected),
        labelIcon = when (vark) {
            VarkType.VISUAL -> EduIcons.Eye
            VarkType.READ_WRITE -> EduIcons.Book
            VarkType.KINESTHETIC -> EduIcons.Checklist
            VarkType.AURAL -> ImageVector.vectorResource(R.drawable.native_materi_headphones)
            null -> EduIcons.Person
        },
        icon = if (kinesthetic) EduIcons.Notebook else EduIcons.Database,
        title = stringResource(if (kinesthetic) R.string.home_hero_title_kinesthetic else R.string.home_class_name),
        caption = if (kinesthetic) stringResource(R.string.home_hero_kinesthetic_note) else null,
        onContinue = if (kinesthetic) null else onOpenTopics,
    )

    if (!kinesthetic) {
        Row(horizontalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_12))) {
            StatCard(
                value = state.studentDashboard?.availableMaterials
                    ?.let(::formatCounter) ?: stringResource(R.string.home_stat_placeholder),
                label = stringResource(R.string.home_stat_materials_available),
                icon = EduIcons.Book,
                tone = TintTone.Teal,
                modifier = Modifier.weight(1f),
            )
            StatCard(
                value = state.studentDashboard?.notCompletedMaterials
                    ?.let(::formatCounter) ?: stringResource(R.string.home_stat_placeholder),
                label = stringResource(R.string.home_stat_materials_pending),
                icon = EduIcons.Checklist,
                tone = TintTone.Amber,
                modifier = Modifier.weight(1f),
            )
        }
    }

    Column {
        SectionHeader(
            title = if (kinesthetic) {
                stringResource(R.string.home_section_cases)
            } else {
                stringResource(R.string.home_section_continue_topics)
            },
            actionLabel = stringResource(R.string.home_action_all),
            onAction = onOpenTopics,
        )

        val preview = remember(state.topics) {
            state.topics.asSequence().filter { it.status == TopicStatus.PUBLISHED }.take(2).toList()
        }
        if (preview.isEmpty() && !state.isLoading) {
            EduCard {
                Text(text = stringResource(R.string.home_empty_topics_title), style = EduTheme.type.cardTitle)
                Spacer(Modifier.height(dimen(R.dimen.space_6)))
                Text(
                    text = stringResource(R.string.home_empty_topics_message),
                    style = EduTheme.type.bodySmall,
                )
            }
        } else {
            preview.forEachIndexed { index, topic ->
                val caseStudy = state.casePreviews[topic.id]
                if (kinesthetic && (caseStudy != null || topic.caseAvailable == true)) {
                    KinestheticCaseCard(
                        topic = topic,
                        caseStudy = caseStudy,
                        onClick = onOpenTopics,
                    )
                } else {
                    TopicPreviewCard(
                        index = index,
                        topic = topic,
                        kinesthetic = kinesthetic,
                        vark = vark,
                        onClick = onOpenTopics,
                    )
                }
            }
        }
    }

    if (kinesthetic) {
        NoticeCard(
            text = stringResource(R.string.home_kinesthetic_notice),
        )
    }
}

@Composable
private fun LecturerHome(
    state: HomeUiState,
    onOpenTopics: () -> Unit,
    onOpenAnalytics: () -> Unit,
    onCreateTopic: () -> Unit,
) {
    val user = state.user ?: return
    Welcome(
        fullName = user.fullName,
        fallback = stringResource(R.string.home_first_name_fallback_lecturer),
        subtitle = stringResource(R.string.home_display_lecturer),
    )
    HomeHero(
        label = stringResource(R.string.home_hero_eyebrow_lecturer),
        labelIcon = EduIcons.Book,
        icon = EduIcons.Presentation,
        title = stringResource(R.string.home_class_name),
        caption = stringResource(R.string.native_home_lecturer),
        background = EduTheme.colors.success,
    )
    val published = remember(state.topics) { state.topics.count { it.status == TopicStatus.PUBLISHED } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard(
            value = formatCounter(published),
            label = stringResource(R.string.home_stat_published_topics),
            tone = TintTone.Teal,
            icon = EduIcons.Book,
            modifier = Modifier.weight(1f),
        )
        StatCard(
            value = formatCounter(state.topics.size - published),
            label = stringResource(R.string.home_stat_drafts),
            tone = TintTone.Amber,
            icon = EduIcons.Notebook,
            modifier = Modifier.weight(1f),
        )
    }
    Column {
        SectionHeader(title = stringResource(R.string.home_section_priority))
        Spacer(Modifier.height(8.dp))
        SummaryRow(
            title = stringResource(R.string.home_card_manage_topics_title),
            icon = EduIcons.Book,
            tone = TintTone.Primary,
            detail = stringResource(R.string.home_link_open_topics),
            onClick = onOpenTopics,
        )
        HorizontalDivider(color = EduTheme.colors.border)
        SummaryRow(
            title = stringResource(R.string.home_card_analytics_title),
            icon = EduIcons.Chart,
            tone = TintTone.Teal,
            detail = stringResource(R.string.home_link_open_analytics),
            onClick = onOpenAnalytics,
        )
    }
    PrimaryButton(text = stringResource(R.string.home_button_create_topic), onClick = onCreateTopic)
}

@Composable
private fun AdminHome(state: HomeUiState, onOpenAccounts: () -> Unit) {
    val user = state.user ?: return
    val summary = state.adminSummary
    Welcome(
        fullName = user.fullName,
        fallback = UserRole.ADMIN.label,
        subtitle = stringResource(R.string.home_display_admin),
    )
    if (summary != null) {
        HomeHero(
            label = stringResource(R.string.home_hero_eyebrow_admin),
            labelIcon = EduIcons.Lock,
            icon = EduIcons.People,
            title = pluralStringResource(R.plurals.home_hero_accounts_total, summary.total, summary.total),
            caption = stringResource(R.string.native_home_accounts),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                value = formatCounter(summary.active),
                label = stringResource(R.string.home_stat_active_accounts),
                icon = EduIcons.Person,
                tone = TintTone.Teal,
                modifier = Modifier.weight(1f),
            )
            StatCard(
                value = formatCounter(summary.inactive),
                label = stringResource(R.string.home_stat_inactive_accounts),
                icon = EduIcons.Lock,
                tone = TintTone.Amber,
                modifier = Modifier.weight(1f),
            )
        }
        Column {
            SectionHeader(title = stringResource(R.string.native_home_account_roles))
            Spacer(Modifier.height(10.dp))
            SummaryRow(UserRole.STUDENT.label, EduIcons.Book, TintTone.Primary, value = summary.students)
            HorizontalDivider(color = EduTheme.colors.border)
            SummaryRow(UserRole.LECTURER.label, EduIcons.Presentation, TintTone.Teal, value = summary.lecturers)
            HorizontalDivider(color = EduTheme.colors.border)
            SummaryRow(UserRole.ADMIN.label, EduIcons.Lock, TintTone.Amber, value = summary.admins)
        }
    }
    PrimaryButton(text = stringResource(R.string.home_button_manage_users), onClick = onOpenAccounts)
}

@Composable
private fun KinestheticCaseCard(
    topic: Topic,
    caseStudy: CaseStudy?,
    onClick: () -> Unit,
) {
    val status = caseStudy?.status
    val tone = when (status) {
        SubmissionStatus.SUDAH_DINILAI -> TintTone.Teal
        SubmissionStatus.MENUNGGU_PENILAIAN -> TintTone.Amber
        SubmissionStatus.TIDAK_MENGUMPULKAN -> TintTone.Danger
        else -> TintTone.Neutral
    }
    val statusText = when (status) {
        SubmissionStatus.SUDAH_DINILAI -> stringResource(R.string.home_case_status_graded, caseStudy.score ?: 0)
        SubmissionStatus.MENUNGGU_PENILAIAN -> stringResource(R.string.home_case_status_waiting)
        SubmissionStatus.TIDAK_MENGUMPULKAN -> stringResource(R.string.home_case_status_not_submitted)
        SubmissionStatus.BELUM_MENGUMPULKAN -> stringResource(R.string.home_case_status_pending)
        null -> null
    }
    val action = when (status) {
        SubmissionStatus.SUDAH_DINILAI -> stringResource(R.string.home_case_action_view_grade)
        SubmissionStatus.MENUNGGU_PENILAIAN -> stringResource(R.string.home_case_action_view_status)
        SubmissionStatus.BELUM_MENGUMPULKAN -> stringResource(R.string.home_case_action_work)
        else -> stringResource(R.string.home_link_open_topics)
    }

    TopicRow(onClick = onClick) {
        TopicNumber(stringResource(R.string.home_topic_order_label, topic.sortOrder.toString().padStart(2, '0')))
        Text(text = topic.title, style = EduTheme.type.headline)
        if (statusText != null) {
            Spacer(Modifier.height(dimen(R.dimen.space_10)))
            Text(
                text = statusText,
                style = EduTheme.type.bodySmall.copy(color = tone.content(), fontWeight = FontWeight.Bold),
            )
        }
        val deadline = caseStudy?.deadlineAt
        if (deadline != null && status != SubmissionStatus.SUDAH_DINILAI) {
            Spacer(Modifier.height(dimen(R.dimen.space_6)))
            Text(
                text = stringResource(
                    R.string.home_case_deadline,
                    formatDeadline(deadline) ?: caseStudy.deadlineWib,
                ),
                style = EduTheme.type.meta,
            )
        }
        Spacer(Modifier.height(dimen(R.dimen.space_12)))
        Text(text = action, style = EduTheme.type.link, color = EduTheme.colors.brand)
    }
}

@Composable
private fun TopicPreviewCard(
    index: Int,
    topic: Topic,
    kinesthetic: Boolean,
    vark: VarkType?,
    onClick: () -> Unit,
) {
    val order = (index + 1).coerceAtLeast(topic.sortOrder)
    val varkLabel = vark?.label ?: stringResource(R.string.home_vark_acronym)
    val statusText = when {
        topic.materialAvailable -> stringResource(R.string.home_topic_status_available, varkLabel)
        kinesthetic && topic.caseAvailable == false -> stringResource(R.string.st_topic_status_case_unavailable)
        kinesthetic -> stringResource(R.string.home_link_open_topics)
        else -> stringResource(R.string.home_topic_status_unavailable)
    }
    TopicCard(
        orderLabel = stringResource(R.string.home_topic_order_label, order.toString().padStart(2, '0')),
        title = topic.title,
        meta = "",
        status = statusText,
        statusTone = if (topic.materialAvailable) TintTone.Teal else TintTone.Neutral,
        onClick = onClick,
    )
}

@Composable
private fun AccountShortcut(fullName: String, onClick: () -> Unit) {
    val description = stringResource(R.string.home_top_bar_account_desc)
    val initials = remember(fullName) {
        fullName.splitToSequence(' ').filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.take(Character.charCount(it.codePointAt(0))) }.uppercase()
    }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(36.dp).background(EduTheme.colors.successTint, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (initials.isBlank()) {
                Icon(EduIcons.Person, contentDescription = null, tint = EduTheme.colors.success)
            } else {
                Text(text = initials, color = EduTheme.colors.success, style = EduTheme.type.chip, maxLines = 1)
            }
        }
    }
}

@Composable
private fun TopBarIcon(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = EduTheme.colors.ink,
            modifier = Modifier.size(dimen(R.dimen.size_22)),
        )
    }
}

/** First name for greetings, skipping academic titles such as "Dr." or "Prof.". */
private fun displayFirstName(fullName: String, fallback: String): String {
    val titles = setOf("dr.", "dr", "prof.", "prof", "drs.", "drs", "ir.", "ir", "h.", "hj.")
    val name = fullName.trim().split(" ")
        .firstOrNull { it.isNotBlank() && it.lowercase() !in titles }
        ?.trimEnd(',')
    return name?.takeIf { it.isNotBlank() } ?: fallback
}

@Composable
private fun greeting(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when {
        hour < 11 -> stringResource(R.string.home_time_morning)
        hour < 15 -> stringResource(R.string.home_time_afternoon)
        hour < 19 -> stringResource(R.string.home_time_evening)
        else -> stringResource(R.string.home_time_night)
    }
}
