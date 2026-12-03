package com.mamay.eduvark_newrepo.view.vark

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.domain.model.VarkType
import com.mamay.eduvark_newrepo.ui.components.EduScreen
import com.mamay.eduvark_newrepo.ui.components.Eyebrow
import com.mamay.eduvark_newrepo.ui.components.NoticeCard
import com.mamay.eduvark_newrepo.ui.components.PrimaryButton
import com.mamay.eduvark_newrepo.ui.components.ScrollColumn
import com.mamay.eduvark_newrepo.ui.components.TintTone
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.ui.theme.dimen
import androidx.compose.ui.res.stringResource

/**
 * Changes the account-level VARK preference from the Account tab.
 *
 * Uses the same endpoint and ViewModel as the first-login gate, but preselects
 * the stored preference and shows account-specific copy. Saving updates the
 * persisted session snapshot; the session owner then rebuilds the shell at
 * Beranda so content from the old VARK context is not left behind.
 */
@Composable
fun VarkPreferenceScreen(
    currentVark: VarkType?,
    onSaved: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: VarkSelectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selected by rememberSaveable(currentVark) { mutableStateOf(currentVark) }

    LaunchedEffect(state.success) {
        if (state.success) {
            viewModel.consumeSuccess()
            onSaved()
        }
    }

    EduScreen(
        title = stringResource(R.string.vark_preference_title),
        onBack = onBack,
        modifier = modifier,
    ) { padding ->
        ScrollColumn(modifier = Modifier.padding(padding), spacing = dimen(R.dimen.space_0)) {
            Eyebrow(stringResource(R.string.vark_preference_eyebrow))
            Spacer(Modifier.height(dimen(R.dimen.space_10)))
            Text(
                text = stringResource(R.string.vark_preference_headline),
                style = EduTheme.type.display,
            )
            Spacer(Modifier.height(dimen(R.dimen.space_12)))
            Text(
                text = stringResource(R.string.vark_preference_intro),
                style = EduTheme.type.body,
            )
            Spacer(Modifier.height(dimen(R.dimen.space_22)))

            VarkType.entries.forEach { vark ->
                VarkOptionCard(
                    vark = vark,
                    selected = selected == vark,
                    enabled = !state.isLoading,
                    onSelect = { selected = vark },
                )
                Spacer(Modifier.height(dimen(R.dimen.space_12)))
            }

            val error = state.error
            if (error != null) {
                NoticeCard(text = error, tone = TintTone.Danger)
                Spacer(Modifier.height(dimen(R.dimen.space_12)))
            }

            NoticeCard(text = stringResource(R.string.vark_preference_notice))

            val picked = selected
            if (picked != null && picked == currentVark) {
                Spacer(Modifier.height(dimen(R.dimen.space_12)))
                Text(
                    text = stringResource(R.string.vark_preference_same),
                    style = EduTheme.type.bodySmall,
                )
            }

            Spacer(Modifier.height(dimen(R.dimen.space_20)))
            PrimaryButton(
                text = stringResource(R.string.vark_preference_save),
                onClick = { picked?.let(viewModel::select) },
                modifier = Modifier.testTag("vark-preference-save"),
                enabled = picked != null && picked != currentVark,
                loading = state.isLoading,
                showArrow = true,
            )
        }
    }
}
