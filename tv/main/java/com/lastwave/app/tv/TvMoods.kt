package com.lastwave.app.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.toPlayableTrack
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request

/** A list made by Wasaby's web page: the hits of a decade, a mood or a style. */
internal const val TV_MOOD_ROUTE = "tv_mood/{key}"
private val decades = listOf(80, 90, 2000, 2010, 2020)

internal fun tvDecadeCards(onNavigate: (String) -> Unit) = decades.map { decade ->
    TvBrowseCard(tr("Années {0}", decade), tr("Les tubes, déjà prêts")) { onNavigate("tv_mood/annees-$decade") }
}

@Serializable
private data class TvMoodSongs(val pistes: List<SyncTrack> = emptyList())

@HiltViewModel
internal class TvMoodViewModel @Inject constructor(private val http: OkHttpClient, private val player: MusicPlayer) : ViewModel() {
    /** Empty when Wasaby's web page does not answer. */
    suspend fun songs(key: String): List<GeneratedTrack> = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url("https://spunes.vercel.app/api/infos?envie=$key").build()).execute().use { response ->
                if (response.isSuccessful) syncJson.decodeFromString(TvMoodSongs.serializer(), response.body?.string().orEmpty()).pistes.map { it.toSong() } else emptyList()
            }
        } catch (failure: IOException) {
            emptyList()
        } catch (failure: IllegalArgumentException) {
            android.util.Log.w("LastWaveTv", "Unreadable list", failure)
            emptyList()
        }
    }

    fun play(songs: List<GeneratedTrack>, index: Int, name: String) = player.playQueue(songs.map { it.toPlayableTrack() }, index, name)
}

@Composable
internal fun TvMoodScreen(key: String, onNavigate: (String) -> Unit, viewModel: TvMoodViewModel = hiltViewModel()) {
    val songs by produceState<List<GeneratedTrack>?>(null, key) { value = viewModel.songs(key) }
    val name = tr(tvTiles.firstOrNull { it.key == key }?.title.orEmpty())
    TvStylePage(name, songs, tr("La liste ne répond pas pour l'instant. Reviens dans un moment.")) { list, index ->
        viewModel.play(list, index, name)
        onNavigate("tv_player")
    }
}
