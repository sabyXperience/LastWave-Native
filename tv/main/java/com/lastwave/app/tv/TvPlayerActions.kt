package com.lastwave.app.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.playback.MediaType
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.playback.isLocalTrack
import com.lastwave.app.ui.common.ArtworkViewModel
import com.lastwave.app.ui.common.DownloadMenuViewModel
import com.lastwave.app.ui.common.GenreRowViewModel
import com.lastwave.app.ui.common.LocalArtworkViewModel
import com.lastwave.app.ui.common.RecommendationExclusionMenuViewModel
import com.lastwave.app.ui.common.StartMixMenuViewModel
import com.lastwave.app.ui.common.TrackDownloadStatus
import com.lastwave.app.ui.player.PlayerViewModel
import kotlinx.coroutines.CancellationException

@Composable
fun TvTrackActions(
    track: PlayableTrack,
    onDismiss: () -> Unit,
    viewModel: PlayerViewModel = LocalTvPlayerViewModel.current ?: hiltViewModel(),
) {
    val extras: TvPlayerViewModel = hiltViewModel()
    val mixes: StartMixMenuViewModel = hiltViewModel()
    val genres: GenreRowViewModel = hiltViewModel()
    val exclusions: RecommendationExclusionMenuViewModel = hiltViewModel()
    val downloadMenu: DownloadMenuViewModel = hiltViewModel()
    val artwork: ArtworkViewModel = LocalArtworkViewModel.current ?: hiltViewModel()
    val context = LocalContext.current
    val keys by extras.likedKeys.collectAsStateWithLifecycle()
    val downloads by extras.downloadProgress.collectAsStateWithLifecycle()
    val download = downloads.values.firstOrNull { it.title == track.title && it.artist == track.artist }
    var addToPlaylist by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var timer by remember { mutableStateOf(false) }
    var customMinutes by remember { mutableStateOf("") }
    var genre by remember(track) { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var downloadStatus by remember(track) { mutableStateOf(TrackDownloadStatus.NOT_DOWNLOADED) }
    val song = track.mediaType == MediaType.SONG
    LaunchedEffect(track, song) {
        if (song) {
            genre = try { genres.resolve(track.title, track.artist).takeUnless { it.isBlank() || it.equals("unknown", true) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        }
    }
    LaunchedEffect(track, downloads) {
        downloadStatus = try { downloadMenu.checkStatus(track.title, track.artist) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { TrackDownloadStatus.NOT_DOWNLOADED }
    }
    fun download(quality: Int?) {
        downloadMenu.download(track.title, track.artist, track.album, track.artworkUrl, videoId = track.videoId, durationMs = track.durationMs, qualityOverride = quality)
        onDismiss()
    }
    TvPlayerDialog(track.title, onDismiss) {
        item { Text(track.artist, style = MaterialTheme.typography.titleMedium) }
        status?.let { item { Text(it, style = MaterialTheme.typography.bodyLarge) } }
        item { TvButton(tr("Lire maintenant"), { viewModel.player.play(track); onDismiss() }, Modifier.fillMaxWidth(), Icons.Rounded.PlayArrow) }
        if (song) item { TvButton(tr("Lancer un mix avec ce titre"), { mixes.startMix(track); onDismiss() }, Modifier.fillMaxWidth(), Icons.Rounded.AutoAwesome) }
        item { TvButton(tr("Lire ensuite"), { viewModel.player.playNext(track); onDismiss() }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.PlaylistPlay) }
        item { TvButton(tr("Ajouter à la file d'attente"), { viewModel.player.addToQueue(track); onDismiss() }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.QueueMusic) }
        item { TvButton(if (extras.isLiked(track, keys)) tr("Ne plus aimer") else tr("J'aime"), { viewModel.toggleLiked(track); onDismiss() }, Modifier.fillMaxWidth(), Icons.Rounded.Favorite) }
        item { TvButton(tr("Ajouter à une playlist"), { addToPlaylist = true }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.PlaylistAdd) }
        if (!track.isLocalTrack()) {
            if (download != null && !download.isFinished && download.error == null) {
                item { Text(tr("Téléchargement {0} %", download.progressPercent), style = MaterialTheme.typography.bodyLarge) }
                item { TvButton(tr("Annuler le téléchargement"), { extras.cancelDownload(track); onDismiss() }, Modifier.fillMaxWidth(), Icons.Rounded.Close) }
            } else if (downloadStatus == TrackDownloadStatus.DOWNLOADED) {
                item { Text(tr("Téléchargé"), style = MaterialTheme.typography.bodyLarge) }
            } else {
                item { TvButton(tr("Qualité de téléchargement"), { quality = true }, Modifier.fillMaxWidth(), Icons.Rounded.Download) }
            }
        }
        if (track.artist.isNotBlank()) item { TvButton(tr("Voir l'artiste"), { viewModel.openArtist(track.artist); onDismiss() }, Modifier.fillMaxWidth(), Icons.Rounded.Person) }
        if (song) item { TvButton(tr("Voir l'album"), { viewModel.openAlbum(track.album?.takeIf(String::isNotBlank) ?: track.title, track.artist); onDismiss() }, Modifier.fillMaxWidth(), Icons.Rounded.Album) }
        genre?.let { value -> item { TvButton(tr("Explorer le genre : {0}", value), { viewModel.genreExplorer.explore(value); onDismiss() }, Modifier.fillMaxWidth(), Icons.Rounded.Category) } }
        if (song && !track.isLocalTrack()) item {
            TvButton(tr("Ne plus recommander ce titre"), { exclusions.exclude(track); onDismiss() }, Modifier.fillMaxWidth(), Icons.Rounded.Block)
        }
        item { TvButton(tr("Actualiser la pochette"), { artwork.refresh(track.title, track.artist); status = tr("Actualisation de la pochette…") }, Modifier.fillMaxWidth(), Icons.Rounded.Refresh) }
        item { TvButton(tr("Détails audio et informations"), { details = true }, Modifier.fillMaxWidth(), Icons.Rounded.Info) }
        item { TvButton(tr("Minuterie de sommeil"), { timer = true }, Modifier.fillMaxWidth(), Icons.Rounded.Bedtime) }
    }
    if (quality) TvPlayerDialog(tr("Qualité de téléchargement"), { quality = false }) {
        item { TvButton(tr("Utiliser les réglages de téléchargement"), { download(null) }, Modifier.fillMaxWidth()) }
        listOf(
            LosslessMusicApi.QUALITY_DOLBY_ATMOS to "Dolby Atmos",
            LosslessMusicApi.QUALITY_MAX_HI_RES to tr("Hi-Res · 24 bits / 192 kHz"),
            LosslessMusicApi.QUALITY_HI_RES_96 to tr("Hi-Res · 24 bits / 96 kHz"),
            LosslessMusicApi.QUALITY_CD_LOSSLESS to tr("CD sans perte"),
            LosslessMusicApi.QUALITY_MP3_320 to tr("Standard · 320 kbit/s"),
            LosslessMusicApi.QUALITY_DATA_SAVER to tr("Économie de données"),
            LosslessMusicApi.QUALITY_YOUTUBE to "YouTube Music",
        ).forEach { (tier, label) ->
            item { TvButton(label, { download(tier) }, Modifier.fillMaxWidth()) }
        }
    }
    if (addToPlaylist) TvAddToPlaylistDialog(track, { addToPlaylist = false }, viewModel)
    if (details) TvPlayerTrackDetailsDialog(track, { details = false })
    if (timer) TvPlayerDialog(tr("Minuterie de sommeil"), { timer = false }) {
        listOf(0, 15, 30, 60).forEach { minutes -> item {
            TvButton(if (minutes == 0) tr("Annuler la minuterie") else "$minutes minutes", { viewModel.player.setSleepTimerMinutes(minutes); timer = false }, Modifier.fillMaxWidth())
        } }
        item {
            TvButton(tr("Fin du titre"), { viewModel.player.setSleepTimerEndOfTrack(); timer = false }, Modifier.fillMaxWidth())
        }
        item { TvTextField(customMinutes, { customMinutes = it }, tr("Nombre de minutes"), number = true) }
        val minutes = customMinutes.toIntOrNull()?.takeIf { it > 0 }
        if (minutes != null) item { TvButton(tr("Régler sur {0} minutes", minutes), { viewModel.player.setSleepTimerMinutes(minutes); timer = false }, Modifier.fillMaxWidth()) }
    }
}

@Composable
fun TvAddToPlaylistDialog(
    track: PlayableTrack,
    onDismiss: () -> Unit,
    viewModel: PlayerViewModel = LocalTvPlayerViewModel.current ?: hiltViewModel(),
) {
    val playlists by viewModel.customPlaylists.collectAsStateWithLifecycle()
    val offline by viewModel.offlinePlaylists.collectAsStateWithLifecycle()
    var title by remember { mutableStateOf("") }
    LaunchedEffect(viewModel) { viewModel.prepareCustomPlaylists() }
    val first = remember { FocusRequester() }
    val shown = if (track.isLocalTrack()) offline.size else playlists.size
    LaunchedEffect(shown > 0) {
        // Playlists that arrive late push the name field down, and the focus with it.
        if (shown == 0 || title.isNotEmpty()) return@LaunchedEffect
        repeat(3) { withFrameNanos { } }
        first.requestFocus()
    }
    TvPlayerDialog(tr("Ajouter à une playlist"), onDismiss) {
        if (track.isLocalTrack()) {
            items(offline, key = { it.id }) { playlist ->
                TvButton(playlist.name, {
                    viewModel.addToOfflinePlaylists(setOf(playlist.id), track)
                    onDismiss()
                }, (if (playlist === offline.first()) Modifier.focusRequester(first) else Modifier).fillMaxWidth())
            }
        } else {
            items(playlists, key = { it.id }) { playlist ->
                TvButton(playlist.title, {
                    // Native repository keeps its duplicate policy; selecting a playlist never silently permits duplicates.
                    viewModel.addToPlaylists(setOf(playlist.id), emptySet(), track)
                    onDismiss()
                }, (if (playlist === playlists.first()) Modifier.focusRequester(first) else Modifier).fillMaxWidth())
            }
        }
        if (playlists.isEmpty() && (!track.isLocalTrack() || offline.isEmpty())) {
            item { Text(tr("Crée une playlist ci-dessous pour garder ce titre."), style = MaterialTheme.typography.bodyLarge) }
        }
        item {
            TvTextField(title, { title = it }, tr("Nom de la nouvelle playlist"))
        }
        if (title.isNotBlank()) item {
            TvButton(tr("Créer la playlist et ajouter"), {
                if (track.isLocalTrack()) viewModel.createOfflinePlaylistAndAdd(title, track)
                else viewModel.createPlaylistAndAdd(title, track)
                onDismiss()
            }, Modifier.fillMaxWidth())
        }
    }
}

/** Options open as a panel on the right, so what they belong to stays in view. Back closes it.
 *  A list to choose from opens scrolled to [startIndex], the choice in use. */
@Composable
internal fun TvPlayerDialog(
    title: String,
    onDismiss: () -> Unit,
    startIndex: Int = 0,
    content: LazyListScope.() -> Unit,
) {
    val rows = rememberLazyListState((startIndex - 2).coerceAtLeast(0))
    val shown = remember { Animatable(0f) }
    val list = remember { FocusRequester() }
    val close = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().tvMediaKeys(), contentAlignment = Alignment.CenterEnd) {
            Surface(
                Modifier.width(440.dp).fillMaxHeight().graphicsLayer {
                    alpha = shown.value
                    translationX = (1f - shown.value) * 72.dp.toPx()
                }.onFocusChanged { hasFocus = it.hasFocus },
                shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.padding(start = 24.dp, end = 40.dp, top = 28.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TvIconButton(Icons.Rounded.Close, tr("Fermer"), onDismiss, Modifier.focusRequester(close), size = 48.dp)
                    }
                    LazyColumn(
                        Modifier.weight(1f).focusRequester(list).focusGroup(), rows,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp), content = content,
                    )
                }
            }
        }
        LaunchedEffect(Unit) { shown.animateTo(1f, tween(200, easing = LinearOutSlowInEasing)) }
        LaunchedEffect(hasFocus) {
            // Also when the focused row is replaced, as when a list has finished loading.
            if (hasFocus) return@LaunchedEffect
            // The rows exist one frame after the panel does.
            withFrameNanos { }
            withFrameNanos { }
            list.requestFocus()
            withFrameNanos { }
            if (!hasFocus) close.requestFocus()
        }
    }
}
