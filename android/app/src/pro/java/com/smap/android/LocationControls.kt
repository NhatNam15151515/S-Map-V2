@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.runtime.Composable
import com.smap.core.domain.model.GeoPoint
import com.smap.feature.routing.RouteDrawingViewModel

@Composable
internal fun LocationControls(
    @Suppress("UNUSED_PARAMETER") routes: RouteDrawingViewModel,
    content: @Composable (GeoPoint?) -> Unit
) {
    content(null)
}
