package com.mamay.eduvark_newrepo.view.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mamay.eduvark_newrepo.domain.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Uses a real [NavHostController] (not the pure planner) to pin the PF-03 R1/R3
 * contracts: the Topik -> Beranda tab tap is an instant pop to the retained Home
 * entry, normal Back keeps the default transition, a detail is dropped before
 * its tab is saved, and an abnormal stack is rebuilt instead of restoring an old
 * snapshot.
 */
@RunWith(AndroidJUnit4::class)
class RootTabNavigationInstrumentedTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var nav: NavHostController
    private var epoch = 42L
    private var marker by mutableStateOf<InstantHomePop?>(null)

    /** Role of the shell under test; transitions and the planner must agree. */
    private var activeRole = UserRole.STUDENT

    @Test
    fun tapTopicsThenHomePopsToTheSameHomeEntryAndRestoresTopikContent() {
        launch()
        val homeEntryId = homeEntryId()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        assertEquals(Routes.STUDENT_TOPICS, route())
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-1")
        val topicsEntryId = entryId(Routes.STUDENT_TOPICS)

        val result = compose.runOnIdle {
            nav.openRoot(Routes.HOME, UserRole.STUDENT, epoch).also { marker = it.instantHomePop }
        }

        compose.waitForIdle()
        assertEquals(Routes.HOME, route())
        assertEquals("Home must be the retained entry, not a new one", homeEntryId, homeEntryId())
        assertEquals(topicsEntryId, result.instantHomePop?.sourceEntryId)
        assertEquals(homeEntryId, result.instantHomePop?.homeEntryId)
        assertTrue(
            isInstantHomePopTransition(
                result.instantHomePop,
                topicsEntryId,
                homeEntryId,
                epoch,
                UserRole.STUDENT,
            ),
        )
        assertFalse(
            "a different session epoch must reject the marker",
            isInstantHomePopTransition(
                result.instantHomePop,
                topicsEntryId,
                homeEntryId,
                epoch + 1,
                UserRole.STUDENT,
            ),
        )

        // Revisit: the saved Topik state is restored, proving the pop saved it.
        val revisit = compose.runOnIdle {
            nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch).also {
                marker = it.instantHomePop
            }
        }
        compose.waitForIdle()
        assertEquals(Routes.STUDENT_TOPICS, route())
        assertEquals("saved Topik entry must be reused", topicsEntryId, entryId(Routes.STUDENT_TOPICS))
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-2")
        assertNull(revisit.instantHomePop)
        assertNull(marker)

        // Normal Back from Topik is not a tab tap and must not see a marker.
        compose.runOnIdle { nav.popBackStack() }
        compose.waitForIdle()
        assertEquals(Routes.HOME, route())
        assertFalse(
            isInstantHomePopTransition(
                marker,
                topicsEntryId,
                homeEntryId,
                epoch,
                UserRole.STUDENT,
            ),
        )
    }

    @Test
    fun markerIsPublishedBeforeTheHomePopIsDispatched() {
        launch()
        val homeId = homeEntryId()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        val topicsId = entryId(Routes.STUDENT_TOPICS)

        var markerAtPopCall: InstantHomePop? = null
        compose.runOnIdle {
            nav.openRoot(
                route = Routes.HOME,
                role = UserRole.STUDENT,
                sessionEpoch = epoch,
                popRoot = { target, saveState ->
                    markerAtPopCall = marker
                    nav.popBackStack(target, inclusive = false, saveState = saveState)
                },
                onInstantHomePop = { marker = it },
            )
        }
        compose.waitForIdle()

        assertNotNull("the marker must be installed before popBackStack", markerAtPopCall)
        assertEquals(topicsId, markerAtPopCall?.sourceEntryId)
        assertEquals(homeId, markerAtPopCall?.homeEntryId)
        assertEquals(Routes.HOME, route())
    }

    @Test
    fun reselectingTheActiveTabIsANoOp() {
        launch()
        val homeEntryId = homeEntryId()

        val result = compose.runOnIdle {
            nav.openRoot(Routes.HOME, UserRole.STUDENT, epoch)
        }
        compose.waitForIdle()

        assertFalse(result.changed)
        assertNull(result.instantHomePop)
        assertEquals(homeEntryId, homeEntryId())
        assertEquals(Routes.HOME, route())
    }

    @Test
    fun detailIsDroppedBeforeSwitchingOrReturningToItsTab() {
        launch()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.navigate(Routes.studentMaterials("topic-1")) }
        compose.waitForIdle()
        assertTrue(hasEntry(Routes.STUDENT_MATERIALS))

        compose.runOnIdle { nav.openRoot(Routes.ACCOUNT, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        assertEquals(Routes.ACCOUNT, route())
        assertFalse("detail must not be retained under a tab", hasEntry(Routes.STUDENT_MATERIALS))

        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.navigate(Routes.studentMaterials("topic-1")) }
        compose.waitForIdle()

        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        assertEquals("tapping the owning tab pops the detail without a new root", Routes.STUDENT_TOPICS, route())
        assertFalse(hasEntry(Routes.STUDENT_MATERIALS))
    }

    @Test
    fun failedRootPopRebuildsAndDoesNotRestoreTheOldSnapshot() {
        launch()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-1")

        // Build a real saved Topik snapshot, then restore it once.
        compose.runOnIdle { nav.openRoot(Routes.HOME, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-2")

        // Controlled pop failure: the planner's normal branch cannot report a
        // stale destination, so the execution fallback must rebuild cleanly.
        val result = compose.runOnIdle {
            nav.openRoot(
                route = Routes.HOME,
                role = UserRole.STUDENT,
                sessionEpoch = epoch,
                popRoot = { _, _ -> false },
            )
        }
        compose.waitForIdle()

        assertTrue(result.changed)
        assertEquals(Routes.HOME, route())
        assertFalse(hasEntry(Routes.STUDENT_TOPICS))
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-1")
    }

    @Test
    fun twoQuickTabTapsEndOnTheLastTarget() {
        launch()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()

        // Both taps are dispatched before Compose idles: the final target wins,
        // the Home marker from the first tap is cleared by the second one.
        val published = mutableListOf<InstantHomePop?>()
        var markerAtFirstPop: InstantHomePop? = null
        compose.runOnIdle {
            nav.openRoot(
                Routes.HOME,
                UserRole.STUDENT,
                epoch,
                popRoot = { target, saveState ->
                    markerAtFirstPop = marker
                    nav.popBackStack(target, inclusive = false, saveState = saveState)
                },
                onInstantHomePop = {
                    marker = it
                    published += it
                },
            )
            nav.openRoot(
                Routes.ACCOUNT,
                UserRole.STUDENT,
                epoch,
                onInstantHomePop = {
                    marker = it
                    published += it
                },
            )
        }
        compose.waitForIdle()

        assertEquals(Routes.ACCOUNT, route())
        assertFalse(hasEntry(Routes.STUDENT_TOPICS))
        assertTrue(hasEntry(Routes.HOME))
        assertNotNull("the first tap must publish its marker before the pop", markerAtFirstPop)
        assertNull("the retarget must clear the stale Home marker", marker)
        assertNull(published.last())
    }

    @Test
    fun fallbackToANonHomeRootInvalidatesEverySavedRootSnapshot() {
        launch()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.openRoot(Routes.HOME, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-2")
        val oldTopicsId = entryId(Routes.STUDENT_TOPICS)
        val oldToken = text("topics-token")

        // Save Topik again, then force a non-canonical stack and repair it by
        // selecting a non-Home root. That path must clear the saved Topik
        // snapshot before normal restore is re-enabled.
        compose.runOnIdle { nav.openRoot(Routes.ACCOUNT, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.navigate(Routes.STUDENT_TOPICS) }
        compose.waitForIdle()
        assertTrue(hasEntry(Routes.HOME))
        assertTrue(hasEntry(Routes.ACCOUNT))
        assertTrue(hasEntry(Routes.STUDENT_TOPICS))

        compose.runOnIdle { nav.openRoot(Routes.ACCOUNT, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        assertEquals(Routes.ACCOUNT, route())
        assertFalse("the fallback must drop the abnormal Topik root", hasEntry(Routes.STUDENT_TOPICS))

        compose.runOnIdle { nav.openRoot(Routes.HOME, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        assertEquals(Routes.STUDENT_TOPICS, route())
        assertNotEquals(
            "a saved pre-fallback entry id must not be restored after a non-Home fallback",
            oldTopicsId,
            entryId(Routes.STUDENT_TOPICS),
        )
        assertNotEquals(
            "a saved pre-fallback content token must not be restored after a non-Home fallback",
            oldToken,
            text("topics-token"),
        )
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-1")
    }

    @Test
    fun abnormalStackIsRebuiltAndOldSavedSnapshotNeverReturns() {
        launch()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-1")
        val preFallbackTopicsId = entryId(Routes.STUDENT_TOPICS)

        // Save Topik state, then confirm it restores normally.
        compose.runOnIdle { nav.openRoot(Routes.HOME, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-2")
        val preFallbackToken = text("topics-token")

        // Force an abnormal stack: Home + Topik + Account roots.
        compose.runOnIdle { nav.navigate(Routes.ACCOUNT) }
        compose.waitForIdle()
        assertTrue(hasEntry(Routes.STUDENT_TOPICS))
        assertTrue(hasEntry(Routes.ACCOUNT))

        compose.runOnIdle { nav.openRoot(Routes.HOME, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        assertEquals(Routes.HOME, route())
        assertFalse("rebuild must drop the duplicate Topik root", hasEntry(Routes.STUDENT_TOPICS))
        assertFalse("rebuild must drop the extra Account root", hasEntry(Routes.ACCOUNT))
        assertFalse(
            "the pre-fallback entry id must be gone, not merely hidden",
            preFallbackTopicsId in entryIds(),
        )

        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        assertEquals(Routes.STUDENT_TOPICS, route())
        val rebuiltTopicsId = entryId(Routes.STUDENT_TOPICS)
        assertNotEquals(
            "the fallback must create a new Topik entry, not restore the old id",
            preFallbackTopicsId,
            rebuiltTopicsId,
        )
        // A pre-rebuild snapshot would have restored "topics-2".
        compose.onNodeWithTag("topics-text").assertTextEquals("topics-1")
        val rebuiltToken = text("topics-token")
        assertNotEquals(
            "the rebuilt entry must not revive the pre-fallback content token",
            preFallbackToken,
            rebuiltToken,
        )

        // Move through another tab and come back: the rebuilt entry may restore
        // its own state, but the pre-fallback id/content must never reappear.
        compose.runOnIdle { nav.openRoot(Routes.ACCOUNT, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.openRoot(Routes.STUDENT_TOPICS, UserRole.STUDENT, epoch) }
        compose.waitForIdle()
        assertEquals(Routes.STUDENT_TOPICS, route())
        assertEquals(rebuiltTopicsId, entryId(Routes.STUDENT_TOPICS))
        assertFalse(preFallbackTopicsId in entryIds())
        // The rebuilt entry's own saved state may reopen its counter, but its
        // identity token must stay the rebuilt one, never the old snapshot.
        assertEquals(rebuiltToken, text("topics-token"))
        assertNotEquals(preFallbackToken, text("topics-token"))

        // New detail after rebuild and normal Back stay on the rebuilt root.
        compose.runOnIdle { nav.navigate(Routes.studentMaterials("topic-1")) }
        compose.waitForIdle()
        assertEquals(Routes.STUDENT_MATERIALS, route())
        compose.runOnIdle { nav.popBackStack() }
        compose.waitForIdle()
        assertEquals(Routes.STUDENT_TOPICS, route())
        // Re-entering the restored Topics composition reuses the rebuilt
        // entry; a fresh entry would have recreated it at "topics-1".
        assertNotEquals("topics-1", text("topics-text"))
        assertEquals(rebuiltToken, text("topics-token"))
    }

    @Test
    fun fallbackToALecturerNonHomeRootInvalidatesTheSavedRootSnapshot() {
        assertNonHomeFallbackDiscardsTheSavedSnapshot(
            role = UserRole.LECTURER,
            targetRoute = Routes.LECTURER_TOPICS,
            prefix = "lecturer-topics",
        )
    }

    @Test
    fun fallbackToAnAdminNonHomeRootInvalidatesTheSavedRootSnapshot() {
        assertNonHomeFallbackDiscardsTheSavedSnapshot(
            role = UserRole.ADMIN,
            targetRoute = Routes.ADMIN_USERS,
            prefix = "admin-users",
        )
    }

    /**
     * Repeats the production fallback scenario for [role] through the real
     * [NavHostController] and the production [openRoot] path: save a root
     * snapshot, build an abnormal three-root stack, repair it by selecting a
     * non-Home root, then revisit the root and prove the pre-fallback entry id
     * and content token cannot come back.
     */
    private fun assertNonHomeFallbackDiscardsTheSavedSnapshot(
        role: UserRole,
        targetRoute: String,
        prefix: String,
    ) {
        val secondRoot = Routes.ACCOUNT
        launch(role)
        compose.runOnIdle { nav.openRoot(targetRoute, role, epoch) }
        compose.waitForIdle()
        compose.onNodeWithTag("$prefix-text").assertTextEquals("$prefix-1")
        compose.runOnIdle { nav.openRoot(Routes.HOME, role, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.openRoot(targetRoute, role, epoch) }
        compose.waitForIdle()
        compose.onNodeWithTag("$prefix-text").assertTextEquals("$prefix-2")
        val oldEntryId = entryId(targetRoute)
        val oldToken = text("$prefix-token")

        // Save the root again, then force a non-canonical stack of three roots.
        compose.runOnIdle { nav.openRoot(secondRoot, role, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.navigate(targetRoute) }
        compose.waitForIdle()
        assertTrue(hasEntry(targetRoute))
        assertTrue(hasEntry(secondRoot))

        // Repairing by selecting the non-Home root must invalidate the saved
        // snapshot before normal restore is re-enabled.
        compose.runOnIdle { nav.openRoot(secondRoot, role, epoch) }
        compose.waitForIdle()
        assertEquals(secondRoot, route())
        assertFalse(
            "the fallback must drop the abnormal non-Home root for $role",
            hasEntry(targetRoute),
        )
        assertFalse(
            "the saved pre-fallback entry id must be gone for $role",
            oldEntryId in entryIds(),
        )

        compose.runOnIdle { nav.openRoot(Routes.HOME, role, epoch) }
        compose.waitForIdle()
        compose.runOnIdle { nav.openRoot(targetRoute, role, epoch) }
        compose.waitForIdle()
        assertEquals(targetRoute, route())
        assertNotEquals(
            "a saved pre-fallback entry id must not be restored after a non-Home fallback ($role)",
            oldEntryId,
            entryId(targetRoute),
        )
        assertNotEquals(
            "a saved pre-fallback content token must not be restored after a non-Home fallback ($role)",
            oldToken,
            text("$prefix-token"),
        )
        compose.onNodeWithTag("$prefix-text").assertTextEquals("$prefix-1")
    }

    private fun launch(role: UserRole = UserRole.STUDENT) {
        activeRole = role
        compose.setContent {
            val sessionRole = activeRole
            nav = rememberNavController()
            NavHost(
                navController = nav,
                startDestination = Routes.HOME,
                enterTransition = {
                    if (
                        shouldUseInstantRootTransition(
                            initialState.destination.route,
                            targetState.destination.route,
                            sessionRole,
                        )
                    ) {
                        EnterTransition.None
                    } else {
                        fadeIn(tween(700))
                    }
                },
                exitTransition = {
                    if (
                        shouldUseInstantRootTransition(
                            initialState.destination.route,
                            targetState.destination.route,
                            sessionRole,
                        )
                    ) {
                        ExitTransition.None
                    } else {
                        fadeOut(tween(700))
                    }
                },
                popEnterTransition = {
                    if (
                        isInstantHomePopTransition(
                            marker,
                            initialState.id,
                            targetState.id,
                            epoch,
                            sessionRole,
                        )
                    ) {
                        EnterTransition.None
                    } else {
                        fadeIn(tween(700))
                    }
                },
                popExitTransition = {
                    if (
                        isInstantHomePopTransition(
                            marker,
                            initialState.id,
                            targetState.id,
                            epoch,
                            sessionRole,
                        )
                    ) {
                        ExitTransition.None
                    } else {
                        fadeOut(tween(700))
                    }
                },
            ) {
                composable(Routes.HOME) {
                    CountingScreen(prefix = "home")
                }
                composable(Routes.STUDENT_TOPICS) {
                    CountingScreen(prefix = "topics")
                }
                composable(Routes.ACCOUNT) {
                    CountingScreen(prefix = "account")
                }
                // Non-Home roots of the other role shells, so the production
                // fallback can be exercised for Lecturer and Admin too.
                composable(Routes.LECTURER_TOPICS) {
                    CountingScreen(prefix = "lecturer-topics")
                }
                composable(Routes.ADMIN_USERS) {
                    CountingScreen(prefix = "admin-users")
                }
                composable(
                    route = Routes.STUDENT_MATERIALS,
                    arguments = listOf(navArgument("topicId") { type = NavType.StringType }),
                ) {
                    Text("materials", modifier = Modifier.testTag("materials-text"))
                }
            }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun CountingScreen(prefix: String) {
        var opens by rememberSaveable { mutableIntStateOf(0) }
        val token = rememberSaveable { java.util.UUID.randomUUID().toString() }
        LaunchedEffect(Unit) { opens += 1 }
        Box(modifier = Modifier.fillMaxSize().testTag("$prefix-screen")) {
            Text(
                text = "$prefix-$opens",
                modifier = Modifier.testTag("$prefix-text"),
            )
            Text(
                text = token,
                modifier = Modifier.testTag("$prefix-token"),
            )
        }
    }

    private fun text(tag: String): String = compose.onNodeWithTag(tag)
        .fetchSemanticsNode()
        .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
        .joinToString(separator = "") { it.text }

    private fun route(): String? = compose.runOnIdle { nav.currentDestination?.route }

    private fun homeEntryId(): String = entryId(Routes.HOME)

    private fun entryId(route: String): String = compose.runOnIdle {
        nav.getBackStackEntry(route).id
    }

    private fun hasEntry(route: String): Boolean = compose.runOnIdle {
        try {
            nav.getBackStackEntry(route)
            true
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun entryIds(): List<String> = compose.runOnIdle {
        nav.navigatorProvider.getNavigator(ComposeNavigator::class.java)
            .backStack.value
            .map { it.id }
    }
}
