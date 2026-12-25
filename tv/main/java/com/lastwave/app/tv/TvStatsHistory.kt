@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.lastwave.app.data.repository.HomeSortMode
import com.lastwave.app.data.repository.HomeTrack
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.ui.home.HomeRow
import com.lastwave.app.ui.home.HomeViewModel
import com.lastwave.app.ui.home.formatTimer
import com.lastwave.app.ui.home.sortModeLabel
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.ui.player.LocalMusicPlayer
import com.lastwave.app.ui.settings.ExcludedSongsViewModel
import java.text.DateFormat
import java.util.Date

@Composable
internal fun TvHistoryScreen(onNavigate: (String) -> Unit, viewModel: HomeViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val player = LocalMusicPlayer.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, viewModel) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.pollWhileActive() }
    }
    val keyedRows = remember(rows) {
        val occurrences = mutableMapOf<String, Int>()
        var nextQueueIndex = 0
        rows.map { row ->
            val base = when (row) {
                is HomeRow.DateHeader -> "date:${row.label}"
                is HomeRow.Track -> if (row.track.isNowPlaying) "now:${row.track.key}" else "track:${row.track.key}:${row.track.timestampMillis}"
                is HomeRow.Album -> "album:${row.album.artist}:${row.album.name}"
                is HomeRow.Artist -> "artist:${row.artist.name}"
            }
            val occurrence = occurrences[base] ?: 0
            occurrences[base] = occurrence + 1
            val queueIndex = if (row is HomeRow.Track) nextQueueIndex++ else -1
            HistoryRowItem(row = row, key = "$base:$occurrence", queueIndex = queueIndex)
        }
    }
    val queue = remember(rows) { rows.mapNotNull { (it as? HomeRow.Track)?.track?.historyPlayable() } }
    LazyColumn(
        Modifier.fillMaxSize().focusRestorer(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 40.dp),
    ) {
        item("title") { TvHeading("Historique et favoris") }
        item("actions") {
            TvButtonRow {
                item { TvButton("Actualiser", viewModel::refresh) }
                item { TvButton("Statistiques d'écoute", { onNavigate(Screen.ListeningStats.route) }) }
                item { TvButton("Genres", { onNavigate(Screen.Genres.route) }) }
            }
        }
        state.stats?.let { stats -> item("stats") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${stats.scrobbles} écoutes", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${stats.trackCount} titres · ${stats.artistCount} artistes · ${stats.albumCount} albums", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TvHistoryTimer(stats.timerBaseSeconds, viewModel)
            }
        } }
        // These stay while a list loads: the choice that was just pressed keeps the focus.
        item("sort") {
            TvButtonRow {
                items(HomeSortMode.entries, key = { it.name }) { mode ->
                    TvButton(tvFr(sortModeLabel(mode)), { if (state.sortMode != mode) viewModel.setSortMode(mode) }, selected = state.sortMode == mode)
                }
            }
        }
        state.error?.let { error -> item("error") { TvEmptyPage(Icons.Rounded.CloudOff, error, action = "Réessayer", onAction = viewModel::refresh) } }
        if (keyedRows.isEmpty() && (state.isLoading || state.isRefreshing)) item("loading") { TvLoading("Chargement de l'historique") }
        else {
            if (keyedRows.isEmpty() && state.error == null) item("empty") { TvEmptyPage(Icons.Rounded.History, "Rien ici pour l'instant", detail = "Les titres que tu écoutes apparaissent ici.") }
            items(keyedRows, key = { it.key }, contentType = { item ->
                when (item.row) {
                    is HomeRow.DateHeader -> "date"
                    is HomeRow.Track -> "track"
                    is HomeRow.Album -> "album"
                    is HomeRow.Artist -> "artist"
                }
            }) { item ->
                when (val row = item.row) {
                    is HomeRow.DateHeader -> TvHeading(tvFr(row.label))
                    is HomeRow.Track -> TvTrackRow(
                        (if (row.track.isNowPlaying) "En lecture · " else "") + row.track.name,
                        listOfNotNull(row.track.artist, row.badge).joinToString(" · "),
                        row.track.artworkUrl,
                        {
                            if (item.queueIndex in queue.indices) {
                                player.playQueue(queue, item.queueIndex, sourceLabel = "Historique")
                                onNavigate("tv_player")
                            }
                        },
                        track = remember(row) { row.track.historyPlayable() },
                    )
                    is HomeRow.Album -> TvTrackRow(row.album.name, "${row.album.artist} · ${row.album.playCount} écoutes", row.album.artworkUrl, {
                        onNavigate(Screen.AlbumDetail.createRoute(row.album.name, row.album.artist))
                    })
                    is HomeRow.Artist -> TvTrackRow(row.artist.name, "${row.artist.playCount} écoutes", row.artist.artworkUrl, {
                        onNavigate(Screen.ArtistDetail.createRoute(row.artist.name))
                    })
                }
            }
            if (state.sortMode == HomeSortMode.RECENT && state.page < state.totalPages) item("more") {
                TvButton("Charger l'historique plus ancien", viewModel::loadNextPage)
            }
        }
    }
}

@Composable
private fun TvHistoryTimer(baseSeconds: Long, viewModel: HomeViewModel) {
    val elapsed by viewModel.listenElapsedSeconds.collectAsStateWithLifecycle()
    Text("Temps d'écoute total estimé · ${formatTimer(baseSeconds + elapsed)}", style = MaterialTheme.typography.bodyLarge)
}

private data class HistoryRowItem(
    val row: HomeRow,
    val key: String,
    val queueIndex: Int,
)

private fun HomeTrack.historyPlayable() = PlayableTrack(name, artist, artworkUrl = artworkUrl, videoId = videoId)

@Composable
internal fun TvExcludedSongsScreen(viewModel: ExcludedSongsViewModel = hiltViewModel()) {
    val exclusions by viewModel.exclusions.collectAsStateWithLifecycle()
    val dateFormat = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    LazyColumn(
        Modifier.fillMaxSize().focusRestorer(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 40.dp),
    ) {
        item("title") { TvHeading("Titres exclus") }
        if (exclusions.isEmpty()) item("empty") { TvEmptyPage(Icons.Rounded.Block, "Aucun titre exclu", detail = "Les titres que tu ne veux plus voir recommandés apparaissent ici.") }
        else item("summary") {
            Text("Ces titres ne sont jamais recommandés. OK sur un titre l'autorise à nouveau.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Rows are known by their place: after a song leaves the list, the focus is on the next one.
        itemsIndexed(exclusions, key = { index, _ -> index }, contentType = { _, _ -> "track" }) { _, exclusion ->
            val legacy = exclusion.trackKey.split('|', limit = 2)
            val title = exclusion.trackName.ifBlank { legacy.firstOrNull().orEmpty().historyDisplayName("Titre inconnu") }
            val artist = exclusion.artistName.ifBlank { legacy.getOrNull(1).orEmpty().historyDisplayName("Artiste inconnu") }
            TvTrackRow(title, "$artist · Exclu le ${dateFormat.format(Date(exclusion.excludedAtMillis))}", null, {
                viewModel.allowAgain(exclusion.trackKey)
            })
        }
    }
}

private fun String.historyDisplayName(fallback: String) = trim().takeIf { it.isNotEmpty() }
    ?.replaceFirstChar { if (it.isLowerCase()) it.uppercaseChar() else it } ?: fallback
