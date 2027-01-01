package com.lastwave.app.tv

import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.AddCircleOutline
import android.text.format.DateFormat
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.lastwave.app.playback.MusicPlayerState
import com.lastwave.app.playback.PlaybackProgressState
import com.lastwave.app.playback.SleepTimerMode
import java.util.Date
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal enum class TvPanel { LYRICS, QUEUE, LYRICS_FULL }
internal enum class TvControl { LIKE, SHUFFLE, PREVIOUS, PLAY, NEXT, REPEAT, LYRICS, QUEUE, ABOUT, DARK, SLEEP, MORE, RETRY }

private const val CONTROLS_HIDE_MS = 7_000L
private const val LYRICS_HIDE_MS = 4_000L
private const val PAUSED_HIDE_MS = 120_000L
private const val BUFFERING_SHOW_MS = 600L
private const val SHIFT_EVERY_MS = 60_000L
private const val SEEK_REPEAT_MS = 200L
private const val SEEK_PAUSE_MS = 350L

/** The seek bar and the buttons, with the space around them. */
private val CONTROLS_HEIGHT = 137.dp

/** What the next press of the Lyrics button shows: beside the cover, then the whole screen, then nothing. */
internal fun tvNextLyrics(shown: TvPanel?): TvPanel? = when (shown) {
    TvPanel.LYRICS -> TvPanel.LYRICS_FULL
    TvPanel.LYRICS_FULL -> null
    else -> TvPanel.LYRICS
}

/** How far the part of an animation between [from] and [to] has come, so one thing can end before the next begins. */
internal fun tvPhase(progress: Float, from: Float, to: Float): Float = ((progress - from) / (to - from)).coerceIn(0f, 1f)

/** Where the ambient picture rests during its [step]th minute, so no bright edge burns into the screen. */
internal fun tvBurnInShift(step: Int): Offset = (step % 8 * PI / 4).let { Offset(cos(it).toFloat(), sin(it).toFloat()) }

/** Fades controls out after a while without a key press or a touch. */
internal class TvAutoHide {
    var visible by mutableStateOf(true)
    var keyPresses by mutableIntStateOf(0)
        private set
    private var waking = false

    fun onKey(event: KeyEvent): Boolean {
        val navigation = event.key in listOf(
            Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter,
        )
        return when {
            !navigation -> false
            // The press that brings the controls back must not also press one of them.
            event.type == KeyEventType.KeyDown && (!visible || waking) -> { waking = true; visible = true; keyPresses++; true }
            event.type == KeyEventType.KeyUp && waking -> { waking = false; true }
            else -> { keyPresses++; false }
        }
    }

    fun onTouch() {
        visible = true
        keyPresses++
    }
}

/** A finger keeps the controls up. The touch that brings [hidden] ones back must not also press one of them. */
@Composable
internal fun Modifier.tvTouchWakes(autoHide: TvAutoHide, hidden: Boolean): Modifier {
    val nowHidden by rememberUpdatedState(hidden)
    return pointerInput(autoHide) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val waking = nowHidden
            if (waking) down.consume()
            autoHide.onTouch()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (waking) event.changes.forEach { it.consume() }
                autoHide.onTouch()
            } while (event.changes.any { it.pressed })
        }
    }
}

/** While [active] the controls hide after [hideMs]. Otherwise they come back, and stay unless [restMs] is set. */
@Composable
internal fun rememberTvAutoHide(active: Boolean, hideMs: Long = CONTROLS_HIDE_MS, restMs: Long? = null): TvAutoHide {
    val state = remember { TvAutoHide() }
    LaunchedEffect(active, hideMs, restMs) {
        if (!active) state.visible = true
        snapshotFlow { state.keyPresses }.collectLatest {
            delay(if (active) hideMs else restMs ?: return@collectLatest)
            state.visible = false
        }
    }
    return state
}

/** The full-screen player: the artist's photo, the song in the corner, controls below; or the cover with lyrics or the queue beside it. */
@Composable
internal fun TvPlayerLayout(
    state: MusicPlayerState,
    progress: StateFlow<PlaybackProgressState>,
    liked: Boolean,
    panel: TvPanel?,
    notice: String?,
    onSeek: (Long) -> Unit,
    onControl: (TvControl) -> Unit,
    panelContent: @Composable (TvPanel) -> Unit,
) {
    val track = state.current
    val colors = MaterialTheme.colorScheme
    val cover = rememberTvCover(track)
    val photo = rememberTvArtistPhoto(track?.artist)
    val menu = LocalTvMenu.current
    val play = remember { FocusRequester() }
    val lyricsButton = remember { FocusRequester() }
    val queueButton = remember { FocusRequester() }
    var controlsFocused by remember { mutableStateOf(false) }
    var lyricsFocused by remember { mutableStateOf(false) }
    var before by remember { mutableStateOf(panel) }
    val full = panel == TvPanel.LYRICS_FULL
    // A song that is still loading counts as playing, so skipping does not disturb the picture.
    val playing = state.isPlaying || state.isBuffering
    val touch = LocalTvTouch.current
    val mayHide = track != null && state.error == null && (controlsFocused || touch)
    val autoHide = rememberTvAutoHide(playing && mayHide, if (full) LYRICS_HIDE_MS else CONTROLS_HIDE_MS, PAUSED_HIDE_MS.takeIf { mayHide })
    val hidden = track != null && (!autoHide.visible || (full && lyricsFocused && !touch))
    val source = state.sourceLabel.takeUnless { track == null || it == "LastWave" }?.let(::tvSource).orEmpty()
    SideEffect { menu.source = source; menu.hidden = hidden || full }
    DisposableEffect(menu) { onDispose { menu.source = null; menu.hidden = false } }
    // The night button: only a hint of the picture is left until the next key press.
    var night by remember { mutableStateOf(false) }
    LaunchedEffect(autoHide.visible) { if (autoHide.visible) night = false }
    // Quick skips and short stalls are not worth a word.
    var buffering by remember { mutableStateOf(false) }
    LaunchedEffect(state.isBuffering, track?.title) {
        buffering = false
        if (state.isBuffering) { delay(BUFFERING_SHOW_MS); buffering = true }
    }
    LaunchedEffect(track == null, panel) {
        val left = before
        before = panel
        when {
            track == null -> play.requestFocus()
            // The queue takes the focus to the song that plays.
            panel == TvPanel.QUEUE -> Unit
            left == panel -> play.requestFocus()
            controlsFocused -> Unit
            left == TvPanel.QUEUE -> queueButton.requestFocus()
            else -> lyricsButton.requestFocus()
        }
    }
    val fade = tween<Float>(if (hidden) 900 else 180, easing = LinearEasing)
    val ambient = animateFloatAsState(if (hidden) 1f else 0f, fade, label = "tvAmbient")
    // Paused for long: the picture stays, but dimmer.
    val calm = animateFloatAsState(if (autoHide.visible) 0f else if (night) 0.85f else if (!playing) 0.5f else 0f, fade, label = "tvCalm")
    val inAmbient by remember { derivedStateOf { ambient.value > 0f } }
    var minutes by remember { mutableIntStateOf(0) }
    LaunchedEffect(hidden) { while (hidden) { delay(SHIFT_EVERY_MS); withFrameNanos { }; minutes++ } }
    val shift = animateOffsetAsState(tvBurnInShift(minutes), tween(4_000), label = "tvShift")
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent(autoHide::onKey).tvTouchWakes(autoHide, hidden),
    ) {
        TvBackdrop(cover, strength = 0.75f, drift = playing && photo == null, ambient = true)
        val foot = remember(colors.background) { Brush.verticalGradient(0.45f to Color.Transparent, 1f to colors.background.copy(alpha = 0.85f)) }
        // With the controls gone the photo shines. Lyrics and the queue need a calmer ground, and full-screen lyrics have the page to themselves.
        Crossfade(photo.takeIf { !full }, animationSpec = tween(900), label = "tvPhoto") { shown ->
            if (shown != null) AsyncImage(
                shown, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().drawWithContent {
                    drawContent()
                    drawRect(colors.background, alpha = if (panel == null) 0.4f * (1f - ambient.value) else 0.75f)
                    drawRect(foot)
                }.graphicsLayer {
                    // Slightly larger than the screen, so its edges stay out of sight while it moves.
                    scaleX = 1.04f
                    scaleY = 1.04f
                    translationX = shift.value.x * 8.dp.toPx()
                    translationY = shift.value.y * 8.dp.toPx()
                },
            )
        }
        if (track == null) {
            val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    tr("Rien en lecture. Choisis de la musique dans Accueil, Bibliothèque ou Recherche."), Modifier.padding(24.dp),
                    style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant,
                )
                TvButton(tr("Revenir"), { back?.onBackPressed() }, Modifier.focusRequester(play))
            }
            return@Box
        }
        // With the controls gone the music takes the whole screen. It moves only once they have faded.
        Crossfade(panel, Modifier.fillMaxSize().graphicsLayer {
            val settled = FastOutSlowInEasing.transform(tvPhase(ambient.value, 0.4f, 1f))
            val down = when (panel) { null -> CONTROLS_HEIGHT - 48.dp; TvPanel.LYRICS_FULL -> 0.dp; else -> 36.dp }
            translationX = settled * shift.value.x * 8.dp.toPx()
            translationY = settled * (down.toPx() + shift.value.y * 8.dp.toPx())
        }, tween(220), label = "tvPanel") { shown ->
            if (shown == TvPanel.LYRICS_FULL) Column(Modifier.fillMaxSize().padding(start = 56.dp, end = 56.dp, top = 28.dp)) {
                Row(Modifier.padding(end = 180.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvPlayerCover(cover, Modifier.size(60.dp), RoundedCornerShape(4.dp), sizePx = 160)
                    TvPlayerTitles(state, notice, buffering, large = false, Modifier.weight(1f), alwaysStatus = false)
                }
                TvPlayerLyricsSide(play, { lyricsFocused = it }, Modifier.fillMaxSize().padding(top = 8.dp)) { panelContent(shown) }
            } else Row(
                Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 88.dp, bottom = CONTROLS_HEIGHT),
                horizontalArrangement = Arrangement.spacedBy(if (shown == null) 16.dp else 48.dp),
                // Alone, the cover and the names rest on the seek bar.
                verticalAlignment = if (shown == null) Alignment.Bottom else Alignment.CenterVertically,
            ) {
                if (shown == null) {
                    TvPlayerCover(cover, Modifier.size(116.dp), RoundedCornerShape(4.dp), sizePx = 320)
                    // Leaves room for the buttons at the right.
                    TvPlayerTitles(state, notice, buffering, large = true, Modifier.weight(1f).padding(end = 220.dp), alwaysStatus = false)
                } else {
                    Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        TvPlayerCover(cover, Modifier.size(190.dp), RoundedCornerShape(8.dp), sizePx = 640)
                        TvPlayerTitles(state, notice, buffering, large = false, Modifier.fillMaxWidth())
                    }
                    if (shown == TvPanel.LYRICS) TvPlayerLyricsSide(play, {}, Modifier.weight(1f).fillMaxHeight()) { panelContent(shown) }
                    else Box(Modifier.weight(1f).fillMaxHeight()) { panelContent(shown) }
                }
            }
        }
        if (inAmbient) TvAmbientInfo(state, panel == TvPanel.LYRICS || panel == TvPanel.QUEUE, Modifier.align(if (full) Alignment.TopCenter else Alignment.BottomCenter).graphicsLayer {
            alpha = tvPhase(ambient.value, 0.6f, 1f)
            translationX = shift.value.x * 8.dp.toPx()
            translationY = shift.value.y * 8.dp.toPx()
        })
        val controlsAlpha = Modifier.graphicsLayer { alpha = 1f - tvPhase(ambient.value, 0f, 0.4f) }
        // Full-screen lyrics run on under the controls, but no words may show between the buttons.
        if (full) Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(CONTROLS_HEIGHT + 70.dp).then(controlsAlpha)
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.4f to colors.background)),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 27.dp).then(controlsAlpha)
                // A group, so the remote moves from button to button and not to the full-screen lyrics behind them.
                .onFocusChanged { controlsFocused = it.hasFocus }.focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TvPlayerControls(state, liked, panel, buffering, play, lyricsButton, queueButton, {
                if (it == TvControl.DARK) { night = true; autoHide.visible = false } else onControl(it)
            }) { TvSeekBar(progress, "${state.currentIndex}|${track.title}|${track.artist}", onSeek, Modifier.weight(1f)) }
        }
        // Elsewhere the menu has one.
        if (touch && full) TvBackButton(48.dp, Modifier.padding(start = 4.dp, top = 28.dp).then(controlsAlpha))
        Box(Modifier.fillMaxSize().drawBehind { if (calm.value > 0f) drawRect(Color.Black, alpha = calm.value) })
    }
}

/** Left and right do nothing in the lyrics, so they lead back to the controls. */
@Composable
private fun TvPlayerLyricsSide(play: FocusRequester, onFocus: (Boolean) -> Unit, modifier: Modifier, content: @Composable () -> Unit) = Box(
    modifier.onFocusChanged { onFocus(it.hasFocus) }.onKeyEvent {
        (it.key == Key.DirectionLeft || it.key == Key.DirectionRight) && it.type == KeyEventType.KeyDown && play.requestFocus()
    },
) { content() }

@Composable
private fun TvPlayerCover(cover: String?, modifier: Modifier, shape: RoundedCornerShape, sizePx: Int) =
    Crossfade(cover, animationSpec = tween(400), label = "tvCover") { TvArtwork(it, modifier, shape, sizePx) }

/** What is worth reading from across the room: the time, and [withNext] the next song. */
@Composable
private fun TvAmbientInfo(state: MusicPlayerState, withNext: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clock by produceState("") {
        while (true) {
            value = DateFormat.getTimeFormat(context).format(Date())
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    // Shuffle and repeat-one pick the next song elsewhere, so it is only named when the queue decides.
    val next = if (!withNext || state.shuffleEnabled || state.repeatMode == Player.REPEAT_MODE_ONE) null else state.queue.getOrNull(state.currentIndex + 1)
    Row(modifier.fillMaxWidth().padding(horizontal = 56.dp, vertical = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (next == null) "" else tr("Ensuite : {0} · {1}", next.title, next.artist), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(clock, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
    }
}

/** [alwaysStatus] off keeps the line below the names for errors and waiting. */
@Composable
private fun TvPlayerTitles(
    state: MusicPlayerState, notice: String?, buffering: Boolean, large: Boolean, modifier: Modifier, alwaysStatus: Boolean = true,
) {
    val track = state.current ?: return
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val format = listOfNotNull(
        state.audioCodec, state.bitrateKbps?.let { "$it kbit/s" },
        state.samplingRateKHz?.let { "${if (it % 1.0 == 0.0) it.toInt() else it} kHz" },
    ).joinToString(" · ")
    val status = state.error ?: notice ?: when {
        buffering -> tr("Mise en mémoire…")
        !alwaysStatus -> null
        format.isNotEmpty() -> format
        else -> tvSource(state.sourceLabel)
    }
    Crossfade(track.title to track.artist, modifier, tween(300), label = "tvTitles") { (title, artist) ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title, style = if (large) type.headlineLarge else type.titleLarge, fontWeight = FontWeight.Bold,
                maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis, color = colors.onSurface,
            )
            Text(artist, style = type.titleMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (status != null) Text(
                status, style = type.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (state.error != null) colors.error else colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp).border(1.dp, colors.outlineVariant, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun TvPlayerControls(
    state: MusicPlayerState,
    liked: Boolean,
    panel: TvPanel?,
    buffering: Boolean,
    play: FocusRequester,
    lyrics: FocusRequester,
    queue: FocusRequester,
    onControl: (TvControl) -> Unit,
    seekBar: @Composable RowScope.() -> Unit,
) {
    val labels = mapOf(
        TvControl.LIKE to if (liked) tr("Enregistré") else tr("Sauvegarder"),
        TvControl.SHUFFLE to tr("Aléatoire : {0}", enabled(state.shuffleEnabled).lowercase()),
        TvControl.PREVIOUS to tr("Précédent"),
        TvControl.PLAY to if (state.isPlaying) tr("Pause") else tr("Lire"),
        TvControl.NEXT to tr("Suivant"),
        TvControl.REPEAT to tr("Répéter : ") + when (state.repeatMode) {
            Player.REPEAT_MODE_ONE -> tr("ce titre")
            Player.REPEAT_MODE_ALL -> tr("tout")
            else -> tr("désactivé")
        },
        TvControl.LYRICS to when (panel) {
            TvPanel.LYRICS -> tr("Plein écran")
            TvPanel.LYRICS_FULL -> tr("Masquer")
            else -> tr("Paroles")
        },
        TvControl.QUEUE to tr("File d'attente"),
        TvControl.ABOUT to tr("À propos"),
        TvControl.DARK to tr("Mode sombre"),
        TvControl.SLEEP to tr("Minuterie"),
        TvControl.MORE to tr("Plus"),
        TvControl.RETRY to tr("Réessayer"),
    )
    @Composable
    fun control(id: TvControl, icon: ImageVector, on: Boolean = false) =
        TvIconButton(icon, labels.getValue(id), { onControl(id) }, size = 40.dp, selected = on, filled = true)
    @Composable
    fun pill(id: TvControl, icon: ImageVector, on: Boolean = false, modifier: Modifier = Modifier) = TvAction(
        id.name, { onControl(id) }, modifier.height(40.dp), shape = RoundedCornerShape(20.dp),
        contentColor = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.fillMaxHeight().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(labels.getValue(id), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
    val save = if (liked) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline
    // Beside lyrics or the queue there is no room above the bar, so these two join the buttons below it.
    if (panel == null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
        pill(TvControl.LIKE, save, liked)
        pill(TvControl.SLEEP, Icons.Rounded.Timer, state.sleepTimerMode != SleepTimerMode.OFF)
        control(TvControl.MORE, Icons.Rounded.MoreHoriz)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(contentAlignment = Alignment.Center) {
            val failed = state.error != null
            val id = if (failed) TvControl.RETRY else TvControl.PLAY
            val icon = if (failed) Icons.Rounded.Refresh else if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
            TvIconButton(icon, labels.getValue(id), { onControl(id) }, Modifier.focusRequester(play), size = 44.dp, main = true)
            if (buffering) CircularProgressIndicator(Modifier.size(54.dp), strokeWidth = 3.dp)
        }
        seekBar()
    }
    Row(Modifier.fillMaxWidth().focusProperties { down = FocusRequester.Cancel }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        control(TvControl.PREVIOUS, Icons.Rounded.SkipPrevious)
        control(TvControl.NEXT, Icons.Rounded.SkipNext)
        control(TvControl.SHUFFLE, Icons.Rounded.Shuffle, state.shuffleEnabled)
        control(TvControl.REPEAT, if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, state.repeatMode != Player.REPEAT_MODE_OFF)
        if (panel != null) {
            control(TvControl.LIKE, save, liked)
            control(TvControl.MORE, Icons.Rounded.MoreHoriz)
        }
        Spacer(Modifier.weight(1f))
        pill(TvControl.LYRICS, Icons.Rounded.Lyrics, panel == TvPanel.LYRICS || panel == TvPanel.LYRICS_FULL, Modifier.focusRequester(lyrics))
        pill(TvControl.QUEUE, Icons.AutoMirrored.Rounded.QueueMusic, panel == TvPanel.QUEUE, Modifier.focusRequester(queue))
        if (panel == null) {
            pill(TvControl.ABOUT, Icons.Rounded.Person)
            pill(TvControl.DARK, Icons.Rounded.DarkMode)
        }
    }
}

/** One song's seeking. A new song gets a new one, so a place chosen in the last song never reaches it. */
private class TvSeek(private val scope: CoroutineScope) {
    var target by mutableStateOf<Long?>(null)
        private set
    private var sending: Job? = null
    private var pressed = false
    private var held = false
    private var steppedAt = 0L

    fun onKey(event: KeyEvent, now: PlaybackProgressState, onSeek: (Long) -> Unit): Boolean {
        val direction = when (event.key) {
            Key.DirectionLeft -> -1
            Key.DirectionRight -> 1
            else -> return false
        }
        val press = event.nativeKeyEvent
        if (event.type == KeyEventType.KeyUp) {
            release(onSeek)
            return true
        }
        if (press.repeatCount == 0) {
            pressed = true
            held = false
        } else {
            // A key held since the last song does nothing here.
            if (!pressed || press.eventTime - steppedAt < SEEK_REPEAT_MS) return true
            held = true
        }
        if (now.durationMs <= 0L) return true
        sending?.cancel()
        steppedAt = press.eventTime
        target = tvSeekTarget(target ?: now.positionMs, direction * tvSeekStep(press.eventTime - press.downTime), now.durationMs)
        return true
    }

    /** A finger [at] this part of the bar. Its lifting is a [release]. */
    fun onTouch(at: Float, durationMs: Long) {
        if (durationMs <= 0L) return
        sending?.cancel()
        pressed = true
        held = true
        target = (durationMs * at).toLong()
    }

    /** After holding, the song jumps at once. After a tap it waits a moment, as more taps may follow. */
    fun release(onSeek: (Long) -> Unit) {
        if (!pressed) return
        pressed = false
        if (target == null) return
        sending?.cancel()
        sending = scope.launch {
            if (!held) delay(SEEK_PAUSE_MS)
            target?.let(onSeek)
            // The bar keeps the new place until the player has reached it.
            delay(500)
            target = null
        }
    }

    fun cancel() { sending?.cancel() }
}

/** Left and right move ten seconds, and further the longer the key is held. A finger taps or drags to a place. */
@Composable
private fun TvSeekBar(progress: StateFlow<PlaybackProgressState>, song: String, onSeek: (Long) -> Unit, modifier: Modifier) {
    val current = progress.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val seek = remember(song) { TvSeek(scope) }
    DisposableEffect(seek) { onDispose { seek.cancel() } }
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    // The position moves many times a second: the bar reads it while drawing, the numbers once per second.
    val duration by remember { derivedStateOf { current.value.durationMs } }
    val seconds by remember(seek) { derivedStateOf { (seek.target ?: current.value.positionMs) / 1_000L * 1_000L } }
    val length = if (duration > 0L) tvTime(duration) else "-:--"
    val left = if (duration > 0L) "-" + tvTime(duration - seconds) else length
    fun played() = if (duration > 0L) ((seek.target ?: current.value.positionMs).toFloat() / duration).coerceIn(0f, 1f) else 0f
    Box(
        modifier.height(54.dp)
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) seek.release(onSeek)
            }
            .onKeyEvent { seek.onKey(it, progress.value, onSeek) }
            .focusable()
            .semantics { contentDescription = tr("Position, {0} sur {1}", tvTime(seconds), length) },
    ) {
        // As high as the play button beside it, so the bar runs from its middle.
        Box(
            Modifier.fillMaxWidth().height(44.dp).tvTouchSlide({ seek.release(onSeek) }) { seek.onTouch(it, duration) },
            contentAlignment = Alignment.Center,
        ) {
            val active = focused || seek.target != null
            Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                val bar = (if (active) 8.dp else 4.dp).toPx()
                val top = (size.height - bar) / 2
                val end = size.width * played()
                drawRoundRect(colors.onSurface.copy(alpha = 0.22f), Offset(0f, top), Size(size.width, bar), CornerRadius(bar / 2))
                drawRoundRect(if (active) colors.primary else colors.onSurface, Offset(0f, top), Size(end, bar), CornerRadius(bar / 2))
                if (active) drawCircle(colors.onSurface, 9.dp.toPx(), Offset(end, size.height / 2))
            }
            if (seek.target != null) Text(
                tvTime(seconds),
                Modifier.layout { measurable, constraints ->
                    val bubble = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val x = (constraints.maxWidth * played() - bubble.width / 2f).roundToInt()
                        bubble.place(x.coerceIn(0, (constraints.maxWidth - bubble.width).coerceAtLeast(0)), -bubble.height)
                    }
                }.background(colors.inverseSurface, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 4.dp),
                style = type.titleMedium, fontWeight = FontWeight.Bold, color = colors.inverseOnSurface, maxLines = 1,
            )
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tvTime(seconds), style = type.labelSmall, color = if (focused) colors.onSurface else colors.onSurfaceVariant)
            Text(left, style = type.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

internal fun tvSeekTarget(fromMs: Long, stepMs: Long, durationMs: Long): Long = (fromMs + stepMs).coerceIn(0L, durationMs)

/** One step of the seek bar after the key was held for [heldMs]. */
internal fun tvSeekStep(heldMs: Long): Long = when {
    heldMs < 1_500L -> 10_000L
    heldMs < 3_000L -> 20_000L
    heldMs < 5_000L -> 30_000L
    else -> 60_000L
}
