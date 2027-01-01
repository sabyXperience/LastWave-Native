package com.lastwave.app.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.data.wrapped.WrappedHabitsSummary
import com.lastwave.app.data.wrapped.WrappedMusicAgeResult
import com.lastwave.app.data.wrapped.WrappedRankedArtist
import com.lastwave.app.data.wrapped.WrappedRankedTrack
import com.lastwave.app.data.wrapped.WrappedRepository
import com.lastwave.app.data.wrapped.WrappedSnapshot
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.PlayableTrack
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.NumberFormat
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal const val TV_WRAPPED_ROUTE = "tv_wrapped"

private const val SLIDE_MS = 9_000

/** January still looks back at the year that has just ended. */
internal fun tvWrappedYear(today: LocalDate = LocalDate.now()): Int = if (today.month == Month.JANUARY) today.year - 1 else today.year

/** What the slides tell of a year of listening on this TV. */
internal class TvYear(
    val year: Int, val minutes: Int, val tracks: Int, val artists: Int, val days: Int,
    val songs: List<WrappedRankedTrack>, val topArtists: List<WrappedRankedArtist>, val habits: WrappedHabitsSummary?, val genre: String?, val age: Int?,
) {
    constructor(of: WrappedSnapshot) : this(
        of.period.year, of.totalMinutes, of.uniqueTracks, of.uniqueArtists, of.activeDays, of.topTracks, of.topArtists, of.habits,
        of.genre.topGenre, (of.musicAgeResult as? WrappedMusicAgeResult.Available)?.displayedMusicAge,
    )

    /** Only what there is something to say about. */
    val slides: List<TvWrappedSlide> = TvWrappedSlide.entries.filter {
        when (it) {
            TvWrappedSlide.SONG -> songs.isNotEmpty()
            TvWrappedSlide.SONGS -> songs.size > 1
            TvWrappedSlide.ARTIST -> topArtists.isNotEmpty()
            TvWrappedSlide.ARTISTS -> topArtists.size > 1
            TvWrappedSlide.HABITS -> habits != null
            TvWrappedSlide.AGE -> age != null
            else -> true
        }
    }
}

internal enum class TvWrappedSlide { INTRO, TIME, SONG, SONGS, ARTIST, ARTISTS, HABITS, AGE, SUMMARY }

@HiltViewModel
internal class TvWrappedViewModel @Inject constructor(private val repository: WrappedRepository, private val player: MusicPlayer) : ViewModel() {
    val year = tvWrappedYear()
    var wrapped by mutableStateOf<WrappedSnapshot?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    private var loading: Job? = null

    init { load() }

    fun load() {
        if (loading?.isActive == true) return
        failed = false
        loading = viewModelScope.launch {
            try { wrapped = repository.loadOrBuild(year) }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                android.util.Log.w("LastWaveTv", "Wrapped unavailable", failure)
                failed = true
            }
        }
    }

    fun play() = player.playQueue(wrapped?.topTracks.orEmpty().map { it.playable() }, sourceLabel = tr("Ton année {0}", year))
}

private fun WrappedRankedTrack.playable() = PlayableTrack(
    title, artist, album.takeIf(String::isNotBlank), artworkUrl, videoId, durationMs = trackDurationMs.takeIf { it > 0L },
)

@Composable
internal fun TvWrappedScreen(onNavigate: (String) -> Unit, viewModel: TvWrappedViewModel = hiltViewModel()) {
    val wrapped = viewModel.wrapped
    when {
        wrapped != null && !wrapped.isEmpty -> TvWrappedLayout(remember(wrapped) { TvYear(wrapped) }) { viewModel.play(); onNavigate(TV_PLAYER_ROUTE) }
        else -> Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.Center) {
            when {
                wrapped != null -> TvEmptyPage(Icons.Rounded.Celebration, tr("Ton année {0} est encore vide", viewModel.year), detail = tr("Écoute de la musique sur cette télé, puis reviens voir."))
                viewModel.failed -> TvEmptyPage(Icons.Rounded.CloudOff, tr("Impossible de préparer ton année"), action = tr("Réessayer"), onAction = viewModel::load)
                else -> TvLoading(tr("Je prépare ton année en musique…"), TvLoadingShape.LINE)
            }
        }
    }
}

/** The year as a story: it goes on by itself, and with OK, left and right. */
@Composable
internal fun TvWrappedLayout(year: TvYear, onPlay: () -> Unit) {
    var at by rememberSaveable { mutableIntStateOf(0) }
    val slide = year.slides[at]
    val last = at == year.slides.lastIndex
    val told = remember { Animatable(0f) }
    LaunchedEffect(at) {
        told.snapTo(0f)
        if (last) return@LaunchedEffect
        told.animateTo(1f, tween(SLIDE_MS, easing = LinearEasing))
        at++
    }
    Crossfade(slide, animationSpec = tween(700), label = "tvWrappedColour") { shown ->
        Box(Modifier.fillMaxSize().background(tvVivid(shown.ordinal)).drawBehind {
            drawCircle(Color.White.copy(alpha = 0.09f), size.height * 0.62f, Offset(size.width * 0.96f, size.height * 0.12f))
            drawCircle(Color.White.copy(alpha = 0.07f), size.height * 0.4f, Offset(size.width * 0.7f, size.height * 1.08f))
        })
    }
    // Holds the focus while there is nothing to press. The last slide has buttons, which take it.
    if (!last) Box(Modifier.fillMaxSize().onKeyEvent {
        val step = when (it.key) { Key.DirectionLeft -> -1; Key.DirectionRight, Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> 1; else -> 0 }
        if (step != 0 && it.type == KeyEventType.KeyDown) at = (at + step).coerceAtLeast(0)
        step != 0
    }.focusable())
    AnimatedContent(
        slide, Modifier.fillMaxSize(), label = "tvWrapped",
        transitionSpec = { (fadeIn(tween(500, 150)) + slideInVertically(tween(500, 150)) { it / 12 }) togetherWith fadeOut(tween(200)) },
    ) { shown -> TvWrappedSlideContent(shown, year, onPlay) { at = 0 } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 27.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        year.slides.indices.forEach { index ->
            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).drawBehind {
                drawRect(Color.White.copy(alpha = 0.3f))
                drawRect(Color.White, size = size.copy(width = size.width * if (index < at || last) 1f else if (index == at) told.value else 0f))
            })
        }
    }
}

@Composable
private fun TvWrappedSlideContent(slide: TvWrappedSlide, year: TvYear, onPlay: () -> Unit, onAgain: () -> Unit) {
    when (slide) {
        TvWrappedSlide.INTRO -> TvWrappedWords("Wasaby", tr("Ton année {0}\nen musique", year.year), tr("Ce que tu as écouté sur cette télé")) { TvLogo(200.dp) }
        TvWrappedSlide.TIME -> {
            val hours = year.minutes / 60
            TvWrappedWords(
                tr("Tu as écouté"), "${tvNumber(year.minutes)} ${if (year.minutes > 1) tr("minutes") else tr("minute")}",
                if (hours >= 48) tr("Soit {0} jours de musique, jour et nuit.", hours / 24) else if (hours >= 2) tr("Soit {0} heures de musique.", hours) else tr("Et ce n'est qu'un début."),
            )
        }
        TvWrappedSlide.SONG -> year.songs.first().let { song ->
            TvWrappedWords(tr("Ton titre de l'année"), song.title, "${song.artist} · ${tvPlays(song.playCount)}") {
                TvArtwork(rememberTvCover(remember(song) { song.playable() }), Modifier.size(280.dp), RoundedCornerShape(16.dp), sizePx = 640)
            }
        }
        TvWrappedSlide.SONGS -> TvWrappedList(tr("Tes titres préférés"), year.songs.take(5).map { Triple(it.title, "${it.artist} · ${tvPlays(it.playCount)}", rememberTvCover(remember(it) { it.playable() })) })
        TvWrappedSlide.ARTIST -> year.topArtists.first().let { artist ->
            TvWrappedWords(tr("Ton artiste de l'année"), artist.name, tr("{0} · {1} % de ton temps d'écoute", tvPlays(artist.playCount), artist.sharePercent.toInt().coerceAtLeast(1))) {
                TvArtwork(artist.portraitUrl ?: rememberTvArtistPhoto(artist.name), Modifier.size(280.dp), CircleShape, sizePx = 640)
            }
        }
        TvWrappedSlide.ARTISTS -> TvWrappedList(tr("Tes artistes préférés"), year.topArtists.take(5).map { Triple(it.name, tvPlays(it.playCount), it.portraitUrl) }, round = true)
        TvWrappedSlide.HABITS -> year.habits?.let { habits ->
            val month = tvMonth(habits.activeMonth)
            TvWrappedWords(
                tr("Ton heure préférée"), "${habits.peakHour24} h",
                listOfNotNull(
                    month?.let { tr("Ton mois le plus musical : {0}.", it) },
                    if (habits.longestStreakDays > 1) tr("Ta plus longue série : {0} jours d'affilée.", habits.longestStreakDays) else null,
                ).joinToString("\n"),
            )
        }
        TvWrappedSlide.AGE -> TvWrappedWords(tr("Ton âge musical"), tr("{0} ans", year.age), tr("D'après l'époque des titres que tu écoutes le plus."))
        TvWrappedSlide.SUMMARY -> Column(Modifier.fillMaxSize().padding(start = 72.dp, end = 72.dp, top = 64.dp, bottom = 36.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(tr("Ton année {0}", year.year), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                TvWrappedFacts(tr("Titres"), year.songs.take(5).map { it.title }, Modifier.weight(1f))
                TvWrappedFacts(tr("Artistes"), year.topArtists.take(5).map { it.name }, Modifier.weight(1f))
                TvWrappedFacts(tr("En bref"), listOfNotNull(
                    tr("{0} min d'écoute", tvNumber(year.minutes)), tvCount(year.tracks, "titre"), tvCount(year.artists, "artiste"),
                    if (year.days > 1) tr("{0} jours en musique", year.days) else null, year.genre?.let { tr("Genre : {0}", tvFr(it)) },
                ), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(tr("Écouter mon année"), onPlay, icon = Icons.Rounded.PlayArrow)
                TvButton(tr("Revoir"), onAgain, icon = Icons.Rounded.Replay)
            }
        }
    }
}

/** One thing said large, with an optional [picture] beside it. */
@Composable
private fun TvWrappedWords(label: String, words: String, detail: String, picture: (@Composable () -> Unit)? = null) = Row(
    Modifier.fillMaxSize().padding(horizontal = 72.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(48.dp),
) {
    picture?.invoke()
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.85f))
        // A long title still has to fit beside its cover.
        val size = if (words.length > 28) 40.sp else if (words.length > 14 && picture != null) 52.sp else 72.sp
        Text(words, style = MaterialTheme.typography.displayLarge.copy(fontSize = size, lineHeight = size * 1.1f), fontWeight = FontWeight.Black, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(detail, style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.85f), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** [rows] are names, details and pictures, best first. */
@Composable
private fun TvWrappedList(title: String, rows: List<Triple<String, String, String?>>, round: Boolean = false) = Row(
    Modifier.fillMaxSize().padding(horizontal = 72.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(32.dp),
) {
    Text(title, Modifier.weight(0.7f), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black, color = Color.White)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEachIndexed { index, (name, detail, picture) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("${index + 1}", Modifier.width(28.dp), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Color.White)
                TvArtwork(picture, Modifier.size(64.dp), if (round) CircleShape else RoundedCornerShape(8.dp), sizePx = 160)
                Column {
                    Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun TvWrappedFacts(title: String, lines: List<String>, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f))
    lines.forEach { Text(it, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

private fun tvNumber(value: Int): String = NumberFormat.getIntegerInstance(tvLocale).format(value)

private fun tvPlays(count: Int): String = "${tvNumber(count)} ${if (count > 1) tr("écoutes") else tr("écoute")}"

/** The recap names its month in English, or gives a dash. */
internal fun tvMonth(name: String): String? =
    Month.entries.firstOrNull { it.getDisplayName(TextStyle.FULL, Locale.ENGLISH).equals(name, true) || it.getDisplayName(TextStyle.FULL, Locale.getDefault()).equals(name, true) }
        ?.getDisplayName(TextStyle.FULL, tvLocale)
