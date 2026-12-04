package com.mamay.eduvark_newrepo.view.auth

import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.usecase.ChangePasswordUseCase
import com.mamay.eduvark_newrepo.domain.usecase.LogoutUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChangePasswordViewModelTest {
    @Test
    fun logoutWaitsForConfirmationAndBlocksOverlappingActions() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val response = CompletableDeferred<Unit>()
            var logoutCalls = 0
            val viewModel = viewModel {
                logoutCalls++
                response.await()
            }

            viewModel.logout()
            viewModel.logout()
            viewModel.submit("old-password", "new-password", "new-password")
            runCurrent()

            assertEquals(1, logoutCalls)
            assertTrue(viewModel.state.value.isLoggingOut)
            assertFalse(viewModel.state.value.success)

            response.complete(Unit)
            runCurrent()
            assertFalse(viewModel.state.value.isBusy)
            assertTrue(viewModel.state.value.success)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedLogoutKeepsTheScreenActiveAndCanBeRetried() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var logoutCalls = 0
            val viewModel = viewModel {
                if (++logoutCalls == 1) throw AppFailure.Network
            }

            viewModel.logout()
            runCurrent()
            assertFalse(viewModel.state.value.isBusy)
            assertFalse(viewModel.state.value.success)
            assertEquals(AppFailure.Network.message, viewModel.state.value.error)

            viewModel.logout()
            runCurrent()
            assertEquals(2, logoutCalls)
            assertTrue(viewModel.state.value.success)
            assertNull(viewModel.state.value.error)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun viewModel(logoutAction: suspend () -> Unit): ChangePasswordViewModel {
        val repository = object : AuthRepository {
            override suspend fun logout() = logoutAction()

            override suspend fun login(loginId: String, password: String) = unexpected()

            override suspend fun me() = unexpected()

            override suspend fun changePassword(
                currentPassword: String,
                newPassword: String,
                confirmation: String,
            ) = unexpected()

            override suspend fun selectVark(vark: VarkType) = unexpected()

            private fun unexpected(): Nothing = throw AssertionError("Unexpected auth operation")
        }
        val cache = SessionDataCache()
        return ChangePasswordViewModel(
            ChangePasswordUseCase(repository, cache),
            LogoutUseCase(repository, cache),
        )
    }
}
