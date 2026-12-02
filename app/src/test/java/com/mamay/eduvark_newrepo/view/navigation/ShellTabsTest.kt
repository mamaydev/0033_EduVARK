package com.mamay.eduvark_newrepo.view.navigation

import com.mamay.eduvark_newrepo.domain.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chart of the persistent bottom bar. These tests pin the route<->tab mapping for
 * every shell so a navigation change cannot silently move a tab, show the bar on
 * a bar-less screen, or show a role's shell on another role's destinations.
 */
class ShellTabsTest {

    @Test
    fun studentShellKeepsLegacyOrder() {
        assertEquals(
            listOf(ShellTab.HOME, ShellTab.TOPICS, ShellTab.ACCOUNT),
            shellTabsFor(UserRole.STUDENT),
        )
    }

    @Test
    fun lecturerShellKeepsLegacyOrder() {
        assertEquals(
            listOf(
                ShellTab.HOME,
                ShellTab.TOPICS,
                ShellTab.ASSESSMENTS,
                ShellTab.ANALYTICS,
                ShellTab.ACCOUNT,
            ),
            shellTabsFor(UserRole.LECTURER),
        )
    }

    @Test
    fun adminShellKeepsLegacyOrder() {
        assertEquals(
            listOf(ShellTab.HOME, ShellTab.USERS, ShellTab.PROFILE),
            shellTabsFor(UserRole.ADMIN),
        )
    }

    @Test
    fun studentRoutesMapToStudentTabs() {
        assertEquals(ShellTab.HOME, shellTabFor(UserRole.STUDENT, Routes.HOME))
        assertEquals(ShellTab.TOPICS, shellTabFor(UserRole.STUDENT, Routes.STUDENT_TOPICS))
        assertEquals(
            ShellTab.TOPICS,
            shellTabFor(UserRole.STUDENT, Routes.STUDENT_MATERIALS),
        )
        assertEquals(ShellTab.TOPICS, shellTabFor(UserRole.STUDENT, Routes.STUDENT_CASE))
        assertEquals(ShellTab.ACCOUNT, shellTabFor(UserRole.STUDENT, Routes.ACCOUNT))
    }

    @Test
    fun lecturerRoutesMapToLecturerTabs() {
        assertEquals(ShellTab.HOME, shellTabFor(UserRole.LECTURER, Routes.HOME))
        assertEquals(ShellTab.TOPICS, shellTabFor(UserRole.LECTURER, Routes.LECTURER_TOPICS))
        assertEquals(
            ShellTab.TOPICS,
            shellTabFor(UserRole.LECTURER, Routes.LECTURER_MATERIALS),
        )
        assertEquals(
            ShellTab.ASSESSMENTS,
            shellTabFor(UserRole.LECTURER, Routes.LECTURER_GRADING),
        )
        assertEquals(
            ShellTab.ASSESSMENTS,
            shellTabFor(UserRole.LECTURER, Routes.LECTURER_CASE),
        )
        assertEquals(
            ShellTab.ASSESSMENTS,
            shellTabFor(UserRole.LECTURER, Routes.LECTURER_SUBMISSIONS),
        )
        assertEquals(
            ShellTab.ASSESSMENTS,
            shellTabFor(UserRole.LECTURER, Routes.LECTURER_GRADE),
        )
        assertEquals(
            ShellTab.ANALYTICS,
            shellTabFor(UserRole.LECTURER, Routes.LECTURER_ANALYTICS_HUB),
        )
        assertEquals(
            ShellTab.ANALYTICS,
            shellTabFor(UserRole.LECTURER, Routes.LECTURER_ANALYTICS),
        )
        assertEquals(ShellTab.ACCOUNT, shellTabFor(UserRole.LECTURER, Routes.ACCOUNT))
    }

    @Test
    fun adminRoutesMapToAdminTabs() {
        assertEquals(ShellTab.HOME, shellTabFor(UserRole.ADMIN, Routes.HOME))
        assertEquals(ShellTab.USERS, shellTabFor(UserRole.ADMIN, Routes.ADMIN_USERS))
        assertEquals(ShellTab.USERS, shellTabFor(UserRole.ADMIN, Routes.ADMIN_CREATE_USER))
        assertEquals(ShellTab.USERS, shellTabFor(UserRole.ADMIN, Routes.ADMIN_USER_DETAIL))
        assertEquals(ShellTab.PROFILE, shellTabFor(UserRole.ADMIN, Routes.ACCOUNT))
    }

    @Test
    fun barLessRoutesHideTheBarForEveryRole() {
        val barLess = listOf(
            Routes.LOGIN,
            Routes.SERVER_SETTINGS,
            Routes.CHANGE_PASSWORD,
            Routes.CHANGE_PASSWORD_SELF,
            Routes.VARK,
        )
        UserRole.entries.forEach { role ->
            barLess.forEach { route ->
                assertNull("$role must not show the bar on $route", shellTabFor(role, route))
            }
        }
    }

    @Test
    fun unknownAndMissingRoutesHideTheBar() {
        UserRole.entries.forEach { role ->
            assertNull(shellTabFor(role, null))
            assertNull(shellTabFor(role, "not/a/destination"))
        }
    }

    @Test
    fun anotherRolesDestinationsAreRejected() {
        // The bar must never appear on a destination outside the active role.
        assertNull(shellTabFor(UserRole.STUDENT, Routes.LECTURER_GRADING))
        assertNull(shellTabFor(UserRole.STUDENT, Routes.LECTURER_ANALYTICS_HUB))
        assertNull(shellTabFor(UserRole.STUDENT, Routes.ADMIN_USERS))
        assertNull(shellTabFor(UserRole.LECTURER, Routes.STUDENT_TOPICS))
        assertNull(shellTabFor(UserRole.LECTURER, Routes.ADMIN_USERS))
        assertNull(shellTabFor(UserRole.ADMIN, Routes.STUDENT_TOPICS))
        assertNull(shellTabFor(UserRole.ADMIN, Routes.LECTURER_GRADING))
    }

    @Test
    fun everyShellTabRoundTripsToItsDestination() {
        UserRole.entries.forEach { role ->
            shellTabsFor(role).forEach { tab ->
                val route = shellRouteFor(role, tab)
                assertTrue("$role/$tab has no destination", route != null)
                assertEquals("$role/$tab must own its destination", tab, shellTabFor(role, route))
            }
        }
    }

    @Test
    fun shellRouteForRejectsTabsOutsideTheRole() {
        assertNull(shellRouteFor(UserRole.STUDENT, ShellTab.USERS))
        assertNull(shellRouteFor(UserRole.STUDENT, ShellTab.ASSESSMENTS))
        assertNull(shellRouteFor(UserRole.LECTURER, ShellTab.USERS))
        assertNull(shellRouteFor(UserRole.LECTURER, ShellTab.PROFILE))
        assertNull(shellRouteFor(UserRole.ADMIN, ShellTab.TOPICS))
        assertNull(shellRouteFor(UserRole.ADMIN, ShellTab.ANALYTICS))
    }

    @Test
    fun tabsOfOneRoleNeverShareADestination() {
        UserRole.entries.forEach { role ->
            val routes = shellTabsFor(role).mapNotNull { shellRouteFor(role, it) }
            assertEquals("$role has duplicate tab destinations", routes.size, routes.toSet().size)
        }
    }

    @Test
    fun barTitlesUseTheExistingIndonesianLabels() {
        // Guards against a tab losing its label while the routing tests still pass.
        assertTrue(shellTabsFor(UserRole.STUDENT).all { it.labelRes != 0 })
        assertTrue(shellTabsFor(UserRole.LECTURER).all { it.labelRes != 0 })
        assertTrue(shellTabsFor(UserRole.ADMIN).all { it.labelRes != 0 })
    }
}
