@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.ui.album.AlbumUiState
import com.lastwave.app.ui.album.AlbumViewModel
import com.lastwave.app.ui.artist.ArtistUiState
import com.lastwave.app.ui.artist.ArtistViewModel
import com.lastwave.app.ui.navigation.Screen

/** Adds [item] to the library of every device, or takes it out. */
private fun tvAddAction(added: List<SyncAdded>, item: SyncAdded, onToggle: (SyncAdded) -> Unit) =
    if (added.any(item::sameAs)) TvPageAction(tr("Retirer de la bibliothèque"), Icons.Rounded.LibraryAddCheck) { onToggle(item) }
    else TvPageAction(tr("Ajouter à la bibliothèque"), Icons.Rounded.LibraryAdd) { onToggle(item) }

private fun tvSharedCover(url: String?) = url?.takeIf { it.startsWith("https:") }

@Composable
internal fun TvArtistDetailScreen(
    artistName: String,
    browseId: String?,
    onNavigate: (String) -> Unit,
    viewModel: ArtistViewModel = hiltViewModel(),
    library: TvLibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val shared by library.state.collectAsStateWithLifecycle()
    LaunchedEffect(artistName, browseId) {
        // Coming back from an album or the player must not empty the page.
        if (viewModel.uiState.value !is ArtistUiState.Success) viewModel.loadArtist(artistName, browseId)
    }
    when (val current = state) {
        ArtistUiState.Loading -> Box(Modifier.tvPage()) { TvLoading(tr("Chargement de l'artiste"), TvLoadingShape.DETAIL) }
        is ArtistUiState.Error -> TvErrorPage(current.message) { viewModel.loadArtist(artistName, browseId) }
        is ArtistUiState.Success -> {
            val artist = current.data
            TvDetailLayout(
                title = artist.name,
                subtitle = artist.monthlyListeners ?: artist.subscribers,
                artworkUrl = artist.artworkUrl ?: artist.fallbackArtworkUrl,
                onPlay = { viewModel.playAll(); onNavigate(TV_PLAYER_ROUTE) },
                actions = listOf(
                    TvPageAction(tr("Aléatoire"), Icons.Rounded.Shuffle) { viewModel.playShuffle(); onNavigate(TV_PLAYER_ROUTE) },
                    TvPageAction(tr("Radio de l'artiste"), Icons.Rounded.Radio) { viewModel.startArtistMix(); onNavigate(TV_PLAYER_ROUTE) },
                    tvAddAction(shared.added, SyncAdded("a", nom = artist.name, img = tvSharedCover(artist.artworkUrl ?: artist.fallbackArtworkUrl)), library::toggle),
                ),
                about = artist.bio,
                round = true,
                kind = tr("Artiste"),
                photo = artist.bannerUrl?.let(::tvPhotoUrl),
            ) {
                if (artist.topSongs.isNotEmpty()) item(key = "songs") { TvHeading(tr("Titres populaires")) }
                itemsIndexed(artist.topSongs, key = { index, _ -> index }, contentType = { _, _ -> "track" }) { index, song ->
                    TvDetailTrack(song, { viewModel.playAll(index); onNavigate(TV_PLAYER_ROUTE) })
                }
                tvBrowseRow(tr("Albums"), artist.albums.map { album ->
                    TvBrowseCard(album.title, album.year, album.artworkUrl) {
                        onNavigate(Screen.AlbumDetail.createRoute(album.title, artist.name, album.browseId))
                    }
                }, "albums")
                tvBrowseRow(tr("Singles et EP"), artist.singles.map { album ->
                    TvBrowseCard(album.title, album.year, album.artworkUrl) {
                        onNavigate(Screen.AlbumDetail.createRoute(album.title, artist.name, album.browseId))
                    }
                }, "singles")
                tvBrowseRow(tr("Artistes similaires"), artist.similarArtists.map { related ->
                    TvBrowseCard(related.name, related.subtitle, related.artworkUrl) {
                        onNavigate(Screen.ArtistDetail.createRoute(related.name, related.browseId))
                    }
                }, "similar_artists", TvRowStyle.CIRCLES)
                if (artist.topSongs.isEmpty() && artist.albums.isEmpty() && artist.singles.isEmpty()) {
                    item(key = "empty") { TvEmptyPage(Icons.Rounded.Person, tr("Aucun titre ni album pour cet artiste")) }
                }
            }
        }
    }
}

@Composable
internal fun TvAlbumDetailScreen(
    albumTitle: String,
    artistName: String,
    browseId: String?,
    onNavigate: (String) -> Unit,
    viewModel: AlbumViewModel = hiltViewModel(),
    library: TvLibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val shared by library.state.collectAsStateWithLifecycle()
    LaunchedEffect(albumTitle, artistName, browseId) { viewModel.loadAlbum(albumTitle, artistName, browseId) }
    when (val current = state) {
        AlbumUiState.Loading -> Box(Modifier.tvPage()) { TvLoading(tr("Chargement de l'album"), TvLoadingShape.DETAIL) }
        is AlbumUiState.Error -> TvErrorPage(current.message) { viewModel.loadAlbum(albumTitle, artistName, browseId) }
        is AlbumUiState.Success -> {
            val album = current.data
            TvDetailLayout(
                title = album.title,
                subtitle = listOfNotNull(album.artist, album.releaseYear, album.trackCountText).filter(String::isNotBlank).joinToString(" · "),
                artworkUrl = album.artworkUrl ?: album.tracks.firstOrNull()?.artworkUrl,
                onPlay = { viewModel.playAll(); onNavigate(TV_PLAYER_ROUTE) },
                actions = listOf(
                    TvPageAction(tr("Aléatoire"), Icons.Rounded.Shuffle) { viewModel.playShuffle(); onNavigate(TV_PLAYER_ROUTE) },
                    TvPageAction(tr("Voir {0}", album.artist), Icons.Rounded.Person) { onNavigate(Screen.ArtistDetail.createRoute(album.artist, album.artistBrowseId)) },
                    tvAddAction(shared.added, SyncAdded("l", album.title, album.artist, img = tvSharedCover(album.artworkUrl ?: album.tracks.firstOrNull()?.artworkUrl)), library::toggle),
                ),
                about = album.description,
                kind = tr("Album"),
                photo = rememberTvArtistPhoto(album.artist),
            ) {
                if (album.tracks.isEmpty()) item(key = "empty") { TvEmptyPage(Icons.Rounded.MusicOff, tr("Aucun titre à lire ici")) }
                itemsIndexed(album.tracks, key = { index, _ -> index }, contentType = { _, _ -> "track" }) { index, track ->
                    TvDetailTrack(track, { viewModel.playAll(index); onNavigate(TV_PLAYER_ROUTE) })
                }
                tvBrowseRow(tr("Autres albums"), album.otherAlbums.map { other ->
                    TvBrowseCard(other.title, other.year, other.artworkUrl) {
                        onNavigate(Screen.AlbumDetail.createRoute(other.title, album.artist, other.browseId))
                    }
                }, "other_albums")
            }
        }
    }
}
