package com.lastwave.app.tv

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.toPlayableTrack
import com.lastwave.app.util.ArtistHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

internal const val TV_STYLE_ROUTE = "tv_style/{name}"
internal fun tvStyleRoute(name: String) = "tv_style/${android.net.Uri.encode(name)}"

/** The viewer's own songs of one style. */
internal class TvStyle(val name: String, val songs: List<GeneratedTrack>)

/** Sorts the library's songs by the style of their artist, the largest style first. A song in several playlists counts once. */
internal fun tvSortByStyle(playlists: List<SavedPlaylist>, styles: Map<String, String>): List<TvStyle> =
    playlists.flatMap { it.tracks }.distinctBy { it.key }
        .groupBy { styles[syncText(ArtistHelper.primaryArtist(it.artist))].orEmpty() }
        .filter { (name, songs) -> name.isNotEmpty() && songs.size >= 3 }
        .map { (name, songs) -> TvStyle(name, songs) }.sortedByDescending { it.songs.size }

@Serializable
private data class TvStyleAnswer(val styles: Map<String, String> = emptyMap())

/** Learns the style of each artist of the library once, and remembers it. */
@Singleton
internal class TvStyleFinder @Inject constructor(@ApplicationContext context: Context, private val http: OkHttpClient) {
    private val memory = context.getSharedPreferences("tv_styles", Context.MODE_PRIVATE)
    private val one = Mutex()
    private val _known = MutableStateFlow(memory.all.mapNotNull { (artist, style) -> (style as? String)?.let { artist to it } }.toMap())
    val known = _known.asStateFlow()

    suspend fun learn(playlists: List<SavedPlaylist>) {
        // Another page is already asking.
        if (!one.tryLock()) return
        try {
            val missing = withContext(Dispatchers.Default) { tvLibraryArtists(playlists, 300).filter { syncText(it) !in known.value } }
            for (names in missing.chunked(20)) {
                val found = withContext(Dispatchers.IO) { ask(names) } ?: return
                val fresh = found.mapKeys { syncText(it.key) }
                memory.edit().apply { fresh.forEach { (artist, style) -> putString(artist, style) } }.apply()
                _known.value += fresh
            }
        } finally {
            one.unlock()
        }
    }

    private fun ask(names: List<String>): Map<String, String>? = try {
        val url = "https://spunes.vercel.app/api/styles".toHttpUrl().newBuilder().addQueryParameter("artistes", names.joinToString("|") { it.replace("|", " ") }).build()
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) syncJson.decodeFromString(TvStyleAnswer.serializer(), response.body?.string().orEmpty()).styles else null
        }
    } catch (failure: IOException) {
        null
    } catch (failure: IllegalArgumentException) {
        android.util.Log.w("LastWaveTv", "Unreadable styles", failure)
        null
    }
}

@HiltViewModel
internal class TvStylesViewModel @Inject constructor(private val finder: TvStyleFinder, private val library: PlaylistRepository, private val player: MusicPlayer, memory: TvLibraryMemory) : ViewModel() {
    val known = finder.known
    val shared = memory.state

    fun learn(playlists: List<SavedPlaylist>) { viewModelScope.launch { finder.learn(playlists) } }
    suspend fun songs(style: String) = tvSortByStyle(library.getAll(), known.value).firstOrNull { it.name == style }?.songs.orEmpty()
    fun play(songs: List<GeneratedTrack>, index: Int, style: String) = player.playQueue(songs.map { it.toPlayableTrack() }, index, style)
}

/** The library sorted by style. It fills up by itself the first time, while the artists are looked up. */
@Composable
internal fun rememberTvStyles(playlists: List<SavedPlaylist>, viewModel: TvStylesViewModel): List<TvStyle> {
    val known by viewModel.known.collectAsStateWithLifecycle()
    LaunchedEffect(playlists) { if (playlists.isNotEmpty()) viewModel.learn(playlists) }
    val styles by produceState(emptyList<TvStyle>(), playlists, known) { value = withContext(Dispatchers.Default) { tvSortByStyle(playlists, known) } }
    return styles
}

@Composable
internal fun TvStyleScreen(style: String, onNavigate: (String) -> Unit, viewModel: TvStylesViewModel = hiltViewModel()) {
    val songs by produceState<List<GeneratedTrack>?>(null, style) { value = withContext(Dispatchers.Default) { viewModel.songs(style) } }
    TvStylePage(tr(style), songs) { list, index -> viewModel.play(list, index, tr(style)); onNavigate("tv_player") }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvStylePage(style: String, songs: List<GeneratedTrack>?, empty: String = tr("Aucun titre de ce style dans ta bibliothèque"), onPlay: (List<GeneratedTrack>, Int) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp)) {
        item("title") { TvHeading(style) }
        when {
            songs == null -> item("loading") { TvLoading(tr("Chargement")) }
            songs.isEmpty() -> item("empty") { TvEmptyPage(Icons.Rounded.LibraryMusic, empty) }
            else -> {
                item("play") {
                    TvButtonRow {
                        item { TvButton(tr("Tout lire"), { onPlay(songs, 0) }, icon = Icons.Rounded.PlayArrow) }
                        item { TvButton(tr("Aléatoire"), { onPlay(songs.shuffled(), 0) }, icon = Icons.Rounded.Shuffle) }
                    }
                }
                itemsIndexed(songs, key = { index, _ -> index }) { index, song ->
                    TvTrackRow(song.name, song.artist, song.artworkUrl, { onPlay(songs, index) }, track = song.toPlayableTrack())
                }
            }
        }
    }
}
