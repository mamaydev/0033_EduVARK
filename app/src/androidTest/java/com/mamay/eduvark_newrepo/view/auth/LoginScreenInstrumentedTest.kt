package com.mamay.eduvark_newrepo.view.auth

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.then
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoginScreenInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun loginBlockIsCenteredInsideSafeViewport() {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(393.dp, 825.dp)) then
                    DeviceConfigurationOverride.FontScale(1f),
            ) {
                EduVarkTheme {
                    LoginContent(LoginUiState(), onSubmit = { _, _ -> }, onClearBlocked = {})
                }
            }
        }

        val viewport = compose.onNodeWithTag("login-viewport").fetchSemanticsNode().boundsInRoot
        val form = compose.onNodeWithTag("login-form").fetchSemanticsNode().boundsInRoot
        assertTrue(form.height > 0f && form.height < viewport.height)
        assertEquals(viewport.center.x, form.center.x, 1f)
        assertEquals(viewport.center.y, form.center.y, 1f)
        compose.onNodeWithText(context.getString(R.string.auth_submit))
            .assertIsDisplayed()
            .assertIsNotEnabled()
    }

    @Test
    fun compactViewportWithLargeTextCanReachErrorAndSubmit() {
        val error = context.getString(R.string.common_load_error_title)
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 300.dp)) then
                    DeviceConfigurationOverride.FontScale(1.3f),
            ) {
                EduVarkTheme {
                    LoginContent(LoginUiState(error = error), onSubmit = { _, _ -> }, onClearBlocked = {})
                }
            }
        }
        compose.onNodeWithText(error).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.auth_submit))
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.auth_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun keyboardMovesToPasswordAndDoesNotRestoreItAfterRecreation() {
        val restoration = StateRestorationTester(compose)
        val submittedLengths = mutableListOf<Int>()
        restoration.setContent {
            EduVarkTheme {
                LoginContent(
                    state = LoginUiState(),
                    onSubmit = { _, input -> submittedLengths += input.length },
                    onClearBlocked = {},
                )
            }
        }
        val id = compose.onNode(hasImeAction(ImeAction.Next))
        val password = compose.onNode(hasImeAction(ImeAction.Done))
        id.performTextInput("0".repeat(10))
        id.performImeAction()
        password.assertIsFocused()
        password.performTextInput("x".repeat(8))
        password.performImeAction()
        compose.runOnIdle { assertEquals(listOf(8), submittedLengths) }

        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(context.getString(R.string.auth_submit))
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle { assertEquals(listOf(8, 0), submittedLengths) }
    }

    @Test
    fun validIdDoesNotAllowAnotherSubmitWhileLoadingAndInactiveStatusHasReturnAction() {
        val state = mutableStateOf(LoginUiState())
        compose.setContent {
            EduVarkTheme {
                LoginContent(
                    state = state.value,
                    onSubmit = { _, _ -> state.value = LoginUiState(isLoading = true) },
                    onClearBlocked = { state.value = LoginUiState() },
                )
            }
        }
        val submit = compose.onNodeWithText(context.getString(R.string.auth_submit))
        compose.onNode(hasImeAction(ImeAction.Next)).performTextInput("0".repeat(11))
        submit.performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText(context.getString(R.string.auth_submit_loading)).assertIsNotEnabled()

        compose.runOnIdle { state.value = LoginUiState(blocked = true) }
        compose.onNodeWithTag("login-form").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.auth_inactive_back))
            .performScrollTo()
            .performClick()
        submit.performScrollTo().assertIsDisplayed()
    }
}
