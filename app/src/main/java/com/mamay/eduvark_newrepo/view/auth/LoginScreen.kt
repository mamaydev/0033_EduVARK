package com.mamay.eduvark_newrepo.view.auth

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.core.common.LoginIdRules
import com.mamay.eduvark_newrepo.ui.components.EduField
import com.mamay.eduvark_newrepo.ui.components.EduIcons
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.EduWordmark
import com.mamay.eduvark_newrepo.ui.components.Eyebrow
import com.mamay.eduvark_newrepo.ui.components.FieldLabel
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.PasswordField
import com.mamay.eduvark_newrepo.ui.components.PrimaryButton
import com.mamay.eduvark_newrepo.ui.components.ScrollColumn
import com.mamay.eduvark_newrepo.ui.components.TintBar
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import com.mamay.eduvark_newrepo.ui.theme.dimen

@Composable
fun LoginScreen(
    onLoginSuccess: (mustChangePassword: Boolean, varkRequired: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.success) {
        state.success?.let { success ->
            viewModel.consumeSuccess()
            onLoginSuccess(success.mustChangePassword, success.varkRequired)
        }
    }

    LoginContent(
        state = state,
        onSubmit = viewModel::submit,
        onClearBlocked = viewModel::clearBlocked,
        modifier = modifier,
    )
}

@Composable
internal fun LoginContent(
    state: LoginUiState,
    onSubmit: (String, String) -> Unit,
    onClearBlocked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var loginId by rememberSaveable { mutableStateOf("") }
    // Never store the password in the saved instance state.
    var password by remember { mutableStateOf("") }
    if (state.blocked) {
        InactiveAccountScreen(onBack = onClearBlocked, modifier = modifier)
        return
    }

    val focus = LocalFocusManager.current
    val canSubmit = !state.isLoading && LoginIdRules.canSubmit(loginId)
    val submit: () -> Unit = {
        if (canSubmit) {
            focus.clearFocus()
            onSubmit(loginId, password)
        }
    }

    EduScreen(modifier = modifier) { padding ->
        // Keep spacing stable when the IME opens. Only a short window needs the compact header.
        val window = LocalWindowInfo.current.containerDpSize
        val compact = window.isSpecified && window.height < 480.dp
        val fieldGap = dimen(if (compact) R.dimen.space_8 else R.dimen.space_16)
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("login-viewport")
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = if (compact) 6.dp else 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .testTag("login-form"),
            ) {
                EduWordmark(modifier = Modifier.align(Alignment.CenterHorizontally), large = !compact)
                Spacer(Modifier.height(dimen(if (compact) R.dimen.space_8 else R.dimen.space_40)))
                Text(
                    text = stringResource(R.string.auth_title),
                    style = EduTheme.type.displaySmall,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(dimen(if (compact) R.dimen.space_4 else R.dimen.space_8)))
                Text(
                    text = stringResource(R.string.auth_login_subtitle),
                    style = EduTheme.type.body,
                    color = EduTheme.colors.muted,
                )

                Spacer(Modifier.height(dimen(if (compact) R.dimen.space_8 else R.dimen.space_24)))
                FieldLabel(stringResource(R.string.auth_login_id_label))
                EduField(
                    value = loginId,
                    onValueChange = { loginId = LoginIdRules.filterDigits(it) },
                    placeholder = stringResource(R.string.auth_login_id_placeholder),
                    enabled = !state.isLoading,
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                    leadingIcon = EduIcons.Person,
                )

                Spacer(Modifier.height(fieldGap))
                FieldLabel(stringResource(R.string.auth_password_label))
                PasswordField(
                    value = password,
                    onValueChange = { password = it },
                    placeholder = stringResource(R.string.auth_password_placeholder),
                    enabled = !state.isLoading,
                    leadingLabel = stringResource(R.string.auth_password_leading),
                    leadingIcon = EduIcons.Lock,
                    onDone = submit,
                )

                state.error?.let { error ->
                    Spacer(Modifier.height(fieldGap))
                    NoticeCard(
                        text = error,
                        tone = TintTone.Danger,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }

                Spacer(Modifier.height(fieldGap))
                PrimaryButton(
                    text = stringResource(if (state.isLoading) R.string.auth_submit_loading else R.string.auth_submit),
                    onClick = submit,
                    enabled = canSubmit,
                    loading = state.isLoading,
                    showArrow = !state.isLoading,
                )
            }
        }
    }
}

/** A rejected inactive account gets its own status screen. */
@Composable
private fun InactiveAccountScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EduScreen(title = stringResource(R.string.auth_inactive_status_title), modifier = modifier) { padding ->
        ScrollColumn(modifier = Modifier.padding(padding), spacing = dimen(R.dimen.space_0)) {
            Spacer(Modifier.height(dimen(R.dimen.space_8)))
            TintBar(
                text = stringResource(R.string.auth_inactive_tintbar),
                tone = TintTone.Danger,
                uppercase = true,
            )
            Spacer(Modifier.height(dimen(R.dimen.space_20)))
            Eyebrow(stringResource(R.string.auth_inactive_eyebrow))
            Spacer(Modifier.height(dimen(R.dimen.space_10)))
            Text(text = stringResource(R.string.auth_inactive_headline), style = EduTheme.type.display)
            Spacer(Modifier.height(dimen(R.dimen.space_12)))
            Text(text = stringResource(R.string.auth_inactive_body), style = EduTheme.type.body)
            Spacer(Modifier.height(dimen(R.dimen.space_24)))
            NoticeCard(
                title = stringResource(R.string.auth_inactive_notice_title),
                text = stringResource(R.string.auth_inactive_notice_text),
                tone = TintTone.Danger,
            )
            Spacer(Modifier.height(dimen(R.dimen.space_14)))
            NoticeCard(text = stringResource(R.string.auth_inactive_notice_second))
            Spacer(Modifier.height(dimen(R.dimen.space_26)))
            PrimaryButton(text = stringResource(R.string.auth_inactive_back), onClick = onBack)
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LoginScreenPreview() {
    EduVarkTheme {
        LoginContent(state = LoginUiState(), onSubmit = { _, _ -> }, onClearBlocked = {})
    }
}
