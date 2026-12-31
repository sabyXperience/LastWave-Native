package com.lastwave.app.tv

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.playlist.ExternalPlaylistSource
import com.lastwave.app.data.playlist.SavedPlaylist
import org.junit.Test

class TvSpotifyTest {
    private fun playlist(id: Long, title: String, cover: String? = null, tracks: List<GeneratedTrack> = listOf(GeneratedTrack("Titre", "Artiste"))) =
        SavedPlaylist(id = id, title = title, subtitle = "", mode = "custom", tracks = tracks, createdAtMillis = id, customCoverUri = cover)

    @Test fun `only playlist links of the chosen service are taken`() {
        val spotify = "https://open.spotify.com/playlist/37i9dQZF1DZ06evO0KDL2w?si=abc"
        assertThat(tvPlaylistLinkOf(spotify, ExternalPlaylistSource.SPOTIFY)).isTrue()
        assertThat(tvPlaylistLinkOf(spotify, ExternalPlaylistSource.APPLE_MUSIC)).isFalse()
        assertThat(tvPlaylistLinkOf("https://spotify.link/abc", ExternalPlaylistSource.SPOTIFY)).isTrue()
        assertThat(tvPlaylistLinkOf("https://open.spotify.com/album/37i9dQZF1DZ06evO0KDL2w", ExternalPlaylistSource.SPOTIFY)).isFalse()
    }

    @Test fun `home starts with liked songs and keeps This Is apart`() {
        val shown = tvShortcuts(listOf(playlist(1, "This Is Shakira"), playlist(2, "Workout Latino"), playlist(3, "Titres likés (Spotify)"), playlist(4, "Local songs", tracks = emptyList())))
        assertThat(shown.map { it.id }).containsExactly(3L, 2L).inOrder()
    }

    @Test fun `a chosen cover comes before the heart`() {
        assertThat(playlist(1, "Titres likés (Spotify)").tvCover()).startsWith("android.resource://")
        assertThat(playlist(1, "Titres likés (Spotify)", "https://a.test/1").tvCover()).isEqualTo("https://a.test/1")
        assertThat(playlist(1, "Workout Latino").tvCover()).isNull()
    }
}
