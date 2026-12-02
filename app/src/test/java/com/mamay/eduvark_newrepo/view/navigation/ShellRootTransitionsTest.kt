package com.mamay.eduvark_newrepo.view.navigation

import com.mamay.eduvark_newrepo.domain.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the exact route-pair decision used by the NavHost.
 *
 * The bar jumps instantly only for a forward move between two different roots
 * of the signed-in role. Reselect, detail screens, the auth flow, foreign-role
 * roots, and null routes must keep the default transition so Back, detail, and
 * session behavior stay unchanged.
 */
class ShellRootTransitionsTest {

    private val studentRoots = listOf(
        Routes.HOME,
        Routes.STUDENT_TOPICS,
        Routes.ACCOUNT,
    )

    private val lecturerRoots = listOf(
        Routes.HOME,
        Routes.LECTURER_TOPICS,
        Routes.LECTURER_GRADING,
        Routes.LECTURER_ANALYTICS_HUB,
        Routes.ACCOUNT,
    )

    private val adminRoots = listOf(
        Routes.HOME,
        Routes.ADMIN_USERS,
        Routes.ACCOUNT,
    )

    private val rootRoutesByRole = mapOf(
        UserRole.STUDENT to studentRoots,
        UserRole.LECTURER to lecturerRoots,
        UserRole.ADMIN to adminRoots,
    )

    private val detailRoutes = listOf(
        Routes.STUDENT_MATERIALS,
        Routes.STUDENT_CASE,
        Routes.LECTURER_MATERIALS,
        Routes.LECTURER_CASE,
        Routes.LECTURER_SUBMISSIONS,
        Routes.LECTURER_GRADE,
        Routes.LECTURER_ANALYTICS,
        Routes.ADMIN_CREATE_USER,
        Routes.ADMIN_USER_DETAIL,
    )

    @Test
    fun rootsMatchEveryRoleTabDestination() {
        for (role in UserRole.values()) {
            val expected = shellTabsFor(role).mapNotNull { tab -> shellRouteFor(role, tab) }.toSet()
            assertEquals("$role roots", expected, shellRootRoutesFor(role))
        }
        assertEquals(studentRoots.toSet(), shellRootRoutesFor(UserRole.STUDENT))
        assertEquals(lecturerRoots.toSet(), shellRootRoutesFor(UserRole.LECTURER))
        assertEquals(adminRoots.toSet(), shellRootRoutesFor(UserRole.ADMIN))
    }

    @Test
    fun forwardMoveBetweenDifferentRootsIsInstant() {
        for (role in UserRole.values()) {
            for (from in rootRoutesByRole.getValue(role)) {
                for (to in rootRoutesByRole.getValue(role)) {
                    if (from == to) continue
                    assertTrue(
                        "$role $from -> $to must be instant",
                        shouldUseInstantRootTransition(from, to, role),
                    )
                }
            }
        }
    }

    @Test
    fun reselectKeepsDefaultTransition() {
        for (role in UserRole.values()) {
            for (route in rootRoutesByRole.getValue(role)) {
                assertFalse(
                    "$role reselect $route must keep the default",
                    shouldUseInstantRootTransition(route, route, role),
                )
            }
        }
    }

    @Test
    fun detailOnEitherSideKeepsDefaultTransition() {
        for (role in UserRole.values()) {
            for (root in rootRoutesByRole.getValue(role)) {
                for (detail in detailRoutes) {
                    assertFalse(
                        "$role root $root -> detail $detail must keep the default",
                        shouldUseInstantRootTransition(root, detail, role),
                    )
                    assertFalse(
                        "$role detail $detail -> root $root must keep the default",
                        shouldUseInstantRootTransition(detail, root, role),
                    )
                }
            }
        }
        assertFalse(
            "detail -> detail must keep the default",
            shouldUseInstantRootTransition(Routes.STUDENT_MATERIALS, Routes.STUDENT_CASE, UserRole.STUDENT),
        )
    }

    @Test
    fun authFlowKeepsDefaultTransition() {
        val gates = listOf(
            Routes.LOGIN,
            Routes.SERVER_SETTINGS,
            Routes.CHANGE_PASSWORD,
            Routes.CHANGE_PASSWORD_SELF,
            Routes.VARK,
        )
        for (role in UserRole.values()) {
            for (gate in gates) {
                assertFalse(
                    "$gate -> ${Routes.HOME} must keep the default",
                    shouldUseInstantRootTransition(gate, Routes.HOME, role),
                )
                assertFalse(
                    "${Routes.HOME} -> $gate must keep the default",
                    shouldUseInstantRootTransition(Routes.HOME, gate, role),
                )
            }
        }
    }

    @Test
    fun foreignRoleRootKeepsDefaultTransition() {
        assertFalse(
            "student shell cannot move to a lecturer root",
            shouldUseInstantRootTransition(Routes.HOME, Routes.LECTURER_TOPICS, UserRole.STUDENT),
        )
        assertFalse(
            "lecturer shell cannot move to an admin root",
            shouldUseInstantRootTransition(Routes.HOME, Routes.ADMIN_USERS, UserRole.LECTURER),
        )
        assertFalse(
            "admin shell cannot move to a student root",
            shouldUseInstantRootTransition(Routes.HOME, Routes.STUDENT_TOPICS, UserRole.ADMIN),
        )
        assertFalse(
            "lecturer shell cannot move between lecturer roots without a role",
            shouldUseInstantRootTransition(Routes.HOME, Routes.LECTURER_GRADING, null),
        )
    }

    @Test
    fun nullRoutesKeepDefaultTransition() {
        for (role in UserRole.values()) {
            assertFalse(
                "$role null -> HOME must keep the default",
                shouldUseInstantRootTransition(null, Routes.HOME, role),
            )
            assertFalse(
                "$role HOME -> null must keep the default",
                shouldUseInstantRootTransition(Routes.HOME, null, role),
            )
            assertFalse(
                "$role null -> null must keep the default",
                shouldUseInstantRootTransition(null, null, role),
            )
        }
    }
}
