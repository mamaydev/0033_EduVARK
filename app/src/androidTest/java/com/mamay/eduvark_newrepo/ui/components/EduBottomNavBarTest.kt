package com.mamay.eduvark_newrepo.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mamay.eduvark_newrepo.R
import com.mamay.eduvark_newrepo.domain.model.UserRole
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import com.mamay.eduvark_newrepo.view.navigation.ShellTab
import com.mamay.eduvark_newrepo.view.navigation.shellTabsFor
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented checks for the persistent bar.
 *
 * The semantics tests pin the accessibility contract (one tab target per item,
 * one selected tab, immediate selection on tap). The pixel tests render the real
 * silhouette and verify the v2 contract: a floating rounded bar with side
 * margins, a cradle whose shoulder never rises above the bar top edge (so edge
 * tabs cannot protrude or get clipped), the indicator centred on the real tab
 * slot, the inactive labels using the `navLabel` token, and the icon choreography
 * (only source/target rise, intermediate tabs stay put, retargets are smooth).
 * Every rendering is saved as a PNG under the app's external files dir
 * (`screenshots/`) so the visual evidence can be reviewed without a login.
 */
@RunWith(AndroidJUnit4::class)
class EduBottomNavBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val density: Float
        get() = context.resources.displayMetrics.density

    private val pageColor: Int
        get() = context.getColor(R.color.eduvark_page)

    // Resolve once per test, outside the screenshot pixel loops.
    private val goldColor = context.getColor(R.color.eduvark_gold)
    private val surfaceColor = context.getColor(R.color.eduvark_nav_surface)

    private val labelColor: Int
        get() = context.getColor(R.color.eduvark_nav_label)

    private val iconColor: Int
        get() = context.getColor(R.color.eduvark_nav_inactive)

    // ---- semantics ---------------------------------------------------------------

    @Test
    fun exposesOneTabTargetPerItemAndExactlyOneSelected() {
        val tabs = shellTabsFor(UserRole.LECTURER)
        composeRule.setContent {
            EduVarkTheme {
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = tabs[2],
                    onSelect = {},
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }

        composeRule.onAllNodes(isSelectable()).assertCountEquals(tabs.size)
        composeRule.onAllNodes(isSelectable())
            .assertAll(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        composeRule.onAllNodes(
            isSelectable() and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true),
        ).assertCountEquals(1)
        composeRule.onNodeWithText(label(tabs[2])).assertIsSelected()
        tabs.forEachIndexed { index, tab ->
            if (index != 2) composeRule.onNodeWithText(label(tab)).assertIsNotSelected()
        }
    }

    @Test
    fun tapNavigatesImmediatelyAndMovesTheSelectedState() {
        val tabs = shellTabsFor(UserRole.STUDENT)
        var selected by mutableStateOf(tabs[0])
        composeRule.setContent {
            EduVarkTheme {
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = selected,
                    onSelect = { selected = it },
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }

        // The callback fires on the tap itself; no animation/timer gates navigation.
        composeRule.onNodeWithText(label(tabs[2])).performClick()
        assertEquals(tabs[2], selected)
        composeRule.onNodeWithText(label(tabs[2])).assertIsSelected()
        composeRule.onNodeWithText(label(tabs[0])).assertIsNotSelected()
    }

    @Test
    fun touchFeedbackStaysAroundTheIconAndClearsOnRelease() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(UserRole.STUDENT)
        var taps = 0
        composeRule.setContent {
            EduVarkTheme {
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = tabs.first(),
                    onSelect = { taps++ },
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }

        val tab = composeRule.onNodeWithText(label(tabs.first()))
        val icon = iconBoundsInBar(tabs.first())
        val feedback = icon.center + Offset(12f * density, 0f)
        val slot = tabBoundsInBar(tabs.first())
        val touchPosition = Offset(slot.width * 0.7f, slot.height * 0.78f)
        val outside = slot.topLeft + touchPosition
        val baseline = barBitmap()

        tab.performTouchInput { down(touchPosition) }
        try {
            waitForFeedbackAt(feedback, baseline)
            assertNoFeedbackAt(outside, baseline, "touch feedback expanded beyond the icon")
        } finally {
            tab.performTouchInput { up() }
        }

        composeRule.runOnIdle { assertEquals(1, taps) }
        composeRule.waitUntil(timeoutMillis = 2_000) {
            isClose(barBitmap().colorAt(feedback), baseline.colorAt(feedback), 3)
        }
        assertNoFeedbackAt(outside, baseline, "touch feedback stayed after release")
    }

    @Test
    fun keyboardFocusRemainsVisibleAroundTheIcon() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(UserRole.STUDENT)
        lateinit var inputModeManager: InputModeManager
        composeRule.setContent {
            EduVarkTheme {
                inputModeManager = LocalInputModeManager.current
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = tabs.last(),
                    onSelect = {},
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }
        val firstTab = tabs.first()
        val activeTab = tabs.last()
        val ringOffset = Offset(15f * density, 0f)
        val focusRing = iconBoundsInBar(firstTab).center + ringOffset
        val activeRing = iconBoundsInBar(activeTab).center + ringOffset
        val outside = tabBoundsInBar(firstTab).center + Offset(0f, 20f * density)

        composeRule.runOnIdle {
            assertTrue("keyboard input mode must be available", inputModeManager.requestInputMode(InputMode.Keyboard))
        }
        composeRule.onNodeWithText(label(activeTab))
            .performSemanticsAction(SemanticsActions.RequestFocus) { requestFocus ->
                assertTrue("tab must accept keyboard focus", requestFocus())
            }
        val baseline = barBitmap()
        assertTrue(
            "active icon must show a high-contrast focus ring",
            isClose(baseline.colorAt(activeRing), context.getColor(R.color.eduvark_ink), 24),
        )
        val firstTabNode = composeRule.onNodeWithText(label(firstTab))
        firstTabNode.performSemanticsAction(SemanticsActions.RequestFocus) { requestFocus ->
            assertTrue("tab must accept keyboard focus", requestFocus())
        }

        firstTabNode.assertIsFocused()
        val focusColor = context.getColor(R.color.eduvark_gold)
        composeRule.waitUntil(timeoutMillis = 2_000) {
            isClose(barBitmap().colorAt(focusRing), focusColor, 24)
        }
        assertTrue(
            "focus ring must clear when focus moves",
            isClose(barBitmap().colorAt(activeRing), goldColor, 24),
        )
        assertNoFeedbackAt(outside, baseline, "keyboard focus covered the tab slot")
    }

    // ---- silhouette --------------------------------------------------------------

    @Test
    fun floatingBarIsInsetAndRoundedOnThreeAndFiveTabLayouts() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        var role by mutableStateOf(UserRole.STUDENT)
        composeRule.setContent {
            EduVarkTheme {
                val tabs = shellTabsFor(role)
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = tabs[tabs.size / 2],
                    onSelect = {},
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }
        listOf(UserRole.STUDENT, UserRole.LECTURER).forEach { currentRole ->
            role = currentRole
            composeRule.waitForIdle()
            val tabs = shellTabsFor(currentRole)
            val bitmap = capture("v2_floating_${currentRole.name.lowercase()}.png")
            assertFloatingSilhouette(bitmap, tabs.size)
            // Nothing of the silhouette may stick out above the bar's top edge
            // (the v1 "lip" made the shoulder rise before diving into the cradle).
            assertEquals(
                "silhouette must not rise above the bar top edge",
                barTopPx(),
                topMostSurfaceY(bitmap),
                2f * density,
            )
        }
    }

    @Test
    fun narrowScreenKeepsEveryTabTappableAndCradleInsideTheBar() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(UserRole.LECTURER)
        var selected by mutableStateOf(tabs[0])
        composeRule.setContent {
            EduVarkTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    EduBottomNavBar(
                        tabs = tabs,
                        selectedTab = selected,
                        onSelect = { selected = it },
                        modifier = Modifier.testTag(BAR_TAG),
                    )
                }
            }
        }
        composeRule.onAllNodes(isSelectable()).assertCountEquals(tabs.size)
        composeRule.waitForIdle()
        val bitmap = capture("v2_narrow_320dp_first_tab.png")
        assertFloatingSilhouette(bitmap, tabs.size)
        assertIndicatorAtSlot(bitmap, tabs.size, 0)
        assertNotchFollowsIndicator(bitmap, tabs.size, 0)
        assertEquals(
            "silhouette must not rise above the bar top edge",
            barTopPx(),
            topMostSurfaceY(bitmap),
            2f * density,
        )
        // Last tab on the tightest layout: its cradle still has to stay whole.
        // Switch the selection through state (not a tap) so no ripple overlay
        // darkens the indicator in the evidence frame.
        selected = tabs[4]
        composeRule.waitForIdle()
        val lastBitmap = capture("v2_narrow_320dp_last_tab.png")
        assertIndicatorAtSlot(lastBitmap, tabs.size, 4)
        assertNotchFollowsIndicator(lastBitmap, tabs.size, 4)
        assertEquals(
            "silhouette must not rise above the bar top edge",
            barTopPx(),
            topMostSurfaceY(lastBitmap),
            2f * density,
        )
    }

    @Test
    fun inactiveLabelsUseTheBrighterLabelToken() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(UserRole.STUDENT)
        composeRule.setContent {
            EduVarkTheme {
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = tabs[0],
                    onSelect = {},
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }
        composeRule.waitForIdle()
        val bitmap = capture("v2_labels_student.png")
        val labelPixels = labelTextColors(bitmap)
        assertTrue("no label pixels found", labelPixels.size > 50)
        // The glyph core colour is the most frequent neutral non-background colour in the band;
        // anti-aliased edge pixels are spread out and never win the histogram.
        val core = labelPixels
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
        assertNotNull("no label colour found", core)
        assertTrue("too few label core pixels", core!!.value > 100)
        assertTrue(
            "inactive labels should use the navigation label token, found ${core.key}",
            isClose(core.key, labelColor, 4),
        )
        assertFalse(
            "inactive labels must not fall back to the dimmer icon token",
            isClose(core.key, iconColor, 4),
        )
    }

    // ---- geometry per role -------------------------------------------------------

    @Test
    fun studentBarKeepsIndicatorAndNotchInTheSelectedSlot() {
        verifyEverySlot(UserRole.STUDENT)
    }

    @Test
    fun lecturerBarKeepsIndicatorAndNotchInTheSelectedSlot() {
        verifyEverySlot(UserRole.LECTURER)
    }

    @Test
    fun adminBarKeepsIndicatorAndNotchInTheSelectedSlot() {
        verifyEverySlot(UserRole.ADMIN)
    }

    @Test
    fun rightToLeftMirrorsTheSlots() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(UserRole.LECTURER)
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                EduVarkTheme {
                    EduBottomNavBar(
                        tabs = tabs,
                        selectedTab = tabs[0],
                        onSelect = {},
                        modifier = Modifier.testTag(BAR_TAG),
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val bitmap = capture("v2_rtl_first_tab.png")
        val stats = requireNotNull(goldStats(bitmap))
        val bounds = barBodyBounds(bitmap)
        val slot = (bounds.right - bounds.left) / tabs.size.toFloat()
        // In RTL the first logical tab is the right-most slot.
        assertEquals(bounds.right - slot * 0.5f, stats.cx, 4f * density)
    }

    // ---- motion ------------------------------------------------------------------

    @Test
    fun indicatorSlidesAndRetargetsMidFlight() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(UserRole.LECTURER)
        var selected by mutableStateOf(tabs[0])
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            EduVarkTheme {
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = selected,
                    onSelect = { selected = it },
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        val start = requireNotNull(goldStats(capture("v2_motion_start.png")))
        val bounds = barBodyBounds(capture("v2_motion_start.png"))
        val slot = (bounds.right - bounds.left) / tabs.size.toFloat()

        composeRule.onNodeWithText(label(tabs[4])).performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(96)
        val mid = capture("v2_motion_jump_frame.png")
        val midStats = requireNotNull(goldStats(mid))

        // Sample both sides of the gap at radius 20dp (12² + 16² = 20²).
        // The 19dp rim is antialiased and a passing tab icon can cover the bottom.
        val centerX = midStats.cx + 0.5f // goldStats averages pixel indices
        for (side in listOf(-1f, 1f)) {
            val x = centerX + side * 12f * density
            val y = barTopPx() + 16f * density
            assertTrue(
                "notch must move together with the circle at ($x, $y)",
                isClose(pixelAt(mid, x, y), pageColor, 18),
            )
        }

        // Retarget while still moving: the second tap must be followed directly.
        composeRule.onNodeWithText(label(tabs[1])).performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(1500)
        // Let the tap ripple finish so the end frame shows the settled bar only.
        composeRule.mainClock.advanceTimeBy(2000)
        val end = capture("v2_motion_end_after_retarget.png")
        val endStats = requireNotNull(goldStats(end))

        assertEquals(
            "retarget must land on the tapped tab",
            bounds.left + slot * 1.5f,
            endStats.cx,
            4f * density,
        )
        assertTrue("indicator must move towards the tapped tab", midStats.cx > start.cx)
        assertTrue(
            "indicator must not jump straight to the final slot",
            midStats.cx < bounds.left + slot * 4.5f - 4f * density,
        )
    }

    /**
     * Regression guard for the v1 bug where every icon the indicator slid over
     * was lifted towards the circle (Topik/Penilaian/Analitik climbed on a
     * Beranda -> Akun jump). Only the source and the destination may leave
     * their resting slot.
     */
    @Test
    fun intermediateIconsStayAtRestDuringLongJump() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(UserRole.LECTURER)
        var selected by mutableStateOf(tabs[0])
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            EduVarkTheme {
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = selected,
                    onSelect = { selected = it },
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        val restTops = iconTops(tabs)
        val itemBounds = tabBounds(tabs)
        val iconLift = 27f * density

        composeRule.onNodeWithText(label(tabs[4])).performClick()
        var targetLiftSeen = false
        var sourceDescended = false
        var frame = 0
        while (frame < 70) {
            composeRule.mainClock.advanceTimeBy(16)
            frame++
            val tops = iconTops(tabs)
            // Intermediate tabs (Topik, Penilaian, Analitik) must not move at all.
            for (index in 1..3) {
                assertEquals(
                    "intermediate icon ${tabs[index]} moved in frame $frame",
                    restTops.getValue(tabs[index]),
                    tops.getValue(tabs[index]),
                    1.5f,
                )
            }
            // Source (Beranda) only ever moves down towards its resting slot.
            assertTrue(
                "source icon must not rise beyond its starting lift",
                tops.getValue(tabs[0]) >= restTops.getValue(tabs[0]) - 1.5f,
            )
            if (tops.getValue(tabs[0]) >= restTops.getValue(tabs[0]) + iconLift - 2f) {
                sourceDescended = true
            }
            // Destination (Akun) must rise into the circle on its approach.
            if (tops.getValue(tabs[4]) < restTops.getValue(tabs[4]) - 8f * density) {
                targetLiftSeen = true
            }
            // Layout/hit areas must not shift while the bar animates.
            assertEquals("tab hit areas must stay stable", itemBounds, tabBounds(tabs))
            if (frame == 18) {
                saveFrame("v2_jump_beranda_akun_frame.png")
            }
        }
        assertTrue("destination icon never rose into the circle", targetLiftSeen)
        assertTrue("source icon never returned to its normal slot", sourceDescended)
        val endTops = iconTops(tabs)
        assertEquals(
            "destination icon must settle centred in the circle",
            restTops.getValue(tabs[4]) - iconLift,
            endTops.getValue(tabs[4]),
            2f,
        )
        saveFrame("v2_jump_beranda_akun_end.png")
    }

    @Test
    fun adjacentTapRaisesOnlyTheTwoNeighbouringIcons() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(UserRole.LECTURER)
        var selected by mutableStateOf(tabs[1])
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            EduVarkTheme {
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = selected,
                    onSelect = { selected = it },
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        val restTops = iconTops(tabs)
        val normalTops = restTops.mapValues { (tab, top) ->
            if (tab == tabs[1]) top + 27f * density else top
        }
        composeRule.onNodeWithText(label(tabs[2])).performClick()
        var bothRaised = false
        var frame = 0
        while (frame < 70) {
            composeRule.mainClock.advanceTimeBy(16)
            frame++
            val tops = iconTops(tabs)
            for (index in listOf(0, 3, 4)) {
                assertEquals(
                    "unrelated icon ${tabs[index]} moved in frame $frame",
                    normalTops.getValue(tabs[index]),
                    tops.getValue(tabs[index]),
                    1.5f,
                )
            }
            if (tops.getValue(tabs[1]) < normalTops.getValue(tabs[1]) - 8f * density &&
                tops.getValue(tabs[2]) < normalTops.getValue(tabs[2]) - 8f * density
            ) {
                bothRaised = true
                saveFrame("v2_adjacent_mid_frame.png")
            }
        }
        assertTrue("source and destination must both be raised mid-flight", bothRaised)
        val endTops = iconTops(tabs)
        assertEquals(normalTops.getValue(tabs[1]), endTops.getValue(tabs[1]), 2f)
        assertEquals(
            normalTops.getValue(tabs[2]) - 27f * density,
            endTops.getValue(tabs[2]),
            2f,
        )
    }

    @Test
    fun retargetReturnsAnAlreadyLiftedIconSmoothly() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(UserRole.LECTURER)
        var selected by mutableStateOf(tabs[0])
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            EduVarkTheme {
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = selected,
                    onSelect = { selected = it },
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        val restTops = iconTops(tabs)
        val normalAkun = restTops.getValue(tabs[4])
        // Slide to Akun, then retarget to Topik while the Akun icon is lifted.
        // The selection is switched through state (the same value the tap writes)
        // so no ripple overlay darkens the evidence frames.
        selected = tabs[4]
        var liftBefore: Float? = null
        var frame = 0
        while (frame < 70) {
            composeRule.mainClock.advanceTimeBy(16)
            frame++
            val akunTop = iconTops(tabs).getValue(tabs[4])
            if (akunTop < normalAkun - 8f * density) {
                liftBefore = akunTop
                break
            }
        }
        requireNotNull(liftBefore) { "Akun icon never rose before retarget" }
        selected = tabs[1]
        composeRule.mainClock.advanceTimeByFrame()
        // The already-lifted icon must continue from its lift: one frame after the
        // retarget it is still raised. A snap back to its resting slot (the v1
        // regression) would show it at zero lift while the indicator is still far.
        val firstAfter = iconTops(tabs).getValue(tabs[4])
        assertTrue(
            "retarget must not snap the lifted icon back to rest",
            firstAfter < normalAkun - 4f * density,
        )
        var previous = firstAfter
        var frameAfter = 0
        while (frameAfter < 90) {
            composeRule.mainClock.advanceTimeBy(16)
            frameAfter++
            val tops = iconTops(tabs)
            val akunTop = tops.getValue(tabs[4])
            // Smooth return: the lifted icon only moves down, never up again.
            assertTrue(
                "returning icon jumped upwards in frame $frameAfter",
                akunTop >= previous - 1.5f,
            )
            previous = akunTop
            // The two tabs on the way between Topik and Akun stay normal.
            assertEquals(
                "intermediate icon ${tabs[2]} moved during retarget",
                restTops.getValue(tabs[2]),
                tops.getValue(tabs[2]),
                1.5f,
            )
            assertEquals(
                "intermediate icon ${tabs[3]} moved during retarget",
                restTops.getValue(tabs[3]),
                tops.getValue(tabs[3]),
                1.5f,
            )
            if (frameAfter == 6) saveFrame("v2_retarget_frame.png")
        }
        assertEquals(
            "returned icon must land in its normal slot",
            normalAkun,
            iconTops(tabs).getValue(tabs[4]),
            2f,
        )
        saveFrame("v2_retarget_end.png")
    }

    @Test
    fun springSnapsToEndWhenMotionDurationScaleIsZero() = runBlocking {
        // Compose reads the system "Animator duration scale" into MotionDurationScale and puts it
        // in the recomposer coroutine context; animateFloatAsState runs under that context.
        // scaleFactor 0 must make an animation reach its final value on the first frame.
        val noMotion = object : MotionDurationScale {
            override val scaleFactor: Float = 0f
        }
        val animated = Animatable(0f)
        withContext(ImmediateFrameClock() + noMotion) {
            animated.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
        assertEquals(1f, animated.value, 0f)
        assertFalse(animated.isRunning)
    }

    /** Resumes every frame immediately and advances a virtual clock. */
    private class ImmediateFrameClock : MonotonicFrameClock {
        private var nowNanos = 0L
        private var frames = 0

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            frames += 1
            check(frames <= 5_000) { "animation did not settle" }
            nowNanos += 16_000_000L
            return onFrame(nowNanos)
        }
    }

    // ---- helpers -----------------------------------------------------------------

    private fun verifyEverySlot(role: UserRole) {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        val tabs = shellTabsFor(role)
        var selected by mutableStateOf(tabs.first())
        composeRule.setContent {
            EduVarkTheme {
                EduBottomNavBar(
                    tabs = tabs,
                    selectedTab = selected,
                    onSelect = {},
                    modifier = Modifier.testTag(BAR_TAG),
                )
            }
        }
        tabs.forEachIndexed { index, tab ->
            selected = tab
            composeRule.waitForIdle()
            val bitmap = capture("v2_${role.name.lowercase()}_tab_$index.png")
            assertFloatingSilhouette(bitmap, tabs.size)
            assertIndicatorAtSlot(bitmap, tabs.size, index)
            assertNotchFollowsIndicator(bitmap, tabs.size, index)
        }
    }

    private fun label(tab: ShellTab): String = context.getString(tab.labelRes)

    private fun barTopPx(): Float = 20f * density

    private fun capture(name: String): Bitmap = captureNode(name)

    private fun saveFrame(name: String) {
        captureNode(name)
    }

    private fun captureNode(name: String): Bitmap {
        val bitmap = barBitmap()
        val dir = context.getExternalFilesDir("screenshots") ?: File(context.filesDir, "screenshots")
        dir.mkdirs()
        File(dir, name).outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return bitmap
    }

    private fun barBitmap(): Bitmap =
        composeRule.onNodeWithTag(BAR_TAG).captureToImage().asAndroidBitmap()

    private fun iconBoundsInBar(tab: ShellTab): Rect = boundsInBar(
        composeRule.onNodeWithTag(ICON_TAG_PREFIX + tab.name, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot,
    )

    private fun tabBoundsInBar(tab: ShellTab): Rect =
        boundsInBar(composeRule.onNodeWithText(label(tab)).fetchSemanticsNode().boundsInRoot)

    private fun boundsInBar(bounds: Rect): Rect = bounds.translate(
        -composeRule.onNodeWithTag(BAR_TAG).fetchSemanticsNode().boundsInRoot.topLeft,
    )

    private fun Bitmap.colorAt(position: Offset): Int = pixelAt(this, position.x, position.y)

    private fun assertNoFeedbackAt(position: Offset, baseline: Bitmap, message: String) {
        assertTrue(message, isClose(barBitmap().colorAt(position), baseline.colorAt(position), 3))
    }

    private fun waitForFeedbackAt(position: Offset, baseline: Bitmap) {
        composeRule.waitUntil(timeoutMillis = 2_000) {
            !isClose(barBitmap().colorAt(position), baseline.colorAt(position), 3)
        }
    }

    /**
     * Horizontal body extent of the floating silhouette. Measured on a row inside
     * the straight part of the body: below the cradle and above the bottom-rounded
     * corners, so the measurement does not shrink with the corner radius.
     */
    private fun barBodyBounds(bitmap: Bitmap): Rect {
        val y = ((20f + 30f) * density).toInt().coerceIn(0, bitmap.height - 1)
        var left = -1
        var right = -1
        for (x in 0 until bitmap.width) {
            if (isClose(bitmap.getPixel(x, y), surfaceColor, 12)) {
                if (left < 0) left = x
                right = x
            }
        }
        require(left in 0 until right) { "bar body not found on row $y" }
        val top = topMostSurfaceY(bitmap)
        val bottom = bottomMostSurfaceY(bitmap, left, right)
        return Rect(left.toFloat(), top, right.toFloat(), bottom)
    }

    /**
     * The active glyph has the same charcoal colour as the bar. Ignore only pixels
     * enclosed by the gold disc on this row, keeping both notch shoulders in view.
     */
    private fun topMostSurfaceY(bitmap: Bitmap): Float {
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
            val left = row.indexOfFirst { isClose(it, goldColor, 10) }
            val right = row.indexOfLast { isClose(it, goldColor, 10) }
            for (x in row.indices) {
                if (x !in left..right && isSurface(row[x])) return y.toFloat()
            }
        }
        return bitmap.height.toFloat()
    }

    /** Compare to the actual charcoal so gold blending at the edge cannot count as the bar. */
    private fun isSurface(color: Int, tolerance: Int = 6): Boolean =
        isClose(color, surfaceColor, tolerance)

    private fun bottomMostSurfaceY(bitmap: Bitmap, left: Int, right: Int): Float {
        for (y in bitmap.height - 1 downTo 0) {
            for (x in left..right) {
                if (isClose(bitmap.getPixel(x, y), surfaceColor, 10)) return y.toFloat()
            }
        }
        return 0f
    }

    private fun assertFloatingSilhouette(bitmap: Bitmap, tabCount: Int) {
        val bounds = barBodyBounds(bitmap)
        assertTrue(
            "bar must be inset by the horizontal margin on the left",
            abs(bounds.left - 16f * density) <= 3f * density,
        )
        assertTrue(
            "bar must be inset by the horizontal margin on the right",
            abs(bounds.right - (bitmap.width - 16f * density)) <= 3f * density,
        )
        // Outside the silhouette (margin strip) is page background.
        assertTrue(
            "no side margin visible",
            isClose(pixelAt(bitmap, 4f * density, barTopPx() + 36f * density), pageColor, 12),
        )
        // Rounded top corner: the square corner point is outside the silhouette, so it
        // cannot show the bar surface (a square-cornered bar would). The corner radius
        // shrinks on tight layouts, so the sample sits 1dp in from the corner point.
        assertFalse(
            "top corners must be rounded",
            isSurface(pixelAt(bitmap, bounds.left + density, barTopPx() + density)),
        )
        assertTrue(
            "left body edge is missing",
            isClose(pixelAt(bitmap, bounds.left + 2f * density, barTopPx() + 36f * density), surfaceColor, 14),
        )
        // Bottom corners are rounded too.
        assertFalse(
            "bottom corners must be rounded",
            isSurface(pixelAt(bitmap, bounds.left + 2f * density, bounds.bottom - 3f * density)),
        )
        assertTrue("slot count mismatch", tabCount > 0)
    }

    private fun assertIndicatorAtSlot(bitmap: Bitmap, tabCount: Int, index: Int) {
        val bounds = barBodyBounds(bitmap)
        val slot = (bounds.right - bounds.left) / tabCount.toFloat()
        val expectedX = bounds.left + slot * (index + 0.5f)
        val stats = goldStats(bitmap)
        assertNotNull("indicator is missing for tab $index", stats)
        assertEquals("indicator must be centred on slot $index", expectedX, stats!!.cx, 4f * density)
        assertEquals(
            "indicator must stay on the bar's top edge",
            barTopPx(),
            stats.cy,
            6f * density,
        )
        // Filled 38dp disc (minus the dark glyph on top of it).
        val area = PI * (19.0 * density) * (19.0 * density)
        assertTrue(
            "indicator disc looks too small: ${stats.count} px of ${area.toInt()}",
            stats.count > area * 0.45,
        )
    }

    private fun assertNotchFollowsIndicator(bitmap: Bitmap, tabCount: Int, index: Int) {
        val bounds = barBodyBounds(bitmap)
        val slot = (bounds.right - bounds.left) / tabCount.toFloat()
        val centerX = bounds.left + slot * (index + 0.5f)
        val barTop = barTopPx()
        val radius = 19f * density

        // Sample the gold disc above the active glyph (the glyph is 22dp and
        // sits exactly on the circle centre, so the exact centre pixel is dark).
        assertTrue(
            "indicator is not drawn at the notch centre",
            isClose(pixelAt(bitmap, centerX, barTop - 14f * density), goldColor, 18),
        )
        // Thin gap ring: page background between the 19dp circle and the 21dp cradle.
        assertTrue(
            "no transparent gap between circle and notch",
            isClose(pixelAt(bitmap, centerX, barTop + radius + density), pageColor, 18),
        )
        // Solid bar surface below the cradle.
        assertTrue(
            "bar body is missing under the notch",
            isClose(pixelAt(bitmap, centerX, barTop + radius + 8f * density), surfaceColor, 14),
        )
        // Solid bar surface beside the cradle, sampled towards the bar interior so
        // the check also works for the first/last tab of a tight layout.
        val towardsInterior = if (index == tabCount - 1) -1f else 1f
        assertTrue(
            "bar body is missing beside the notch",
            isClose(
                pixelAt(bitmap, centerX + towardsInterior * 36f * density, barTop + 6f * density),
                surfaceColor,
                14,
            ),
        )
    }

    private fun iconTops(tabs: List<ShellTab>): Map<ShellTab, Float> =
        tabs.associateWith { tab ->
            composeRule.onNodeWithTag(ICON_TAG_PREFIX + tab.name, useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot.top
        }

    private fun tabBounds(tabs: List<ShellTab>): List<Rect> =
        tabs.map { tab ->
            composeRule.onNodeWithText(label(tab)).fetchSemanticsNode().boundsInRoot
        }

    /** Colors of the inactive labels, sampled inside their text band. */
    private fun labelTextColors(bitmap: Bitmap): List<Int> {
        // bar top (20dp) + icon top (16dp) + icon (22dp) + gap (4dp) = label band top.
        val top = (62f * density).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (72f * density).toInt().coerceIn(top, bitmap.height - 1)
        // White page margins have the same colour as the glyphs. Only sample the bar.
        val bounds = barBodyBounds(bitmap)
        val left = (bounds.left + 2f * density).toInt()
        val right = (bounds.right - 2f * density).toInt()
        val colors = mutableListOf<Int>()
        for (y in top..bottom) {
            for (x in left..right) {
                val color = bitmap.getPixel(x, y)
                val r = Color.red(color)
                val g = Color.green(color)
                val b = Color.blue(color)
                if (abs(r - g) <= 3 && abs(g - b) <= 3 && r >= 90) colors += color
            }
        }
        return colors
    }

    private data class GoldStats(val cx: Float, val cy: Float, val count: Int)

    private fun goldStats(bitmap: Bitmap): GoldStats? {
        var sumX = 0.0
        var sumY = 0.0
        var count = 0
        // Only the indicator band: the selected label is gold as well and would
        // drag the vertical centroid towards the text row.
        val maxY = minOf(bitmap.height, (58f * density).toInt())
        for (x in 0 until bitmap.width) {
            for (y in 0 until maxY) {
                if (isClose(bitmap.getPixel(x, y), goldColor, 10)) {
                    sumX += x
                    sumY += y
                    count++
                }
            }
        }
        if (count < 200) return null
        return GoldStats((sumX / count).toFloat(), (sumY / count).toFloat(), count)
    }

    private fun pixelAt(bitmap: Bitmap, x: Float, y: Float): Int {
        val px = x.toInt().coerceIn(0, bitmap.width - 1)
        val py = y.toInt().coerceIn(0, bitmap.height - 1)
        return bitmap.getPixel(px, py)
    }

    private fun isClose(actual: Int, expected: Int, tolerance: Int): Boolean =
        abs(Color.red(actual) - Color.red(expected)) <= tolerance &&
            abs(Color.green(actual) - Color.green(expected)) <= tolerance &&
            abs(Color.blue(actual) - Color.blue(expected)) <= tolerance

    private companion object {
        const val BAR_TAG = "edu-bottom-bar"
    }
}
