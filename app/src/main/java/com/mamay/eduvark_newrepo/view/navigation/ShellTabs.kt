package com.mamay.eduvark_newrepo.view.navigation

import androidx.annotation.StringRes
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.domain.model.UserRole

/**
 * One tab of the persistent bottom bar.
 *
 * [labelRes] is the only presentation detail kept in the model on purpose: the
 * icon is resolved by the UI layer and the destination by [shellRouteFor], so
 * this file stays pure Kotlin and can be unit-tested on the JVM.
 */
enum class ShellTab(@param:StringRes val labelRes: Int) {
    HOME(R.string.nav_beranda),
    TOPICS(R.string.nav_topik),
    ASSESSMENTS(R.string.nav_penilaian),
    ANALYTICS(R.string.nav_analitik),
    ACCOUNT(R.string.nav_akun),
    USERS(R.string.nav_akun),
    PROFILE(R.string.nav_profil),
}

/**
 * Ordered tabs shown for [role]; this is the single source of truth for the
 * bar's contents and order. The order matches the shells that existed before
 * the bar became global (student: Beranda/Topik/Akun, lecturer: Beranda/Topik/
 * Penilaian/Analitik/Akun, admin: Beranda/Akun/Profil).
 */
fun shellTabsFor(role: UserRole): List<ShellTab> = when (role) {
    UserRole.STUDENT -> listOf(ShellTab.HOME, ShellTab.TOPICS, ShellTab.ACCOUNT)
    UserRole.LECTURER -> listOf(
        ShellTab.HOME,
        ShellTab.TOPICS,
        ShellTab.ASSESSMENTS,
        ShellTab.ANALYTICS,
        ShellTab.ACCOUNT,
    )
    UserRole.ADMIN -> listOf(ShellTab.HOME, ShellTab.USERS, ShellTab.PROFILE)
}

/**
 * Resolves the active tab from the current navigation destination's route
 * pattern (e.g. `student/topics/{topicId}/materials`).
 *
 * Returns `null` when the route belongs to a destination that must not show the
 * bar (login, server settings, change password, VARK selection) or when the
 * route is not a destination of [role]'s shell. A `null` result always hides the
 * bar, so a stale/foreign destination can never keep the bar visible.
 */
fun shellTabFor(role: UserRole, route: String?): ShellTab? = when (role) {
    UserRole.STUDENT -> when (route) {
        Routes.HOME -> ShellTab.HOME
        Routes.STUDENT_TOPICS,
        Routes.STUDENT_MATERIALS,
        Routes.STUDENT_CASE,
        -> ShellTab.TOPICS
        Routes.ACCOUNT -> ShellTab.ACCOUNT
        else -> null
    }
    UserRole.LECTURER -> when (route) {
        Routes.HOME -> ShellTab.HOME
        Routes.LECTURER_TOPICS,
        Routes.LECTURER_MATERIALS,
        -> ShellTab.TOPICS
        Routes.LECTURER_GRADING,
        Routes.LECTURER_CASE,
        Routes.LECTURER_SUBMISSIONS,
        Routes.LECTURER_GRADE,
        -> ShellTab.ASSESSMENTS
        Routes.LECTURER_ANALYTICS_HUB,
        Routes.LECTURER_ANALYTICS,
        -> ShellTab.ANALYTICS
        Routes.ACCOUNT -> ShellTab.ACCOUNT
        else -> null
    }
    UserRole.ADMIN -> when (route) {
        Routes.HOME -> ShellTab.HOME
        Routes.ADMIN_USERS,
        Routes.ADMIN_CREATE_USER,
        Routes.ADMIN_USER_DETAIL,
        -> ShellTab.USERS
        Routes.ACCOUNT -> ShellTab.PROFILE
        else -> null
    }
}

/**
 * Destination opened when [tab] is tapped for [role]. `null` means the tab is
 * not part of the role's shell (defensive: the bar only renders
 * [shellTabsFor(role)], so this should not happen).
 */
fun shellRouteFor(role: UserRole, tab: ShellTab): String? = when (role) {
    UserRole.STUDENT -> when (tab) {
        ShellTab.HOME -> Routes.HOME
        ShellTab.TOPICS -> Routes.STUDENT_TOPICS
        ShellTab.ACCOUNT -> Routes.ACCOUNT
        else -> null
    }
    UserRole.LECTURER -> when (tab) {
        ShellTab.HOME -> Routes.HOME
        ShellTab.TOPICS -> Routes.LECTURER_TOPICS
        ShellTab.ASSESSMENTS -> Routes.LECTURER_GRADING
        ShellTab.ANALYTICS -> Routes.LECTURER_ANALYTICS_HUB
        ShellTab.ACCOUNT -> Routes.ACCOUNT
        else -> null
    }
    UserRole.ADMIN -> when (tab) {
        ShellTab.HOME -> Routes.HOME
        ShellTab.USERS -> Routes.ADMIN_USERS
        ShellTab.PROFILE -> Routes.ACCOUNT
        else -> null
    }
}
