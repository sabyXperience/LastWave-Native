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

internal const val TV_DECADE_ROUTE = "tv_decade/{decade}"
private val decades = listOf(80, 90, 2000, 2010, 2020)

internal fun tvDecadeCards(onNavigate: (String) -> Unit) = decades.map { decade ->
    TvBrowseCard(tr("Années {0}", decade), tr("Les tubes, déjà prêts")) { onNavigate("tv_decade/$decade") }
}

@Serializable
private data class TvDecadeSongs(val pistes: List<SyncTrack> = emptyList())

@HiltViewModel
internal class TvDecadeViewModel @Inject constructor(private val http: OkHttpClient, private val player: MusicPlayer) : ViewModel() {
    /** The hits of a decade, as Wasaby's web page picks them. Empty when it does not answer. */
    suspend fun songs(decade: String): List<GeneratedTrack> = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url("https://spunes.vercel.app/api/infos?envie=annees-$decade").build()).execute().use { response ->
                if (response.isSuccessful) syncJson.decodeFromString(TvDecadeSongs.serializer(), response.body?.string().orEmpty()).pistes.map { it.toSong() } else emptyList()
            }
        } catch (failure: IOException) {
            emptyList()
        } catch (failure: IllegalArgumentException) {
            android.util.Log.w("LastWaveTv", "Unreadable decade", failure)
            emptyList()
        }
    }

    fun play(songs: List<GeneratedTrack>, index: Int, name: String) = player.playQueue(songs.map { it.toPlayableTrack() }, index, name)
}

@Composable
internal fun TvDecadeScreen(decade: String, onNavigate: (String) -> Unit, viewModel: TvDecadeViewModel = hiltViewModel()) {
    val songs by produceState<List<GeneratedTrack>?>(null, decade) { value = viewModel.songs(decade) }
    TvStylePage(tr("Années {0}", decade), songs, tr("La liste ne répond pas pour l'instant. Reviens dans un moment.")) { list, index ->
        viewModel.play(list, index, tr("Années {0}", decade))
        onNavigate("tv_player")
    }
}
