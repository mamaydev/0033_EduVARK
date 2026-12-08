package com.mamay.eduvark_newrepo.view.splash

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mamay.eduvark_newrepo.core.datastore.SessionEndReason
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SplashScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun showsTheDesignCopyAndLogo() {
        compose.setContent {
            EduVarkTheme {
                SplashScreen()
            }
        }

        compose.onNodeWithTag(SPLASH_SCREEN_TEST_TAG).assertExists()
        compose.onNodeWithTag(SPLASH_LOGO_TEST_TAG).assertExists()
        compose.onNodeWithText("EduVARK").assertExists()
        compose.onNodeWithText("Satu kelas.").assertExists()
        compose.onNodeWithText("Banyak cara memahami.").assertExists()
        compose.onNodeWithText("Menyiapkan ruang belajarmu").assertExists()
    }

    @Test
    fun keepsSplashWhileTheSessionIsLoadingThenRevealsContent() {
        var session by mutableStateOf<SessionSnapshot>(SessionSnapshot.Loading)
        compose.setContent {
            EduVarkTheme {
                SplashGate(session = session) {
                    Text(text = "CONTENT", modifier = Modifier.testTag(CONTENT_TAG))
                }
            }
        }

        compose.onNodeWithTag(SPLASH_SCREEN_TEST_TAG).assertExists()
        compose.onNodeWithTag(CONTENT_TAG).assertDoesNotExist()

        compose.runOnIdle {
            session = SessionSnapshot.Ended(SessionEndReason.LOGGED_OUT)
        }

        compose.waitUntil(timeoutMillis = 3_000L) {
            compose.onAllNodesWithTag(CONTENT_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(SPLASH_SCREEN_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun savedStateRestorationDoesNotShowTheSplashAgain() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            EduVarkTheme {
                SplashGate(session = SessionSnapshot.Ended(SessionEndReason.LOGGED_OUT)) {
                    Text(text = "CONTENT", modifier = Modifier.testTag(CONTENT_TAG))
                }
            }
        }

        compose.waitUntil(timeoutMillis = 3_000L) {
            compose.onAllNodesWithTag(CONTENT_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(SPLASH_SCREEN_TEST_TAG).assertDoesNotExist()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithTag(SPLASH_SCREEN_TEST_TAG).assertDoesNotExist()
        compose.onNodeWithTag(CONTENT_TAG).assertExists()
    }

    private companion object {
        const val CONTENT_TAG = "splash-test-content"
    }
}
