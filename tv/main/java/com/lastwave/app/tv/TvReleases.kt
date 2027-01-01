package com.lastwave.app.tv

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.util.ArtistHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

internal const val TV_RELEASES_ROUTE = "tv_releases"
internal const val TV_RADAR_ROUTE = "tv_radar"

@Serializable
internal data class TvReleaseSong(val t: String, val a: String = "", val al: String? = null, val d: Double? = null, val img: String? = null) {
    fun playable() = PlayableTrack(t, a, al, img?.takeIf(String::isNotBlank), durationMs = d?.takeIf { it > 0 }?.let { (it * 1000).toLong() })
}

/** One release as Wasaby's web page lists it, with its most played song. */
@Serializable
internal data class TvRelease(val id: Long, val t: String, val a: String, val date: String, val genre: String = "", val n: Int = 1, val img: String? = null, val piste: TvReleaseSong) {
    val day: LocalDate get() = LocalDate.parse(date)
    val key: String get() = syncText("${piste.t.substringBefore(" (")}|${ArtistHelper.primaryArtist(piste.a)}")
}

@Serializable
private data class TvReleaseList(val sorties: List<TvRelease> = emptyList())

/** [mine] are by the viewer's own artists, [all] the big ones in France. */
internal class TvReleaseNews(val mine: List<TvRelease>, val all: List<TvRelease>) {
    /** Newest week first, and in each week the viewer's artists before the others. */
    val weeks: List<Pair<LocalDate, List<TvRelease>>> =
        (mine + all).distinctBy { it.id }.distinctBy { it.key }.groupBy { tvFriday(it.day) }.toList().sortedByDescending { it.first }.take(6)
}

/** A week of music runs from Friday to Thursday. */
internal fun tvFriday(day: LocalDate = LocalDate.now()): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.FRIDAY))

internal fun tvWeekTitle(friday: LocalDate, today: LocalDate = LocalDate.now()): String =
    if (friday == tvFriday(today)) tr("Cette semaine") else tr("Vendredi {0}", friday.format(DateTimeFormatter.ofPattern(tr("d MMMM"), tvLocale)))

/** The last four weeks, or a little further back when they were quiet. */
internal fun tvRadar(found: List<TvRelease>, today: LocalDate = LocalDate.now()): List<TvRelease> {
    val sorted = found.distinctBy { it.id }.sortedByDescending { it.date }.distinctBy { it.key }
    return sorted.filter { it.day >= today.minusDays(28) }.takeIf { it.size >= 10 }?.take(40) ?: sorted.take(10)
}

/** The artists found most in the library, liked songs counting most. A long playlist by one artist does not hide the others. */
internal fun tvLibraryArtists(playlists: List<SavedPlaylist>, limit: Int): List<String> {
    val score = HashMap<String, Int>()
    val names = HashMap<String, String>()
    playlists.forEach { playlist ->
        val worth = if (playlist.isTvLikes) 3 else 1
        playlist.tracks.groupingBy { ArtistHelper.primaryArtist(it.artist).trim() }.eachCount().forEach { (name, count) ->
            if (name.isEmpty() || name.equals("Various Artists", true)) return@forEach
            val key = syncText(name)
            names.putIfAbsent(key, name)
            score.merge(key, worth * if (playlist.isTvLikes) count else count.coerceAtMost(5), Int::plus)
        }
    }
    return score.entries.sortedByDescending { it.value }.take(limit).map { names.getValue(it.key) }
}

@Singleton
internal class TvReleaseFinder @Inject constructor(
    @ApplicationContext context: Context,
    private val http: OkHttpClient,
    private val playlists: PlaylistRepository,
) {
    private val seen = context.getSharedPreferences("tv_releases", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var kept: Pair<LocalDate, TvReleaseNews>? = null

    /** Whether this week's releases have not been opened yet. */
    fun isNew() = seen.getString("week", null) != tvFriday().toString()
    fun opened() = seen.edit().putString("week", tvFriday().toString()).apply()

    /** Read once a day. */
    suspend fun find(): TvReleaseNews = lock.withLock {
        val today = LocalDate.now()
        kept?.takeIf { it.first == today }?.let { return it.second }
        withContext(Dispatchers.IO) {
            val artists = tvLibraryArtists(playlists.getAll(), 25)
            val five = Semaphore(5)
            coroutineScope {
                val all = async { tryRead(null) }
                val mine = artists.map { name -> async { five.withPermit { tryRead(name) } } }.awaitAll()
                val big = all.await()
                val answered = mine.filterNotNull()
                if (big == null && answered.isEmpty()) throw IOException("Releases unavailable")
                TvReleaseNews(tvRadar(answered.flatten()), big.orEmpty()).also {
                    // A half read answer is shown, but asked for again the next time.
                    if (big != null && answered.size >= artists.size * 0.8) kept = today to it
                }
            }
        }
    }

    private fun tryRead(artist: String?): List<TvRelease>? = try {
        val url = "https://spunes.vercel.app/api/sorties".toHttpUrl().newBuilder().apply { if (artist != null) addQueryParameter("artiste", artist) }.build()
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) null
            else syncJson.decodeFromString(TvReleaseList.serializer(), response.body?.string().orEmpty()).sorties
        }
    } catch (failure: IOException) {
        null
    } catch (failure: IllegalArgumentException) {
        android.util.Log.w("LastWaveTv", "Unreadable releases", failure)
        null
    }
}

/** Only says whether there is something new, so opening Home loads nothing more. */
@HiltViewModel
internal class TvHomeNewsViewModel @Inject constructor(private val finder: TvReleaseFinder) : ViewModel() {
    fun isNew() = finder.isNew()
}

@HiltViewModel
internal class TvReleasesViewModel @Inject constructor(private val finder: TvReleaseFinder, private val player: MusicPlayer) : ViewModel() {
    var news by mutableStateOf<TvReleaseNews?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    private var loading: Job? = null

    init { load() }

    fun load() {
        if (loading?.isActive == true) return
        failed = false
        loading = viewModelScope.launch {
            try { news = finder.find() }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                android.util.Log.w("LastWaveTv", "Releases unavailable", failure)
                failed = true
            }
        }
    }

    fun opened() = finder.opened()

    fun play(list: List<TvRelease>, index: Int, label: String) = player.playQueue(list.map { it.piste.playable() }, index, label)
}

@Composable
internal fun TvReleasesScreen(onNavigate: (String) -> Unit, viewModel: TvReleasesViewModel = hiltViewModel()) {
    val news = viewModel.news
    if (viewModel.failed) TvErrorPage(tr("Les sorties ne répondent pas pour l'instant."), viewModel::load)
    else {
        if (news != null) LaunchedEffect(Unit) { viewModel.opened() }
        TvReleasesPage(news, onNavigate) { list, index, label -> viewModel.play(list, index, label); onNavigate("tv_player") }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvReleasesPage(news: TvReleaseNews?, onNavigate: (String) -> Unit, onPlay: (List<TvRelease>, Int, String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 40.dp)) {
        item("title") { TvHeading(tr("Sorties du vendredi")) }
        item("actions") {
            TvButtonRow {
                val latest = news?.weeks?.firstOrNull()
                if (latest != null) item("play") { TvButton(tr("Tout lire"), { onPlay(latest.second, 0, tr("Sorties du vendredi")) }, icon = Icons.Rounded.PlayArrow) }
                item("radar") { TvButton(tr("Radar des sorties"), { onNavigate(TV_RADAR_ROUTE) }, icon = Icons.Rounded.Radar, vivid = 0) }
            }
        }
        if (news == null) item("loading") { TvLoading(tr("Chargement des sorties"), TvLoadingShape.SHELVES) }
        news?.weeks?.forEach { (friday, list) ->
            tvBrowseRow(tvWeekTitle(friday), list.mapIndexed { index, release ->
                val single = release.n < 3
                TvBrowseCard(release.t, if (single) release.a else "${release.a} · ${tvCount(release.n, "titre")}", release.img, release.piste.playable().takeIf { single }) {
                    // A single starts at once, an album opens.
                    if (single) onPlay(list, index, tr("Sorties du vendredi")) else onNavigate(Screen.AlbumDetail.createRoute(release.t, release.a))
                }
            }, friday.toString())
        }
    }
}

@Composable
internal fun TvRadarScreen(onNavigate: (String) -> Unit, viewModel: TvReleasesViewModel = hiltViewModel()) {
    if (viewModel.failed) TvErrorPage(tr("Le radar ne répond pas pour l'instant."), viewModel::load)
    else TvRadarPage(viewModel.news?.mine) { list, index -> viewModel.play(list, index, tr("Radar des sorties")); onNavigate("tv_player") }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvRadarPage(list: List<TvRelease>?, onPlay: (List<TvRelease>, Int) -> Unit) {
    val day = remember { DateTimeFormatter.ofPattern(tr("d MMMM"), tvLocale) }
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp)) {
        item("title") { TvHeading(tr("Radar des sorties")) }
        when {
            list == null -> item("loading") { TvLoading(tr("Recherche des nouveautés de tes artistes")) }
            list.isEmpty() -> item("empty") { TvEmptyPage(Icons.Rounded.NewReleases, tr("Rien de neuf pour l'instant"), detail = tr("Ajoute des playlists ou like des titres : les nouveautés de tes artistes arrivent ici.")) }
            else -> {
                item("play") { TvButtonRow { item { TvButton(tr("Tout lire"), { onPlay(list, 0) }, icon = Icons.Rounded.PlayArrow) } } }
                itemsIndexed(list, key = { _, release -> release.id }) { index, release ->
                    TvTrackRow(release.piste.t, "${release.piste.a} · ${release.day.format(day)}", release.img, { onPlay(list, index) }, track = release.piste.playable())
                }
            }
        }
    }
}
