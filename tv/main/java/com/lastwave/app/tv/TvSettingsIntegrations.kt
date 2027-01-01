@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import android.content.ActivityNotFoundException
import android.provider.OpenableColumns
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.BuildConfig
import com.lastwave.app.data.playlist.ExternalPlaylistLink
import com.lastwave.app.data.playlist.ExternalPlaylistSource
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.data.ytmusic.YtSyncState
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.ui.settings.ExternalPlaylistImportViewModel
import com.lastwave.app.ui.settings.ImportTab
import com.lastwave.app.ui.settings.SettingsViewModel
import com.lastwave.app.ui.settings.YouTubePlaylistImportViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val TV_NO_FILE_APP = "Cette télé n'a pas d'appli pour choisir des fichiers. Installe d'abord un gestionnaire de fichiers."

@Composable
internal fun TvIntegrationsScreen(onNavigate: (String) -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var notice by remember { mutableStateOf<String?>(null) }
    // The view model tells only how a job ended, so the page remembers which one it started.
    var working by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.toastMessage, state.showRestoreConfirm) {
        if (state.toastMessage != null || state.showRestoreConfirm) working = null
    }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) { working = tr("Enregistrement de la sauvegarde…"); viewModel.exportBackup(uri, BuildConfig.VERSION_NAME) }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { working = tr("Lecture de la sauvegarde…"); viewModel.handleRestorePicked(uri) }
    }
    fun start(job: () -> Unit) {
        if (working != null) return
        try { job() } catch (_: ActivityNotFoundException) { notice = tr(TV_NO_FILE_APP) }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TvHeading(tr("Synchro et sauvegarde"))
        working?.let { TvWorkLine(it) }
        LazyColumn(Modifier.weight(1f).focusRestorer(), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "phone") { TvPhoneSyncSettings() }
            item(key = "youtube") { TvYouTubeSync(viewModel, onNavigate) { notice = it } }
            item(key = "backup_title") { TvHeading(tr("Sauvegarde")) }
            item(key = "export") {
                TvPreferenceRow(tvLink(tr("Faire une sauvegarde"), hint = tr("Elle contient aussi ta connexion : garde ce fichier pour toi.")) { start { backup.launch("LastWave-backup.json") } })
            }
            item(key = "restore") {
                TvPreferenceRow(tvLink(tr("Restaurer une sauvegarde")) { start { restore.launch(arrayOf("application/json", "text/plain", "*/*")) } })
            }
            item(key = "import") { TvPreferenceRow(tvLink(tr("Importer des playlists")) { onNavigate(Screen.ExternalPlaylistImport.route) }) }
            item(key = "clear_title") { TvHeading(tr("Repartir de zéro")) }
            item(key = "clear_all") { TvPreferenceRow(tvLink(tr("Effacer toutes les données de l'appli")) { start(viewModel::requestClearAllData) }) }
        }
    }
    if (state.showRestoreConfirm) {
        val count = state.pendingRestorePlaylistCount ?: 0
        TvConfirmDialog(tr("Restaurer cette sauvegarde ?"), tr("Elle contient {0}. Ses réglages remplacent ceux de cette télé.", tvCount(count, "playlist")), tr("Restaurer"), viewModel::dismissRestoreConfirm) {
            working = tr("Restauration…")
            viewModel.confirmRestore { onNavigate(Screen.MainShell.route) }
        }
    }
    if (state.showClearAllConfirm) {
        TvConfirmDialog(tr("Effacer toutes les données de l'appli ?"), tr("Tes réglages, tes comptes et tes playlists seront effacés de cette télé. C'est définitif."), tr("Tout effacer"), viewModel::dismissClearAllConfirm) {
            working = tr("Nettoyage…")
            viewModel.confirmClearAllData { onNavigate(Screen.Login.route) }
        }
    }
    (state.toastMessage ?: notice)?.let { message -> TvNoticeDialog(message) { viewModel.dismissToast(); notice = null } }
}

/** None is singular in French and Portuguese only. */
internal fun tvCount(count: Int, thing: String): String =
    "$count " + tr(if (count == 1 || (count == 0 && tvLocale.language in setOf("fr", "pt"))) thing else "${thing}s")

@Composable
private fun TvYouTubeSync(viewModel: SettingsViewModel, onNavigate: (String) -> Unit, onNotice: (String) -> Unit) {
    val connection by viewModel.ytConnection.collectAsStateWithLifecycle()
    val sync by viewModel.ytSyncEnabled.collectAsStateWithLifecycle()
    val history by viewModel.ytHistorySyncEnabled.collectAsStateWithLifecycle()
    val progress by viewModel.ytSyncState.collectAsStateWithLifecycle()
    val lastSync by viewModel.ytLastSyncAt.collectAsStateWithLifecycle()
    val synced by viewModel.syncedPlaylistIds.collectAsStateWithLifecycle()
    val playlists by viewModel.allPlaylists.collectAsStateWithLifecycle()
    val remote by viewModel.ytAccountPlaylists.collectAsStateWithLifecycle()
    val hidden by viewModel.hiddenYtLibraryPlaylistIds.collectAsStateWithLifecycle()
    val channels by viewModel.ytChannels.collectAsStateWithLifecycle()
    val loading by viewModel.ytChannelsLoading.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<TvSyncDialog?>(null) }
    val running = progress as? YtSyncState.Running
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TvHeading("YouTube Music")
        if (!connection.isConnected) {
            TvPreferenceRow(tvLink(tr("Compte YouTube Music"), tr("Non connecté"), tr("Connecte-le pour synchroniser tes playlists.")) { onNavigate("tv_youtube_account") })
            return@Column
        }
        TvPreferenceRow(tvToggle(tr("Synchroniser les playlists avec YouTube"), sync) { viewModel.setYtSyncEnabled(it) })
        TvPreferenceRow(tvToggle(tr("Synchroniser l'historique avec YouTube"), history) { viewModel.setYtHistorySyncEnabled(it) })
        TvPreferenceRow(tvLink(tr("Synchroniser maintenant"), if (running != null) tr("Synchronisation…") else tvLastSync(lastSync), when (val now = progress) {
            is YtSyncState.Running -> if (now.total > 0) "${now.label} · ${tr("{0} sur {1}", now.current, now.total)}" else now.label
            is YtSyncState.Completed -> tr("Dernière fois : {0} synchronisées", tvCount(now.syncedPlaylists, "playlist")) + (if (now.failedPlaylists > 0) tr(", {0} en échec", now.failedPlaylists) else "") +
                (if (now.unmatchedTracks > 0) tr(", {0} introuvables", tvCount(now.unmatchedTracks, "titre")) else "")
            is YtSyncState.Failed -> now.message
            else -> null
        }) {
            when {
                !sync -> onNotice(tr("Active d'abord « Synchroniser les playlists avec YouTube »."))
                running == null -> viewModel.syncYouTubeNow()
            }
        })
        TvPreferenceRow(tvLink(tr("Playlists à synchroniser"), if (synced == null) tr("Tout") else "${synced.orEmpty().size}") { dialog = TvSyncDialog.SYNC })
        TvPreferenceRow(tvLink(tr("Playlists du compte dans la bibliothèque"), tr("{0} sur {1}", remote.count { it.id !in hidden }, remote.size)) { dialog = TvSyncDialog.LIBRARY })
        TvPreferenceRow(tvLink(tr("Chaîne"), connection.accountName) { viewModel.loadYtChannels(); dialog = TvSyncDialog.CHANNEL })
    }
    val close = { dialog = null }
    when (dialog) {
        null -> Unit
        TvSyncDialog.SYNC -> TvPlayerDialog(tr("Playlists à synchroniser"), close) {
            tvAllOrNone(viewModel::selectAllPlaylistsForSync)
            itemsIndexed(playlists, key = { index, playlist -> "$index:${playlist.id}" }) { _, playlist ->
                val checked = synced == null || playlist.id in synced.orEmpty()
                TvCheckRow(playlist.title, checked) { viewModel.togglePlaylistSync(playlist.id, !checked) }
            }
        }
        TvSyncDialog.LIBRARY -> TvPlayerDialog(tr("Afficher dans la bibliothèque"), close) {
            tvAllOrNone(viewModel::setAllYtLibraryPlaylistsVisible)
            itemsIndexed(remote, key = { index, playlist -> "$index:${playlist.id}" }) { _, playlist ->
                val visible = playlist.id !in hidden
                TvCheckRow(playlist.title, visible) { viewModel.setYtLibraryPlaylistVisible(playlist.id, !visible) }
            }
        }
        TvSyncDialog.CHANNEL -> TvPlayerDialog(tr("Chaîne"), close, channels.indexOfFirst { it.isActive }.coerceAtLeast(0)) {
            if (channels.isEmpty()) item(key = "none") {
                if (loading) TvLoading(tr("Chargement des chaînes")) else TvMessage(tr("Aucune chaîne trouvée."), viewModel::loadYtChannels)
            }
            itemsIndexed(channels, key = { index, _ -> index }) { _, channel ->
                TvCheckRow(channel.accountName, channel.isActive) { viewModel.selectYtChannel(channel); dialog = null }
            }
        }
    }
}

private enum class TvSyncDialog { SYNC, LIBRARY, CHANNEL }

private fun tvLastSync(at: Long): String =
    if (at <= 0) tr("Jamais") else DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

private fun LazyListScope.tvAllOrNone(set: (Boolean) -> Unit) {
    item(key = "all") { TvPillRow(listOf(tvAction(tr("Tout")) { set(true) }, tvAction(tr("Aucune")) { set(false) })) }
}

@Composable
private fun TvCheckRow(label: String, checked: Boolean, onClick: () -> Unit) =
    TvButton(label, onClick, Modifier.fillMaxWidth(), Icons.Rounded.Check.takeIf { checked }, checked)

@Composable
internal fun TvExternalImportScreen(onNavigate: (String) -> Unit, viewModel: ExternalPlaylistImportViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val matched by viewModel.matchProgress.collectAsStateWithLifecycle()
    var source by rememberSaveable { mutableStateOf(ExternalPlaylistSource.SPOTIFY) }
    val name = if (source == ExternalPlaylistSource.SPOTIFY) "Spotify" else "Apple Music"
    val known = remember(state.link, source) { tvPlaylistLinkOf(state.link, source) }
    fun choose(next: ExternalPlaylistSource) {
        if (state.isImporting || next == source) return
        source = next
        viewModel.onLinkChange("")
    }
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "title") { TvHeading(tr("Importer des playlists")) }
        item(key = "sources") {
            TvPillRow(listOf(
                TvOption("Spotify", source == ExternalPlaylistSource.SPOTIFY) { choose(ExternalPlaylistSource.SPOTIFY) },
                TvOption(tr("YouTube Music ou fichier"), false) { onNavigate(Screen.YouTubeImport.route) },
                TvOption("Apple Music", source == ExternalPlaylistSource.APPLE_MUSIC) { choose(ExternalPlaylistSource.APPLE_MUSIC) },
            ))
        }
        if (source == ExternalPlaylistSource.SPOTIFY) item(key = "help") {
            Text(
                tr("Dans Spotify : Partager, puis Copier le lien. La playlist doit être publique, et un lien donne au plus 100 titres."),
                Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item(key = "link") { TvTextField(state.link, viewModel::onLinkChange, tr("Lien de la playlist {0}", name), onDone = { if (known && !state.isLoading) viewModel.loadPreview() }) }
        item(key = "status") {
            when {
                state.isImporting -> TvImportLine(tr("Recherche des titres"), matched?.done, matched?.total)
                state.isLoading -> TvWorkLine(tr("Lecture de la playlist…"))
                state.errorMessage != null -> Text(tvFr(state.errorMessage.orEmpty()), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                state.link.isNotBlank() && !known -> Text(tr("Ce n'est pas un lien de playlist {0}.", name), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyLarge)
                state.lastResult != null -> Text(state.progress.orEmpty(), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
        val preview = state.preview
        // The same button all the way, so the focus stays on it.
        if (known) item(key = "action") {
            TvButton(
                when {
                    state.isImporting -> tr("Importation…")
                    state.isLoading -> tr("Lecture…")
                    preview == null -> tr("Rechercher")
                    else -> tr("Ajouter à la bibliothèque")
                },
                {
                    if (preview == null) { if (!state.isLoading) viewModel.loadPreview() }
                    else viewModel.import { saved -> onNavigate(Screen.PlaylistDetail.createRoute(saved.id)) }
                },
            )
        }
        if (preview != null) item(key = "preview") {
            Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TvHeading(preview.title)
                TvSongLines(preview.rows.map { "${it.title} · ${it.artist}" })
            }
        }
    }
}

/** Whether [link] can be opened as a playlist of [source]. Spotify's short links only tell once they are followed. */
internal fun tvPlaylistLinkOf(link: String, source: ExternalPlaylistSource): Boolean =
    ExternalPlaylistLink.detect(link) == source &&
        (ExternalPlaylistLink.extractId(link, source) != null || "spotify.link" in link.lowercase())

/** The first songs of a playlist, enough to know it is the right one. */
@Composable
private fun TvSongLines(songs: List<String>) {
    songs.take(PREVIEW_SONGS).forEach { Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 1) }
    if (songs.size > PREVIEW_SONGS) Text(tr("et {0} de plus", songs.size - PREVIEW_SONGS), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private const val PREVIEW_SONGS = 8

@Composable
private fun TvImportLine(text: String, done: Int?, total: Int?) =
    if (done == null || total == null || total == 0) TvWorkLine(tr("{0}… Appuie sur Retour pour arrêter.", text))
    else TvWorkLine(tr("{0} · {1} sur {2}. Appuie sur Retour pour arrêter.", text, done, total), done.toFloat() / total)

@Composable
internal fun TvYouTubeImportScreen(onNavigate: (String) -> Unit, viewModel: YouTubePlaylistImportViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val matched by viewModel.matchProgress.collectAsStateWithLifecycle()
    val busy = state.isImporting || state.isCsvImporting
    val onImported: (List<SavedPlaylist>) -> Unit = { saved ->
        if (saved.isEmpty()) viewModel.showError(tr("Rien n'a été importé. Ces playlists sont vides ou privées."))
        else onNavigate(saved.singleOrNull()?.id?.let(Screen.PlaylistDetail::createRoute) ?: Screen.Playlist.route)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                // A file from a network drive can be slow to open.
                val (stream, name) = withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: "Imported playlist.csv"
                    context.contentResolver.openInputStream(uri) to name
                }
                if (stream == null) viewModel.showError(tr("Impossible d'ouvrir ce fichier."))
                else viewModel.importCsv(stream, name) { onImported(listOf(it)) }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { viewModel.showError(tr("Impossible de lire ce fichier. Choisis-le à nouveau.")) }
        }
    }
    val playlists = when (state.selectedTab) {
        ImportTab.LIBRARY -> state.libraryPlaylists
        ImportTab.SEARCH -> state.searchResults
        else -> emptyList()
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TvHeading(tr("Importer depuis YouTube Music ou un fichier"))
        TvPillRow(ImportTab.entries.map { tab -> TvOption(stringResource(tab.titleRes), state.selectedTab == tab) { viewModel.selectTab(tab) } })
        // Above the list, where it is seen however far that is scrolled.
        when {
            state.isCsvImporting -> TvImportLine(tr("Recherche des titres"), matched?.done, matched?.total)
            state.isImporting -> TvImportLine(state.importProgress?.trimEnd('.') ?: tr("Importation"), null, null)
            state.isPreviewLoading -> TvWorkLine(tr("Ouverture de la playlist…"))
            state.errorMessage != null -> Text(state.errorMessage.orEmpty(), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        }
        LazyColumn(Modifier.weight(1f).focusRestorer(), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (state.selectedTab) {
                ImportTab.LIBRARY -> if (!state.ytConnected) item(key = "connect") { TvButton(tr("Connecter YouTube Music"), { onNavigate("tv_youtube_account") }) }
                ImportTab.SEARCH -> item(key = "search_field") {
                    TvTextField(state.query, viewModel::onQueryChange, tr("Trouver les playlists YouTube"), icon = Icons.Rounded.Search, action = ImeAction.Search, onDone = { viewModel.search() })
                }
                ImportTab.LINK -> {
                    item(key = "link") { TvTextField(state.directLink, viewModel::onDirectLinkChange, tr("Lien de la playlist YouTube Music"), onDone = { if (!busy) viewModel.resolveDirectLink() }) }
                    if (state.directLink.isNotBlank()) item(key = "open_link") { TvButton(tr("Rechercher"), { if (!busy && !state.isPreviewLoading) viewModel.resolveDirectLink() }) }
                }
                ImportTab.CSV -> item(key = "file_picker") {
                    TvButton(tr("Choisir un fichier de playlist"), {
                        if (!busy) try { picker.launch(arrayOf("text/*", "application/octet-stream", "*/*")) }
                        catch (_: ActivityNotFoundException) { viewModel.showError(tr(TV_NO_FILE_APP)) }
                    })
                }
            }
            val chosen = state.selectedPlaylistIds.size
            if (playlists.isNotEmpty()) item(key = "actions") {
                TvPillRow(listOf(
                    tvAction(if (state.isImporting) tr("Importation…") else if (chosen == 0) tr("Importer la sélection") else tr("Importer la sélection ({0})", chosen)) {
                        if (chosen == 0) viewModel.showError(tr("Choisis d'abord une ou plusieurs playlists.")) else if (!busy) viewModel.importSelected(onImported)
                    },
                    tvAction(tr("Tout choisir")) { viewModel.selectAll(true) },
                    tvAction(tr("Ne rien choisir")) { viewModel.selectAll(false) },
                ) + if (state.selectedTab == ImportTab.LIBRARY) listOf(tvAction(tr("Actualiser")) { viewModel.loadLibrary(true) }) else emptyList<TvOption>())
            } else if (state.isSearching || (state.isLoadingLibrary && state.selectedTab == ImportTab.LIBRARY)) item(key = "loading") {
                TvLoading(tr("Chargement des playlists"))
            } else if (state.selectedTab == ImportTab.LIBRARY && state.ytConnected) item(key = "none") {
                TvMessage(tr("Aucune playlist dans ce compte.")) { viewModel.loadLibrary(true) }
            }
            itemsIndexed(playlists, key = { index, playlist -> "playlist:$index:${playlist.id}" }) { _, playlist ->
                TvTrackRow(playlist.title, playlist.author, playlist.artworkUrl, { if (!busy) viewModel.loadPreview(playlist.id) }, trailing = {
                    val selected = playlist.id in state.selectedPlaylistIds
                    TvButton(if (selected) tr("Choisie") else tr("Choisir"), { viewModel.togglePlaylistSelection(playlist.id) }, selected = selected)
                })
            }
        }
    }
    state.previewPlaylist?.let { preview ->
        TvPlayerDialog(preview.title, viewModel::dismissPreview) {
            item { TvButton(tr("Ajouter à la bibliothèque"), { viewModel.importPreview(onImported); viewModel.dismissPreview() }, Modifier.fillMaxWidth()) }
            item {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TvSongLines(preview.tracks.map { "${it.title} · ${it.artist}" })
                }
            }
        }
    }
}
