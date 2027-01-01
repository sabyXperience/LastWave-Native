@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

/** The height the focused card's picture and name keep for themselves above the shelves. */
private val TvHeroHeight = 232.dp

/** The focused card is shown large above the shelves, which scroll by under it one at a time. */
@Composable
internal fun TvHomeLayout(
    rows: List<TvHomeRow>,
    chips: List<HomeChip>,
    selectedChip: HomeChip?,
    status: String?,
    error: String?,
    onChip: (HomeChip?) -> Unit,
    onRadio: () -> Unit,
    onYear: () -> Unit,
    onReleases: () -> Unit,
    onArrange: () -> Unit,
    onRefresh: () -> Unit,
    onMore: (() -> Unit)?,
    loading: Boolean = false,
    newReleases: Boolean = false,
) {
    // Neither is read here, so moving along a shelf does not rebuild the page.
    val pointed = remember(selectedChip?.title) { mutableStateOf<TvBrowseCard?>(null) }
    val shown = remember(selectedChip?.title) { mutableStateOf<TvBrowseCard?>(null) }
    LaunchedEffect(pointed) {
        // Holding an arrow key flies past many cards; only the one it stops on is shown large.
        snapshotFlow { pointed.value }.collectLatest { delay(200); shown.value = it }
    }
    val opening = remember(rows) { rows.firstNotNullOfOrNull { row -> row.cards.firstOrNull { it.artwork != null } } }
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
    TvHomeHero(shown, opening)
    Box(Modifier.fillMaxSize().padding(start = 40.dp, top = TvHeroHeight)) {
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
                contentPadding = PaddingValues(start = 8.dp, top = TvShelfFade, bottom = 120.dp),
            ) {
                item(key = "chips", contentType = "chips") {
                    TvButtonRow(Modifier.tvWholeInView(), edge = 48.dp) {
                        item(key = "all") { TvButton(tr("Pour toi"), { onChip(null) }, selected = selectedChip == null) }
                        // Something of the viewer's own taste, picked at random, and more like it after that.
                        item(key = "surprise") { TvButton(tr("Surprends-moi"), onRadio, icon = Icons.Rounded.Casino, vivid = 1) }
                        item(key = "year") { TvButton(tr("Ton année"), onYear, icon = Icons.Rounded.Celebration, vivid = 0) }
                        item(key = "releases") { TvButton(if (newReleases) tr("Sorties du vendredi · Nouveau") else tr("Sorties du vendredi"), onReleases, icon = Icons.Rounded.NewReleases, vivid = 6) }
                        itemsIndexed(chips, key = { index, _ -> chipKeys[index] }) { _, chip ->
                            TvButton(tvFr(chip.title), { onChip(chip) }, selected = chip.title == selectedChip?.title)
                        }
                        item(key = "arrange") { TvButton(tr("Organiser l'accueil"), onArrange, icon = Icons.Rounded.Dashboard) }
                        item(key = "refresh") { TvIconButton(Icons.Rounded.Refresh, tr("Actualiser"), onRefresh, size = 48.dp, filled = true) }
                    }
                }
                if (error != null) item(key = "error") { Box(Modifier.tvWholeInView().padding(end = 40.dp)) { TvMessage(error, onRefresh) } }
                rows.forEachIndexed { index, row ->
                    tvBrowseRow(tvFr(row.title), row.cards, keys[index], row.style, { pointed.value = it }, edge = 48.dp)
                }
                if (status != null && error == null) item(key = "status") {
                    TvEmptyPage(Icons.Rounded.LibraryMusic, status, Modifier.tvWholeInView().padding(end = 40.dp), action = tr("Réessayer"), onAction = onRefresh)
                }
                if (onMore != null) item(key = "more") { TvButton(tr("Charger plus"), onMore) }
                if (loading) item(key = "loading") { TvLoading(tr("Chargement de la musique"), if (rows.isEmpty()) TvLoadingShape.SHELVES else TvLoadingShape.LINE) }
            }
        }
    }
}

/** The card's cover fills the top right corner and melts into the page, which takes its colours; its name stands beside it. */
@Composable
private fun TvHomeHero(shown: State<TvBrowseCard?>, opening: TvBrowseCard?) {
    val card = shown.value ?: opening
    TvBackdrop(card?.artwork, strength = 0.8f)
    Box(Modifier.fillMaxSize()) {
        TvHeroPicture(card?.artwork?.let { tvCoverUrl(it, 720) }, Modifier.align(Alignment.TopEnd).size(width = 600.dp, height = 400.dp))
        if (card != null) Column(
            Modifier.padding(start = 48.dp, top = 88.dp).size(width = 460.dp, height = TvHeroHeight - 96.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Text(card.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!card.subtitle.isNullOrBlank()) Text(card.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
