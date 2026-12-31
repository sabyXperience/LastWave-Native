@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.lastwave.app.data.music.HomeChip
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

internal data class TvHomeRow(
    val title: String,
    val cards: List<TvBrowseCard>,
    val id: String,
    val style: TvRowStyle = TvRowStyle.COVERS,
)

/** The space at the top in which passing shelves fade out. */
private val TvShelfFade = 16.dp

/** The page's colours follow the focused card; the shelves scroll by, one at a time. */
@Composable
internal fun TvHomeLayout(
    rows: List<TvHomeRow>,
    chips: List<HomeChip>,
    selectedChip: HomeChip?,
    status: String?,
    error: String?,
    onChip: (HomeChip?) -> Unit,
    onRadio: () -> Unit,
    onRefresh: () -> Unit,
    onMore: (() -> Unit)?,
    loading: Boolean = false,
) {
    // Neither is read here, so moving along a shelf does not rebuild the page.
    val pointed = remember(selectedChip?.title) { mutableStateOf<String?>(null) }
    val shown = remember(selectedChip?.title) { mutableStateOf<String?>(null) }
    LaunchedEffect(pointed) {
        // Holding an arrow key flies past many cards; only the one it stops on changes the colours.
        snapshotFlow { pointed.value }.collectLatest { delay(200); shown.value = it }
    }
    val opening = remember(rows) { rows.firstNotNullOfOrNull { row -> row.cards.firstNotNullOfOrNull { it.artwork } } }
    val keys = remember(rows) { tvUniqueKeys(rows.map { it.id }) }
    val chipKeys = remember(chips) { tvUniqueKeys(chips.map { "chip:${it.title}" }) }
    val list = rememberLazyListState()
    val more by rememberUpdatedState(onMore)
    LaunchedEffect(list, rows.size, onMore != null) {
        // The next shelves load while the last ones are being looked at. The frame lets the new ones be laid out first.
        withFrameNanos { }
        snapshotFlow { list.layoutInfo.let { info -> (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 3 } }.first { it }
        more?.invoke()
    }
    val fade = with(LocalDensity.current) { TvShelfFade.toPx() }
    val shelfScroll = remember(fade) { TvScrollTo(0f, fade) }
    TvHomeBackdrop(shown, opening)
    Box(Modifier.fillMaxSize().padding(start = 92.dp, top = 11.dp)) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides shelfScroll) {
            LazyColumn(
                Modifier.fillMaxSize()
                    .graphicsLayer { compositingStrategy = if (list.canScrollBackward) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                    .drawWithCache {
                        val mask = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = fade)
                        onDrawWithContent {
                            drawContent()
                            if (list.canScrollBackward) drawRect(mask, size = Size(size.width, fade), blendMode = BlendMode.DstIn)
                        }
                    }
                    .focusRestorer(),
                state = list,
                verticalArrangement = Arrangement.spacedBy(18.dp),
                // Room below, so that the last shelf can also move up to the top.
                contentPadding = PaddingValues(start = 12.dp, top = TvShelfFade, bottom = 240.dp),
            ) {
                item(key = "chips", contentType = "chips") {
                    TvButtonRow(Modifier.tvWholeInView(), edge = 48.dp) {
                        item(key = "all") { TvButton("Pour toi", { onChip(null) }, selected = selectedChip == null) }
                        itemsIndexed(chips, key = { index, _ -> chipKeys[index] }) { _, chip ->
                            TvButton(tvFr(chip.title), { onChip(chip) }, selected = chip.title == selectedChip?.title)
                        }
                        item(key = "radio") { TvButton("Radio infinie", onRadio, icon = Icons.Rounded.Radio) }
                        item(key = "refresh") { TvIconButton(Icons.Rounded.Refresh, "Actualiser", onRefresh, size = 48.dp, filled = true) }
                    }
                }
                if (error != null) item(key = "error") { Box(Modifier.tvWholeInView().padding(end = 40.dp)) { TvMessage(error, onRefresh) } }
                rows.forEachIndexed { index, row ->
                    tvBrowseRow(tvFr(row.title), row.cards, keys[index], row.style, { pointed.value = it.artwork ?: pointed.value }, edge = 48.dp)
                }
                if (status != null && error == null) item(key = "status") {
                    TvEmptyPage(Icons.Rounded.LibraryMusic, status, Modifier.tvWholeInView().padding(end = 40.dp), action = "Réessayer", onAction = onRefresh)
                }
                if (onMore != null) item(key = "more") { TvButton("Charger plus", onMore) }
                if (loading) item(key = "loading") { TvLoading("Chargement de la musique", if (rows.isEmpty()) TvLoadingShape.SHELVES else TvLoadingShape.LINE) }
            }
        }
    }
}

@Composable
private fun TvHomeBackdrop(shown: State<String?>, opening: String?) = TvBackdrop(shown.value ?: opening, strength = 0.6f, fadeAt = 0.6f)
