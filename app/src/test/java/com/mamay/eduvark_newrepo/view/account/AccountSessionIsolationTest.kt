package com.mamay.eduvark_newrepo.view.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.usecase.GetMeUseCase
import com.mamay.eduvark_newrepo.domain.usecase.LogoutUseCase
import java.lang.reflect.Proxy
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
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
class AccountSessionIsolationTest {

    @Test
    fun lateAuthFailureAfterStoreClearedDoesNotPublishLoggedOutOrError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val staleResponse = CompletableDeferred<Unit>()
            val staleAuth = object : AuthRepository by unused<AuthRepository>() {
                override suspend fun me(): UserProfile = suspendCoroutine { continuation ->
                    staleResponse.invokeOnCompletion {
                        continuation.resumeWithException(
                            AppFailure.Api("expired", "Sesi berakhir.", 401),
                        )
                    }
                }
            }
            val oldStore = ViewModelStore()
            val oldViewModel = attach(oldStore, staleAuth)
            runCurrent()

            oldStore.clear()

            val newStore = ViewModelStore()
            val newViewModel = attach(newStore, successfulAuth())
            runCurrent()
            assertEquals(profile, newViewModel.state.value.user)

            staleResponse.complete(Unit)
            runCurrent()

            assertFalse("cleared session must not publish a terminal 401", oldViewModel.state.value.loggedOut)
            assertNull("cleared session must not publish an error", oldViewModel.state.value.error)
            assertEquals(profile, newViewModel.state.value.user)
            newStore.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun lateLogoutFailureAfterStoreClearedDoesNotPublishAnError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val logoutResponse = CompletableDeferred<Unit>()
            val oldAuth = object : AuthRepository by unused<AuthRepository>() {
                override suspend fun me(): UserProfile = profile
                override suspend fun logout() = suspendCoroutine<Unit> { continuation ->
                    logoutResponse.invokeOnCompletion {
                        continuation.resumeWithException(AppFailure.Network)
                    }
                }
            }
            val oldStore = ViewModelStore()
            val oldViewModel = attach(oldStore, oldAuth)
            runCurrent()

            oldViewModel.logout()
            runCurrent()

            oldStore.clear()

            logoutResponse.complete(Unit)
            runCurrent()

            assertNull("cleared session must not publish a late logout error", oldViewModel.state.value.error)
            assertFalse(oldViewModel.state.value.loggedOut)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun activeAuthFailureStillPublishesLoggedOut() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val auth = object : AuthRepository by unused<AuthRepository>() {
                override suspend fun me(): UserProfile =
                    throw AppFailure.Api("expired", "Sesi berakhir.", 401)
            }
            val store = ViewModelStore()
            val viewModel = attach(store, auth)
            runCurrent()

            assertTrue("an active session still has to surface a terminal 401", viewModel.state.value.loggedOut)
            assertNull(viewModel.state.value.error)
            store.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun activeLogoutFailureStillPublishesTheSameError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val auth = object : AuthRepository by unused<AuthRepository>() {
                override suspend fun me(): UserProfile = profile
                override suspend fun logout() = throw AppFailure.Network
            }
            val store = ViewModelStore()
            val viewModel = attach(store, auth)
            runCurrent()

            viewModel.logout()
            runCurrent()

            assertEquals(AppFailure.Network.message, viewModel.state.value.error)
            assertFalse(viewModel.state.value.loggedOut)
            store.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun attach(store: ViewModelStore, auth: AuthRepository): AccountViewModel {
        val cache = SessionDataCache()
        val viewModel = AccountViewModel(GetMeUseCase(auth, cache), LogoutUseCase(auth, cache))
        ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
            },
        ).get(AccountViewModel::class.java)
        return viewModel
    }

    private fun successfulAuth(): AuthRepository =
        object : AuthRepository by unused<AuthRepository>() {
            override suspend fun me(): UserProfile = profile
        }

    private inline fun <reified T : Any> unused(): T = requireNotNull(
        T::class.java.cast(
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                error("Unexpected call to ${method.name}")
            },
        ),
    )

    private val profile = UserProfile(
        id = "student",
        loginId = "student",
        fullName = "Student",
        role = UserRole.STUDENT,
        mustChangePassword = false,
        activeVark = VarkType.VISUAL,
    )
}
