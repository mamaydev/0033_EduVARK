package com.mamay.eduvark_newrepo.view.navigation

import com.mamay.eduvark_newrepo.core.datastore.SessionEndReason
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.view.preparation.SessionPreparationUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPreparationGateTest {

    @Test
    fun activeHomeWaitsUntilPreparationIsReadyForTheSameOwner() {
        assertTrue(gate(state = SessionPreparationUiState.Idle))
        assertTrue(gate(state = SessionPreparationUiState.Preparing(OWNER)))
        assertTrue(gate(state = SessionPreparationUiState.Ready("another-owner")))
        assertFalse(gate(state = SessionPreparationUiState.Ready(OWNER)))
    }

    @Test
    fun passwordGateKeepsItsOwnScreen() {
        assertFalse(gate(startRoute = Routes.CHANGE_PASSWORD))
    }

    @Test
    fun varkGateKeepsItsOwnScreen() {
        assertFalse(gate(startRoute = Routes.VARK))
    }

    @Test
    fun endedSessionNeverShowsThePreparationScreen() {
        assertFalse(
            gate(
                session = SessionSnapshot.Ended(SessionEndReason.LOGGED_OUT),
                startRoute = Routes.LOGIN,
            ),
        )
    }

    @Test
    fun loadingSessionNeverShowsThePreparationScreen() {
        assertFalse(
            gate(
                session = SessionSnapshot.Loading,
                startRoute = Routes.HOME,
            ),
        )
    }

    @Test
    fun instrumentationOverrideBypassesTheGate() {
        assertFalse(gate(hasDestinationOverride = true))
    }

    private fun gate(
        session: SessionSnapshot = activeSession,
        startRoute: String = Routes.HOME,
        ownerKey: String = OWNER,
        hasDestinationOverride: Boolean = false,
        state: SessionPreparationUiState? = SessionPreparationUiState.Idle,
    ): Boolean = shouldShowSessionPreparation(
        session = session,
        startRoute = startRoute,
        ownerKey = ownerKey,
        hasDestinationOverride = hasDestinationOverride,
        state = state,
    )

    private companion object {
        const val OWNER = "active:1:STUDENT:home:V"

        val activeSession = SessionSnapshot.Active(
            epoch = 1,
            role = UserRole.STUDENT,
            userId = "student",
            fullName = "Student",
            mustChangePassword = false,
            varkRequired = false,
            activeVark = VarkType.VISUAL,
        )
    }
}
