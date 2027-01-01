package com.lastwave.app.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.music.HomeShelf
import com.lastwave.app.data.music.HomeShelfItem
import com.lastwave.app.data.music.YouTubeMusicTrack
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.playback.toPlayableTrack
import com.lastwave.app.ui.feed.FeedViewModel
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.ui.playlist.PlaylistViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun TvHomeScreen(onNavigate: (String) -> Unit, viewModel: FeedViewModel = hiltViewModel(), library: PlaylistViewModel = hiltViewModel(), releases: TvHomeNewsViewModel = hiltViewModel(), sorted: TvStylesViewModel = hiltViewModel()) {
    val saved by library.uiState.collectAsStateWithLifecycle()
    val playlists = saved.playlists
    LifecycleResumeEffect(Unit) {
        library.load()
        onPauseOrDispose { }
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val discovery by viewModel.discoveryTracks.collectAsStateWithLifecycle()
    val previews by viewModel.previewQueues.collectAsStateWithLifecycle()
    val genres by viewModel.topGenres.collectAsStateWithLifecycle()
    val feed = state.feedData
    LaunchedEffect(Unit) { viewModel.onVisible() }
    fun play(action: () -> Unit) { action(); onNavigate("tv_player") }

    val hidden by viewModel.hiddenHomeSections.collectAsStateWithLifecycle()
    val hiddenYt by viewModel.ytMusicHiddenSections.collectAsStateWithLifecycle()
    val order by viewModel.homeSectionsOrder.collectAsStateWithLifecycle()
    val ytOrder by viewModel.ytMusicSectionsOrder.collectAsStateWithLifecycle()
    val pinned by viewModel.pinnedHomeSections.collectAsStateWithLifecycle()
    val podcastsEnabled by viewModel.podcastsEnabled.collectAsStateWithLifecycle()
    val styles = rememberTvStyles(playlists, sorted)
    val shared by sorted.shared.collectAsStateWithLifecycle()
    // A large library takes a moment to sort through.
    val collection by produceState(TvCollection(), playlists, shared.added) { value = withContext(Dispatchers.Default) { tvCollection(playlists, TvAdded(shared.added).albums) } }
    // The state also changes while more is loading; the cards are rebuilt only when what they show does.
    val orderedRows = remember(
        feed, discovery, previews, genres, hidden, hiddenYt, order, ytOrder, pinned, podcastsEnabled,
        state.isChipActive, state.chipShelves, state.pagedShelves, playlists, collection, styles,
    ) {
        val rows = mutableListOf<TvHomeRow>()
        fun addRow(title: String, cards: List<TvBrowseCard>, id: String, style: TvRowStyle = TvRowStyle.COVERS) {
            val hiddenNative = id.startsWith("yt:") && hiddenYt.any { it.removePrefix("yt:").equals(title, true) }
            if (cards.isNotEmpty() && id !in hidden && !hiddenNative &&
                (podcastsEnabled || (id != "podcast_shelf" && !title.contains("podcast", true)))) {
                rows += TvHomeRow(title, cards, id, style)
            }
        }
        if (!state.isChipActive) {
            fun playlistCards(list: List<SavedPlaylist>) = list.map { playlist ->
                TvBrowseCard(playlist.title, tvCount(playlist.remoteTrackCount ?: playlist.tracks.size, "titre"), playlist.tvCover()) {
                    onNavigate(Screen.PlaylistDetail.createRoute(playlist.id))
                }
            }
            addRow("", playlistCards(tvShortcuts(playlists)), "${TV_OWN_ROW}shortcuts", TvRowStyle.GRID)
            addRow("This Is", playlistCards(playlists.filter(SavedPlaylist::isTvThisIs)), "${TV_OWN_ROW}this_is")
            addRow(tr("Albums"), collection.albums.map { album ->
                TvBrowseCard(album.title, album.artist, album.artworkUrl) { onNavigate(Screen.AlbumDetail.createRoute(album.title, album.artist)) }
            }, "${TV_OWN_ROW}albums")
            addRow(tr("Radios"), collection.radios.ifEmpty { feed.topArtists }.map { artist ->
                val picture = feed.topArtists.firstOrNull { it.name.equals(artist.name, true) }?.artworkUrl ?: artist.artworkUrl
                TvBrowseCard(tr("Radio {0}", artist.name), tr("{0} et des artistes proches", artist.name), picture) { play { viewModel.playArtistRadio(artist) } }
            }, "${TV_OWN_ROW}radios")
            // The viewer's own music by style, or music of each style while there is nothing to sort.
            addRow(tr("Styles"), if (styles.isNotEmpty()) tvStyleCards(styles, onNavigate) else (genres.map { it to it } + tvStyles).distinctBy { it.first.lowercase() }.take(16).map { (style, query) ->
                TvBrowseCard(tr(style)) { play { viewModel.playDiscoveryQuery(tr(style), query) } }
            }, "${TV_OWN_ROW}styles", TvRowStyle.TILES)
            addRow(tr("Accès rapide"), feed.quickTiles.map { tile ->
                TvBrowseCard(tvFr(tile.title), tile.subtitle?.let(::tvFr), tile.artworkUrl) {
                    when {
                        tile.collection == "radio" -> onNavigate(Screen.Discover.route)
                        tile.collection == "my_mix" -> play {
                            if (tile.playlistId != null) viewModel.playPlaylistById(tile.playlistId, tile.title)
                            else viewModel.playInfiniteRadio()
                        }
                        tile.collection == "discover_mix" -> viewModel.openDiscoverMixPlaylist(tile) {
                            onNavigate(Screen.FeedPlaylistDetail.createRoute(it))
                        }
                        tile.collection == "yt_liked" -> onNavigate(Screen.FeedPlaylistDetail.createRoute("yt_liked"))
                        tile.collection == "yt_recent" -> onNavigate(Screen.FeedPlaylistDetail.createRoute("yt_recent"))
                        tile.collection == "new_releases" -> onNavigate(Screen.NewReleases.route)
                        tile.localPlaylistId != null -> onNavigate(Screen.PlaylistDetail.createRoute(tile.localPlaylistId))
                        tile.playlistId != null -> onNavigate(Screen.FeedPlaylistDetail.createRoute(tile.playlistId))
                        tile.title.equals("My Mix", true) -> play { viewModel.playMyMix(tile) }
                        tile.title.equals("Discover Mix", true) -> viewModel.openDiscoverMixPlaylist(tile) {
                            onNavigate(Screen.FeedPlaylistDetail.createRoute(it))
                        }
                        else -> play { viewModel.handleQuickTileClick(tile) }
                    }
                }
            }, "quick_tiles", TvRowStyle.TILES)
            addRow(tr("Tes files d'attente"), previews.map { queue ->
                TvBrowseCard(queue.title, tvCount(queue.tracks.size, "titre"), queue.artworkUrl ?: queue.tracks.firstOrNull()?.artworkUrl) { play { viewModel.playPreviewQueue(queue) } }
            }, "preview_queues")
            addRow(tr("Découvrir"), discovery.mapIndexed { index, track ->
                TvBrowseCard(track.name, track.artist, track.artworkUrl, track.toPlayableTrack()) {
                    play { viewModel.playGeneratedQueue(discovery, index, tr("Découvrir")) }
                }
            }, "discover_new_music")
            addRow(tr("Tes mix"), feed.mixes.map { mix ->
                TvBrowseCard(mix.title, mix.seed.artist, mix.seed.artworkUrl) { play { viewModel.playMix(mix) } }
            }, "mixed_for_you")
            addRow(tr("Reprendre l'écoute"), feed.jumpBackIn.mapIndexed { index, track ->
                TvBrowseCard(track.name, track.artist.displayName, track.artworkUrl) {
                    play { viewModel.playRecentQueue(feed.jumpBackIn, index) }
                }
            }, "jump_back_in")
            addRow(tr("En boucle"), feed.heavyRotation.mapIndexed { index, track ->
                TvBrowseCard(track.name, track.artist, track.artworkUrl, track.toPlayableTrack()) {
                    play { viewModel.playGeneratedQueue(feed.heavyRotation, index) }
                }
            }, "heavy_rotation", TvRowStyle.SONGS)
            listOf("Sélection rapide" to feed.quickPicks, "Classements" to feed.charts,
                "Nouvelles trouvailles" to feed.freshFinds, "Aimés sur YouTube" to feed.ytLikedSongs,
                "Écoutés récemment" to feed.ytRecentSongs).forEach { (title, tracks) ->
                addRow(tr(title), tvTrackCards(tracks) { index ->
                    play { viewModel.playTracksQueue(tracks, index, tr(title)) }
                }, when (title) {
                    "Sélection rapide" -> "quick_picks"
                    "Classements" -> "trending_charts"
                    "Nouvelles trouvailles" -> "fresh_finds"
                    "Aimés sur YouTube" -> "songs:Liked on YouTube"
                    "Écoutés récemment" -> "songs:Recently played"
                    else -> "songs:$title"
                }, if (title == "Sélection rapide" || title == "Classements") TvRowStyle.SONGS else TvRowStyle.COVERS)
            }
            feed.becauseYouListenTo?.let { section ->
                addRow(section.title, tvTrackCards(section.items) { index ->
                    play { viewModel.playTracksQueue(section.items, index, section.title) }
                }, "because_you_listen_to")
            }
            addRow(tr("Nouveautés"), feed.newReleases.map { album ->
                TvBrowseCard(album.title, album.author, album.artworkUrl) {
                    onNavigate(Screen.FeedPlaylistDetail.createRoute(album.id))
                }
            }, "new_releases")
            addRow(tr("Pour toi"), feed.ytSuggestedPlaylists.map { playlist ->
                TvBrowseCard(playlist.title, playlist.author, playlist.artworkUrl) {
                    onNavigate(Screen.FeedPlaylistDetail.createRoute(playlist.id))
                }
            }, "suggested_playlists")
            addRow(tr("Albums récents"), feed.recentAlbums.map { album ->
                TvBrowseCard(album.title, album.artist, album.artworkUrl) {
                    onNavigate(Screen.AlbumDetail.createRoute(album.title, album.artist, album.browseId))
                }
            }, "albums_in_rotation")
            addRow(tr("Artistes préférés"), feed.topArtists.map { artist ->
                TvBrowseCard(artist.name, artwork = artist.artworkUrl) {
                    onNavigate(Screen.ArtistDetail.createRoute(artist.name, artist.browseId))
                }
            }, "top_artists", TvRowStyle.CIRCLES)
            feed.spotlight?.let { spotlight ->
                addRow(tr("Artiste à la une"), (listOf(spotlight) + spotlight.more).map { artist ->
                    TvBrowseCard(artist.artistName, artist.description, artist.artworkUrl) {
                        onNavigate(Screen.ArtistDetail.createRoute(artist.artistName, artist.browseId))
                    }
                }, "spotlight_hero", TvRowStyle.CIRCLES)
            }
            addRow(feed.podcastShelfTitle ?: tr("Podcasts"), feed.podcastShows.map { show ->
                TvBrowseCard(show.title, show.publisher, show.artworkUrl) {
                    onNavigate(Screen.PodcastShow.createRoute(show.showId))
                }
            }, "podcast_shelf")
        }
        val shelves = if (state.isChipActive) state.chipShelves else feed.nativeShelves + state.pagedShelves
        shelves.forEach { shelf ->
            addRow(shelf.title, tvHomeShelfCards(shelf, viewModel, onNavigate), "yt:${shelf.title}", tvShelfStyle(shelf))
        }
        val sectionOrder = (order + ytOrder.map { if (it.startsWith("yt:")) it else "yt:$it" }).distinct()
        rows.sortedWith(compareBy<TvHomeRow>(
            // Until the viewer arranges Home, the library's rows lead.
            { if (it.id in pinned) 0 else if (it.id.startsWith(TV_OWN_ROW) && it.id !in sectionOrder) 1 else 2 },
            { sectionOrder.indexOf(it.id).let { index -> if (index < 0) Int.MAX_VALUE else index } },
        ))
    }
    // The library's rows come first, but a large one takes a few seconds to read: arriving after the
    // others, they would land out of sight above the focused row. Wait for them a moment.
    var libraryReady by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(playlists.isNotEmpty()) {
        if (playlists.isEmpty()) delay(LIBRARY_WAIT_MS)
        libraryReady = true
    }
    val loading = state.isLoading || state.isChipLoading || !libraryReady
    TvHomeLayout(
        rows = if (libraryReady) orderedRows else emptyList(),
        chips = state.homeChips,
        selectedChip = state.selectedChip.takeIf { state.isChipActive },
        status = when {
            !loading && !feed.hasContent && orderedRows.isEmpty() -> tr("Pas encore de musique. Cherche un titre, ou connecte ton compte dans les Paramètres.")
            !loading && state.isChipActive && orderedRows.isEmpty() -> tr("Rien ici pour l'instant.")
            else -> null
        },
        error = state.error,
        loading = (loading && orderedRows.isEmpty()) || state.isLoadingMore,
        onChip = { viewModel.onHomeChipSelected(it) },
        onRadio = { play { viewModel.playInfiniteRadio() } },
        onYear = { onNavigate(TV_WRAPPED_ROUTE) },
        onReleases = { onNavigate(TV_RELEASES_ROUTE) },
        onArrange = { onNavigate(Screen.HomeSections.route) },
        newReleases = releases.isNew(),
        onRefresh = { viewModel.refresh() },
        onMore = if (state.defaultContinuationToken != null || state.chipContinuationToken != null) ({ viewModel.loadMoreHomeShelves() }) else null,
    )
}

/** The rows made from the library. */
private const val TV_OWN_ROW = "library:"
private const val LIBRARY_WAIT_MS = 8_000L

/** Shelves made only of songs read better as a list than as a row of covers. */
internal fun tvShelfStyle(shelf: HomeShelf): TvRowStyle =
    if (shelf.items.size > 3 && shelf.items.all { it is HomeShelfItem.Track }) TvRowStyle.SONGS else TvRowStyle.COVERS

internal fun tvTrackCards(tracks: List<YouTubeMusicTrack>, onPlay: (Int) -> Unit): List<TvBrowseCard> =
    tracks.mapIndexed { index, track -> TvBrowseCard(track.title, track.artist, track.artworkUrl, track.toPlayableTrack()) { onPlay(index) } }

internal fun tvHomeShelfCards(shelf: HomeShelf, viewModel: FeedViewModel, onNavigate: (String) -> Unit): List<TvBrowseCard> {
    val songs = shelf.items.filterIsInstance<HomeShelfItem.Track>().map { it.track }
    val episodes = shelf.items.filterIsInstance<HomeShelfItem.PodcastEpisode>()
    return shelf.items.map { item ->
        when (item) {
            is HomeShelfItem.Track -> TvBrowseCard(item.track.title, item.track.artist, item.track.artworkUrl, item.track.toPlayableTrack()) {
                viewModel.playTracksQueue(songs, songs.indexOf(item.track).coerceAtLeast(0), shelf.title)
                onNavigate("tv_player")
            }
            is HomeShelfItem.Playlist -> TvBrowseCard(item.playlist.title, item.playlist.author, item.playlist.artworkUrl) {
                onNavigate(Screen.FeedPlaylistDetail.createRoute(item.playlist.id))
            }
            is HomeShelfItem.PodcastEpisode -> TvBrowseCard(item.title, item.showName, item.artworkUrl) {
                viewModel.playPodcastEpisode(item, episodes, shelf.title)
                onNavigate("tv_player")
            }
            is HomeShelfItem.PodcastShow -> TvBrowseCard(item.title, item.author, item.artworkUrl) {
                onNavigate(Screen.PodcastShow.createRoute(item.browseId))
            }
        }
    }
}
