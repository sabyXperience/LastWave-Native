package com.lastwave.app.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.SleepTimerMode
import com.lastwave.app.playback.automix.api.DeckBlendTelemetry
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.ui.player.LyricsUiState
import com.lastwave.app.ui.player.PlayerViewModel
import com.lastwave.app.util.ArtistHelper
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private enum class TvPlayerPanelDialog { MORE, SONG, PLAYLIST, LYRICS, VIDEO, SLEEP }

@Composable
fun TvNowPlayingScreen(
    onNavigate: (String) -> Unit,
    viewModel: PlayerViewModel = LocalTvPlayerViewModel.current ?: hiltViewModel(),
) {
    val player = viewModel.player
    // The position already comes separately. The mix and the sleep timer tick too, and nothing on this page shows them.
    val stableState = remember(viewModel) {
        viewModel.fullPlayerState.map { it.copy(deckBlendTelemetry = DeckBlendTelemetry.IDLE, sleepTimerRemainingMs = null) }.distinctUntilChanged()
    }
    val state by stableState.collectAsStateWithLifecycle(initialValue = viewModel.fullPlayerState.value)
    val extras: TvPlayerViewModel = hiltViewModel()
    val keys by extras.likedKeys.collectAsStateWithLifecycle()
    val lyrics by viewModel.lyricsState.collectAsStateWithLifecycle()
    val lyricsUi = rememberTvLyricsState(viewModel, lyrics)
    val message by extras.message.collectAsStateWithLifecycle()
    var lyricsPanel by rememberSaveable { mutableStateOf<TvPanel?>(null) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<TvPlayerPanelDialog?>(null) }
    val track = state.current
    val lyricsShown = (lyrics as? LyricsUiState.Success)?.isInstrumental == false
    var hasLyrics by remember { mutableStateOf(lyricsShown || lyrics == LyricsUiState.Loading) }
    LaunchedEffect(lyrics) {
        // The next song's lyrics usually follow within a moment. Until then their place stays, so the page does not jump twice.
        if (lyrics == LyricsUiState.Loading) delay(3_000)
        hasLyrics = lyricsShown
    }
    val panel = when {
        track == null -> null
        showQueue -> TvPanel.QUEUE
        hasLyrics -> lyricsPanel
        else -> null
    }
    // A song's options stay with the song they were opened for, also when the next one starts.
    val subject = remember(dialog) { track }
    LaunchedEffect(track == null) { if (track == null) { dialog = null; showQueue = false } }
    // Nobody has pressed a key for a while: the queue and the menu stand still, so the picture takes over.
    val menu = LocalTvMenu.current
    val rests = LocalTvRests.current
    val restsBefore = remember { rests }
    LaunchedEffect(rests) { if (rests != restsBefore) { showQueue = false; menu.reached = false } }
    BackHandler(panel == TvPanel.QUEUE) { showQueue = false }
    BackHandler(panel == TvPanel.LYRICS_FULL) { lyricsPanel = TvPanel.LYRICS }
    TvPlayerLayout(
        state = state,
        progress = viewModel.progressState,
        liked = track != null && extras.isLiked(track, keys),
        panel = panel,
        notice = message,
        onSeek = player::seekTo,
        onControl = { control ->
            when (control) {
                TvControl.LIKE -> track?.let(viewModel::toggleLiked)
                TvControl.SHUFFLE -> player.toggleShuffle()
                TvControl.PREVIOUS -> player.previous()
                TvControl.PLAY -> player.togglePlayPause()
                TvControl.NEXT -> player.next()
                TvControl.REPEAT -> player.cycleRepeatMode()
                TvControl.LYRICS -> if (hasLyrics) { lyricsPanel = tvNextLyrics(panel); showQueue = false } else dialog = TvPlayerPanelDialog.LYRICS
                TvControl.QUEUE -> showQueue = !showQueue
                TvControl.SLEEP -> dialog = TvPlayerPanelDialog.SLEEP
                TvControl.MORE -> dialog = TvPlayerPanelDialog.MORE
                TvControl.ABOUT -> track?.let { onNavigate(Screen.ArtistDetail.createRoute(ArtistHelper.primaryArtist(it.artist), null)) }
                TvControl.RETRY -> player.resume()
                // The page darkens itself.
                TvControl.DARK -> Unit
            }
        },
    ) { shown ->
        if (shown == TvPanel.QUEUE) TvPlayerQueue(state, player) else TvPlayerLyrics(viewModel, lyricsUi, large = shown == TvPanel.LYRICS_FULL)
    }
    if (track == null || subject == null) return
    val close = { dialog = null }
    when (dialog) {
        TvPlayerPanelDialog.MORE -> TvPlayerMore(viewModel, onNavigate, { dialog = it }, close)
        TvPlayerPanelDialog.SONG -> TvTrackActions(subject, close, viewModel)
        TvPlayerPanelDialog.PLAYLIST -> TvAddToPlaylistDialog(subject, close, viewModel)
        TvPlayerPanelDialog.LYRICS -> TvLyricsOptions(viewModel, lyricsUi, close)
        TvPlayerPanelDialog.VIDEO -> TvPlayerVideoDialog(track, player, close)
        TvPlayerPanelDialog.SLEEP -> TvOptionsDialog(tr("Minuterie de sommeil"), tvSleepOptions(state.sleepTimerMode, player), close)
        null -> Unit
    }
}

/** When the music is to stop by itself. */
private fun tvSleepOptions(mode: SleepTimerMode, player: MusicPlayer): List<TvOption> =
    listOf(0, 15, 30, 45, 60, 90).map { minutes ->
        TvOption(if (minutes == 0) tr("Désactivé") else "$minutes minutes", minutes == 0 && mode == SleepTimerMode.OFF) { player.setSleepTimerMinutes(minutes) }
    } + TvOption(tr("Fin du titre"), mode == SleepTimerMode.END_OF_TRACK, player::setSleepTimerEndOfTrack)

/** Everything the player can do that does not need a button on screen. */
@Composable
private fun TvPlayerMore(
    viewModel: PlayerViewModel,
    onNavigate: (String) -> Unit,
    open: (TvPlayerPanelDialog) -> Unit,
    onDismiss: () -> Unit,
) {
    val player = viewModel.player
    val stable = remember(viewModel) {
        viewModel.fullPlayerState.map { it.copy(deckBlendTelemetry = DeckBlendTelemetry.IDLE) }.distinctUntilChanged()
    }
    val state by stable.collectAsStateWithLifecycle(initialValue = viewModel.fullPlayerState.value)
    val preferences by viewModel.settings.collectAsStateWithLifecycle()
    val wide = Modifier.fillMaxWidth()
    var pick by remember { mutableStateOf<Pair<String, List<TvOption>>?>(null) }
    TvPlayerDialog(tr("Options du lecteur"), onDismiss) {
        item { TvButton(tr("Options du titre"), { open(TvPlayerPanelDialog.SONG) }, wide, Icons.Rounded.MoreHoriz) }
        item { TvButton(tr("Ajouter à une playlist"), { open(TvPlayerPanelDialog.PLAYLIST) }, wide, Icons.AutoMirrored.Rounded.PlaylistAdd) }
        item { TvButton(tr("Options des paroles"), { open(TvPlayerPanelDialog.LYRICS) }, wide, Icons.Rounded.Lyrics) }
        if (preferences.musicVideoEnabled) item { TvButton(tr("Clip vidéo"), { open(TvPlayerPanelDialog.VIDEO) }, wide, Icons.Rounded.MusicVideo) }
        item { TvButton("Automix", { onDismiss(); onNavigate("tv_automix") }, wide, Icons.Rounded.GraphicEq) }
        item { TvButton(tr("Réglages audio"), { onDismiss(); onNavigate("tv_audio_settings") }, wide, Icons.Rounded.Tune) }
        item { TvButton(
            when {
                state.sleepTimerMode == SleepTimerMode.END_OF_TRACK -> tr("Arrêt à la fin du titre")
                state.sleepTimerRemainingMs != null -> tr("Arrêt dans {0}", tvTime(state.sleepTimerRemainingMs ?: 0L))
                else -> tr("Minuterie de sommeil : désactivée")
            },
            {
                pick = tr("Minuterie de sommeil") to tvSleepOptions(state.sleepTimerMode, player)
            },
            wide,
            Icons.Rounded.Bedtime,
        ) }
        item { TvSliderRow(tr("Volume"), state.appVolume, 0f..1f, 0.05f, "${(state.appVolume * 100).roundToInt()}%", onChange = player::setAppVolume) }
        item { TvButton(tr("Vitesse : {0}×", state.speed), {
            pick = tr("Vitesse") to listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).map { TvOption("$it×", it == state.speed) { player.setSpeed(it) } }
        }, wide, Icons.Rounded.Speed) }
        item { TvButton(if (state.pitch != 1f) tr("Réinitialiser vitesse et hauteur") else tr("Réinitialiser la vitesse"), player::resetPlaybackParameters, wide, Icons.Rounded.RestartAlt) }
    }
    // Over the panel, not in place of it: closing the list leads back to the row that opened it.
    pick?.let { (title, options) -> TvOptionsDialog(title, options) { pick = null } }
}

internal fun tvTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1_000L
    return if (seconds >= 3_600L) "%d:%02d:%02d".format(seconds / 3_600L, seconds / 60L % 60L, seconds % 60L)
    else "%d:%02d".format(seconds / 60L, seconds % 60L)
}

internal fun seekRelative(player: MusicPlayer, offsetMs: Long) {
    val now = player.progressState.value
    player.seekTo(if (now.durationMs > 0L) tvSeekTarget(now.positionMs, offsetMs, now.durationMs) else (now.positionMs + offsetMs).coerceAtLeast(0L))
}
