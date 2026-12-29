package com.mamay.eduvark_newrepo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.ui.theme.dimen

@Composable
@ReadOnlyComposable
private fun buttonShape() = RoundedCornerShape(dimen(R.dimen.radius_14))

/** Primary action with an optional progress indicator. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    showArrow: Boolean = false,
    height: Dp = dimen(R.dimen.size_52),
) {
    val active = enabled && !loading
    val foreground = if (enabled || loading) EduTheme.colors.onBrand else EduTheme.colors.muted
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(buttonShape())
            .background(if (enabled || loading) EduTheme.colors.brand else EduTheme.colors.soft)
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = EduTheme.colors.onBrand,
                    strokeWidth = dimen(R.dimen.dimen_2),
                    modifier = Modifier.size(dimen(R.dimen.size_18)),
                )
                Spacer(Modifier.width(dimen(R.dimen.space_10)))
            }
            Text(text = text, style = EduTheme.type.button, color = foreground)
            if (showArrow && !loading) {
                Spacer(Modifier.width(dimen(R.dimen.space_8)))
                Icon(
                    imageVector = EduIcons.ArrowRight,
                    contentDescription = null,
                    tint = foreground,
                    modifier = Modifier.size(dimen(R.dimen.size_18)),
                )
            }
        }
    }
}

/** Secondary action. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = dimen(R.dimen.size_52),
    textColor: Color = EduTheme.colors.brand,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(buttonShape())
            .border(dimen(R.dimen.size_1), if (enabled) EduTheme.colors.brand else EduTheme.colors.border, buttonShape())
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = EduTheme.type.button.copy(color = if (enabled) textColor else EduTheme.colors.muted))
    }
}

/** Destructive action. */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = dimen(R.dimen.size_52),
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(buttonShape())
            .background(if (enabled) EduTheme.colors.danger else EduTheme.colors.danger.copy(alpha = 0.45f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = EduTheme.type.button.copy(color = Color.White))
    }
}

/** White action on the coloured home card. */
@Composable
fun LightButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showArrow: Boolean = true,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = dimen(R.dimen.size_48))
            .clip(buttonShape())
            .background(EduTheme.colors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = text, style = EduTheme.type.button.copy(color = EduTheme.colors.brand))
            if (showArrow) {
                Spacer(Modifier.width(dimen(R.dimen.space_8)))
                Icon(
                    imageVector = EduIcons.ArrowRight,
                    contentDescription = null,
                    tint = EduTheme.colors.brand,
                    modifier = Modifier.size(dimen(R.dimen.size_16)),
                )
            }
        }
    }
}

/** Inline text action with an optional arrow. */
@Composable
fun TextLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = EduTheme.colors.brand,
    icon: Boolean = true,
    enabled: Boolean = true,
) {
    val linkColor = if (enabled) color else EduTheme.colors.muted
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(dimen(R.dimen.radius_6)))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = dimen(R.dimen.radius_2)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, style = EduTheme.type.link.copy(color = linkColor))
        if (icon) {
            Spacer(Modifier.width(dimen(R.dimen.space_4)))
            Icon(
                imageVector = EduIcons.ArrowRight,
                contentDescription = null,
                tint = linkColor,
                modifier = Modifier.size(dimen(R.dimen.size_16)),
            )
        }
    }
}

/** Tappable row used by lists (name + chevron). */
@Composable
fun RowChevron(
    modifier: Modifier = Modifier,
    tint: Color = EduTheme.colors.mutedSoft,
) {
    Icon(
        imageVector = EduIcons.ChevronRight,
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(dimen(R.dimen.size_18)),
    )
}
