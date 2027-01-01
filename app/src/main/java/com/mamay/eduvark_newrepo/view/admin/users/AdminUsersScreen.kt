package com.mamay.eduvark_newrepo.view.admin.users

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.domain.model.AdminAccountStatus
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.ui.components.EduDropdown
import com.mamay.eduvark_newrepo.ui.components.EduField
import com.mamay.eduvark_newrepo.ui.components.EduIcons
import com.mamay.eduvark_newrepo.ui.components.EduPullToRefresh
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.ErrorBlock
import com.mamay.eduvark_newrepo.ui.components.Eyebrow
import com.mamay.eduvark_newrepo.ui.components.FieldLabel
import com.mamay.eduvark_newrepo.ui.components.LoadingBlock
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.PrimaryButton
import com.mamay.eduvark_newrepo.ui.components.ScrollColumn
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.components.UserCard
import kotlinx.coroutines.delay
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.ui.theme.dimen

/** Debounce applied while typing in the search field before asking the ViewModel. */
private const val SEARCH_DEBOUNCE_MS = 400L

@Composable
fun AdminUsersScreen(
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    onCreateUser: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AdminUsersViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Reopening the list after the ViewModel already holds a query must not
    // clear it just because the field state was recreated.
    var query by rememberSaveable { mutableStateOf(viewModel.state.value.query) }

    LifecycleResumeEffect(Unit) {
        // First composition loads; later resumes refresh only when a mutation
        // advanced the cache generation. Visiting a detail screen must not
        // reload the whole list.
        viewModel.revalidate()
        onPauseOrDispose { }
    }

    LaunchedEffect(query) {
        if (query == state.query) return@LaunchedEffect
        delay(SEARCH_DEBOUNCE_MS)
        if (query != state.query) viewModel.search(query)
    }

    val activeFilter = AdminUsersFilter(role = state.roleFilter, status = state.statusFilter)
    val pageCount = if (state.pageSize <= 0) {
        1
    } else {
        (state.total + state.pageSize - 1) / state.pageSize
    }
    val hasFilter = query.isNotBlank() ||
        state.query.isNotBlank() ||
        state.roleFilter != null ||
        state.statusFilter != null
    val allRolesLabel = stringResource(R.string.admin_filter_all_roles)
    val allStatusLabel = stringResource(R.string.admin_filter_all_status)
    val filterFormat = stringResource(R.string.admin_filter_label)
    val activeFilterLabel = filterLabel(activeFilter, allRolesLabel, allStatusLabel, filterFormat)

    EduScreen(
        title = stringResource(R.string.admin_users_title),
        onBack = onBack,
        modifier = modifier,
    ) { padding ->
        EduPullToRefresh(
            isRefreshing = state.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.padding(padding),
        ) {
        ScrollColumn(spacing = dimen(R.dimen.space_0)) {
            if (state.refreshError != null) {
                NoticeCard(text = state.refreshError.orEmpty(), tone = TintTone.Danger)
                Spacer(Modifier.height(dimen(R.dimen.space_16)))
            }
            Eyebrow(pluralStringResource(R.plurals.admin_users_registered_count, state.total, state.total))
            Spacer(Modifier.height(dimen(R.dimen.space_10)))
            Text(text = stringResource(R.string.admin_users_headline), style = EduTheme.type.display)
            Spacer(Modifier.height(dimen(R.dimen.space_10)))
            Text(text = stringResource(R.string.admin_users_subtitle), style = EduTheme.type.body)

            Spacer(Modifier.height(dimen(R.dimen.space_22)))
            FieldLabel(stringResource(R.string.admin_users_search_label))
            EduField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.testTag("admin_users_search_field"),
                placeholder = stringResource(R.string.admin_users_search_placeholder),
            )

            Spacer(Modifier.height(dimen(R.dimen.space_16)))
            FieldLabel(stringResource(R.string.admin_users_filter_label))
            EduDropdown(
                value = activeFilterLabel,
                options = AdminUsersFilters.map {
                    filterLabel(it, allRolesLabel, allStatusLabel, filterFormat)
                },
                onSelect = { label ->
                    val picked = AdminUsersFilters.firstOrNull {
                        filterLabel(it, allRolesLabel, allStatusLabel, filterFormat) == label
                    }
                    if (picked != null) viewModel.setFilters(picked.role, picked.status)
                },
            )

            Spacer(Modifier.height(dimen(R.dimen.space_18)))
            PrimaryButton(text = stringResource(R.string.admin_users_create_button), onClick = onCreateUser)

            Spacer(Modifier.height(dimen(R.dimen.space_20)))
            val error = state.error
            when {
                state.isLoading && state.users.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(dimen(R.dimen.size_180)),
                    ) {
                        LoadingBlock()
                    }
                }

                error != null && state.users.isEmpty() -> {
                    ErrorBlock(
                        message = error,
                        onRetry = { viewModel.retry() },
                    )
                }

                state.users.isEmpty() -> {
                    NoticeCard(
                        text = if (hasFilter) {
                            stringResource(R.string.admin_users_empty_filtered)
                        } else {
                            stringResource(R.string.admin_users_empty)
                        },
                        tone = TintTone.Neutral,
                    )
                }

                else -> {
                    if (error != null) {
                        NoticeCard(text = error, tone = TintTone.Danger)
                        Spacer(Modifier.height(dimen(R.dimen.space_12)))
                    }
                    state.users.forEachIndexed { index, user ->
                        if (index > 0) Spacer(Modifier.height(dimen(R.dimen.space_12)))
                        val membership = adminMembershipState(user.role, user.enrollmentStatus)
                        val membershipLabel = when (membership) {
                            AdminMembershipState.ACTIVE -> stringResource(R.string.admin_membership_active)
                            AdminMembershipState.LEFT -> stringResource(R.string.admin_membership_left)
                            AdminMembershipState.NONE -> null
                        }
                        UserCard(
                            name = user.fullName,
                            meta = stringResource(
                                R.string.admin_user_meta,
                                user.loginId,
                                user.role.label,
                            ),
                            status = if (membershipLabel != null) {
                                stringResource(
                                    R.string.admin_account_membership,
                                    user.status.label,
                                    membershipLabel,
                                )
                            } else {
                                user.status.label
                            },
                            statusTone = when {
                                membership == AdminMembershipState.LEFT -> TintTone.Danger
                                user.status == AdminAccountStatus.ACTIVE -> TintTone.Teal
                                else -> TintTone.Danger
                            },
                            onClick = { onOpenUser(user.id) },
                        )
                    }

                    if (pageCount > 1) {
                        Spacer(Modifier.height(dimen(R.dimen.space_18)))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PageLink(
                                text = stringResource(R.string.admin_users_prev_page),
                                icon = EduIcons.ChevronLeft,
                                iconAfter = false,
                                enabled = state.page > 1 && !state.isLoading,
                                onClick = viewModel::previousPage,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = stringResource(
                                    R.string.admin_users_page_of,
                                    state.page,
                                    pageCount,
                                ),
                                style = EduTheme.type.bodySmall,
                            )
                            Spacer(Modifier.weight(1f))
                            PageLink(
                                text = stringResource(R.string.admin_users_next_page),
                                icon = EduIcons.ChevronRight,
                                iconAfter = true,
                                enabled = state.page < pageCount && !state.isLoading,
                                onClick = viewModel::nextPage,
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

/** One selectable combination of the role and status filters. */
private data class AdminUsersFilter(
    val role: UserRole?,
    val status: AdminAccountStatus?,
)

/**
 * Localised dropdown label of a filter combination. The caller resolves the
 * literal labels from resources because this helper runs outside composition.
 */
private fun filterLabel(
    filter: AdminUsersFilter,
    allRoles: String,
    allStatus: String,
    format: String,
): String = format.format(
    filter.role?.label ?: allRoles,
    filter.status?.label ?: allStatus,
)

private val AdminUsersFilters: List<AdminUsersFilter> = buildList {
    add(AdminUsersFilter(role = null, status = null))
    UserRole.entries.forEach { role ->
        add(AdminUsersFilter(role = role, status = null))
        AdminAccountStatus.entries.forEach { status ->
            add(AdminUsersFilter(role = role, status = status))
        }
    }
    AdminAccountStatus.entries.forEach { status ->
        add(AdminUsersFilter(role = null, status = status))
    }
}

@Composable
private fun PageLink(
    text: String,
    icon: ImageVector,
    iconAfter: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val color = if (enabled) EduTheme.colors.lavenderDim else EduTheme.colors.mutedSoft
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(dimen(R.dimen.radius_8)))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = dimen(R.dimen.radius_4), vertical = dimen(R.dimen.radius_6)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!iconAfter) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(dimen(R.dimen.size_16)),
            )
            Spacer(Modifier.width(dimen(R.dimen.space_4)))
        }
        Text(text = text, style = EduTheme.type.link.copy(color = color))
        if (iconAfter) {
            Spacer(Modifier.width(dimen(R.dimen.space_4)))
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(dimen(R.dimen.size_16)),
            )
        }
    }
}
