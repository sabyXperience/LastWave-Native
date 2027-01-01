package com.lastwave.app.tv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.lastwave.app.playback.MusicPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request

internal const val TV_RADIO_ROUTE = "tv_radio"
private const val STATION_COLUMNS = 3

/** One live station as Wasaby's web page lists it. */
@Serializable
internal data class TvStation(val id: String, val nom: String, val u: String, val img: String = "", val g: String = "", val hls: Int = 0)

@Serializable
internal data class TvStationList(val radios: List<TvStation> = emptyList())

internal enum class TvRadioSound { OFF, LOADING, ON, FAILED }

/** [stations] are null while they load, and empty when they could not. */
internal data class TvRadioState(val stations: List<TvStation>? = null, val current: TvStation? = null, val sound: TvRadioSound = TvRadioSound.OFF)

/** A live station has no end, length or queue, so it has a player of its own and never goes through the one for songs. */
@HiltViewModel
internal class TvRadioViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val http: OkHttpClient,
    private val songs: MusicPlayer,
) : ViewModel() {
    val state = MutableStateFlow(TvRadioState())
    private var radio: ExoPlayer? = null
    private val memory = context.getSharedPreferences("tv_radio", Context.MODE_PRIVATE)

    init {
        load()
        // A song started from the phone takes the place of the radio.
        viewModelScope.launch { songs.state.map { it.isPlaying }.distinctUntilChanged().filter { it }.collect { stop() } }
    }

    fun load() {
        state.update { it.copy(stations = null) }
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                try {
                    http.newCall(Request.Builder().url("https://spunes.vercel.app/api/radio").build()).execute().use { response ->
                        if (response.isSuccessful) syncJson.decodeFromString(TvStationList.serializer(), response.body?.string().orEmpty()).radios else emptyList()
                    }
                } catch (_: IOException) {
                    emptyList()
                } catch (failure: IllegalArgumentException) {
                    android.util.Log.w("LastWaveTv", "Unreadable stations", failure)
                    emptyList()
                }
            }
            state.update { it.copy(stations = tvStationsInOrder(found, memory.getString("order", null)?.split('\n').orEmpty())) }
        }
    }

    /** [by] places further, or back when negative. By name, as the directory can give a station another number. */
    fun move(station: TvStation, by: Int) {
        state.update { it.copy(stations = it.stations?.let { all -> tvMoved(all, station, by) }) }
        memory.edit().putString("order", state.value.stations.orEmpty().joinToString("\n") { syncText(it.nom) }).apply()
    }

    /** OK on the station that plays stops it. */
    fun toggle(station: TvStation) {
        val same = state.value.current?.id == station.id && state.value.sound.let { it == TvRadioSound.ON || it == TvRadioSound.LOADING }
        if (same) return stop()
        songs.pause()
        state.update { it.copy(current = station, sound = TvRadioSound.LOADING) }
        val player = radio ?: ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setWakeMode(C.WAKE_MODE_NETWORK).build().also { it.addListener(listener); radio = it }
        player.setMediaItem(MediaItem.Builder().setUri(station.u).apply { if (station.hls == 1) setMimeType(MimeTypes.APPLICATION_M3U8) }.build())
        player.prepare()
        player.play()
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) state.update { it.copy(sound = TvRadioSound.ON) } }
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_BUFFERING) state.update { it.copy(sound = TvRadioSound.LOADING) }
            // A live station that ends was cut off.
            if (playbackState == Player.STATE_ENDED) state.update { it.copy(sound = TvRadioSound.FAILED) }
        }
        override fun onPlayerError(error: PlaybackException) = state.update { it.copy(sound = TvRadioSound.FAILED) }
        // Another app took the sound for good.
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (!playWhenReady) state.update { it.copy(sound = TvRadioSound.OFF) } }
    }

    fun stop() {
        radio?.stop()
        state.update { it.copy(sound = TvRadioSound.OFF) }
    }

    override fun onCleared() {
        radio?.release()
        radio = null
    }
}

/** The stations the viewer arranged come first, in that order; the others follow as they came. */
internal fun tvStationsInOrder(stations: List<TvStation>, order: List<String>): List<TvStation> =
    stations.sortedBy { station -> order.indexOf(syncText(station.nom)).let { if (it < 0) order.size else it } }

/** Past an end of the list, nothing moves. */
internal fun tvMoved(stations: List<TvStation>, station: TvStation, by: Int): List<TvStation> {
    val from = stations.indexOfFirst { it.id == station.id }
    val to = from + by
    return if (from < 0 || to !in stations.indices) stations else stations.toMutableList().apply { add(to, removeAt(from)) }
}

@Composable
internal fun TvRadioScreen(viewModel: TvRadioViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.stop() }
    TvRadioLayout(state, viewModel::toggle, viewModel::move, viewModel::load)
}

@Composable
internal fun TvRadioLayout(state: TvRadioState, onStation: (TvStation) -> Unit, onMove: (TvStation, Int) -> Unit, onRetry: () -> Unit) {
    val playing = state.sound == TvRadioSound.ON
    var resting by remember { mutableStateOf(false) }
    // The station held by the viewer, until OK or Back puts it down.
    var held by remember { mutableStateOf<TvStation?>(null) }
    val grid = rememberLazyGridState()
    BackHandler(held != null) { held = null }
    fun moveBy(places: Int) {
        // The list follows its first station when that one moves, unless it is told to stay.
        grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        held?.let { onMove(it, places) }
    }
    val at = held?.let { station -> state.stations?.indexOfFirst { it.id == station.id } } ?: -1
    LaunchedEffect(at) {
        if (at < 0) return@LaunchedEffect
        withFrameNanos { }
        // The title is the first item. The held station is kept whole on the screen.
        val shown = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at + 1 }
        val bottom = grid.layoutInfo.viewportEndOffset - grid.layoutInfo.afterContentPadding
        if (shown == null || shown.offset.y < 0) grid.animateScrollToItem(if (at < STATION_COLUMNS) 0 else at + 1)
        else if (shown.offset.y + shown.size.height > bottom) grid.animateScrollBy((shown.offset.y + shown.size.height - bottom).toFloat())
    }
    val colors = MaterialTheme.colorScheme
    TvStayOn(playing, { resting = true }) {
        LazyVerticalGrid(
            GridCells.Fixed(STATION_COLUMNS),
            Modifier.fillMaxSize().then(if (playing) Modifier.keepScreenOn() else Modifier).focusRestorer().onPreviewKeyEvent { event ->
                if (held == null) return@onPreviewKeyEvent false
                val down = event.type == KeyEventType.KeyDown
                when (event.key) {
                    Key.DirectionLeft -> { if (down) moveBy(-1); true }
                    Key.DirectionRight -> { if (down) moveBy(1); true }
                    Key.DirectionUp -> { if (down) moveBy(-STATION_COLUMNS); true }
                    Key.DirectionDown -> { if (down) moveBy(STATION_COLUMNS); true }
                    // The press that picked the station up is still held here: only a new one puts it down.
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> (down && event.nativeKeyEvent.repeatCount == 0).also { if (it) held = null }
                    Key.Menu -> { if (!down) held = null; true }
                    else -> false
                }
            },
            grid,
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp),
        ) {
            item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    TvHeading(tr("Radios en direct"))
                    Text(
                        if (held != null) tr("Flèches pour déplacer {0}, OK pour la poser", held?.nom.orEmpty()) else when (state.sound) {
                            TvRadioSound.OFF -> tr("OK pour écouter, OK encore pour arrêter. Maintiens OK pour déplacer une radio.")
                            TvRadioSound.LOADING -> tr("Connexion à {0}…", state.current?.nom.orEmpty())
                            TvRadioSound.ON -> tr("En direct : {0}", state.current?.nom.orEmpty())
                            TvRadioSound.FAILED -> tr("{0} ne répond pas. Essaie une autre station.", state.current?.nom.orEmpty())
                        },
                        style = MaterialTheme.typography.bodyMedium, color = if (playing || held != null) colors.primary else colors.onSurfaceVariant,
                    )
                }
            }
            val stations = state.stations
            if (stations == null) item(key = "loading", span = { GridItemSpan(maxLineSpan) }) { TvLoading(tr("Chargement")) }
            else if (stations.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                TvEmptyPage(Icons.Rounded.Radio, tr("Les radios ne répondent pas pour l'instant"), action = tr("Réessayer"), onAction = onRetry)
            } else items(stations, key = { it.id }) { station ->
                TvStationTile(station, state.current?.id == station.id && (playing || state.sound == TvRadioSound.LOADING), held?.id == station.id, Modifier.animateItem(), { held = station }) { onStation(station) }
            }
        }
    }
    if (resting && playing) TvRadioRest(state.current?.nom.orEmpty()) { resting = false }
}

@Composable
private fun TvStationTile(station: TvStation, on: Boolean, held: Boolean, modifier: Modifier, onHold: () -> Unit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TvAction(
        station.nom, onClick, modifier.fillMaxWidth().height(80.dp), onHold, focusScale = 1.03f,
        color = if (on) colors.primaryContainer else colors.surfaceContainerHigh, contentColor = if (on) colors.onPrimaryContainer else colors.onSurface,
        focusedColor = if (held) colors.primary else colors.onSurface, focusedContentColor = if (held) colors.onPrimary else colors.surface,
    ) {
        Row(Modifier.fillMaxSize().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvArtwork(station.img, Modifier.size(60.dp), RoundedCornerShape(10.dp), 160, Icons.Rounded.Radio)
            Column {
                Text(station.nom, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = if (on) tr("En direct") else station.g.takeIf(String::isNotBlank)?.let { tr(it) }
                if (detail != null) Text(detail, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

/** Almost black, with a name that moves, so a radio left on for hours cannot burn into the screen. Any key brings the page back. */
@Composable
private fun TvRadioRest(name: String, onWake: () -> Unit) = Dialog(onWake, DialogProperties(usePlatformDefaultWidth = false)) {
    val focus = remember { FocusRequester() }
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { focus.requestFocus(); while (true) { delay(60_000); step++ } }
    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { onWake(); true }.focusRequester(focus).focusable().padding(56.dp)) {
        Text(
            name, Modifier.align(BiasAlignment((step * 7 % 5 - 2) / 2f, (step * 3 % 5 - 2) / 2f)),
            style = MaterialTheme.typography.headlineMedium, color = Color.White.copy(alpha = 0.6f),
        )
    }
}
