package com.smap.android

import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.feature.search.MapResultsSheet
import com.smap.feature.search.SearchLauncherBar
import com.smap.feature.search.SearchScreen
import com.smap.feature.search.SearchScreenActions
import com.smap.feature.search.SearchUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MapOverlayTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun mapNoticeCanBeDismissedOrOpenDownloads() {
        val visible = mutableStateOf(true)
        var downloadsOpened = false
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    if (visible.value) {
                        OfflineMapNotice(
                            onDismiss = { visible.value = false },
                            onDownload = {
                                downloadsOpened = true
                                visible.value = false
                            }
                        )
                    }
                }
            }
        }
        val title = compose.onNodeWithText(activity.getString(R.string.offline_notice_title))
        title.assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.offline_notice_later)).performClick()
        title.assertDoesNotExist()

        compose.runOnIdle { visible.value = true }
        compose.onNodeWithText(activity.getString(R.string.offline_notice_download)).performClick()
        title.assertDoesNotExist()
        compose.runOnIdle { assertTrue(downloadsOpened) }
    }

    @Test
    fun imeSearchSubmitsQueryAndKeepsSearchScreenOpen() {
        var submitted = ""
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    SearchScreen(
                        SearchUiState(query = "  Hue  "),
                        SearchScreenActions(
                            onQueryChanged = {},
                            onSearchQuery = {},
                            onResultSelected = {},
                            onRecentSelected = {},
                            onClearRecent = {},
                            onBack = {},
                            onStartVoiceSearch = {},
                            onStopVoiceSearch = {},
                            onRetryVoiceSearch = {},
                            onDismissVoiceSearch = {},
                            onSubmit = { submitted = it }
                        )
                    )
                }
            }
        }
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.runOnIdle { assertEquals("  Hue  ", submitted) }
    }

    @Test
    fun mapLauncherDisplaysSubmittedQuery() {
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    SearchLauncherBar(onClick = {}, query = "Huế")
                }
            }
        }
        compose.onNodeWithText("Huế").assertIsDisplayed()
        compose.onNodeWithText(activity.getString(DesignSystemR.string.search_bar_placeholder)).assertDoesNotExist()
    }

    @Test
    fun mapResultsListSelectsTheTappedPlaceAndCanBeDismissed() {
        val visible = mutableStateOf(true)
        val activity = compose.activity
        val poi = PoiItem("market", "Market", "market", GeoPoint(0.0, 0.0))
        var selection: PoiItem? = null
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    if (visible.value) {
                        MapResultsSheet(
                            SearchUiState(mapQuery = "market", viewportResults = listOf(poi)),
                            onSelected = { selection = it },
                            onDismiss = { visible.value = false }
                        )
                    }
                }
            }
        }
        val row = compose.onNodeWithText(poi.name)
        row.assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(poi, selection) }
        val close = activity.getString(com.smap.feature.search.R.string.search_close_results)
        compose.onNodeWithContentDescription(close).performClick()
        row.assertDoesNotExist()
    }

    @Test
    fun searchBackReturnsToLauncher() {
        val visible = mutableStateOf(true)
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    SearchLauncherBar(onClick = { visible.value = true })
                    if (visible.value) {
                        SearchScreen(
                            SearchUiState(),
                            SearchScreenActions(
                                onQueryChanged = {},
                                onSearchQuery = {},
                                onResultSelected = {},
                                onRecentSelected = {},
                                onClearRecent = {},
                                onBack = { visible.value = false },
                                onStartVoiceSearch = {},
                                onStopVoiceSearch = {},
                                onRetryVoiceSearch = {},
                                onDismissVoiceSearch = {}
                            )
                        )
                    }
                }
            }
        }
        val close = compose.onNodeWithContentDescription(activity.getString(DesignSystemR.string.common_back))
        close.assertIsDisplayed().performClick()
        close.assertDoesNotExist()
        compose.onNodeWithText(activity.getString(DesignSystemR.string.search_bar_placeholder)).assertIsDisplayed()
    }
}
