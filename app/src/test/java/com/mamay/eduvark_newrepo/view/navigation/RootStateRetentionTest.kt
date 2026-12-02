package com.mamay.eduvark_newrepo.view.navigation

import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the PF-03 r4 root-tab policy. The planner reads real live entries, so
 * the retained Home id, the owning root id, and the canonical stack order are
 * asserted explicitly. A separate instrumented test exercises the real
 * NavController save/pop/restore behavior.
 */
class RootStateRetentionTest {

    private val studentRoots = listOf(Routes.HOME, Routes.STUDENT_TOPICS, Routes.ACCOUNT)
    private val lecturerRoots = listOf(
        Routes.HOME,
        Routes.LECTURER_TOPICS,
        Routes.LECTURER_GRADING,
        Routes.LECTURER_ANALYTICS_HUB,
        Routes.ACCOUNT,
    )
    private val adminRoots = listOf(Routes.HOME, Routes.ADMIN_USERS, Routes.ACCOUNT)
    private val rootsByRole = mapOf(
        UserRole.STUDENT to studentRoots,
        UserRole.LECTURER to lecturerRoots,
        UserRole.ADMIN to adminRoots,
    )

    @Test
    fun reselectOfEveryRootDoesNotNavigateOrPop() {
        for ((role, roots) in rootsByRole) {
            for (route in roots) {
                val backStack = if (route == Routes.HOME) stack(Routes.HOME) else stack(Routes.HOME, route)
                val plan = plan(route, role, backStack)
                assertFalse("$role reselect $route must not change", plan.changed)
                assertNull(plan.popToEntryId)
                assertNull(plan.navigateToRoute)
                assertFalse(plan.rebuildHomeAnchor)
            }
        }
    }

    @Test
    fun switchingFromARootNavigatesWithoutPoppingAReusableTab() {
        for ((role, roots) in rootsByRole) {
            for (from in roots) {
                for (to in roots) {
                    if (from == to) continue
                    val fromStack = if (from == Routes.HOME) stack(Routes.HOME) else stack(Routes.HOME, from)
                    val plan = plan(to, role, fromStack)
                    if (from != Routes.HOME && to == Routes.HOME) {
                        assertEquals(Routes.HOME, plan.popToRoute)
                        assertEquals(homeId(), plan.popToEntryId)
                        assertEquals(homeId(), plan.retainedHomeEntryId)
                        assertEquals(id(from), plan.sourceEntryId)
                        assertTrue("root -> Home saves the source tab state", plan.savePopState)
                        assertNull(plan.navigateToRoute)
                    } else {
                        assertNull("$role $from -> $to must not pop", plan.popToEntryId)
                        assertEquals(to, plan.navigateToRoute)
                    }
                    assertFalse(plan.rebuildHomeAnchor)
                }
            }
        }
    }

    @Test
    fun rootToHomeUsesTheRetainedEntryAndConfiguresTheMarker() {
        val backStack = stack(Routes.HOME, Routes.STUDENT_TOPICS)
        val plan = plan(Routes.HOME, UserRole.STUDENT, backStack)

        assertEquals(id(Routes.STUDENT_TOPICS), plan.sourceEntryId)
        assertEquals(homeId(), plan.popToEntryId)
        assertEquals(homeId(), plan.retainedHomeEntryId)
        assertTrue(plan.savePopState)
        assertFalse(plan.rebuildHomeAnchor)

        val marker = InstantHomePop(
            sourceEntryId = plan.sourceEntryId!!,
            homeEntryId = plan.retainedHomeEntryId!!,
            epoch = 7L,
            role = UserRole.STUDENT,
        )
        assertTrue(isInstantHomePopTransition(marker, id(Routes.STUDENT_TOPICS), homeId(), 7L, UserRole.STUDENT))
    }

    @Test
    fun detailOfTheActiveTabReturnsToItsRealRootEntryWithoutANewRoot() {
        val plan = plan(
            Routes.STUDENT_TOPICS,
            UserRole.STUDENT,
            stack(Routes.HOME, Routes.STUDENT_TOPICS, Routes.STUDENT_MATERIALS),
        )

        assertEquals(Routes.STUDENT_TOPICS, plan.popToRoute)
        assertEquals(id(Routes.STUDENT_TOPICS), plan.popToEntryId)
        assertNull(plan.navigateToRoute)
        assertFalse(plan.savePopState)
        assertFalse(plan.rebuildHomeAnchor)
    }

    @Test
    fun detailOpenedFromItsMappedTabIsDroppedBeforeSwitchingTabs() {
        val plan = plan(
            Routes.LECTURER_ANALYTICS_HUB,
            UserRole.LECTURER,
            stack(Routes.HOME, Routes.LECTURER_GRADING, Routes.LECTURER_CASE),
        )

        assertEquals(Routes.LECTURER_GRADING, plan.popToRoute)
        assertEquals(id(Routes.LECTURER_GRADING), plan.popToEntryId)
        assertEquals(Routes.LECTURER_ANALYTICS_HUB, plan.navigateToRoute)
    }

    @Test
    fun lecturerCaseOpenedFromTopicsReachesTheMappedAssessmentTab() {
        val plan = plan(
            Routes.LECTURER_GRADING,
            UserRole.LECTURER,
            stack(Routes.HOME, Routes.LECTURER_TOPICS, Routes.LECTURER_CASE),
        )

        assertEquals("Topik is the real parent, not the mapped Penilaian root", Routes.LECTURER_TOPICS, plan.popToRoute)
        assertEquals(id(Routes.LECTURER_TOPICS), plan.popToEntryId)
        assertEquals(Routes.LECTURER_GRADING, plan.navigateToRoute)
        assertFalse(plan.rebuildHomeAnchor)
    }

    @Test
    fun lecturerCaseOpenedFromTopicsReachesOtherTabsAndItsOwnRoot() {
        val toAnalytics = plan(
            Routes.LECTURER_ANALYTICS_HUB,
            UserRole.LECTURER,
            stack(Routes.HOME, Routes.LECTURER_TOPICS, Routes.LECTURER_CASE),
        )
        assertEquals(Routes.LECTURER_TOPICS, toAnalytics.popToRoute)
        assertEquals(Routes.LECTURER_ANALYTICS_HUB, toAnalytics.navigateToRoute)

        val toTopics = plan(
            Routes.LECTURER_TOPICS,
            UserRole.LECTURER,
            stack(Routes.HOME, Routes.LECTURER_TOPICS, Routes.LECTURER_CASE),
        )
        assertEquals(Routes.LECTURER_TOPICS, toTopics.popToRoute)
        assertNull(toTopics.navigateToRoute)
    }

    @Test
    fun detailWithoutAnyRootOnTheBackStackRebuildsAFreshBerandaAnchor() {
        val plan = plan(
            Routes.LECTURER_GRADING,
            UserRole.LECTURER,
            listOf(ShellBackStackEntry("only-case", Routes.LECTURER_CASE)),
        )

        assertTrue(plan.rebuildHomeAnchor)
        assertNull(plan.popToEntryId)
        assertEquals(Routes.LECTURER_GRADING, plan.navigateToRoute)
    }

    @Test
    fun tabSwitchFromARootWithoutBerandaRebuildsTheAnchor() {
        val plan = plan(
            Routes.LECTURER_GRADING,
            UserRole.LECTURER,
            listOf(ShellBackStackEntry("topics-only", Routes.LECTURER_TOPICS)),
        )

        assertTrue("a forward navigate without HOME cannot be anchored", plan.rebuildHomeAnchor)
        assertNull(plan.popToEntryId)
        assertEquals(Routes.LECTURER_GRADING, plan.navigateToRoute)
    }

    @Test
    fun multipleNonHomeRootsNeverUseTabOrderToChooseTheOwner() {
        val stacks = listOf(
            stack(Routes.HOME, Routes.LECTURER_TOPICS, Routes.LECTURER_GRADING),
            stack(Routes.HOME, Routes.LECTURER_GRADING, Routes.LECTURER_TOPICS),
        )
        for (backStack in stacks) {
            val plan = plan(Routes.LECTURER_ANALYTICS_HUB, UserRole.LECTURER, backStack)
            assertTrue("ambiguous owner must be rebuilt, not chosen by list order", plan.rebuildHomeAnchor)
            assertNull(plan.popToEntryId)
            assertEquals(Routes.LECTURER_ANALYTICS_HUB, plan.navigateToRoute)
        }
    }

    @Test
    fun duplicateHomeOrRootAfterDetailIsAbnormal() {
        assertFalse(isCanonicalRootStack(stack(Routes.HOME, Routes.HOME), shellRootRoutesFor(UserRole.STUDENT)))
        assertFalse(
            isCanonicalRootStack(
                stack(Routes.HOME, Routes.STUDENT_MATERIALS, Routes.ACCOUNT),
                shellRootRoutesFor(UserRole.STUDENT),
            ),
        )
        assertFalse(
            isCanonicalRootStack(
                stack(Routes.STUDENT_TOPICS, Routes.HOME),
                shellRootRoutesFor(UserRole.STUDENT),
            ),
        )
        assertTrue(
            isCanonicalRootStack(
                stack(Routes.HOME, Routes.STUDENT_TOPICS, Routes.STUDENT_MATERIALS),
                shellRootRoutesFor(UserRole.STUDENT),
            ),
        )
    }

    @Test
    fun detailOwnedByBerandaPopsToBerandaBeforeSwitchingTabs() {
        val plan = plan(
            Routes.ACCOUNT,
            UserRole.STUDENT,
            stack(Routes.HOME, Routes.STUDENT_MATERIALS),
        )

        assertEquals(Routes.HOME, plan.popToRoute)
        assertEquals(homeId(), plan.popToEntryId)
        assertEquals(Routes.ACCOUNT, plan.navigateToRoute)
        assertFalse(plan.savePopState)
        assertFalse(plan.rebuildHomeAnchor)
    }

    /**
     * Planner-only sequence: fallback rebuilds HOME, the next root switch reuses
     * that anchor, Back returns to HOME, and a detail opened from HOME still
     * selects HOME as its pop owner. Actual NavController Back is covered by the
     * instrumented test.
     */
    @Test
    fun fallbackThenTabSwitchThenDetailKeepsAValidPlannerStack() {
        val fallback = plan(
            Routes.LECTURER_GRADING,
            UserRole.LECTURER,
            listOf(ShellBackStackEntry("only-case", Routes.LECTURER_CASE)),
        )
        assertTrue(fallback.rebuildHomeAnchor)

        val switch = plan(
            Routes.LECTURER_ANALYTICS_HUB,
            UserRole.LECTURER,
            stack(Routes.HOME, Routes.LECTURER_GRADING),
        )
        assertFalse(switch.rebuildHomeAnchor)
        assertNull(switch.popToEntryId)
        assertEquals(Routes.LECTURER_ANALYTICS_HUB, switch.navigateToRoute)

        val detailFromHome = plan(
            Routes.LECTURER_GRADING,
            UserRole.LECTURER,
            stack(Routes.HOME, Routes.LECTURER_CASE),
        )
        assertEquals(Routes.HOME, detailFromHome.popToRoute)
        assertEquals(homeId(), detailFromHome.popToEntryId)
        assertEquals(Routes.LECTURER_GRADING, detailFromHome.navigateToRoute)
    }

    @Test
    fun presentRootsAreRoleScopedAndComeFromTheLiveStack() {
        val present = setOf(Routes.HOME, Routes.LECTURER_TOPICS, Routes.STUDENT_TOPICS)

        assertEquals(
            listOf(Routes.HOME, Routes.LECTURER_TOPICS),
            shellRootsPresent(UserRole.LECTURER) { it in present },
        )
        assertEquals(
            listOf(Routes.HOME, Routes.STUDENT_TOPICS),
            shellRootsPresent(UserRole.STUDENT) { it in present },
        )
        assertTrue(shellRootsPresent(UserRole.ADMIN) { false }.isEmpty())
        assertTrue(shellRootsPresent(null) { true }.isEmpty())
    }

    @Test
    fun foreignRootOrMissingRoleIsNotNavigated() {
        val foreign = plan(Routes.LECTURER_TOPICS, UserRole.STUDENT, stack(Routes.HOME))
        assertFalse(foreign.changed)
        assertNull(foreign.popToEntryId)
        assertNull(foreign.navigateToRoute)
        assertFalse(foreign.rebuildHomeAnchor)

        val missingRole = plan(Routes.HOME, null, stack(Routes.HOME))
        assertFalse(missingRole.changed)
        assertNull(missingRole.popToEntryId)
        assertNull(missingRole.navigateToRoute)
        assertFalse(missingRole.rebuildHomeAnchor)
    }

    @Test
    fun terminalSessionAndRoleChangeResetSavedState() {
        assertTrue(shouldResetRootState(UserRole.STUDENT, null))
        assertTrue(shouldResetRootState(UserRole.LECTURER, UserRole.ADMIN))
        assertTrue(shouldResetRootState(UserRole.ADMIN, UserRole.STUDENT))
    }

    @Test
    fun loginAndTokenRefreshKeepTheCurrentSessionState() {
        assertFalse(shouldResetRootState(null, null))
        assertFalse("login from the auth gate is handled by LoginScreen", shouldResetRootState(null, UserRole.STUDENT))
        assertFalse("access-token rotation must not clear loaded roots", shouldResetRootState(UserRole.STUDENT, UserRole.STUDENT))
        assertFalse(shouldResetRootState(UserRole.LECTURER, UserRole.LECTURER))
    }

    @Test
    fun abnormalStackIsRebuiltEvenWhenTheActiveScreenIsARoot() {
        val plan = plan(
            Routes.STUDENT_TOPICS,
            UserRole.STUDENT,
            stack(Routes.HOME, Routes.STUDENT_TOPICS, Routes.ACCOUNT),
        )

        assertTrue("multiple non-Home roots are abnormal", plan.rebuildHomeAnchor)
        assertEquals(Routes.STUDENT_TOPICS, plan.navigateToRoute)
        assertNull(plan.popToEntryId)
    }

    @Test
    fun abnormalDetailStackIsRebuiltInsteadOfChoosingATabOwner() {
        val plan = plan(
            Routes.STUDENT_TOPICS,
            UserRole.STUDENT,
            stack(Routes.HOME, Routes.STUDENT_TOPICS, Routes.ACCOUNT, Routes.STUDENT_MATERIALS),
        )

        assertTrue(plan.rebuildHomeAnchor)
        assertEquals(Routes.STUDENT_TOPICS, plan.navigateToRoute)
        assertNull(plan.popToEntryId)
    }

    @Test
    fun instantHomePopMarkerMatchesOnlyTheExactEntriesEpochAndRole() {
        val marker = InstantHomePop(
            sourceEntryId = "topics-entry",
            homeEntryId = "home-entry",
            epoch = 7L,
            role = UserRole.STUDENT,
        )

        assertTrue(isInstantHomePopTransition(marker, "topics-entry", "home-entry", 7L, UserRole.STUDENT))
        assertFalse(
            "a new session must not reuse the old marker",
            isInstantHomePopTransition(marker, "topics-entry", "home-entry", 8L, UserRole.STUDENT),
        )
        assertFalse(
            "a different role must not reuse the marker",
            isInstantHomePopTransition(marker, "topics-entry", "home-entry", 7L, UserRole.LECTURER),
        )
        assertFalse(
            "a different source entry must keep the default pop animation",
            isInstantHomePopTransition(marker, "other-entry", "home-entry", 7L, UserRole.STUDENT),
        )
        assertFalse(
            "the target must be the retained Home entry",
            isInstantHomePopTransition(marker, "topics-entry", "other-home", 7L, UserRole.STUDENT),
        )
        assertFalse(
            "absent epoch means the shell is not active",
            isInstantHomePopTransition(marker, "topics-entry", "home-entry", null, UserRole.STUDENT),
        )
        assertFalse(isInstantHomePopTransition(null, "topics-entry", "home-entry", 7L, UserRole.STUDENT))
    }

    @Test
    fun varkContentChangeRebuildsTheShellOrReentersTheGate() {
        val visual = activeVarkSession(VarkType.VISUAL)
        val aural = activeVarkSession(VarkType.AURAL)

        assertEquals(SessionContentChange.NONE, sessionContentChange("VISUAL", visual, insideShell = true))
        assertEquals(SessionContentChange.REBUILD_SHELL, sessionContentChange("VISUAL", aural, insideShell = true))
        assertEquals(
            SessionContentChange.REENTER_GATE,
            sessionContentChange("VISUAL", activeVarkSession(null), insideShell = true),
        )
        assertEquals(
            "a gate outside the shell must not trigger a shell rebuild",
            SessionContentChange.NONE,
            sessionContentChange("VISUAL", aural, insideShell = false),
        )
    }

    private fun activeVarkSession(activeVark: VarkType?) = SessionSnapshot.Active(
        epoch = 3L,
        role = UserRole.STUDENT,
        userId = "student-id",
        fullName = "Student",
        mustChangePassword = false,
        varkRequired = true,
        activeVark = activeVark,
    )

    private fun plan(
        target: String,
        role: UserRole?,
        backStack: List<ShellBackStackEntry>,
    ) = planRootTabNavigation(target, role, backStack)

    private fun stack(vararg routes: String): List<ShellBackStackEntry> =
        routes.mapIndexed { index, route ->
            ShellBackStackEntry(id = if (route == Routes.HOME && index == 0) homeId() else "$route#$index", route = route)
        }

    private fun id(route: String): String = if (route == Routes.HOME) homeId() else "$route#1"

    private fun homeId(): String = "${Routes.HOME}#0"
}
