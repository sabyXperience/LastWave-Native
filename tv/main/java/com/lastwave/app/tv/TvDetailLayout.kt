@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lastwave.app.playback.PlayableTrack

internal data class TvPageAction(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** An album, artist or playlist: its cover and Play stay on the left while the songs scroll on the right, over the artist's [photo]. */
@Composable
internal fun TvDetailLayout(
    title: String,
    subtitle: String?,
    artworkUrl: String?,
    onPlay: () -> Unit,
    actions: List<TvPageAction>,
    about: String? = null,
    round: Boolean = false,
    kind: String? = null,
    photo: String? = null,
    content: LazyListScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var hint by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    val play = remember { FocusRequester() }
    // Right from Play or from the text goes to the songs: to the first, or to the one last looked at.
    val songs = remember { FocusRequester() }
    val toSongs = Modifier.tvLeads(Key.DirectionRight) { songs.requestFocus() }
    val list = rememberLazyListState()
    TvBackdrop(artworkUrl, strength = 0.85f)
    Box(Modifier.fillMaxSize()) { TvHeroPicture(photo, Modifier.align(Alignment.TopEnd).size(width = 660.dp, height = 420.dp), strength = 0.5f) }
    Row(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 80.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(232.dp).fillMaxHeight().padding(top = 8.dp, bottom = 27.dp).focusRestorer(play).focusGroup(), verticalArrangement = Arrangement.Center) {
            TvArtwork(artworkUrl, Modifier.align(Alignment.CenterHorizontally).size(150.dp), if (round) CircleShape else RoundedCornerShape(6.dp), sizePx = 320)
            Spacer(Modifier.height(14.dp))
            Text(title, style = type.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(kind, subtitle?.takeIf(String::isNotBlank)).joinToString(" • "), Modifier.padding(top = 4.dp),
                style = type.labelSmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                (actions + TvPageAction(tr("Lire"), Icons.Rounded.PlayArrow, onPlay)).forEachIndexed { index, action ->
                    val main = index == actions.size
                    if (main) Spacer(Modifier.weight(1f))
                    TvIconButton(
                        action.icon, action.label, action.onClick,
                        (if (main) toSongs.focusRequester(play) else Modifier).onFocusChanged { if (it.isFocused) hint = action.label else if (hint == action.label) hint = null },
                        size = if (main) 52.dp else 38.dp, filled = true, main = main, accent = main,
                    )
                }
            }
            // Its line is always there, so naming the focused button moves nothing.
            Text(hint.orEmpty(), Modifier.padding(top = 6.dp), style = type.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!about.isNullOrBlank()) {
                TvAction(
                    // The text lines up with the buttons; only its highlight reaches out.
                    "about", { reading = true }, toSongs.padding(top = 8.dp).weight(1f, fill = false).tvOutset(), focusScale = 1f, shape = RoundedCornerShape(12.dp),
                    color = Color.Transparent, focusedColor = colors.surfaceContainerHighest, focusedContentColor = colors.onSurface,
                ) { Text(about, Modifier.padding(8.dp), style = type.labelSmall, color = colors.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            }
        }
        LazyColumn(
            Modifier.weight(1f).focusRequester(songs).focusRestorer(), list, verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 1.dp, bottom = 40.dp), content = content,
        )
        Box(Modifier.width(3.dp).padding(vertical = 27.dp).fillMaxHeight().drawBehind {
            val total = list.layoutInfo.totalItemsCount
            val visible = list.layoutInfo.visibleItemsInfo.size
            if (visible == 0 || visible >= total) return@drawBehind
            val bar = (size.height * visible / total).coerceAtLeast(24.dp.toPx())
            val top = (size.height - bar) * (list.firstVisibleItemIndex.toFloat() / (total - visible)).coerceAtMost(1f)
            drawRoundRect(colors.onSurface.copy(alpha = 0.6f), Offset(0f, top), Size(size.width, bar), CornerRadius(size.width / 2))
        })
    }
    if (reading && about != null) TvPlayerDialog(title, { reading = false }) {
        items(tvParagraphs(about)) { part ->
            // Focusable pieces, so the arrow keys can scroll a long text.
            TvAction(part.take(40), {}, Modifier.fillMaxWidth(), focusScale = 1f, color = Color.Transparent, focusedColor = colors.surfaceContainerHigh, focusedContentColor = colors.onSurface) {
                Text(part, Modifier.padding(12.dp), style = type.bodyLarge)
            }
        }
    }
}

/** A song of an album, artist or playlist. */
@Composable
internal fun TvDetailTrack(track: PlayableTrack, onClick: () -> Unit, onHold: (() -> Unit)? = null) =
    TvTrackRow(track.title, track.artist, track.artworkUrl, onClick, track = track, onHold = onHold, cover = 60.dp)

/** Cuts a long text into pieces short enough to be read one after another with the arrow keys. */
internal fun tvParagraphs(text: String, limit: Int = 300): List<String> = text.lines().map(String::trim).filter(String::isNotEmpty).flatMap { paragraph ->
    val pieces = mutableListOf<String>()
    var rest = paragraph
    while (rest.length > limit) {
        val cut = rest.lastIndexOf(". ", limit).takeIf { it > 0 } ?: rest.lastIndexOf(' ', limit).takeIf { it > 0 } ?: (limit - 1)
        pieces += rest.take(cut + 1).trim()
        rest = rest.drop(cut + 1).trim()
    }
    if (rest.isNotEmpty()) pieces += rest
    pieces
}
