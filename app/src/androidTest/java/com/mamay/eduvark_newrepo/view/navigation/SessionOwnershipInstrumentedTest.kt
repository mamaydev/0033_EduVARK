package com.mamay.eduvark_newrepo.view.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.Text
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PF-03 r4 state-ownership proof using the production [EduVarkApp] owner key and
 * the internal destination seam (no Hilt/network). A HOME -> HOME relogin must
 * still dispose the old NavBackStackEntry and its ViewModel, Loading must show a
 * neutral surface, and the password gate -> VARK -> shell order is preserved.
 */
@RunWith(AndroidJUnit4::class)
class SessionOwnershipInstrumentedTest {

    @get:Rule
    val compose = createComposeRule()

    private var session by mutableStateOf<SessionSnapshot>(loading())
    private val createdViewModels = mutableListOf<MarkerViewModel>()
    private val entryIds = mutableListOf<String?>()

    @Test
    fun loadingRendersNeutralSurfaceWithoutAnyShellEntry() {
        session = loading()
        launch()
        compose.onNodeWithTag(SESSION_LOADING_TEST_TAG).assertExists()
        compose.onNodeWithTag(DESTINATION_TAG).assertDoesNotExist()
        assertTrue(createdViewModels.isEmpty())
    }

    @Test
    fun sameDestinationSessionSwitchDisposesOldEntryAndViewModel() {
        session = active(epoch = 1L)
        launch()
        compose.onNodeWithTag(DESTINATION_TAG).assertTextEquals(Routes.HOME)
        val firstViewModel = createdViewModels.single()
        val firstEntryId = entryIds.single()
        assertNotNull("the destination must expose its real NavBackStackEntry id", firstEntryId)

        // The visible destination stays HOME, but the session epoch changes.
        session = active(epoch = 2L)
        compose.waitForIdle()

        compose.onNodeWithTag(DESTINATION_TAG).assertTextEquals(Routes.HOME)
        assertEquals("a same-route session switch must not keep the old entry", 2, entryIds.size)
        assertNotEquals("the HOME entry id must change", firstEntryId, entryIds[1])
        assertTrue("the old entry ViewModel must be cleared", firstViewModel.cleared)
        assertNotEquals(firstViewModel, createdViewModels.last())
        assertTrue(createdViewModels.last().cleared.not())
    }

    @Test
    fun savedStateRestorationRetainsDestinationStateAfterTheOwnerIsVerified() {
        session = active(epoch = 1L)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            EduVarkApp(
                session = session,
                destinationOverride = { route -> RestorableProbe(route) },
            )
        }
        compose.onNodeWithTag(RESTORE_PROBE_TAG).assertTextEquals("home:0")
        compose.onNodeWithTag(RESTORE_PROBE_TAG).performClick()
        compose.onNodeWithTag(RESTORE_PROBE_TAG).performClick()
        compose.onNodeWithTag(RESTORE_PROBE_TAG).assertTextEquals("home:2")

        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        compose.onNodeWithTag(RESTORE_PROBE_TAG).assertTextEquals("home:2")
    }

    @Test
    fun sameRouteRoleChangeToLecturerDisposesTheOldShellOwner() {
        assertSameRouteRoleChangeDisposesTheOldShellOwner(UserRole.LECTURER)
    }

    @Test
    fun sameRouteRoleChangeToAdminDisposesTheOldShellOwner() {
        assertSameRouteRoleChangeDisposesTheOldShellOwner(UserRole.ADMIN)
    }

    /**
     * The role is part of the shell owner identity. A role change keeps the same
     * epoch and the same HOME destination, so only the role-keyed owner can prove
     * the old entry, ViewModel, and saved state are released.
     */
    private fun assertSameRouteRoleChangeDisposesTheOldShellOwner(nextRole: UserRole) {
        session = active(epoch = 1L, role = UserRole.STUDENT)
        launch()
        compose.onNodeWithTag(DESTINATION_TAG).assertTextEquals(Routes.HOME)
        val studentViewModel = createdViewModels.single()
        val studentEntryId = entryIds.single()
        assertNotNull(
            "the destination must expose its real NavBackStackEntry id",
            studentEntryId,
        )

        // Same epoch, same HOME route, only the role changes.
        session = active(epoch = 1L, role = nextRole)
        compose.waitForIdle()

        compose.onNodeWithTag(DESTINATION_TAG).assertTextEquals(Routes.HOME)
        assertEquals(
            "a same-route role change must compose the next owner exactly once",
            2,
            createdViewModels.size,
        )
        assertEquals(
            "a same-route role change must create exactly one new entry",
            2,
            entryIds.filterNotNull().size,
        )
        assertNotEquals(
            "the HOME entry id must change when the role changes",
            studentEntryId,
            entryIds[1],
        )
        assertTrue(
            "the previous role's ViewModel must be cleared",
            studentViewModel.cleared,
        )
        val nextViewModel = createdViewModels.last()
        assertNotEquals(studentViewModel, nextViewModel)
        assertTrue(
            "the new role's ViewModel must stay alive",
            nextViewModel.cleared.not(),
        )

        // Returning to the first role must build a fresh owner, not revive the
        // entry or ViewModel that belonged to the previous role session.
        session = active(epoch = 1L, role = UserRole.STUDENT)
        compose.waitForIdle()
        compose.onNodeWithTag(DESTINATION_TAG).assertTextEquals(Routes.HOME)
        assertEquals(3, createdViewModels.size)
        assertTrue("the intermediate role's ViewModel must be cleared", nextViewModel.cleared)
        assertTrue(createdViewModels.last().cleared.not())
        assertEquals(
            "every role transition must use its own entry",
            3,
            entryIds.filterNotNull().distinct().size,
        )
        assertNotEquals("the first role's entry must not be revived", studentEntryId, entryIds[2])
    }

    @Test
    fun laterLoginWithStoredVarkGoesStraightToHome() {
        session = active(epoch = 7L, varkRequired = false, activeVark = VarkType.AURAL)
        launch()
        compose.onNodeWithTag(DESTINATION_TAG).assertTextEquals(Routes.HOME)
    }

    @Test
    fun passwordGateThenVarkThenShellOrderIsPreserved() {
        session = active(epoch = 5L, mustChangePassword = true, varkRequired = true)
        launch()
        compose.onNodeWithTag(DESTINATION_TAG).assertTextEquals(Routes.CHANGE_PASSWORD)
        val passwordVm = createdViewModels.single()

        session = active(epoch = 5L, varkRequired = true, activeVark = null)
        compose.waitForIdle()
        compose.onNodeWithTag(DESTINATION_TAG).assertTextEquals(Routes.VARK)
        assertEquals("one gate transition composes its destination once", 2, createdViewModels.size)
        assertTrue("the password gate ViewModel must be released", passwordVm.cleared)
        val varkVm = createdViewModels.last()

        session = active(epoch = 5L, varkRequired = true, activeVark = VarkType.VISUAL)
        compose.waitForIdle()
        compose.onNodeWithTag(DESTINATION_TAG).assertTextEquals(Routes.HOME)
        assertEquals("the shell is composed once after VARK succeeds", 3, createdViewModels.size)
        assertTrue("the VARK ViewModel must be released", varkVm.cleared)
        assertTrue(createdViewModels.last().cleared.not())
        assertEquals("each owner transition has its own entry id", 3, entryIds.filterNotNull().distinct().size)
    }

    private fun launch() {
        compose.setContent {
            EduVarkApp(
                session = session,
                destinationOverride = { route -> OwnerProbe(route) },
            )
        }
        compose.waitForIdle()
    }

    @Composable
    private fun OwnerProbe(route: String) {
        val vm: MarkerViewModel = viewModel()
        val owner = LocalViewModelStoreOwner.current
        LaunchedEffect(vm) {
            createdViewModels += vm
            entryIds += (owner as? NavBackStackEntry)?.id
        }
        Text(route, modifier = Modifier.testTag(DESTINATION_TAG))
    }

    @Composable
    private fun RestorableProbe(route: String) {
        var count by rememberSaveable { mutableStateOf(0) }
        Text(
            "$route:$count",
            modifier = Modifier
                .testTag(RESTORE_PROBE_TAG)
                .clickable { count += 1 },
        )
    }

    private fun loading(): SessionSnapshot = SessionSnapshot.Loading

    private fun active(
        epoch: Long,
        role: UserRole = UserRole.STUDENT,
        mustChangePassword: Boolean = false,
        varkRequired: Boolean = false,
        activeVark: VarkType? = null,
    ): SessionSnapshot = SessionSnapshot.Active(
        epoch = epoch,
        role = role,
        userId = "${role.name.lowercase()}-id",
        fullName = role.name.lowercase().replaceFirstChar { it.uppercase() },
        mustChangePassword = mustChangePassword,
        varkRequired = varkRequired,
        activeVark = activeVark,
    )

    class MarkerViewModel : ViewModel() {
        var cleared: Boolean = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    private companion object {
        const val DESTINATION_TAG = "owner-destination"
        const val RESTORE_PROBE_TAG = "owner-restore-probe"
    }
}
