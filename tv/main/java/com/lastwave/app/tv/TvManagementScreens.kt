@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import android.app.Activity
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.lastwave.app.data.addon.AddonHealth
import com.lastwave.app.data.download.SafTreeFiles
import com.lastwave.app.data.jam.ChatMessagePayload
import com.lastwave.app.data.jam.JamProtocolConstants
import com.lastwave.app.data.jam.JamStations
import com.lastwave.app.data.jam.parseJamCode
import com.lastwave.app.data.local.DownloadFolderStructure
import com.lastwave.app.data.local.db.DownloadedTrackEntity
import com.lastwave.app.ui.jam.LastWaveJamViewModel
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.ui.player.LocalAddToPlaylist
import com.lastwave.app.ui.settings.*
import kotlinx.coroutines.delay

/** A question to confirm before [run]. */
private class TvAsk(val question: String, val detail: String?, val action: String, val run: () -> Unit)

@Composable
private fun TvAskDialog(ask: TvAsk, onDismiss: () -> Unit) = TvConfirmDialog(ask.question, ask.detail, ask.action, onDismiss, onConfirm = ask.run)

private val TvPageRows = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp)

@Composable
internal fun TvDownloadsScreen(onNavigate: (String) -> Unit, viewModel: DownloadsViewModel = hiltViewModel(), storage: StorageViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val menu = LocalTvMenu.current
    val tracks by viewModel.downloadedTracks.collectAsStateWithLifecycle()
    val artists by viewModel.downloadedArtists.collectAsStateWithLifecycle()
    val albums by viewModel.downloadedAlbums.collectAsStateWithLifecycle()
    val bytes by viewModel.totalBytes.collectAsStateWithLifecycle()
    val songSort by viewModel.songSort.collectAsStateWithLifecycle()
    val artistSort by viewModel.artistSort.collectAsStateWithLifecycle()
    val albumSort by viewModel.albumSort.collectAsStateWithLifecycle()
    // Progress ticks many times a second: only the row it belongs to reads it.
    val active = viewModel.activeDownloads.collectAsStateWithLifecycle()
    val transfers by remember(active) { derivedStateOf { active.value.values.filter { !it.isFinished }.map { it.key } } }
    val addToPlaylist = LocalAddToPlaylist.current
    var tab by rememberSaveable { mutableStateOf("Titres") }
    var query by rememberSaveable { mutableStateOf("") }
    var losslessOnly by rememberSaveable { mutableStateOf(false) }
    var lyricsOnly by rememberSaveable { mutableStateOf(false) }
    var options by rememberSaveable { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    // The artist or album that is open, and the one to put the focus back on when it closes.
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var closed by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<DownloadedTrackEntity?>(null) }
    var consentTrack by remember { mutableStateOf<DownloadedTrackEntity?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<TvAsk?>(null) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(800); settled = true }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        consentTrack?.let { viewModel.onDeleteConsentResult(it, result.resultCode == Activity.RESULT_OK) }
        consentTrack = null
    }
    LaunchedEffect(viewModel) {
        viewModel.deleteEvents.collect { event -> when (event) {
            is DownloadsViewModel.DeleteEvent.NeedsConsent -> {
                consentTrack = event.track
                runCatching { consent.launch(IntentSenderRequest.Builder(event.request).build()) }.onFailure {
                    consentTrack = null
                    message = tr("La télé n'a pas pu demander l'autorisation de supprimer. Le fichier a été gardé.")
                }
            }
            DownloadsViewModel.DeleteEvent.Failed -> message = tr("Impossible de supprimer le fichier.")
        } }
    }
    TvStorageEvents(storage) { working = null; message = it }
    message?.let { TvNoticeDialog(it) { message = null } }
    ask?.let { TvAskDialog(it) { ask = null } }

    BackHandler(options && !menu.inUse) { options = false }
    if (options) {
        TvDownloadOptions(viewModel, working, { message = it }) { deleteFiles ->
            ask = if (deleteFiles) TvAsk(tr("Supprimer tous les téléchargements ?"), tr("Les fichiers de musique seront supprimés de cette télé."), tr("Tout supprimer")) {
                if (working == null) { working = tr("Suppression…"); storage.deleteDownloadedMusic() }
            } else TvAsk(tr("Oublier tous les téléchargements ?"), tr("Les fichiers de musique restent sur cette télé, mais quittent cette liste."), tr("Tout oublier")) { viewModel.clearHistoryOnly() }
        }
        return
    }

    BackHandler(opened != null && !menu.inUse) { closed = opened; opened = null }
    val artist = artists.firstOrNull { "artist:${it.name}" == opened }
    val album = albums.firstOrNull { "album:${it.title}|${it.artist}" == opened }
    val songs = remember(tracks, artist, album, opened, query, losslessOnly, lyricsOnly, songSort) {
        val shown = if (opened == null) tracks else (artist?.tracks ?: album?.tracks).orEmpty()
        shown.filter {
            (query.isBlank() || it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true)) &&
                (!losslessOnly || it.isLossless) && (!lyricsOnly || it.hasLyrics)
        }.let { list -> when (songSort) {
            SongSortOption.RECENT -> list.sortedByDescending { it.downloadedAtMillis }
            SongSortOption.OLDEST -> list.sortedBy { it.downloadedAtMillis }
            SongSortOption.TITLE_AZ -> list.sortedBy { it.title.lowercase() }
            SongSortOption.ARTIST_AZ -> list.sortedBy { it.artist.lowercase() }
            SongSortOption.SIZE_DESC -> list.sortedByDescending { it.fileSizeBytes }
        } }
    }
    val orderedArtists = remember(artists, artistSort, query) { artists.filter { it.name.contains(query, true) }.let { list -> when (artistSort) {
        ArtistSortOption.NAME_AZ -> list.sortedBy { it.name.lowercase() }
        ArtistSortOption.MOST_SONGS -> list.sortedByDescending { it.tracks.size }
        ArtistSortOption.STORAGE_SIZE -> list.sortedByDescending { it.totalSizeBytes }
    } } }
    val orderedAlbums = remember(albums, albumSort, query) { albums.filter { it.title.contains(query, true) || it.artist.contains(query, true) }.let { list -> when (albumSort) {
        AlbumSortOption.TITLE_AZ -> list.sortedBy { it.title.lowercase() }
        AlbumSortOption.ARTIST_AZ -> list.sortedBy { it.artist.lowercase() }
        AlbumSortOption.MOST_TRACKS -> list.sortedByDescending { it.tracks.size }
        AlbumSortOption.RECENT -> list.sortedByDescending { it.tracks.maxOfOrNull { track -> track.downloadedAtMillis } ?: 0L }
    } } }
    val inSongs = tab == "Titres" || opened != null
    val songKeys = remember(songs) { songs.map { it.id } }
    val deletion = rememberTvDeletion(songKeys)
    val closedRow = remember { FocusRequester() }
    LaunchedEffect(opened) {
        if (opened != null || closed == null) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        closedRow.requestFocus()
        closed = null
    }
    val places = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TvHeading(artist?.name ?: album?.title ?: tr("Téléchargements"))
        Text(
            if (opened != null) tvCount(songs.size, "titre") else "${tvCount(tracks.size, "titre")} · ${Formatter.formatFileSize(context, bytes ?: 0L)}",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (opened == null) TvPillRow(tvChoices(listOf("Titres", "Artistes", "Albums"), tab, { tr(it) }) { tab = it })
        places.SaveableStateProvider(opened ?: tab) {
            LazyColumn(Modifier.weight(1f).focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = TvPageRows) {
                if (opened == null && transfers.isNotEmpty()) {
                    item("active_title") { TvHeading(tr("Téléchargements en cours")) }
                    items(transfers, key = { "active:$it" }) { key ->
                        active.value[key]?.let { transfer ->
                            val progress = if (transfer.error != null) tr("Échec") else if (transfer.isWaitingForConnection) tr("En attente du réseau") else "${transfer.progressPercent}%"
                            TvSettingRow(transfer.title, tr("{0} · Annuler", progress), { viewModel.cancelDownload(key) })
                        }
                    }
                    if (transfers.size > 1) item("cancel_all") { TvButton(tr("Tout annuler"), viewModel::cancelAllDownloads) }
                }
                item("actions") {
                    val play = if (!inSongs || songs.isEmpty()) emptyList<TvOption>() else listOf(
                        tvAction(tr("Tout lire")) { viewModel.playTracks(songs); onNavigate("tv_player") },
                        tvAction(tr("Aléatoire")) { viewModel.playTracks(songs, startShuffled = true); onNavigate("tv_player") },
                    )
                    val filters = if (!inSongs) emptyList<TvOption>() else listOf(
                        TvOption(tr("Sans perte uniquement"), losslessOnly) { losslessOnly = !losslessOnly },
                        TvOption(tr("Avec paroles"), lyricsOnly) { lyricsOnly = !lyricsOnly },
                    )
                    val pages = if (opened != null) emptyList<TvOption>() else listOf(
                        tvAction(tr("Réglages de téléchargement")) { options = true },
                        tvAction(tr("Stockage")) { onNavigate(Screen.Storage.route) },
                    )
                    TvPillRow(play + tvAction(tr("Trier")) { sorting = true } + filters + pages)
                }
                item("search") { TvTextField(query, { query = it }, tr("Rechercher dans les téléchargements"), icon = Icons.Rounded.Search) }
                val empty = if (inSongs) songs.isEmpty() else if (tab == "Artistes") orderedArtists.isEmpty() else orderedAlbums.isEmpty()
                if (empty) item("empty") {
                    when {
                        tracks.isEmpty() && !settled -> TvLoading(tr("Chargement des téléchargements"))
                        tracks.isEmpty() -> TvMessage(tr("Pas encore de téléchargement. Maintiens OK sur un titre pour le télécharger. S'il manque des fichiers, autorise « Musique sur cette télé » dans Paramètres › Appli › Autorisations."))
                        else -> TvMessage(tr("Rien ne correspond ici."))
                    }
                }
                when {
                    inSongs -> items(songs, key = { it.id }) { track ->
                        TvTrackRow(track.title, "${track.artist} · ${track.formatBadge}", track.artworkUrl, {
                            viewModel.playTrack(track, songs); onNavigate("tv_player")
                        }, deletion.mark(track.id), onHold = { selected = track })
                    }
                    tab == "Artistes" -> items(orderedArtists, key = { "artist:${it.name}" }) { item ->
                        val key = "artist:${item.name}"
                        TvTrackRow(item.name, "${tvCount(item.tracks.size, "titre")} · ${tvCount(item.albumCount, "album")}", item.artworkUrl, { opened = key }, if (key == closed) Modifier.focusRequester(closedRow) else Modifier)
                    }
                    // Two albums can share their name and artist, so the place in the list is the key.
                    else -> itemsIndexed(orderedAlbums, key = { index, _ -> "album:$index" }) { _, item ->
                        val key = "album:${item.title}|${item.artist}"
                        TvTrackRow(item.title, "${item.artist} · ${tvCount(item.tracks.size, "titre")}", item.artworkUrl, { opened = key }, if (key == closed) Modifier.focusRequester(closedRow) else Modifier)
                    }
                }
            }
        }
    }
    if (sorting) TvOptionsDialog(tr("Trier par"), when {
        inSongs -> tvChoices(SongSortOption.entries, songSort, { tvFr(it.label) }) { viewModel.setSongSort(it) }
        tab == "Artistes" -> tvChoices(ArtistSortOption.entries, artistSort, { tvFr(it.label) }) { viewModel.setArtistSort(it) }
        else -> tvChoices(AlbumSortOption.entries, albumSort, { tvFr(it.label) }) { viewModel.setAlbumSort(it) }
    }) { sorting = false }
    selected?.let { track -> TvPlayerDialog(track.title, { selected = null }) {
        val wide = Modifier.fillMaxWidth()
        item { TvButton(tr("Lire ensuite"), { selected = null; viewModel.playNext(track) }, wide) }
        item { TvButton(tr("Ajouter à la file d'attente"), { selected = null; viewModel.addToQueue(track) }, wide) }
        item { TvButton(tr("Ajouter à une playlist"), { selected = null; addToPlaylist(track.toPlayableTrack()) }, wide) }
        item { TvButton(tr("Supprimer le fichier"), {
            selected = null
            ask = TvAsk(tr("Supprimer « {0} » ?", track.title), tr("Le fichier de musique sera supprimé de cette télé."), tr("Supprimer")) { deletion.start(songKeys, track.id); viewModel.deleteTrack(track) }
        }, wide) }
        item { TvButton(tr("Oublier, mais garder le fichier"), {
            selected = null
            ask = TvAsk(tr("Oublier « {0} » ?", track.title), tr("Le fichier reste sur cette télé, mais quitte cette liste."), tr("Oublier")) { deletion.start(songKeys, track.id); viewModel.deleteHistoryRecordOnly(track) }
        }, wide) }
    } }
}

@Composable
private fun TvDownloadOptions(viewModel: DownloadsViewModel, working: String?, onMessage: (String) -> Unit, onClear: (deleteFiles: Boolean) -> Unit) {
    val context = LocalContext.current
    val lyrics by viewModel.downloadLyrics.collectAsStateWithLifecycle()
    val folder by viewModel.downloadFolder.collectAsStateWithLifecycle()
    val tree by viewModel.downloadTreeUri.collectAsStateWithLifecycle()
    val structure by viewModel.downloadStructure.collectAsStateWithLifecycle()
    val albumArtist by viewModel.useAlbumArtistForFolders.collectAsStateWithLifecycle()
    val primaryArtist by viewModel.primaryArtistOnly.collectAsStateWithLifecycle()
    var name by remember(folder) { mutableStateOf(folder) }
    val location = rememberLauncherForActivityResult(PersistableOpenDocumentTree()) { uri ->
        if (uri != null) {
            if (SafTreeFiles.takePersistedAccess(context, uri)) viewModel.setDownloadTreeUri(uri.toString())
            else onMessage(tr("La télé n'a pas autorisé ce dossier. Choisis-en un autre."))
        }
    }
    // Asks the system, so not on every redraw.
    val place = remember(tree, folder) { viewModel.describeCustomLocation() ?: "Music/$folder" }
    val titles = DownloadFolderStructure.entries.associateWith { stringResource(it.titleRes) }
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = TvPageRows) {
        item("title") { TvHeading(tr("Réglages de téléchargement")) }
        if (working != null) item("working") { TvWorkLine(working) }
        item("lyrics") { TvPreferenceRow(tvToggle(tr("Télécharger aussi les paroles"), lyrics) { viewModel.setDownloadLyrics(it) }) }
        item("folders") { TvHeading(tr("Dossiers")) }
        item("location") {
            TvPreferenceRow(tvLink(tr("Enregistrer la musique dans"), place) {
                runCatching { location.launch(null) }.onFailure { onMessage(tr(TV_NO_FILE_APP)) }
            })
        }
        if (tree.isNotBlank()) item("reset_location") { TvPreferenceRow(tvLink(tr("Revenir au dossier Musique")) { viewModel.clearDownloadTreeUri() }) }
        item("folder") { TvTextField(name, { name = it }, tr("Nom du dossier"), onDone = { if (name.isNotBlank()) viewModel.setDownloadFolder(name) }) }
        if (name != folder && name.isNotBlank()) item("save_folder") { TvButton(tr("Enregistrer le nom du dossier"), { viewModel.setDownloadFolder(name) }) }
        item("structure") { TvPreferenceRow(tvChoice(tr("Ranger les fichiers dans"), structure, DownloadFolderStructure.entries, { titles.getValue(it) }) { viewModel.setDownloadStructure(it) }) }
        item("album_artist") { TvPreferenceRow(tvToggle(tr("Nommer les dossiers d'après l'artiste de l'album"), albumArtist) { viewModel.setUseAlbumArtistForFolders(it) }) }
        item("primary_artist") { TvPreferenceRow(tvToggle(tr("Garder seulement le premier artiste"), primaryArtist) { viewModel.setPrimaryArtistOnly(it) }) }
        item("clear") { TvHeading(tr("Effacer")) }
        item("clear_history") { TvPreferenceRow(tvLink(tr("Oublier tous les téléchargements"), hint = tr("Garde les fichiers de musique.")) { onClear(false) }) }
        item("clear_files") { TvPreferenceRow(tvLink(tr("Supprimer tous les téléchargements"), hint = tr("Supprime les fichiers de musique.")) { onClear(true) }) }
    }
}

@Composable
internal fun TvStorageScreen(onNavigate: (String) -> Unit, viewModel: StorageViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<TvAsk?>(null) }
    fun size(bytes: Long): String = Formatter.formatFileSize(context, bytes)
    fun start(label: String, job: () -> Unit) { if (working == null) { working = label; job() } }
    TvStorageEvents(viewModel) { working = null; message = it }
    LaunchedEffect(viewModel) { viewModel.refreshCacheUsage() }
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = TvPageRows) {
        item("title") { TvHeading(tr("Stockage")) }
        item("working") { working?.let { TvWorkLine(it) } }
        item("cache") { TvHeading(tr("Fichiers temporaires")) }
        item("limit") {
            TvPreferenceRow(tvChoice(tr("Espace maximum"), state.cacheLimitMb, listOf(128, 192, 256, 320, 512, 768, 1024, 1536, 2048, 3072, 4000), { "$it MB" }, tr("Les pochettes et les titres écoutés sont gardés ici pour s'ouvrir plus vite.")) { viewModel.setCacheLimit(it) })
        }
        item("clear") {
            val cleared = if (state.lastCacheClearAtEpochMs <= 0L) "" else
                tr(" · Dernier nettoyage le {0}, {1} libérés", java.text.DateFormat.getDateInstance().format(java.util.Date(state.lastCacheClearAtEpochMs)), size(state.lastCacheClearFreedBytes))
            TvPreferenceRow(tvLink(tr("Effacer les fichiers temporaires"), size(state.cacheBytes), tr("Pochettes {0} · Titres {1}{2}", size(state.artworkCacheBytes), size(state.streamedAudioCacheBytes), cleared)) {
                ask = TvAsk(tr("Effacer les fichiers temporaires ?"), tr("Ta musique téléchargée est gardée."), tr("Effacer")) { start(tr("Nettoyage…"), viewModel::clearCache) }
            })
        }
        item("downloads_title") { TvHeading(tr("Téléchargements")) }
        item("downloads") { TvPreferenceRow(tvLink(tr("Musique téléchargée"), "${tvCount(state.downloadCount, "titre")} · ${size(state.downloadBytes)}") { onNavigate(Screen.Downloads.route) }) }
        if (state.downloadCount > 0) item("delete") {
            TvPreferenceRow(tvLink(tr("Supprimer la musique téléchargée")) {
                ask = TvAsk(tr("Supprimer toute la musique téléchargée ?"), tr("Cela supprime {0} de cette télé.", tvCount(state.downloadCount, "titre")), tr("Tout supprimer")) { start(tr("Suppression…"), viewModel::deleteDownloadedMusic) }
            })
        }
    }
    ask?.let { TvAskDialog(it) { ask = null } }
    message?.let { TvNoticeDialog(it) { message = null } }
}

@Composable
internal fun TvModulesScreen(@Suppress("UNUSED_PARAMETER") onNavigate: (String) -> Unit, viewModel: ModulesViewModel = hiltViewModel()) {
    val modules by viewModel.modules.collectAsStateWithLifecycle()
    val addons by viewModel.httpAddons.collectAsStateWithLifecycle()
    val health by viewModel.addonHealthMap.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    var managing by remember { mutableStateOf<String?>(null) }
    // The addon whose address is being typed; blank for a new one.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var url by rememberSaveable { mutableStateOf("") }
    var phone by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<TvAsk?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) viewModel.install(uri) }
    LaunchedEffect(addons.filter { it.enabled }.map { it.id }) { viewModel.refreshAddonStatuses() }
    val keys = addons.map { "addon:${it.id}" } + modules.map { "module:${it.manifest.id}" }
    val deletion = rememberTvDeletion(keys)
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = TvPageRows) {
        item("title") { TvHeading(tr("Extensions")) }
        item("about") { Text(tr("Les extensions donnent à Wasaby plus d'endroits où trouver des titres."), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item("busy") { if (busy) TvWorkLine(tr("En cours…")) }
        item("phone") { TvPreferenceRow(tvLink(tr("Ajouter depuis ton téléphone"), hint = tr("Scanne un QR code et colle toutes tes extensions d'un coup.")) { if (!busy) phone = true }) }
        item("add") { TvPreferenceRow(tvLink(tr("Ajouter une extension par son adresse")) { if (!busy) { url = ""; editing = "" } }) }
        item("install") {
            TvPreferenceRow(tvLink(tr("Installer une extension depuis un fichier")) {
                if (!busy) runCatching { picker.launch(arrayOf("*/*")) }.onFailure { message = tr(TV_NO_FILE_APP) }
            })
        }
        if (addons.isEmpty() && modules.isEmpty()) item("none") { TvMessage(tr("Pas encore d'extension.")) }
        else item("installed") { TvHeading(tr("Tes extensions")) }
        items(addons, key = { "addon:${it.id}" }) { addon ->
            TvPreferenceRow(tvLink(addon.name.ifBlank { addon.url }, tvAddonStatus(addon.enabled, health[addon.id])) { managing = "addon:${addon.id}" }, deletion.mark("addon:${addon.id}"))
        }
        items(modules, key = { "module:${it.manifest.id}" }) { module ->
            TvPreferenceRow(
                tvLink(module.manifest.name.ifBlank { module.manifest.id }, tvAddonStatus(module.enabled, null)) { managing = "module:${module.manifest.id}" },
                deletion.mark("module:${module.manifest.id}"),
            )
        }
    }
    val close = { managing = null }
    val wide = Modifier.fillMaxWidth()
    addons.firstOrNull { "addon:${it.id}" == managing }?.let { addon ->
        val name = addon.name.ifBlank { addon.url }
        val problem = when (val result = health[addon.id]) {
            is AddonHealth.Rejected -> result.reason
            is AddonHealth.Unreachable -> result.reason
            else -> null
        }
        TvPlayerDialog(name, close) {
            item { TvButton(if (addon.enabled) tr("Désactiver") else tr("Activer"), { viewModel.toggleAddon(addon.id, !addon.enabled); close() }, wide) }
            item { TvButton(tr("Tester la connexion"), { if (!busy) viewModel.testAddon(addon.id); close() }, wide) }
            item { TvButton(tr("Changer l'adresse"), { url = addon.url; editing = addon.id; close() }, wide) }
            item { TvButton(tr("Retirer"), {
                close()
                ask = TvAsk(tr("Retirer {0} ?", name), null, tr("Retirer")) { deletion.start(keys, "addon:${addon.id}"); viewModel.removeAddon(addon.id) }
            }, wide) }
            item { Text(listOfNotNull(addon.url, problem).joinToString("\n\n"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
        }
    }
    modules.firstOrNull { "module:${it.manifest.id}" == managing }?.let { module ->
        val manifest = module.manifest
        val name = manifest.name.ifBlank { manifest.id }
        TvPlayerDialog(name, close) {
            item { TvButton(if (module.enabled) tr("Désactiver") else tr("Activer"), { viewModel.setEnabled(manifest.id, !module.enabled); close() }, wide) }
            item { TvButton(tr("Retirer"), {
                close()
                ask = TvAsk(tr("Retirer {0} ?", name), null, tr("Retirer")) { deletion.start(keys, "module:${manifest.id}"); viewModel.remove(manifest.id) }
            }, wide) }
            item { Text(tr("Version {0} · {1}\n\n{2}", manifest.version, manifest.author, manifest.description), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
        }
    }
    if (phone) TvPhoneAddonsDialog({ phone = false }) { phone = false; viewModel.saveAddons(it) }
    editing?.let { id ->
        val save = {
            if (url.isNotBlank() && !busy) {
                viewModel.saveAddon(id.ifBlank { null }, url)
                editing = null
            }
        }
        TvPlayerDialog(if (id.isBlank()) tr("Nouvelle extension") else tr("Adresse de l'extension"), { editing = null }) {
            item { TvTextField(url, { url = it }, tr("Adresse de l'extension"), onDone = save) }
            item { TvButton(tr("Enregistrer"), save, wide) }
        }
    }
    ask?.let { TvAskDialog(it) { ask = null } }
    (notice ?: message)?.let { TvNoticeDialog(it) { viewModel.clearNotice(); message = null } }
}

// Never "On" or "Off": a row shows those as a switch, and these open a panel.
private fun tvAddonStatus(enabled: Boolean, health: AddonHealth?): String = when {
    !enabled -> tr("Désactivée")
    health is AddonHealth.Ok -> tr("Connecté")
    health is AddonHealth.Rejected -> tr("Refusé")
    health is AddonHealth.Unreachable -> tr("Pas de réponse")
    else -> tr("Utilisée")
}

@Composable
internal fun TvJamScreen(onNavigate: (String) -> Unit, initialCode: String? = null, viewModel: LastWaveJamViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val chats by viewModel.chatMessages.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val cooldown by viewModel.cooldownUntilMs.collectAsStateWithLifecycle()
    val counts by viewModel.roomCounts.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current
    var section by rememberSaveable { mutableStateOf("Lecteur") }
    var chatInput by rememberSaveable { mutableStateOf("") }
    var roomInput by rememberSaveable { mutableStateOf(initialCode.orEmpty()) }
    // Coming back to this page must not join again a room the viewer has left.
    var invited by rememberSaveable { mutableStateOf(!initialCode.isNullOrBlank()) }
    var reply by remember { mutableStateOf<ChatMessagePayload?>(null) }
    var selectedChat by remember { mutableStateOf<ChatMessagePayload?>(null) }
    var managing by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val join: (String) -> Unit = { code ->
        if (code.isBlank()) message = tr("Saisis d'abord un code de salon ou un lien d'invitation.")
        else {
            viewModel.setPendingCode(code)
            viewModel.joinJamSession(code)
        }
    }
    LaunchedEffect(Unit) {
        if (invited) { invited = false; join(parseJamCode(initialCode.orEmpty())) }
    }
    LaunchedEffect(state.isConnected, lifecycle) {
        if (!state.isConnected) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.refreshRoomCounts()
                delay(15_000L)
            }
        }
    }
    val send = {
        if (chatInput.isNotBlank()) {
            viewModel.sendChat(chatInput, reply?.id)
            chatInput = ""
            reply = null
        }
    }
    val canControl = state.isHost || state.roomMode == JamProtocolConstants.MODE_COLLABORATIVE
    val modes = listOf(JamProtocolConstants.MODE_COLLABORATIVE, JamProtocolConstants.MODE_HOST_ONLY)
    val modeLabel: (String) -> String = { if (it == JamProtocolConstants.MODE_COLLABORATIVE) tr("Tout le monde") else tr("Seulement l'hôte") }
    // Newest first, so a new message is in view without scrolling.
    val messages = remember(chats) { chats.asReversed() }
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = TvPageRows) {
        item("title") { TvHeading(if (state.isConnected) state.roomName.ifBlank { tr("Salon {0}", state.roomCode) } else tr("Écouter ensemble")) }
        state.errorMessage?.let { error -> item("error") { Text(error, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error) } }
        if (state.isConnecting) {
            item("connecting") { TvWorkLine(tr("Connexion au salon…")) }
            item("cancel") { TvButton(tr("Annuler"), viewModel::leaveSession) }
        } else if (!state.isConnected) {
            item("about") { Text(tr("Écoute les mêmes titres en même temps que d'autres personnes."), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item("stations") {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    JamStations.forEach { station ->
                        TvAction(station.title, { join(station.code) }, Modifier.weight(1f).heightIn(min = 104.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(station.title, style = MaterialTheme.typography.titleLarge)
                                Text(counts[station.code]?.let { tr("{0} en écoute", it) } ?: tr("Toujours ouvert"), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            item("name") { TvTextField(state.pendingDisplayName, viewModel::setPendingDisplayName, tr("Ton nom dans le salon")) }
            item("join_title") { TvHeading(tr("Rejoindre un salon")) }
            item("code") { TvTextField(roomInput, { roomInput = it }, tr("Code du salon ou lien d'invitation"), onDone = { join(parseJamCode(roomInput)) }) }
            item("join") { TvButton(tr("Rejoindre"), { join(parseJamCode(roomInput)) }) }
            item("create_title") { TvHeading(tr("Créer ton propre salon")) }
            item("modes") { TvPreferenceRow(tvChoice(tr("Qui contrôle la musique"), state.roomMode, modes, modeLabel) { viewModel.setPendingRoomMode(it) }) }
            item("create") { TvButton(tr("Créer un salon"), { viewModel.startJamSession() }) }
        } else {
            item("room") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    if (!state.isRadio) Text(tr("Code du salon : {0}", state.roomCode), style = MaterialTheme.typography.titleLarge)
                    TvButton(tr("Quitter le salon"), viewModel::leaveSession)
                }
            }
            item("sections") { TvPillRow(tvChoices(listOf("Lecteur", "Discussion", "Participants", "File d'attente"), section, { tr(it) }) { section = it }) }
            when (section) {
                "Lecteur" -> {
                    val playing = state.currentTrackTitle.isNotBlank()
                    item("track") {
                        TvTrackRow(state.currentTrackTitle.ifBlank { tr("Rien en lecture") }, state.currentTrackArtist.ifBlank { tr("Appuie sur OK pour trouver de la musique") }, state.currentArtworkUrl, {
                            onNavigate(if (playing) "tv_player" else Screen.Search.createRoute())
                        })
                    }
                    if (canControl) item("controls") {
                        TvPillRow(listOf(
                            tvAction(tr("Précédent")) { viewModel.skipPrevious() },
                            tvAction(if (state.isPlaying) tr("Pause") else tr("Lire")) { viewModel.togglePlayback() },
                            tvAction(tr("Suivant")) { viewModel.skipNext() },
                            tvAction(tr("Reculer de 10 s")) { viewModel.seekTo((viewModel.progress.value.positionMs - 10_000L).coerceAtLeast(0L)) },
                            tvAction(tr("Avancer de 10 s")) {
                                val progress = viewModel.progress.value
                                val target = progress.positionMs + 10_000L
                                viewModel.seekTo(if (progress.durationMs > 0) target.coerceAtMost(progress.durationMs) else target)
                            },
                        ))
                    } else item("host_only") { Text(tr("L'hôte contrôle la musique."), style = MaterialTheme.typography.bodyLarge) }
                    if (cooldown > 0L) item("cooldown") {
                        Text(tr("Quelqu'un vient de changer de titre. Pause et Suivant remarchent à {0}.", java.text.DateFormat.getTimeInstance().format(java.util.Date(cooldown))), style = MaterialTheme.typography.bodyLarge)
                    }
                    if (state.isHost && !state.isRadio) item("modes") {
                        TvPreferenceRow(tvChoice(tr("Qui contrôle la musique"), state.roomMode, modes, modeLabel) { viewModel.changeActiveRoomMode(it) })
                    }
                    item("find") { TvButton(tr("Trouver de la musique"), { onNavigate(Screen.Search.createRoute()) }) }
                }
                "Discussion" -> {
                    reply?.let { target -> item("reply") { TvPreferenceRow(tvLink(tr("Réponse à {0}", target.userName), tr("Annuler"), target.text) { reply = null }) } }
                    item("input") { TvTextField(chatInput, { chatInput = it }, tr("Message"), onDone = send) }
                    item("send") { TvButton(tr("Envoyer"), send) }
                    if (messages.isEmpty()) item("empty_chat") { TvMessage(tr("Pas encore de message.")) }
                    itemsIndexed(messages, key = { index, _ -> "chat:$index" }) { index, chat ->
                        TvAction("chat:$index", { selectedChat = chat }, Modifier.fillMaxWidth(), focusScale = 1.015f, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                                Text(chat.userName, style = MaterialTheme.typography.labelLarge)
                                Text(chat.text, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                "Participants" -> itemsIndexed(state.participants, key = { index, _ -> "person:$index" }) { _, person ->
                    val role = when { person.isCoHost -> tr("Second hôte"); person.isHost -> tr("Hôte"); else -> "" }
                    TvSettingRow(person.name + if (person.userId == state.myUserId) tr(" (toi)") else "", role, {
                        if (state.isMainHost && person.userId != state.myUserId) managing = person.userId
                    })
                }
                "File d'attente" -> {
                    if (state.queue.isEmpty()) item("empty_queue") { TvMessage(tr("Rien à suivre.")) }
                    itemsIndexed(state.queue, key = { index, _ -> "queue:$index" }) { _, track ->
                        TvTrackRow(track.title, track.artist, track.artworkUrl, { onNavigate("tv_player") })
                    }
                }
            }
        }
    }
    selectedChat?.let { chat -> TvPlayerDialog(chat.userName, { selectedChat = null }) {
        item { TvButton(tr("Répondre"), { reply = chat; selectedChat = null }, Modifier.fillMaxWidth()) }
        item { Text(chat.text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge) }
    } }
    state.participants.firstOrNull { it.userId == managing }?.let { person ->
        val label = when {
            state.isRadio -> tr("Lui donner le contrôle du salon")
            person.isCoHost -> tr("Lui retirer le rôle d'hôte")
            state.coHostId.isEmpty() -> tr("En faire aussi un hôte")
            else -> tr("Il y a déjà un second hôte")
        }
        TvPlayerDialog(person.name, { managing = null }) {
            item {
                TvButton(label, {
                    when {
                        state.isRadio -> viewModel.makeAdmin(person.userId)
                        person.isCoHost -> viewModel.revokeHost(person.userId)
                        state.coHostId.isEmpty() -> viewModel.grantHost(person.userId)
                    }
                    managing = null
                }, Modifier.fillMaxWidth())
            }
        }
    }
    notice?.let { TvNoticeDialog(it.message, viewModel::clearNotice) }
    message?.let { TvNoticeDialog(it) { message = null } }
}

/** Reports how clearing or deleting ended, also when the viewer says no to the TV's own question. */
@Composable
private fun TvStorageEvents(viewModel: StorageViewModel, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val message by rememberUpdatedState(onMessage)
    var pending by remember { mutableStateOf<List<DownloadedTrackEntity>?>(null) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val approved = result.resultCode == Activity.RESULT_OK
        pending?.let { viewModel.onDeleteDownloadedMusicConsentResult(it, approved) }
        pending = null
        if (!approved) message(tr("Les fichiers restants ont été gardés."))
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event -> when (event) {
            is StorageViewModel.Event.Message -> message(context.getString(event.stringRes))
            is StorageViewModel.Event.DeleteConsentRequired -> {
                pending = event.tracks
                runCatching { consent.launch(IntentSenderRequest.Builder(event.request).build()) }.onFailure {
                    pending = null; message(tr("La télé n'a pas pu demander l'autorisation de supprimer. Les fichiers restants ont été gardés."))
                }
            }
        } }
    }
}
