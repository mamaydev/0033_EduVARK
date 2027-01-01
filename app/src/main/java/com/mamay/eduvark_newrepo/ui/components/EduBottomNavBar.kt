package com.mamay.eduvark_newrepo.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.ui.theme.EduTheme
import com.mamay.eduvark_newrepo.ui.theme.dimen
import com.mamay.eduvark_newrepo.view.navigation.ShellTab
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Single persistent bottom bar of the signed-in shell.
 *
 * The bar is one floating silhouette: a rounded rectangle inset from both screen
 * edges with a concave cradle cut into its top edge. The cradle and the circle
 * share one animated horizontal coordinate derived from the real equal-width tab
 * slots, so the indicator never drifts away from its tab.
 *
 * The cradle is carved by a single continuous curve per side: the shoulder starts
 * where the straight top edge ends (or where the rounded corner ends when the
 * notch sits against a bar end), bends once and joins the cradle arc
 * tangentially ([NOTCH_JUNCTION_DEGREES]). Unlike a lifting "lip", that curve
 * never rises above the bar top edge, so edge tabs cannot produce a second bump
 * and the notch can never poke out of the silhouette.
 *
 * Only the visual position is animated (critically damped spring); navigation
 * happens immediately in [onSelect]. All per-frame reads happen either in the
 * draw phase (path/circle) or in the small tab row, never in the navigation
 * state.
 */
@Composable
fun EduBottomNavBar(
    tabs: List<ShellTab>,
    selectedTab: ShellTab,
    onSelect: (ShellTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return

    val colors = EduTheme.colors
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)

    // A single animated slot position drives the notch and the circle, so they
    // can never disagree with each other.
    val position = animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "bottom-bar-position",
    )

    // Icon choreography: only the tab the indicator is leaving and the tab it
    // is heading to may rise. Intermediate tabs keep their resting icon, so a
    // long slide (Beranda -> Akun) never drags the icons in between towards the
    // circle. On a retarget the previous destination becomes the source, so an
    // icon that was already lifted returns smoothly from its current lift.
    // The pair is advanced during composition (not in a side effect) so the
    // very first frame of a retarget already uses the new source/destination:
    // an icon never flashes back to rest for one frame.
    val choreography = remember { IconChoreography(selectedIndex) }
    if (choreography.target != selectedIndex) {
        choreography.source = choreography.target
        choreography.target = selectedIndex
    }
    val liftFrom = choreography.source
    val liftTo = choreography.target

    val margin = dimen(R.dimen.bottom_bar_margin)
    val raise = dimen(R.dimen.bottom_bar_raise)
    val barHeight = dimen(R.dimen.size_72)
    val indicatorRadius = dimen(R.dimen.bottom_bar_indicator_radius)
    val notchRadius = indicatorRadius + dimen(R.dimen.bottom_bar_notch_gap)
    val notchShoulder = dimen(R.dimen.bottom_bar_notch_shoulder)
    val corner = dimen(R.dimen.bottom_bar_corner)
    val cornerMin = dimen(R.dimen.bottom_bar_corner_min)
    val iconSize = dimen(R.dimen.size_22)
    val iconTop = dimen(R.dimen.bottom_bar_icon_top)
    val iconLift = dimen(R.dimen.bottom_bar_icon_lift)
    val labelGap = dimen(R.dimen.space_4)
    val rimWidth = dimen(R.dimen.bottom_bar_rim)

    val inactiveIcon = colors.navInactive
    val activeIcon = colors.ink
    val activeLabel = colors.gold
    val feedbackRadius = iconSize / 2f + dimen(R.dimen.space_4)
    val focusRingWidth = dimen(R.dimen.space_2)
    val iconFeedback = ripple(
        bounded = false,
        radius = feedbackRadius,
        color = colors.navInactive,
    )
    // Inactive labels are deliberately brighter than inactive icons: the label
    // is the smallest text in the bar and must stay legible at a glance.
    val inactiveLabel = colors.navLabel

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.page)
            .navigationBarsPadding(),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(raise + barHeight),
        ) {
            val slotWidth = (maxWidth - margin * 2) / tabs.size
            val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

            Canvas(modifier = Modifier.fillMaxSize()) {
                // Read the animated value in the draw phase: no recomposition per frame.
                val positionValue = position.value
                val rim = rimWidth.toPx()
                val barTop = raise.toPx()
                val barBottom = barTop + barHeight.toPx() - rim / 2f
                val barLeft = margin.toPx()
                val barRight = size.width - margin.toPx()
                val slotPx = (barRight - barLeft) / tabs.size
                val centerX = if (isRtl) {
                    barRight - (positionValue + 0.5f) * slotPx
                } else {
                    barLeft + (positionValue + 0.5f) * slotPx
                }

                val silhouette = floatingBarPath(
                    left = barLeft,
                    right = barRight,
                    top = barTop,
                    bottom = barBottom,
                    centerX = centerX,
                    notchRadius = notchRadius.toPx(),
                    shoulder = notchShoulder.toPx(),
                    slotWidth = slotPx,
                    corner = corner.toPx(),
                    cornerMin = cornerMin.toPx(),
                )

                drawPath(silhouette, color = colors.navSurface)
                // A hairline rim follows the whole silhouette (cradle included),
                // keeping the floating bar readable on the dark palette.
                drawPath(
                    path = silhouette,
                    color = colors.navSurface,
                    style = Stroke(width = rim),
                )
                // The indicator is visual only; the touch target and the
                // selected state live on the tab item's semantics.
                drawCircle(
                    color = activeLabel,
                    radius = indicatorRadius.toPx(),
                    center = Offset(centerX, barTop),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = margin)
                    .padding(top = raise)
                    .height(barHeight)
                    .selectableGroup(),
            ) {
                tabs.forEachIndexed { index, tab ->
                    // 1 when this tab owns the indicator, 0 when it is at rest.
                    // Tabs that are neither source nor destination stay at 0,
                    // even while the indicator slides across them.
                    val rise = if (index == liftFrom || index == liftTo) {
                        (1f - abs(position.value - index)).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val label = stringResource(tab.labelRes)
                    val selected = tab == selectedTab
                    val interaction = remember { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .selectable(
                                selected = selected,
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(tab) },
                            )
                            .padding(top = iconTop),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = tab.icon(),
                            // The tab label already describes this control.
                            contentDescription = null,
                            tint = lerp(inactiveIcon, activeIcon, rise),
                            modifier = Modifier
                                .size(iconSize)
                                .offset(y = -(iconLift * rise))
                                // Share the full tab's press and focus events with the moving icon.
                                .indication(interaction, iconFeedback)
                                .drawBehind {
                                    if (focused) {
                                        drawCircle(
                                            color = if (rise > 0.5f) activeIcon else colors.gold,
                                            radius = feedbackRadius.toPx(),
                                            style = Stroke(width = focusRingWidth.toPx()),
                                        )
                                    }
                                }
                                .testTag(ICON_TAG_PREFIX + tab.name),
                        )
                        Spacer(modifier = Modifier.height(labelGap))
                        Text(
                            text = label,
                            style = EduTheme.type.navLabel.copy(
                                color = if (selected) activeLabel else inactiveLabel,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Builds the floating silhouette in canvas pixels.
 *
 * The body is a rounded rectangle from [left] to [right] with [corner] radius
 * (clamped down near an end tab so a cradle is never squeezed off the bar).
 * Every cradle side is one cubic that leaves the top edge horizontally and
 * meets the gap arc tangentially; the arc keeps a constant [notchRadius] around
 * the indicator centre. When the cradle sits against a corner, the shoulder
 * starts exactly at the corner end, so the two curves flow into each other
 * instead of producing a spike.
 */
private fun floatingBarPath(
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    centerX: Float,
    notchRadius: Float,
    shoulder: Float,
    slotWidth: Float,
    corner: Float,
    cornerMin: Float,
): Path {
    // Static corner radius: derived from the tightest cradle (edge tab) so the
    // silhouette never changes shape while the notch slides.
    val topCorner = (slotWidth / 2f - notchRadius - shoulder)
        .coerceIn(cornerMin, corner)
        .coerceAtMost((right - left) / 2f)
    val bottomCorner = minOf(corner, (bottom - top) / 2f)

    val delta = NOTCH_JUNCTION_DEGREES * DEG_TO_RAD
    val cosDelta = cos(delta)
    val sinDelta = sin(delta)
    val junctionY = top + notchRadius * sinDelta
    val junctionLeftX = centerX - notchRadius * cosDelta
    val junctionRightX = centerX + notchRadius * cosDelta

    // Where the shoulder leaves the top edge. It may not start before the
    // rounded corner ends, and it may not cross the junction for extremely
    // narrow bars.
    val leftShoulderStart = maxOf(left + topCorner, centerX - notchRadius - shoulder)
        .coerceAtMost(junctionLeftX - 0.5f)
    val rightShoulderStart = minOf(right - topCorner, centerX + notchRadius + shoulder)
        .coerceAtLeast(junctionRightX + 0.5f)
    val shoulderLengthLeft = junctionLeftX - leftShoulderStart
    val shoulderLengthRight = rightShoulderStart - junctionRightX

    val handleLeftX = leftShoulderStart + shoulderLengthLeft * 0.35f
    val handleLeftEndX = junctionLeftX - shoulderLengthLeft * 0.3f * sinDelta
    val handleLeftEndY = junctionY - shoulderLengthLeft * 0.3f * cosDelta
    val handleRightX = rightShoulderStart - shoulderLengthRight * 0.35f
    val handleRightEndX = junctionRightX + shoulderLengthRight * 0.3f * sinDelta
    val handleRightEndY = handleLeftEndY

    return Path().apply {
        moveTo(left + topCorner, top)
        lineTo(leftShoulderStart, top)
        cubicTo(
            handleLeftX, top,
            handleLeftEndX, handleLeftEndY,
            junctionLeftX, junctionY,
        )
        // Gap arc: one notch_gap wider than the indicator, spanning the cradle.
        arcTo(
            rect = Rect(
                offset = Offset(centerX - notchRadius, top - notchRadius),
                size = Size(notchRadius * 2f, notchRadius * 2f),
            ),
            startAngleDegrees = 180f - NOTCH_JUNCTION_DEGREES,
            sweepAngleDegrees = -(180f - 2f * NOTCH_JUNCTION_DEGREES),
            forceMoveTo = false,
        )
        cubicTo(
            handleRightEndX, handleRightEndY,
            handleRightX, top,
            rightShoulderStart, top,
        )
        lineTo(right - topCorner, top)
        arcTo(
            rect = Rect(right - 2f * topCorner, top, right, top + 2f * topCorner),
            startAngleDegrees = 270f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false,
        )
        lineTo(right, bottom - bottomCorner)
        arcTo(
            rect = Rect(right - 2f * bottomCorner, bottom - 2f * bottomCorner, right, bottom),
            startAngleDegrees = 0f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false,
        )
        lineTo(left + bottomCorner, bottom)
        arcTo(
            rect = Rect(left, bottom - 2f * bottomCorner, left + 2f * bottomCorner, bottom),
            startAngleDegrees = 90f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false,
        )
        lineTo(left, top + topCorner)
        arcTo(
            rect = Rect(left, top, left + 2f * topCorner, top + 2f * topCorner),
            startAngleDegrees = 180f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false,
        )
        close()
    }
}

/** Source/destination pair that owns the icon lift; plain state, not snapshot state. */
private class IconChoreography(initial: Int) {
    var source: Int = initial
    var target: Int = initial
}

/** Icon per shell tab; the model stays free of Compose types on purpose. */
private fun ShellTab.icon(): ImageVector = when (this) {
    ShellTab.HOME -> EduIcons.Home
    ShellTab.TOPICS -> EduIcons.Book
    ShellTab.ASSESSMENTS -> EduIcons.Checklist
    ShellTab.ANALYTICS -> EduIcons.Chart
    ShellTab.ACCOUNT -> EduIcons.Person
    ShellTab.USERS -> EduIcons.People
    ShellTab.PROFILE -> EduIcons.Person
}

/**
 * Where the shoulder meets the cradle arc, measured from the top edge. A
 * shallower junction keeps the gap ring closed on narrow end-tab cradles.
 */
private const val NOTCH_JUNCTION_DEGREES = 25f

/** Semantics tag prefix of the per-tab icons; instrumented tests read their bounds. */
internal const val ICON_TAG_PREFIX = "edu-bar-icon-"

private const val DEG_TO_RAD = (Math.PI / 180.0).toFloat()
