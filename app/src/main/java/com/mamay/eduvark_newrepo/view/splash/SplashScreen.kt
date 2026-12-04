package com.mamay.eduvark_newrepo.view.splash

import android.os.SystemClock
import android.view.ViewTreeObserver
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.ui.theme.dimen
import com.mamay.eduvark_newrepo.ui.theme.dimenSp
import kotlinx.coroutines.delay

internal const val SPLASH_SCREEN_TEST_TAG = "splash-screen"
internal const val SPLASH_LOGO_TEST_TAG = "splash-logo"

/** Minimum time the brand surface stays up so a fast session read cannot flash it. */
internal const val SPLASH_MIN_DURATION_MILLIS = 500L

/**
 * Replaces the window between process start and the first session snapshot.
 *
 * The splash is not a navigation destination: it is drawn above the app and is
 * removed once the session read has settled and the minimum duration elapsed.
 * [rememberSaveable] keeps it from reappearing on rotation or on a process
 * recreation that still has the Activity's saved state.
 */
@Composable
internal fun SplashGate(
    session: SessionSnapshot,
    content: @Composable () -> Unit,
) {
    var completed by rememberSaveable { mutableStateOf(false) }
    var firstFrameAt by remember { mutableStateOf<Long?>(null) }
    val view = LocalView.current

    // The minimum duration must start after the Compose splash has actually been
    // drawn. Starting it at composition lets a fast session read finish while the
    // system splash still covers the app, which skips the designed splash entirely.
    DisposableEffect(view, completed) {
        if (completed) return@DisposableEffect onDispose { }

        val listener = ViewTreeObserver.OnDrawListener {
            if (firstFrameAt == null) {
                view.post {
                    if (firstFrameAt == null) {
                        firstFrameAt = SystemClock.elapsedRealtime()
                    }
                }
            }
        }
        view.viewTreeObserver.addOnDrawListener(listener)
        onDispose {
            view.viewTreeObserver.removeOnDrawListener(listener)
        }
    }

    LaunchedEffect(session, completed, firstFrameAt) {
        if (completed || session is SessionSnapshot.Loading) return@LaunchedEffect
        val drawnAt = firstFrameAt ?: return@LaunchedEffect
        val remaining = splashRemainingMillis(
            startedAtMillis = drawnAt,
            nowMillis = SystemClock.elapsedRealtime(),
        )
        if (remaining > 0L) delay(remaining)
        completed = true
    }

    if (completed) content() else SplashScreen()
}

/** The remaining minimum-duration wait, clamped so a slow read never yields a negative delay. */
internal fun splashRemainingMillis(
    startedAtMillis: Long,
    nowMillis: Long,
    minimumMillis: Long = SPLASH_MIN_DURATION_MILLIS,
): Long = (minimumMillis - (nowMillis - startedAtMillis)).coerceAtLeast(0L)

/**
 * Visual-only cold-start splash. The status bar and navigation bar are the real
 * system bars; the mock ones in the design JPEG are deliberately not drawn.
 */
@Composable
internal fun SplashScreen(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EduTheme.colors.page)
            .testTag(SPLASH_SCREEN_TEST_TAG),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val compact = maxHeight < 480.dp
            val logoWidth = if (compact) dimen(R.dimen.size_78) else dimen(R.dimen.dimen_120)
            val logoHeight = if (compact) dimen(R.dimen.size_56) else dimen(R.dimen.dimen_96)
            val logoGap = if (compact) dimen(R.dimen.space_16) else dimen(R.dimen.space_64)
            val taglineGap = if (compact) dimen(R.dimen.space_8) else dimen(R.dimen.space_24)
            val bottomPadding = if (compact) dimen(R.dimen.space_16) else dimen(R.dimen.size_72)
            val groupOffset = if (compact) dimen(R.dimen.dimen_0) else dimen(R.dimen.space_40)

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = groupOffset)
                    .padding(horizontal = dimen(R.dimen.space_24)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_splash_logo),
                    contentDescription = null,
                    modifier = Modifier
                        .width(logoWidth)
                        .height(logoHeight)
                        .testTag(SPLASH_LOGO_TEST_TAG),
                    contentScale = ContentScale.Fit,
                )
                Spacer(modifier = Modifier.height(logoGap))
                Text(
                    text = stringResource(R.string.app_name),
                    style = EduTheme.type.display,
                    color = EduTheme.colors.ink,
                )
                Spacer(modifier = Modifier.height(taglineGap))
                Text(
                    text = stringResource(R.string.splash_tagline_first),
                    style = EduTheme.type.bodySmall.copy(
                        lineHeight = dimenSp(R.dimen.text_line_23),
                    ),
                    color = EduTheme.colors.muted,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.splash_tagline_second),
                    style = EduTheme.type.bodySmall.copy(
                        lineHeight = dimenSp(R.dimen.text_line_23),
                    ),
                    color = EduTheme.colors.muted,
                    textAlign = TextAlign.Center,
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = dimen(R.dimen.space_24),
                        end = dimen(R.dimen.space_24),
                        bottom = bottomPadding,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(dimen(R.dimen.space_8))) {
                    SplashDot(EduTheme.colors.lime)
                    SplashDot(EduTheme.colors.lavenderDim)
                    SplashDot(EduTheme.colors.muted)
                }
                Spacer(modifier = Modifier.height(dimen(R.dimen.space_10)))
                Text(
                    text = stringResource(R.string.splash_loading),
                    style = EduTheme.type.meta,
                    color = EduTheme.colors.muted,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun SplashDot(color: Color) {
    Box(
        modifier = Modifier
            .size(dimen(R.dimen.space_6))
            .background(color, CircleShape),
    )
}
