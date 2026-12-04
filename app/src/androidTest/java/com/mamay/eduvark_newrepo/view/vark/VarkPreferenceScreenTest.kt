package com.mamay.eduvark_newrepo.view.vark

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mamay.eduvark_newrepo.core.session.SessionDataCache
import com.mamay.eduvark_newrepo.domain.error.AppFailure
import com.mamay.eduvark_newrepo.domain.model.AuthSession
import com.mamay.eduvark_newrepo.domain.model.UserProfile
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.domain.repository.AuthRepository
import com.mamay.eduvark_newrepo.domain.usecase.SelectVarkUseCase
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VarkPreferenceScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun preselectsCurrentPreferenceAndSavesAChangedChoice() {
        val repository = FakeAuthRepository()
        val viewModel = VarkSelectionViewModel(SelectVarkUseCase(repository, SessionDataCache()))
        var saved = false
        compose.setContent {
            EduVarkTheme {
                VarkPreferenceScreen(
                    currentVark = VarkType.VISUAL,
                    onSaved = { saved = true },
                    onBack = {},
                    viewModel = viewModel,
                )
            }
        }

        compose.onNodeWithTag("vark-preference-save").assertIsNotEnabled()
        compose.onNodeWithTag("vark-option-AURAL").performClick()
        compose.onNodeWithTag("vark-preference-save").assertIsEnabled().performClick()

        compose.waitUntil(5_000) { saved }
        assertEquals(VarkType.AURAL, repository.saved)
        assertTrue(repository.called)
    }

    @Test
    fun keepsTheUserOnTheScreenWhenSavingFails() {
        val repository = FakeAuthRepository(
            failure = AppFailure.Api("FORBIDDEN", "Hanya mahasiswa yang memilih VARK.", 403),
        )
        val viewModel = VarkSelectionViewModel(SelectVarkUseCase(repository, SessionDataCache()))
        var saved = false
        compose.setContent {
            EduVarkTheme {
                VarkPreferenceScreen(
                    currentVark = VarkType.VISUAL,
                    onSaved = { saved = true },
                    onBack = {},
                    viewModel = viewModel,
                )
            }
        }

        compose.onNodeWithTag("vark-option-KINESTHETIC").performClick()
        compose.onNodeWithTag("vark-preference-save").performClick()
        compose.waitUntil(5_000) { repository.called }

        assertFalse(saved)
        compose.onNodeWithTag("vark-preference-save").assertExists()
    }

    private class FakeAuthRepository(
        private val failure: AppFailure? = null,
    ) : AuthRepository {
        var called = false
        var saved: VarkType? = null

        override suspend fun selectVark(vark: VarkType): VarkType {
            called = true
            failure?.let { throw it }
            saved = vark
            return vark
        }

        override suspend fun login(loginId: String, password: String): AuthSession =
            error("not used")

        override suspend fun logout() = error("not used")

        override suspend fun me(): UserProfile = error("not used")

        override suspend fun changePassword(
            currentPassword: String,
            newPassword: String,
            confirmation: String,
        ) = error("not used")
    }
}
