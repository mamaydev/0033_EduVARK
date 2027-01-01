package com.mamay.eduvark_newrepo.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Resource accessors for layout values.
 *
 * Shared spacing, sizes and radii are defined in `res/values/dimens.xml`.
 */
@Composable
@ReadOnlyComposable
fun dimen(id: Int): Dp = dimensionResource(id)

/** Reads a dimens entry declared in `sp` and returns it as a [TextUnit]. */
@Composable
@ReadOnlyComposable
fun dimenSp(id: Int): TextUnit {
    val fontScale = LocalDensity.current.fontScale
    return (dimensionResource(id).value / fontScale).sp
}
