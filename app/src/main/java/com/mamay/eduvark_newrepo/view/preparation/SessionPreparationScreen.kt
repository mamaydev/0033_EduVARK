package com.mamay.eduvark_newrepo.view.preparation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.ui.theme.EduTheme

internal const val SESSION_PREPARING_TEST_TAG = "session-preparing"

/**
 * Full-screen gate shown after login/gates while the session cache is warmed.
 * It deliberately has no top bar or bottom navigation: the shell does not exist
 * until preparation is ready.
 */
@Composable
fun SessionPreparationScreen(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EduTheme.colors.page)
            .testTag(SESSION_PREPARING_TEST_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = EduTheme.colors.lime)
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.session_preparing),
                color = EduTheme.colors.ink,
                style = EduTheme.type.headline,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
    }
}
