package com.mamay.eduvark_newrepo.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mamay.eduvark_newrepo.ui.theme.EduFontFamily
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.ui.theme.dimen
import com.mamay.eduvark_newrepo.ui.theme.dimenSp

@Composable
private fun topBarTitle() = TextStyle(
    fontFamily = EduFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = dimenSp(R.dimen.text_size_18),
    lineHeight = dimenSp(R.dimen.text_size_24),
    letterSpacing = (-0.2).sp,
    color = EduTheme.colors.ink,
)

@Composable
fun EduWordmark(modifier: Modifier = Modifier, large: Boolean = false) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (large) 10.dp else 6.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.edu_book),
            contentDescription = null,
            // Trim the icon's transparent top and bottom margins to match the text line.
            modifier = if (large) Modifier.size(50.dp, 38.dp) else Modifier.size(32.dp, 26.dp),
            contentScale = ContentScale.Crop,
        )
        Text(
            text = stringResource(R.string.app_name),
            style = EduTheme.type.display.copy(
                fontSize = if (large) 30.sp else 20.sp,
                lineHeight = if (large) 38.sp else 26.sp,
                letterSpacing = if (large) (-1.1).sp else (-0.6).sp,
            ),
            color = EduTheme.colors.brand,
            maxLines = 1,
        )
    }
}

@Composable
fun EduTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    brand: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(EduTheme.colors.page)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = dimen(R.dimen.size_56))
                .padding(start = if (onBack == null) 20.dp else 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Box(
                    modifier = Modifier
                        .size(dimen(R.dimen.size_48))
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = EduIcons.ChevronLeft,
                        contentDescription = stringResource(R.string.common_back),
                        tint = EduTheme.colors.ink,
                        modifier = Modifier.size(dimen(R.dimen.size_22)),
                    )
                }
            }
            if (brand) {
                EduWordmark(modifier = Modifier.weight(1f).semantics { paneTitle = title })
            } else {
                Text(
                    text = title,
                    style = topBarTitle(),
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
            }
            action?.invoke()
        }
    }
}

/**
 * Standard screen scaffold: white page background and transparent top bar.
 *
 * Screens do not own the bottom bar anymore; the signed-in shell renders one
 * persistent bar outside the NavHost for every destination of the active role.
 */
@Composable
fun EduScreen(
    modifier: Modifier = Modifier,
    title: String? = null,
    onBack: (() -> Unit)? = null,
    brand: Boolean = false,
    topBarAction: (@Composable () -> Unit)? = null,
    background: Color = EduTheme.colors.page,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        containerColor = background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (title != null || brand) {
                EduTopBar(
                    title = title ?: stringResource(R.string.app_name),
                    onBack = onBack,
                    brand = brand,
                    action = topBarAction,
                )
            }
        },
        content = content,
    )
}

/** Scrollable body for short forms and detail pages. */
@Composable
fun ScrollColumn(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = dimen(R.dimen.space_20),
    spacing: Dp = dimen(R.dimen.dimen_16),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = horizontalPadding)
            .padding(top = dimen(R.dimen.space_20), bottom = dimen(R.dimen.space_28)),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/**
 * Pull-to-refresh wrapper for dynamic list/dashboard bodies. Forms and editors
 * must not use this, so a downward drag can never submit or discard input.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EduPullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
        content = content,
    )
}
