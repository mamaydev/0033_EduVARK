package com.mamay.eduvark_newrepo.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class EduIconsTest {
    @Test
    fun loginIconsCanBeReadWithoutAnApplicationAndAreReused() {
        val icons = listOf(EduIcons.Person, EduIcons.Lock, EduIcons.Eye, EduIcons.EyeOff)
        for (icon in icons) {
            assertEquals(24.dp, icon.defaultWidth)
            assertEquals(24.dp, icon.defaultHeight)
        }
        assertSame(icons[0], EduIcons.Person)
        assertSame(icons[1], EduIcons.Lock)
    }
}
