package com.mamay.eduvark_newrepo.view.preparation

import android.content.res.Configuration
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import com.mamay.eduvark_newrepo.view.navigation.Routes
import com.mamay.eduvark_newrepo.view.navigation.shouldShowSessionPreparation
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionPreparationScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun showsTheExactIndonesianCopy() {
        compose.setContent {
            EduVarkTheme {
                SessionPreparationScreen()
            }
        }

        compose.onNodeWithTag("session-preparing").assertExists()
        compose.onNodeWithText("Sedang mempersiapkan semuanya untukmu").assertExists()
    }

    @Test
    fun keepsTheIndonesianCopyOnAnEnglishLocale() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val configuration = Configuration(base.resources.configuration).apply {
            setLocale(Locale.ENGLISH)
        }
        val englishContext = base.createConfigurationContext(configuration)

        compose.setContent {
            CompositionLocalProvider(LocalContext provides englishContext) {
                EduVarkTheme {
                    SessionPreparationScreen()
                }
            }
        }

        compose.onNodeWithText("Sedang mempersiapkan semuanya untukmu").assertExists()
    }

    @Test
    fun gateReplacesHomeWithThePreparationScreenUntilTheOwnerIsReady() {
        val session = SessionSnapshot.Active(
            epoch = 1,
            role = UserRole.STUDENT,
            userId = "student",
            fullName = "Student",
            mustChangePassword = false,
            varkRequired = false,
            activeVark = VarkType.VISUAL,
        )
        val ownerKey = "active:1:STUDENT:home:V"
        var state by mutableStateOf<SessionPreparationUiState?>(
            SessionPreparationUiState.Idle,
        )

        compose.setContent {
            EduVarkTheme {
                val preparing = shouldShowSessionPreparation(
                    session = session,
                    startRoute = Routes.HOME,
                    ownerKey = ownerKey,
                    hasDestinationOverride = false,
                    state = state,
                )
                if (preparing) {
                    SessionPreparationScreen()
                } else {
                    Text("HOME")
                }
            }
        }

        compose.onNodeWithTag("session-preparing").assertExists()
        compose.onNodeWithText("Sedang mempersiapkan semuanya untukmu").assertExists()
        compose.onNodeWithText("HOME").assertDoesNotExist()

        compose.runOnIdle {
            state = SessionPreparationUiState.Ready(ownerKey)
        }

        compose.onNodeWithText("HOME").assertExists()
        compose.onNodeWithText("Sedang mempersiapkan semuanya untukmu").assertDoesNotExist()
    }
}
