@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Input
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.playlist.LIKED_SONGS_MODE
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.data.playlist.isYouTubeOnly
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.ui.playlist.PlaylistSortMode
import com.lastwave.app.ui.playlist.PlaylistViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun TvLibraryScreen(onNavigate: (String) -> Unit, viewModel: PlaylistViewModel = hiltViewModel(), sorted: TvStylesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<SavedPlaylist?>(null) }
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose { }
    }
    val shared by sorted.shared.collectAsStateWithLifecycle()
    val added = remember(shared.added) { TvAdded(shared.added) }
    val shelves = shared.shelves
    val collection by produceState(TvCollection(), state.playlists, added) { value = withContext(Dispatchers.Default) { tvCollection(state.playlists, added.albums) } }
    val styles = rememberTvStyles(state.playlists, sorted)
    val rows = remember(state.playlists, collection, styles, added, shelves) {
        fun row(name: String): TvHomeRow = when (name) {
            TV_ALBUMS -> TvHomeRow(tr(name), collection.albums.map { album ->
                TvBrowseCard(album.title, album.artist, album.artworkUrl) { onNavigate(Screen.AlbumDetail.createRoute(album.title, album.artist)) }
            }, name)
            TV_STYLES -> TvHomeRow(tr(name), tvStyleCards(styles, onNavigate), name, TvRowStyle.TILES)
            TV_ARTISTS -> TvHomeRow(tr(name), added.artists.map { artist -> TvBrowseCard(artist.name, tr("Artiste"), artist.artworkUrl) { onNavigate(Screen.ArtistDetail.createRoute(artist.name)) } }, name, TvRowStyle.CIRCLES)
            else -> {
                // Rane comes before Different World, as the title says.
                val list = state.playlists.filter { name in shelves.of(it) }.let { list -> if (name == tvShelves[0].first) list.sortedByDescending { it.title.contains("rane", true) } else list }
                val songs = list.flatMap { it.tracks }.distinctBy { it.key }
                val play = if (songs.isEmpty()) emptyList() else listOf(TvBrowseCard(tr("Tout lire"), tr("En aléatoire"), icon = Icons.Rounded.Shuffle) { sorted.play(songs.shuffled(), 0, tr(name)); onNavigate("tv_player") })
                TvHomeRow(tr(name), play + list.map { playlist ->
                    TvBrowseCard(playlist.title, tvCount(playlist.remoteTrackCount ?: playlist.tracks.size, "titre"), playlist.tvCover(), onHold = { selected = playlist }) {
                        onNavigate(Screen.PlaylistDetail.createRoute(playlist.id))
                    }
                } + if (name == TV_YEARS) tvDecadeCards(onNavigate) else emptyList(), name)
            }
        }
        shelves.all.filterNot { it.hidden }.map { row(it.n) }.filter { it.cards.isNotEmpty() }
    }
    val cards = remember(state.playlists, shelves) {
        val shown = shelves.all.filterNot { it.hidden }.mapTo(mutableSetOf()) { it.n }
        state.playlists.filter { playlist -> shelves.of(playlist).none { it in shown } }.map { playlist ->
            TvLibraryCard(
                "playlist:${playlist.id}", playlist.title, tvCount(playlist.remoteTrackCount ?: playlist.tracks.size, "titre"),
                playlist.tvCover(),
                { selected = playlist },
            ) { onNavigate(Screen.PlaylistDetail.createRoute(playlist.id)) }
        }
    }
    TvLibraryLayout(
        rows = rows,
        cards = cards,
        message = if (!state.isLoading && state.playlists.isEmpty()) tr("Crée ou importe une playlist pour commencer ta bibliothèque") else null,
        loading = state.isLoading && state.playlists.isEmpty(),
        actions = listOf(
            TvPageAction(tr("Rechercher"), Icons.Rounded.Search) { onNavigate(TV_LIBRARY_SEARCH_ROUTE) },
            TvPageAction(tr("Organiser les rangées"), Icons.Rounded.Dashboard) { onNavigate(TV_SHELVES_ROUTE) },
            TvPageAction(tr("Téléchargements"), Icons.Rounded.Download) { onNavigate(Screen.Downloads.route) },
            TvPageAction(tr("Musique de l'appareil"), Icons.Rounded.FolderOpen) { onNavigate("tv_local_music") },
            TvPageAction(tr("Nouvelle playlist"), Icons.Rounded.Add) { viewModel.openCreateDialog() },
            TvPageAction(tr("Importer Spotify, YouTube…"), Icons.AutoMirrored.Rounded.Input) { onNavigate(Screen.ExternalPlaylistImport.route) },
            TvPageAction(tr("Actualiser"), Icons.Rounded.Refresh) { viewModel.load() },
        ),
        sorts = PlaylistSortMode.entries.map { mode -> TvOption(mode.tvName(), state.sortMode == mode) { viewModel.setSortMode(mode) } },
    )
    selected?.let { playlist -> TvPlaylistActions(playlist, viewModel, { selected = null }, onNavigate) }
    TvPlaylistDialogs(viewModel)
    TvPlaylistNotice(state.toastMessage, viewModel)
}

private fun PlaylistSortMode.tvName(): String = when (this) {
    PlaylistSortMode.DATE_DESC -> tr("Plus récentes")
    PlaylistSortMode.DATE_ASC -> tr("Plus anciennes")
    PlaylistSortMode.NAME -> tr("Nom")
    PlaylistSortMode.TRACK_COUNT -> tr("Plus de titres")
}

/** Says for a moment what was just done to a playlist, over the page, so nothing on it moves. */
@Composable
internal fun TvPlaylistNotice(message: String?, viewModel: PlaylistViewModel) {
    if (message == null) return
    LaunchedEffect(message) { delay(4_000); viewModel.dismissToast() }
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().padding(bottom = 32.dp), contentAlignment = Alignment.BottomCenter) {
        Text(
            tvFr(message),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }.background(colors.inverseSurface, RoundedCornerShape(24.dp)).padding(horizontal = 24.dp, vertical = 12.dp),
            style = MaterialTheme.typography.labelLarge, color = colors.inverseOnSurface,
        )
    }
}

internal class TvLibraryCard(
    val id: String,
    val title: String,
    val subtitle: String,
    val artwork: String?,
    val onHold: (() -> Unit)?,
    val onOpen: () -> Unit,
)

@Composable
internal fun TvLibraryLayout(rows: List<TvHomeRow>, cards: List<TvLibraryCard>, message: String?, actions: List<TvPageAction>, sorts: List<TvOption>, loading: Boolean = false) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(152.dp),
        modifier = Modifier.fillMaxSize().focusRestorer(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        // Covers have 4 dp of their own, so they line up with the heading.
        contentPadding = PaddingValues(bottom = 40.dp),
    ) {
        item(key = "top", span = { GridItemSpan(maxLineSpan) }, contentType = "top") {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TvHeading(tr("Bibliothèque"))
                TvButtonRow {
                    itemsIndexed(actions, key = { _, it -> it.label }) { index, action -> TvButton(action.label, action.onClick, icon = action.icon, vivid = index) }
                }
                if (message != null) TvEmptyPage(Icons.Rounded.LibraryMusic, message)
                if (loading) TvLoading(tr("Chargement de la bibliothèque"), TvLoadingShape.CARDS)
            }
        }
        items(rows, key = { "row:${it.id}" }, span = { GridItemSpan(maxLineSpan) }, contentType = { "row" }) { row -> TvBrowseRow(row.title, row.cards, row.style) }
        item(key = "sorts", span = { GridItemSpan(maxLineSpan) }, contentType = "sorts") {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvHeading(if (rows.isEmpty()) tr("Playlists") else tr("Autres playlists"))
                TvButtonRow(Modifier.weight(1f)) {
                    items(sorts, key = { it.label }) { sort -> TvButton(sort.label, sort.choose, selected = sort.selected) }
                }
                if (cards.isNotEmpty()) Text(tr("Maintiens OK pour les options"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Cards are known by their place: after one is deleted or the order changes, the focus stays where it is.
        itemsIndexed(cards, key = { index, _ -> index }, contentType = { _, _ -> "card" }) { _, card ->
            TvCard(card.title, card.subtitle, card.artwork, card.onOpen, Modifier.fillMaxWidth(), onHold = card.onHold)
        }
    }
}

@Composable
internal fun TvPlaylistActions(
    playlist: SavedPlaylist,
    viewModel: PlaylistViewModel,
    onDismiss: () -> Unit,
    onNavigate: (String) -> Unit,
    library: TvLibraryViewModel = hiltViewModel(),
) {
    val wide = Modifier.fillMaxWidth()
    var placing by remember { mutableStateOf(false) }
    if (placing) return TvPlacePlaylistDialog(playlist, library, onDismiss)
    TvPlayerDialog(playlist.title, onDismiss) {
        item { TvButton(tr("Mettre dans une rangée…"), { placing = true }, wide) }
        item { TvButton(if (playlist.isPinned) tr("Désépingler") else tr("Épingler"), { viewModel.togglePinned(playlist.id); onDismiss() }, wide) }
        if (!playlist.isYouTubeOnly) {
            if (playlist.mode != LIKED_SONGS_MODE) {
                item { TvButton(tr("Renommer"), { viewModel.requestRename(playlist.id); onDismiss() }, wide) }
            }
            if (!playlist.customCoverUri.isNullOrBlank()) item {
                TvButton(tr("Utiliser la pochette automatique"), { viewModel.setCustomCover(playlist.id, null); onDismiss() }, wide)
            }
        }
        item { TvButton(tr("Télécharger"), { viewModel.downloadPlaylist(playlist.id); onDismiss() }, wide) }
        item { TvButton(tr("Annuler les téléchargements"), { viewModel.cancelPlaylistDownloads(playlist.id); onDismiss() }, wide) }
        if (playlist.isYouTubeOnly) {
            item { TvButton(tr("Rendre locale"), { viewModel.makeLocal(playlist.id); onDismiss() }, wide) }
        } else {
            item { TvButton(tr("Activer ou couper la synchro YouTube"), { viewModel.toggleYtSync(playlist.id); onDismiss() }, wide) }
        }
        item { TvButton(tr("Supprimer"), { viewModel.requestDelete(playlist.id); onDismiss() }, wide) }
    }
}

@Composable
internal fun TvPlaylistDialogs(viewModel: PlaylistViewModel, library: TvLibraryViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.createDialogVisible || state.renamePlaylistId != null) {
        val renameId = state.renamePlaylistId
        val initialTitle = state.playlists.firstOrNull { it.id == renameId }?.title
            ?: state.detailPlaylist?.takeIf { it.id == renameId }?.title.orEmpty()
        var title by remember(state.createDialogVisible, renameId) { mutableStateOf(if (renameId == null) "" else initialTitle) }
        val dismiss = { if (renameId == null) viewModel.dismissCreateDialog() else viewModel.dismissRename() }
        TvPlayerDialog(if (renameId == null) tr("Nouvelle playlist") else tr("Renommer la playlist"), dismiss) {
            item { TvTextField(title, { title = it }, tr("Nom de la playlist")) }
            if (title.isNotBlank()) item {
                TvButton(tr("Enregistrer"), { if (renameId == null) viewModel.createCustomPlaylist(title) else {
                    // It stays on the shelf picked for it.
                    state.playlists.firstOrNull { it.id == renameId }?.let { library.renamed(it, title) }
                    viewModel.renamePlaylist(title)
                } }, Modifier.fillMaxWidth())
            }
        }
    }
    if (state.deleteConfirmForPlaylistId != null) {
        TvPlayerDialog(tr("Supprimer la playlist ?"), viewModel::dismissDeleteConfirm) {
            item { Text(tr("La playlist sera retirée de ta bibliothèque."), style = MaterialTheme.typography.bodyLarge) }
            item { TvButton(tr("La garder"), viewModel::dismissDeleteConfirm, Modifier.fillMaxWidth()) }
            item { TvButton(tr("Supprimer la playlist"), viewModel::confirmDelete, Modifier.fillMaxWidth()) }
        }
    }
}
