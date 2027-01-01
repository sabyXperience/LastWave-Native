package com.lastwave.app.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.lastwave.app.data.feed.FeedAlbum
import com.lastwave.app.data.feed.FeedArtist
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.toPlayableTrack
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.util.ArtistHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.Normalizer
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal const val TV_LIBRARY_SEARCH_ROUTE = "tv_library_search"

internal class TvLibraryFound(
    val playlists: List<SavedPlaylist> = emptyList(), val artists: List<FeedArtist> = emptyList(),
    val albums: List<FeedAlbum> = emptyList(), val songs: List<GeneratedTrack> = emptyList(),
) {
    val isEmpty get() = playlists.isEmpty() && artists.isEmpty() && albums.isEmpty() && songs.isEmpty()
}

private val accents = Regex("\\p{M}+")
private val signs = Regex("[^\\p{L}\\p{N}]+")

/** Accents, capitals and signs are slow to type with a remote, so none of them count. */
internal fun tvPlain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(accents, "").replace(signs, " ").lowercase().trim()

/** Everything in the library that has every word of [query]. A song in several playlists is shown once. */
internal fun tvSearchLibrary(playlists: List<SavedPlaylist>, query: String): TvLibraryFound {
    val words = tvPlain(query).split(" ").filter(String::isNotEmpty)
    if (words.isEmpty()) return TvLibraryFound()
    fun matches(text: String) = tvPlain(text).let { all -> words.all { it in all } }
    val songs = playlists.flatMap { it.tracks }.distinctBy { it.key }
    val pictures = songs.filter { it.artworkUrl != null }
    return TvLibraryFound(
        playlists.filter { matches(it.title) },
        songs.map { ArtistHelper.primaryArtist(it.artist).trim() }.distinctBy(::syncText).filter { it.isNotEmpty() && matches(it) }.take(20)
            .map { name -> FeedArtist(name, artworkUrl = pictures.firstOrNull { ArtistHelper.primaryArtist(it.artist).trim().equals(name, true) }?.artworkUrl) },
        songs.filter { !it.album.isNullOrBlank() && matches(it.album.orEmpty()) }
            .map { FeedAlbum(it.album.orEmpty(), ArtistHelper.primaryArtist(it.albumArtist ?: it.artist), it.artworkUrl) }
            .distinctBy { syncText(it.title) to syncText(it.artist) }.take(20),
        songs.filter { matches("${it.name} ${it.artist} ${it.album.orEmpty()}") }.take(100),
    )
}

@HiltViewModel
internal class TvLibrarySearchViewModel @Inject constructor(private val library: PlaylistRepository, private val player: MusicPlayer) : ViewModel() {
    suspend fun search(query: String) = tvSearchLibrary(library.getAll(), query)
    fun play(songs: List<GeneratedTrack>, index: Int) = player.playQueue(songs.map { it.toPlayableTrack() }, index, tr("Bibliothèque"))
}

@Composable
internal fun TvLibrarySearchScreen(onNavigate: (String) -> Unit, viewModel: TvLibrarySearchViewModel = hiltViewModel()) {
    var query by rememberSaveable { mutableStateOf("") }
    // The last results stay until the new ones are here.
    val found by produceState<TvLibraryFound?>(null, query) {
        delay(200)
        value = if (query.isBlank()) null else withContext(Dispatchers.Default) { viewModel.search(query) }
    }
    TvLibrarySearchPage(query, { query = it }, found, onNavigate) { songs, index -> viewModel.play(songs, index); onNavigate("tv_player") }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvLibrarySearchPage(
    query: String, onQuery: (String) -> Unit, found: TvLibraryFound?, onNavigate: (String) -> Unit, onPlay: (List<GeneratedTrack>, Int) -> Unit,
) {
    val field = remember { FocusRequester() }
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp)) {
        item("field") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvTextField(query, onQuery, tr("Rechercher dans ta bibliothèque"), Modifier.weight(1f).focusRequester(field), Icons.Rounded.Search, action = ImeAction.Search)
                // The button goes away with the text, so the focus moves to the field first.
                if (query.isNotEmpty()) TvIconButton(Icons.Rounded.Close, tr("Effacer"), { field.requestFocus(); onQuery("") }, size = 56.dp, filled = true)
            }
        }
        if (query.isBlank()) {
            item("hint") { TvEmptyPage(Icons.Rounded.Search, tr("Cherche une playlist, un titre, un artiste ou un album")) }
            return@LazyColumn
        }
        if (found == null) return@LazyColumn
        if (found.isEmpty) item("empty") { TvEmptyPage(Icons.Rounded.SearchOff, tr("Rien pour « {0} » dans ta bibliothèque", query.trim())) }
        tvBrowseRow(tr("Playlists"), found.playlists.map { list ->
            TvBrowseCard(list.title, tvCount(list.remoteTrackCount ?: list.tracks.size, "titre"), list.tvCover()) { onNavigate(Screen.PlaylistDetail.createRoute(list.id)) }
        }, "playlists")
        tvBrowseRow(tr("Artistes"), found.artists.map { artist -> TvBrowseCard(artist.name, tr("Artiste"), artist.artworkUrl) { onNavigate(Screen.ArtistDetail.createRoute(artist.name)) } }, "artists", TvRowStyle.CIRCLES)
        tvBrowseRow(tr("Albums"), found.albums.map { album -> TvBrowseCard(album.title, album.artist, album.artworkUrl) { onNavigate(Screen.AlbumDetail.createRoute(album.title, album.artist)) } }, "albums")
        if (found.songs.isNotEmpty()) item("songs") { TvHeading(tr("Titres")) }
        itemsIndexed(found.songs, key = { index, _ -> index }, contentType = { _, _ -> "song" }) { index, song ->
            TvTrackRow(song.name, song.artist, song.artworkUrl, { onPlay(found.songs, index) }, track = song.toPlayableTrack())
        }
        item("everywhere") { TvButton(tr("Chercher dans tout Wasaby"), { onNavigate(Screen.Search.createRoute(query.trim())) }, Modifier.padding(top = 8.dp), icon = Icons.Rounded.Search) }
    }
}
