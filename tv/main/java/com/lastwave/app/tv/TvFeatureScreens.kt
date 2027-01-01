@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.playback.toPlayableTrack
import com.lastwave.app.ui.discover.DiscoverViewModel
import com.lastwave.app.ui.genres.GENRE_PERIODS
import com.lastwave.app.ui.genres.GenreDetailSort
import com.lastwave.app.ui.genres.GenresViewModel
import com.lastwave.app.ui.newreleases.NewReleasesViewModel
import com.lastwave.app.ui.player.LocalMusicPlayer
import com.lastwave.app.ui.stats.*

@Composable
internal fun TvDiscoverScreen(onNavigate: (String) -> Unit, viewModel: DiscoverViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val player = LocalMusicPlayer.current
    val queue = remember(state.tracks) { state.tracks.map { it.toPlayableTrack() } }
    val play: (Int) -> Unit = { index ->
        player.playDiscoverQueue(queue, index)
        onNavigate("tv_player")
    }
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp)) {
        item("title") { TvHeading(tr("Découvrir")) }
        item("actions") {
            TvPillRow((if (queue.isEmpty()) emptyList<TvOption>() else listOf(tvAction(tr("Tout lire")) { play(0) }, tvAction(tr("Enregistrer en playlist")) { viewModel.saveAsPlaylist() })) + listOf(
                tvAction(tr("Surprends-moi")) { viewModel.surpriseMe() },
                tvAction(if (state.isRefreshing) tr("Actualisation…") else tr("Actualiser")) { if (!state.isRefreshing) viewModel.refresh() },
            ))
        }
        val error = state.error
        if (state.tracks.isEmpty()) item("status") {
            when {
                state.isLoading || state.isRefreshing -> TvLoading(tr("Chargement des recommandations"))
                error != null -> TvMessage(error, viewModel::loadInitial)
                else -> TvMessage(tr("Pas encore de recommandations."), viewModel::refresh)
            }
        }
        featureTracks(state.tracks, play)
        if (!state.endReached && state.tracks.isNotEmpty()) item("more") { TvMoreSongs(state.tracks.size, state.isLoadingMore, viewModel::loadMore) }
    }
    state.saveResultMessage?.let { TvNoticeDialog(it, viewModel::dismissSaveResult) }
}

@Composable
internal fun TvGenresScreen(onNavigate: (String) -> Unit, viewModel: GenresViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val player = LocalMusicPlayer.current
    val genre = state.detailGenre
    BackHandler(genre != null && !LocalTvMenu.current.inUse) { viewModel.closeDetail() }
    // Back from a genre returns to its row.
    var last by remember { mutableStateOf<String?>(null) }
    val lastRow = remember { FocusRequester() }
    LaunchedEffect(genre) {
        if (genre != null) last = genre
        else if (last != null) {
            repeat(2) { withFrameNanos { } }
            lastRow.requestFocus()
            last = null
        }
    }
    val places = rememberSaveableStateHolder()
    places.SaveableStateProvider(genre ?: "") {
        LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp)) {
            item("title") { TvHeading(genre ?: tr("Tes genres")) }
            val error = state.error
            if (genre == null) {
                item("periods") {
                    TvPillRow(GENRE_PERIODS.map { (period, label) -> TvOption(tvFr(label), period == state.period) { viewModel.setPeriod(period) } })
                }
                if (state.stats.isEmpty()) item("status") {
                    when {
                        state.isLoading -> TvLoading(tr("Chargement de tes genres"))
                        error != null -> TvMessage(error, viewModel::retryGenres)
                        else -> TvMessage(tr("Pas encore de genres pour cette période. Choisis-en une autre, ou écoute plus de musique."))
                    }
                }
                itemsIndexed(state.stats, key = { index, _ -> index }) { _, stat ->
                    TvSettingRow(stat.name, stat.count.toString(), { viewModel.openDetail(stat.name) }, if (stat.name == last) Modifier.focusRequester(lastRow) else Modifier)
                }
            } else {
                item("actions") {
                    TvPillRow(listOf(
                        tvAction(tr("Lancer un mix")) { if (!state.detailLoading) viewModel.startMix(genre) },
                        tvAction(if (state.isDiscoverMode) tr("Titres que tu connais") else tr("Découvrir des titres")) {
                            if (state.isDiscoverMode) viewModel.showYourTracks() else viewModel.discoverMore(genre)
                        },
                    ) + tvChoices(GenreDetailSort.entries, state.detailSort, { if (it == GenreDetailSort.AZ) tr("De A à Z") else tr("Populaires") }) { viewModel.setDetailSort(it) })
                }
                if (state.detailTracks.isEmpty()) item("status") {
                    if (state.detailLoading) TvLoading(tr("Chargement des titres")) else TvMessage(tr("Aucun titre trouvé.")) { viewModel.loadDetailPage(reset = true) }
                }
                featureTracks(state.detailTracks) { index ->
                    player.playQueue(state.detailTracks.map { it.toPlayableTrack() }, startIndex = index, sourceLabel = genre)
                    onNavigate("tv_player")
                }
                if (state.detailHasMore && !state.isDiscoverMode && state.detailTracks.isNotEmpty()) {
                    item("more") { TvMoreSongs(state.detailTracks.size, state.detailLoading) { viewModel.loadDetailPage() } }
                }
            }
        }
    }
    // A failed action inside a list that is on screen. An empty page says it in place.
    state.error?.takeIf { genre != null || state.stats.isNotEmpty() }?.let { TvNoticeDialog(it) { viewModel.dismissError() } }
}

@Composable
internal fun TvNewReleasesScreen(onNavigate: (String) -> Unit, viewModel: NewReleasesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp)) {
        item("title") { TvHeading(tr("Nouveautés")) }
        item("actions") {
            TvPillRow((if (state.tracks.isEmpty()) emptyList<TvOption>() else listOf(
                tvAction(tr("Tout lire")) { viewModel.playAll(); onNavigate("tv_player") },
                tvAction(tr("Aléatoire")) { viewModel.shuffle(); onNavigate("tv_player") },
            )) + tvAction(if (state.isRefreshing) tr("Actualisation…") else tr("Actualiser")) { if (!state.isRefreshing) viewModel.refresh() })
        }
        val error = state.error
        if (state.tracks.isEmpty()) item("status") {
            when {
                state.isLoading || state.isRefreshing -> TvLoading(tr("Chargement des nouveautés"))
                error != null -> TvMessage(error, viewModel::refresh)
                else -> TvMessage(tr("Aucune nouveauté pour l'instant."), viewModel::refresh)
            }
        }
        itemsIndexed(state.tracks, key = { index, _ -> index }) { index, track ->
            val playable = PlayableTrack(
                title = track.title, artist = track.artist, album = track.album, artworkUrl = track.artworkUrl,
                videoId = track.videoId.takeIf(String::isNotBlank), durationMs = track.durationSeconds?.takeIf { it > 0 }?.times(1_000L),
            )
            TvTrackRow(track.title, track.artist, track.artworkUrl, {
                viewModel.playTrack(index)
                onNavigate("tv_player")
            }, track = playable)
        }
        if (!state.endReached && state.tracks.isNotEmpty()) item("more") { TvMoreSongs(state.tracks.size, state.isLoadingMore, viewModel::loadMore) }
    }
}

@Composable
internal fun TvStatsScreen(onNavigate: (String) -> Unit, viewModel: ListeningStatsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val player = LocalMusicPlayer.current
    var section by rememberSaveable { mutableStateOf("Aperçu") }
    var metricDetail by remember { mutableStateOf<String?>(null) }
    val inspect: (String) -> Unit = { metricDetail = it }
    LazyVerticalGrid(
        GridCells.Fixed(3), Modifier.fillMaxSize().focusRestorer(),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp),
    ) {
        wide("title") { TvHeading(tr("Statistiques d'écoute")) }
        wide("ranges") {
            TvPillRow(tvChoices(StatsTimeRange.entries, state.selectedRange, { tvFr(it.label) }) { viewModel.setTimeRange(it) } +
                tvAction(if (state.isRefreshing) tr("Actualisation…") else tr("Actualiser")) { if (!state.isRefreshing) viewModel.refresh() })
        }
        wide("sections") { TvPillRow(tvChoices(listOf("Aperçu", "Chronologie", "Classement", "Habitudes", "Activité"), section, { tr(it) }) { section = it }) }
        if (state.totalPlays == 0) wide("status") {
            if (state.isLoading) TvLoading(tr("Chargement des statistiques"), TvLoadingShape.CARDS)
            else TvMessage(tr("Rien d'écouté pendant cette période. Choisis-en une autre, ou lance d'abord de la musique."))
        } else when (section) {
            "Aperçu" -> {
                featureStat("listening", tr("Temps d'écoute"), state.totalListeningLabel, inspect)
                featureStat("plays", tr("Écoutes"), state.totalPlays.toString(), inspect)
                state.consistency?.let { consistency ->
                    featureStat("consistency", tr("Régularité"), tr("{0}/100 · {1} · {2} jours actifs cette semaine", consistency.score, tvFr(consistency.rating), consistency.activeDaysThisWeek), inspect)
                    featureStat("session", tr("Session moyenne"), "${consistency.avgSessionMinutes} min", inspect)
                    featureStat("active_days", tr("Jours actifs cette semaine"), consistency.activeDaysThisWeek.toString(), inspect)
                    featureStat("streak", tr("Série en cours"), tvCount(consistency.streakDays, "jour"), inspect)
                }
                state.stages?.let { stages ->
                    listOf(stages.deepFocus, stages.flowState, stages.discovery).forEachIndexed { index, stage ->
                        featureStat("stage:$index", tvFr(stage.name), "${stage.percent}% · ${stage.durationLabel} · ${tvFr(stage.description)}", inspect)
                    }
                }
                state.weeklyRhythm?.let { rhythm ->
                    featureStat("weekday", tr("Moyenne en semaine"), rhythm.weekdayAvgLabel, inspect)
                    featureStat("weekend", tr("Moyenne le week-end"), rhythm.weekendAvgLabel, inspect)
                }
                state.monthComparison?.let { months ->
                    featureStat("this_month", tr("Ce mois-ci"), months.thisMonthLabel, inspect)
                    featureStat("last_month", tr("Le mois dernier"), months.lastMonthLabel, inspect)
                }
                state.records?.let { records ->
                    featureStat("best_day", tr("Meilleur jour"), tr("{0} · {1} écoutes · {2}", records.bestDayDate, records.bestDayPlays, records.bestDayDurationLabel), inspect)
                    featureStat("best_week", tr("Meilleure semaine"), tr("{0} écoutes · {1}", records.bestWeekPlays, records.bestWeekDurationLabel), inspect)
                    featureStat("best_month", tr("Meilleur mois"), tr("{0} écoutes · {1}", records.bestMonthPlays, records.bestMonthDurationLabel), inspect)
                    featureStat("longest_streak", tr("Plus longue série"), tvCount(records.longestStreakDays, "jour"), inspect)
                }
            }
            "Chronologie" -> {
                wide("metrics") { TvPillRow(tvChoices(TimelineMetric.entries, state.selectedTimelineMetric, { tvFr(it.label) }) { viewModel.setTimelineMetric(it) }) }
                featureStat("peak", tr("Pic"), "${state.peakSegmentName} · ${state.peakSegmentDuration}", inspect)
                if (state.timelineBars.isNotEmpty()) wide("timeline") {
                    // Kept, or every redraw of the page would move the choice back to the peak.
                    TvBars(remember(state.timelineBars) {
                        val top = state.timelineBars.maxOf { it.value }.coerceAtLeast(0.001f)
                        state.timelineBars.map { TvBar(it.label, it.valueLabel, it.value / top, it.isPeak) }
                    })
                }
            }
            "Classement" -> {
                wide("categories") { TvPillRow(tvChoices(CategoryFilter.entries, state.selectedCategory, { tvFr(it.label) }) { viewModel.setCategory(it) }) }
                state.categoryItems.forEachIndexed { index, ranked ->
                    featureStat("category:$index", "${ranked.rank}. ${ranked.title}", "${ranked.subtitle} · ${ranked.durationLabel}", inspect)
                }
                wide("tracks_title") { TvHeading(tr("Titres de cette période")) }
                itemsIndexed(state.tracksInRange, span = { _, _ -> GridItemSpan(maxLineSpan) }, key = { index, _ -> "rank:$index" }) { _, track ->
                    val playable = PlayableTrack(track.title, track.artist, artworkUrl = track.artworkUrl)
                    TvTrackRow(track.title, tr("{0} · {1} écoutes · {2}", track.artist, track.playCount, track.durationLabel), track.artworkUrl, {
                        player.play(playable)
                        onNavigate("tv_player")
                    }, track = playable)
                }
            }
            "Habitudes" -> {
                state.habits?.let { habits ->
                    featureStat("sessions", tr("Sessions"), habits.totalSessions.toString(), inspect)
                    featureStat("average", tr("Session moyenne"), habits.avgSessionLabel, inspect)
                    featureStat("longest", tr("Session la plus longue"), habits.longestSessionLabel, inspect)
                    featureStat("per_day", tr("Sessions par jour"), habits.sessionsPerDay, inspect)
                    featureStat("most_active", tr("Jour le plus actif"), tvFr(habits.mostActiveDay), inspect)
                    featureStat("peak_slot", tr("Moment d'écoute favori"), habits.peakTimelineSlot, inspect)
                }
                state.concentration?.let { concentration ->
                    featureStat("top3", tr("Part des trois premiers"), "${concentration.top3SharePercent}%", inspect)
                    featureStat("avg_plays", tr("Écoutes moyennes par titre"), concentration.avgPlaysPerTrack, inspect)
                    featureStat("unique", tr("Titres différents"), concentration.uniqueTracksCount.toString(), inspect)
                    featureStat("top1", tr("Titre numéro un"), "${concentration.top1Percent}% · ${concentration.top1DurationLabel}", inspect)
                    featureStat("top23", tr("Titres deux et trois"), "${concentration.top2To3Percent}% · ${concentration.top2To3DurationLabel}", inspect)
                    featureStat("others", tr("Autres titres"), "${concentration.othersPercent}% · ${concentration.othersDurationLabel}", inspect)
                }
            }
            "Activité" -> {
                wide("hourly_title") { TvHeading(tr("Rythme par heure")) }
                if (state.hourlyRhythm.isNotEmpty()) wide("hourly") {
                    TvBars(remember(state.hourlyRhythm) { state.hourlyRhythm.map { TvBar("${it.label}:00", tvCount(it.count, "écoute"), it.fraction, it.isPeak) } })
                }
                wide("daily_title") { TvHeading(tr("Activité d'écoute")) }
                state.activityHeatmap.forEachIndexed { index, day -> featureStat("day:$index", day.dateString, day.durationLabel, inspect) }
            }
        }
    }
    metricDetail?.let { TvNoticeDialog(it) { metricDetail = null } }
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.featureStat(key: String, title: String, value: String, inspect: (String) -> Unit) {
    item(key = key) { TvStatTile(title, value) { inspect("$title\n$value") } }
}

/** The figure large, the rest of [value] (after its first " · ") small. */
@Composable
internal fun TvStatTile(title: String, value: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TvAction(title, onClick, Modifier.fillMaxWidth().heightIn(min = 116.dp), focusScale = 1.03f, color = colors.surfaceContainerLow) { focused ->
        val soft = if (focused) colors.surface else colors.onSurfaceVariant
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                value.substringBefore(" · "), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                color = if (focused) colors.surface else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(value.substringAfter(" · ", ""), style = MaterialTheme.typography.bodySmall, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal class TvBar(val label: String, val value: String, val fraction: Float, val peak: Boolean)

/** A bar per entry. The remote moves along the bars and the focused one says its value. */
@Composable
internal fun TvBars(bars: List<TvBar>) {
    val colors = MaterialTheme.colorScheme
    var shown by remember(bars) { mutableIntStateOf(bars.indexOfFirst { it.peak }.coerceAtLeast(0)) }
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(20.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        bars.getOrNull(shown)?.let { Text("${it.label} · ${it.value}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        Row(Modifier.fillMaxWidth().height(170.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            bars.forEachIndexed { index, bar ->
                TvAction(
                    "bar:$index", { shown = index },
                    Modifier.weight(1f).fillMaxHeight().onFocusChanged { if (it.isFocused) shown = index }.semantics { contentDescription = "${bar.label}: ${bar.value}" },
                    shape = RoundedCornerShape(8.dp), focusScale = 1f, color = Color.Transparent,
                    focusedColor = colors.surfaceContainerHighest, focusedContentColor = colors.onSurface,
                ) { focused ->
                    Box(Modifier.fillMaxSize().padding(horizontal = 3.dp), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            Modifier.fillMaxWidth().fillMaxHeight(bar.fraction.coerceIn(0.02f, 1f))
                                .background(if (focused) colors.onSurface else if (bar.peak) colors.primary else colors.onSurface.copy(alpha = 0.35f), RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)),
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            // Too many labels do not fit under their bars: name every third one.
            val step = if (bars.size > 12) 3 else 1
            bars.forEachIndexed { index, bar ->
                Text(
                    if (index % step == 0) bar.label else "", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                )
            }
        }
    }
}

private fun LazyListScope.featureTracks(tracks: List<GeneratedTrack>, play: (Int) -> Unit) {
    itemsIndexed(tracks, key = { index, _ -> index }) { index, track ->
        TvTrackRow(track.name, track.artist, track.artworkUrl, { play(index) }, track = track.toPlayableTrack())
    }
}

/** Fetches the next page as soon as the end of a list comes near. The button stays, so the focus has a place to wait. */
@Composable
private fun TvMoreSongs(count: Int, loading: Boolean, load: () -> Unit) {
    // Once for each length, or a page that fails would be asked for again and again.
    var asked by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(count) { if (asked != count) { asked = count; load() } }
    TvButton(if (loading) tr("Chargement d'autres titres…") else tr("Charger plus de titres"), { if (!loading) load() })
}
