package com.lastwave.app.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import com.lastwave.app.data.artwork.ArtworkNormalizer
import com.lastwave.app.data.music.InnerTubeMusicApi
import com.lastwave.app.data.repository.pickArtistMatch
import com.lastwave.app.util.ArtistHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/** Finds the wide photo at the top of an artist's page, or null. */
internal val LocalTvArtistPhotos = staticCompositionLocalOf<suspend (String) -> String?> { { null } }

/** Lives as long as the app is open, so each artist is looked up once. */
@HiltViewModel
class TvArtistPhotosViewModel @Inject constructor(private val innerTube: InnerTubeMusicApi) : ViewModel() {
    private val found = mutableMapOf<String, String?>()

    suspend fun find(artist: String): String? {
        if (artist in found) return found[artist]
        return try {
            val match = pickArtistMatch(innerTube.searchArtists(artist, limit = 5), artist)
            val page = match?.let { innerTube.fetchArtistPage(it.browseId, artist) }
            val photo = (page?.bannerUrl ?: match?.artworkUrl)?.takeIf(ArtworkNormalizer::isRealImage)
            // A page that did not load is asked for again the next time.
            if (page != null) found[artist] = photo
            photo
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
}

/** The photo of a song's first artist, once it is known. */
@Composable
internal fun rememberTvArtistPhoto(artist: String?): String? {
    val find = LocalTvArtistPhotos.current
    val name = ArtistHelper.primaryArtist(artist).trim()
    val photo by produceState<String?>(null, name) {
        // Not the last artist's face beside the next one's name.
        value = null
        if (name.isNotEmpty()) value = find(name)?.let(::tvPhotoUrl)
    }
    return photo
}

/** Google cuts a photo to the screen's shape itself, around what matters in it. */
internal fun tvPhotoUrl(url: String): String =
    if ("googleusercontent.com" in url || "ggpht.com" in url) url.substringBeforeLast('=') + "=w1280-h720-p-l90-rj" else url
