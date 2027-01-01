package com.lastwave.app.tv

import java.util.Locale
import android.content.res.Configuration
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import org.robolectric.android.controller.ActivityController
import org.junit.After
import org.robolectric.shadows.ShadowChoreographer
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.SuccessResult
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.lastwave.app.data.local.AccentMode
import com.lastwave.app.data.local.EqualizerSettings
import com.lastwave.app.data.local.MiscSettings
import com.lastwave.app.data.local.ThemeMode
import com.lastwave.app.data.lyrics.LyricLine
import com.lastwave.app.data.lyrics.LyricSyllable
import com.lastwave.app.data.music.HomeChip
import com.lastwave.app.data.repository.ThemeUiState
import com.lastwave.app.data.search.SearchResultItem
import com.lastwave.app.data.search.SearchTab
import com.lastwave.app.data.update.UpdateInfo
import com.lastwave.app.playback.LoudnessSettings
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.MusicPlayerState
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.playback.PlaybackProgressState
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.player.LyricsUiState
import com.lastwave.app.ui.player.toThemeSpec
import com.lastwave.app.ui.search.SearchStatus
import com.lastwave.app.ui.search.SearchUiState
import com.lastwave.app.ui.settings.HomeSectionsViewModel
import com.lastwave.app.ui.settings.SettingsScreenState
import com.lastwave.app.ui.settings.SettingsViewModel
import com.lastwave.app.ui.settings.autoeq.AutoEqViewModel
import com.lastwave.app.ui.theme.LastWaveTheme
import com.lastwave.app.ui.theme.Md3SchemeBuilder
import io.mockk.every
import io.mockk.mockk
import java.io.File
import com.lastwave.app.data.wrapped.WrappedHabitsSummary
import com.lastwave.app.data.wrapped.WrappedRankedArtist
import com.lastwave.app.data.wrapped.WrappedRankedTrack
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Draws every TV page with made-up music into build/tv-screenshots, driving it with remote keys. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvScreenshotTest {
    private val names = listOf(
        "Midnight Harbor" to "Nova Reyes", "Paper Lanterns" to "The Quiet Coast", "Gravity Falls Slow" to "Imani Vale",
        "Neon Orchard" to "Kite Parade", "Letters to June" to "Sol Marrow", "Glass Rivers" to "Aster & Pine",
        "Second Sunrise" to "Lune Atlas", "Velvet Static" to "Ghost Avenue", "Hold the Morning" to "Marlowe",
        "Saffron Sky" to "Tara Devi", "Long Way Home" to "North Pier", "Echo Chamber Love" to "Vera Knox",
    )
    private val tracks = names.mapIndexed { index, (title, artist) ->
        PlayableTrack(title = title, artist = artist, album = "Coastlines", artworkUrl = "https://art.test/$index", durationMs = 214_000L)
    }
    private var controller: ActivityController<ComponentActivity>? = null
    private val activity: ComponentActivity get() = checkNotNull(controller).get()
    private val focusLog = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val covers = AtomicInteger()

    @Before
    fun setUp() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Coil.setImageLoader(ImageLoader.Builder(context).components {
            add(Interceptor { chain ->
                val request = chain.request
                covers.incrementAndGet()
                var cover = fakeCover(request.data.toString())
                request.transformations.forEach { cover = it.transform(cover, chain.size) }
                SuccessResult(BitmapDrawable(context.resources, cover), request, DataSource.MEMORY)
            })
        }.build())
    }

    /** Compose keeps one frame clock for the whole run. A screen left moving would freeze it for the next test. */
    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
        controller = null
        idle(200)
    }

    @Test fun welcome() = page("01-welcome", menu = false) {
        TvWelcomeLayout(null, listOf(
            TvPageAction("Continue as guest", Icons.Rounded.PlayArrow) {}, TvPageAction("Connect YouTube Music", Icons.Rounded.Person) {},
            TvPageAction("Restore a backup", Icons.Rounded.FolderOpen) {}, TvPageAction("Open downloads", Icons.Rounded.Download) {},
        ))
    }

    @Test fun home() {
        page("02-home", fullScreen = true) { HomePage() }
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        save("03-home-card")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        save("04-home-songs")
        // Up goes back shelf by shelf, and only leaves the page for the menu from its first row.
        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(opened).isEmpty()
        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(opened).containsExactly(Screen.Search.createRoute())
    }

    @Test fun menu() {
        page("05-explore", route = "tv_explore") { TvExploreScreen {} }
        press(KeyEvent.KEYCODE_DPAD_UP)
        save("06-menu-open")
    }

    @Test fun player() {
        player("07-player-lyrics", TvPanel.LYRICS)
        ambient("22-ambient-lyrics")
        player("08-player-cover", null)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        save("30-seek-bubble")
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)
        ambient("23-ambient-cover")
        // The first press only brings the controls back. Up from Play then reaches the button over the bar, and after it the menu.
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        save("50-player-buttons")
        player("51-player-menu", null)
        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(opened).containsExactly(Screen.Search.createRoute())
        player("09-player-queue", TvPanel.QUEUE)
        player("10-player-light", TvPanel.LYRICS, light = true)
        player("28-karaoke", TvPanel.LYRICS_FULL)
        ambient("29-karaoke-ambient")
    }

    @Test fun details() {
        page("11-album", fullScreen = true, route = Screen.Playlist.route) {
            TvDetailLayout(
                "Coastlines", "Nova Reyes · 2026 · 12 songs", "https://art.test/0", {},
                listOf(TvPageAction("Shuffle", Icons.Rounded.Shuffle) {}, TvPageAction("Go to artist", Icons.Rounded.Person) {}, TvPageAction("Save to library", Icons.Rounded.LibraryAdd) {}),
                about = "Recorded over one winter by the sea, Coastlines is the third album by Nova Reyes and the first made with a full band.",
                kind = "Album", photo = "https://art.test/photo",
            ) { songRows() }
        }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN)
        save("12-album-song")
    }

    @Test fun leaving() {
        page(null, fullScreen = true) { HomePage() }
        press(KeyEvent.KEYCODE_BACK)
        save("04b-leaving")
        assertThat(ShadowDialog.getLatestDialog()?.isShowing).isTrue()
        // OK pressed by mistake stays in the app.
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(ShadowDialog.getLatestDialog()?.isShowing).isFalse()
    }

    /** German has the longest words, so it shows first where a text no longer fits. */
    @Test fun languages() {
        fun speak(language: String) = InstrumentationRegistry.getInstrumentation().targetContext.let { context ->
            tvLoadWords(context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }))
        }
        try {
            speak("pt-BR")
            assertThat(listOf(tr("Accueil"), tvFr("Home"), tvCount(0, "titre"), tr("Le nom d'une playlist"))).containsExactly("Início", "Início", "0 música", "Le nom d'une playlist").inOrder()
            speak("nl")
            assertThat(listOf(tr("Accueil"), tvFr("Liked Songs"), tvCount(0, "titre"), tr("Supprimer « {0} » ?", "Soirée"))).containsExactly("Home", "Liked Songs", "0 songs", "Delete “Soirée”?").inOrder()
            speak("de")
            page("70-german-home", fullScreen = true) { HomePage() }
            press(KeyEvent.KEYCODE_BACK)
            save("71-german-leaving")
            page("72-german-explore", route = "tv_explore") { TvExploreScreen {} }
            player("73-german-player", null)
        } finally {
            speak("fr")
        }
        assertThat(tr("Accueil")).isEqualTo("Accueil")
    }

    @Test fun search() {
        val actions = TvSearchActions({}, {}, {}, {}, {}, {}, {}, {}, { opened += it }, {})
        val route = Screen.Search.createRoute()
        page("13-search-recent", route = route) {
            TvSearchLayout(SearchUiState(recentSearches = listOf("nova reyes", "rain playlist", "lofi for work", "kite parade live")), null, actions)
        }
        val results = tracks.mapIndexed { index, it -> SearchResultItem(it.title, it.artist, "u$index", artworkUrl = it.artworkUrl) }
        page("13b-search-start", route = route) { TvSearchLayout(SearchUiState(), null, actions) }
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        save("13c-search-tiles")
        opened.clear()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(opened.single()).startsWith("tv_")
        assertWithMessage("each tile opens a list of its own").that(tvTiles.map { it.route }).containsNoDuplicates()
        val stations = listOf("franceinfo" to "Infos", "France Inter" to "", "RTL" to "Infos", "NRJ" to "Hits", "Skyrock" to "Rap", "FIP" to "Jazz").map { (name, style) -> TvStation(name, name, "https://radio.test/$name", g = style) }
        page("13d-radio", route = "tv_explore") { TvRadioLayout(TvRadioState(stations, stations[3], TvRadioSound.ON), {}, { _, _ -> }, {}) }
        page("13e-radio-none", route = "tv_explore") { TvRadioLayout(TvRadioState(emptyList()), {}, { _, _ -> }, {}) }
        page("14-search-songs", route = route) { TvSearchLayout(SearchUiState("coast", SearchTab.TRACKS, SearchStatus.RESULTS, results), null, actions) }
        page("15-search-artists", route = route) { TvSearchLayout(SearchUiState("coast", SearchTab.ARTISTS, SearchStatus.RESULTS, results), null, actions) }
    }

    @Test fun library() {
        page("16-library", route = Screen.Playlist.route) { LibraryPage() }
        // One press of Down for each row, and the page follows down to the other playlists.
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        save("16b-library-types")
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        save("16c-library-others")
    }

    @Test fun librarySearch() {
        val songs = tracks.map { com.lastwave.app.data.generate.GeneratedTrack(it.title, it.artist, url = "https://x/${it.title}", artworkUrl = it.artworkUrl, album = "Album") }
        val list = com.lastwave.app.data.playlist.SavedPlaylist(7, "This Is Lune Atlas", "", "custom", songs, 0L)
        page("16d-library-search", route = Screen.Playlist.route) { TvLibrarySearchPage("lune", {}, tvSearchLibrary(listOf(list), "lune"), { opened += it }) { _, _ -> } }
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(opened.last()).isEqualTo(Screen.PlaylistDetail.createRoute(7))
        page("16e-library-search-start", route = Screen.Playlist.route) { TvLibrarySearchPage("", {}, null, {}) { _, _ -> } }
    }

    @Test fun shelves() {
        var all by mutableStateOf(SyncShelves().create("Sport", 1)!!.first.all)
        page("16f-shelves", route = Screen.Playlist.route) { TvShelvesPage(all, { all = it }) { name -> all = all.filter { it.n != name } } }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(all.first().hidden).isTrue()
    }

    @Composable
    private fun LibraryPage() {
        TvLibraryLayout(
            tracks.map { TvBrowseCard(it.title, "50 titres", it.artworkUrl) {} }.let { cards ->
                listOf(TvHomeRow("This Is", listOf(TvBrowseCard("Tout lire", "En aléatoire", icon = Icons.Rounded.Shuffle) {}) + cards, "a"), TvHomeRow("Albums", cards.drop(4), "b"), TvHomeRow("Types de musique", listOf("Rap", "Pop", "R&B", "Afro", "Électro").map { TvBrowseCard(it, "143 titres") {} }, "c", TvRowStyle.TILES))
            },
            tracks.mapIndexed { index, it -> TvLibraryCard("$index", it.title, "${index * 7 + 9} songs", it.artworkUrl, {}) {} }, null,
            listOf(TvPageAction("Downloads", Icons.Rounded.Download) {}, TvPageAction("Device music", Icons.Rounded.FolderOpen) {}, TvPageAction("New playlist", Icons.Rounded.Add) {}),
            listOf(TvOption("Recent", true) {}, TvOption("Name", false) {}, TvOption("Oldest", false) {}),
        )
    }

    @Test fun settings() {
        page("17-settings", route = Screen.Settings.route) {
            TvSettingsLayout(listOf(
                TvSettingsGroup("Playback", Icons.Rounded.PlayCircle, listOf(
                    tvLink("Automix") {}, tvToggle("Keep playing similar songs", true) {}, tvToggle("Crossfade", false) {},
                    tvChoice("Crossfade length", 6, (1..12).toList(), { "$it s" }) {}, tvToggle("Music videos", true) {},
                )),
                TvSettingsGroup("Sound", Icons.Rounded.GraphicEq, emptyList()), TvSettingsGroup("Lyrics", Icons.Rounded.Lyrics, emptyList()),
                TvSettingsGroup("Appearance", Icons.Rounded.Palette, emptyList()), TvSettingsGroup("Find a setting", Icons.Rounded.Search, emptyList()),
            ))
        }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        save("18-settings-choice")
        assertThat(ShadowDialog.getLatestDialog()?.isShowing).isTrue()
    }

    @Test fun stats() = page("19-stats", route = "tv_explore") {
        androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
            TvHeading("Listening stats")
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                listOf("Listening time" to "42h 10m", "Consistency" to "86/100 · Great · You listen almost daily", "Best day" to "12 Oct · 96 plays").forEach { (title, value) ->
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { TvStatTile(title, value) {} }
                }
            }
            TvBars((0..23).map { TvBar("%02d".format(it), "${it * 3} plays", ((it * 7) % 24) / 23f, it == 17) })
        }
    }

    @Test fun identify() {
        page("20-identify", route = "tv_explore") { TvRecognitionLayout(null, false, null, null, null, {}, {}, {}, {}) }
        page("21-identified", route = "tv_explore") { TvRecognitionLayout(null, false, "Midnight Harbor", "Nova Reyes", "https://art.test/0", {}, {}, {}, {}) }
    }

    @Test fun `a held radio moves with the arrows and OK puts it down`() {
        var stations by mutableStateOf((1..24).map { TvStation("$it", "Radio $it", "https://radio.test/$it") })
        var played = 0
        page(null, route = "tv_explore") { TvRadioLayout(TvRadioState(stations), { played++ }, { station, by -> stations = tvMoved(stations, station, by) }, {}) }
        fun hold() {
            key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
            Thread.sleep(700)
            idle(200)
            key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        }
        fun place() = stations.indexOfFirst { it.id == "1" }
        hold()
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT)
        save("13f-radio-moving")
        assertThat(stations.take(3).map { it.id }).containsExactly("2", "3", "1").inOrder()
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertThat(place()).isEqualTo(2)
        repeat(6) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertThat(place()).isEqualTo(20)
        save("13g-radio-moved-far")
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(played).isEqualTo(0)
        // Put down, it is the one in focus: the arrows move the focus again, and OK plays.
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertThat(place()).isEqualTo(20)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(played).isEqualTo(1)
        hold()
        press(KeyEvent.KEYCODE_BACK)
        val before = stations
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertThat(stations).isEqualTo(before)
        assertThat(tvStationsInOrder(before.shuffled(), before.map { syncText(it.nom) })).isEqualTo(before)
    }

    @Test fun `holding OK opens options and its release presses nothing`() {
        var clicks = 0
        var holds = 0
        page(null) { TvCard("Song", "Artist", null, { clicks++ }, onHold = { holds++ }) }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(clicks to holds).isEqualTo(1 to 0)
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        // A long press is timed on the real clock.
        Thread.sleep(700)
        idle(200)
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(clicks to holds).isEqualTo(1 to 1)
        // What a panel sees when it takes the focus while OK is still held.
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, repeat = 1)
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(clicks to holds).isEqualTo(1 to 1)
    }

    @Test fun `Back goes to Home, from the page and from the menu, and asks nothing on the way`() {
        page(null, route = "tv_explore") { TvButton("Only button", {}) }
        press(KeyEvent.KEYCODE_BACK)
        assertThat(opened).containsExactly(Screen.MainShell.route)
        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK)
        assertThat(opened).containsExactly(Screen.MainShell.route, Screen.MainShell.route)
        assertThat(ShadowDialog.getLatestDialog()?.isShowing ?: false).isFalse()
    }

    @Test fun `OK in the menu on the same page returns to it`() {
        var clicks = 0
        page(null, route = "tv_explore") { TvButton("Only button", { clicks++ }) }
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertWithMessage("the page is already open").that(opened).isEmpty()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(clicks).isEqualTo(1)
        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(opened).hasSize(1)
    }

    @Test fun `the screen stays on while music plays and a resting viewer is noticed`() {
        var playing by androidx.compose.runtime.mutableStateOf(true)
        var rests = 0
        fun on(view: View): Boolean = view.keepScreenOn || (view is android.view.ViewGroup && (0 until view.childCount).any { on(view.getChildAt(it)) })
        fun awake() = on(activity.window.decorView)
        show(light = false) { TvStayOn(playing, { rests++ }, restMs = 1_500) { TvFocusScope { TvButton("Only button", {}) } } }
        assertThat(awake()).isTrue()
        // Here a window is never in front by itself.
        controller!!.topActivityResumed(true).windowFocusChanged(true)
        // The wait runs on the real clock.
        repeat(4) { Thread.sleep(600); press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertWithMessage("a key press starts the wait again").that(rests).isEqualTo(0)
        repeat(20) { Thread.sleep(100); idle(20) }
        assertThat(rests).isEqualTo(1)
        playing = false
        idle(200)
        assertThat(awake()).isFalse()
    }

    @Test fun wrapped() {
        val songs = tracks.mapIndexed { index, it ->
            WrappedRankedTrack(index + 1, "t$index", it.title, it.artist, "", 90 - index * 7, 1L, it.artworkUrl)
        }
        val artists = tracks.mapIndexed { index, it -> WrappedRankedArtist(index + 1, "a$index", it.artist, 210 - index * 9, 1L, 14.2 - index, it.artworkUrl) }
        val year = TvYear(2026, 18_231, 1_284, 312, 198, songs, artists, WrappedHabitsSummary(22, "10 PM", "", "August", 12, "12 days", emptyList()), "Pop", 24)
        var played = 0
        show(light = false) { TvFocusScope(fullScreen = true) { TvWrappedLayout(year) { played++ } } }
        val right = KeyEvent.KEYCODE_DPAD_RIGHT
        TvWrappedSlide.entries.forEach { slide ->
            idle(700)
            save("6${slide.ordinal}-wrapped-${slide.name.lowercase()}")
            press(if (slide == TvWrappedSlide.TIME) KeyEvent.KEYCODE_DPAD_CENTER else if (slide == TvWrappedSlide.SUMMARY) 0 else right)
        }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(played).isEqualTo(1)
        assertThat(TvYear(2026, 3, 1, 1, 1, songs.take(1), emptyList(), null, null, null).slides)
            .containsExactly(TvWrappedSlide.INTRO, TvWrappedSlide.TIME, TvWrappedSlide.SONG, TvWrappedSlide.SUMMARY).inOrder()
        assertThat(tvWrappedYear(java.time.LocalDate.of(2027, 1, 5)) to tvWrappedYear(java.time.LocalDate.of(2026, 12, 31))).isEqualTo(2026 to 2026)
        assertThat(tvMonth("August") to tvMonth("—")).isEqualTo("août" to null)
    }

    @Test fun `Down leaves the menu for the page`() {
        var clicks = 0
        page(null, route = "tv_explore") { TvButton("Only button", { clicks++ }) }
        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(clicks to opened).isEqualTo(1 to emptyList<String>())
    }

    @Test fun `Right from any settings group starts at its first setting`() {
        val changed = mutableListOf<String>()
        val groups = listOf("A", "B", "C", "D", "Find").map { name ->
            TvSettingsGroup(name, Icons.Rounded.PlayCircle, (1..12).map { index -> tvToggle("$name $index", true) { changed += "$name $index" } })
        }
        page(null, route = Screen.Settings.route) { TvSettingsLayout(groups) }
        val down = KeyEvent.KEYCODE_DPAD_DOWN
        press(down, down, down, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        press(down, down, down, down, down, down, KeyEvent.KEYCODE_DPAD_CENTER)
        // Back to the same group, and in again: from the top once more.
        press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(changed).containsExactly("D 1", "D 7", "D 1", "C 1").inOrder()
    }

    @Test fun `Right from Play and from the text goes to the songs`() {
        val played = mutableListOf<String>()
        page(null, fullScreen = true, route = Screen.Playlist.route) {
            TvDetailLayout("Coastlines", null, "https://art.test/0", {}, emptyList(), about = "Recorded by the sea. ".repeat(20)) {
                tracks.forEach { track -> item { TvDetailTrack(track, { played += track.title }) } }
            }
        }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(played).containsExactly(tracks[0].title, tracks[1].title).inOrder()
    }

    @Test fun `a text field takes the keyboard only after OK`() {
        var text by androidx.compose.runtime.mutableStateOf("")
        page(null) { TvTextField(text, { text = it }, "Name") }
        press(KeyEvent.KEYCODE_A)
        assertThat(text).isEmpty()
        press(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_A)
        assertThat(text).isEqualTo("a")
        press(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_B)
        assertThat(text).isEqualTo("a")
        page("24-text-field") { TvTextField("Road trip", {}, "Playlist name") }
    }

    @Test fun `a slider moves in steps and stops at its ends`() {
        assertThat(tvSliderStep(0f, 0.5f, -12f..12f)).isEqualTo(0.5f)
        assertThat(tvSliderStep(0.3f, -0.5f, -12f..12f)).isWithin(0.001f).of(0f)
        assertThat(tvSliderStep(12f, 0.5f, -12f..12f)).isEqualTo(12f)
        assertThat(tvSliderStep(-12f, -0.5f, -12f..12f)).isEqualTo(-12f)
        var gain by androidx.compose.runtime.mutableStateOf(0f)
        page("25-sliders") {
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                TvSliderRow("60 Hz", gain, -12f..12f, 0.5f, "%.1f dB".format(gain)) { gain = it }
                TvSettingRow("Preset", "Rock", {})
            }
        }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertThat(gain).isEqualTo(1f)
    }

    @Test fun `a finger moves a slider and it is written once the finger lifts`() {
        var gain by androidx.compose.runtime.mutableStateOf(0f)
        val written = mutableListOf<Float>()
        var row = androidx.compose.ui.geometry.Rect.Zero
        page(null) {
            TvSliderRow(
                "60 Hz", gain, -12f..12f, 0.5f, "", Modifier.onGloballyPositioned { row = it.boundsInWindow() }, { written += gain },
            ) { gain = it }
        }
        // The bar ends before the row's edge, the number and the gap between them: 20, 72 and 20 dp.
        val density = activity.resources.displayMetrics.density
        val end = row.right - 112 * density
        val middle = end - (row.width - 152 * density) * 0.55f / 2
        touch(end - 1f to row.center.y)
        assertThat(gain).isEqualTo(12f)
        assertThat(written).containsExactly(12f)
        touch(end - 1f to row.center.y, (end + middle) / 2 to row.center.y, middle to row.center.y)
        assertThat(gain).isEqualTo(0f)
        assertThat(written).containsExactly(12f, 0f).inOrder()
        // A finger that scrolls the page up over the slider leaves it alone.
        touch(end - 1f to row.center.y, end - 1f to row.center.y - 150f, end - 1f to row.center.y - 300f)
        assertThat(gain).isEqualTo(0f)
    }

    @Test fun `a finger seeks and a touch on hidden controls only shows them`() {
        val pressed = mutableListOf<TvControl>()
        val places = mutableListOf<Long>()
        val state = MusicPlayerState(current = tracks[0], queue = tracks, currentIndex = 0, isPlaying = true)
        show(light = false) {
            CompositionLocalProvider(LocalTvTouch provides true) {
                TvPlayerLayout(
                    state, MutableStateFlow(PlaybackProgressState(73_000L, 200_000L)), liked = false, panel = null, notice = null,
                    onSeek = { places += it }, onControl = { pressed += it },
                ) {}
            }
        }
        save("47-player-touch")
        val density = activity.resources.displayMetrics.density
        val bottom = activity.window.decorView.height.toFloat()
        // Up from the edge: 27 dp, the 40 dp buttons, a gap of 8 dp, then 54 dp whose upper 44 hold Play and the bar.
        val play = 70 * density to bottom - 107 * density
        ambient("48-ambient-touch")
        touch(play)
        assertThat(pressed).isEmpty()
        touch(play)
        assertThat(pressed).containsExactly(TvControl.PLAY)
        // The bar runs from Play to the right edge.
        val bar = play.second
        val centre = 508 * density
        touch(centre - 300f to bar, centre - 100f to bar, centre to bar)
        assertThat(places).hasSize(1)
        assertThat(places.single()).isIn(com.google.common.collect.Range.closed(95_000L, 105_000L))
    }

    @Test fun `a finger gets a back button on every page but Home`() {
        var back = 0
        fun open(route: String, menuPage: Boolean, playing: PlayableTrack? = tracks[2]) {
            show(light = false) {
                CompositionLocalProvider(LocalTvTouch provides true) {
                    androidx.activity.compose.BackHandler { back++ }
                    TvShell(route, playing, true, menuPage, { opened += it }) { TvFocusScope { TvMessage("Nothing here") {} } }
                }
            }
            val density = activity.resources.displayMetrics.density
            touch(50 * density to 49 * density)
        }
        // On Home the song playing stands there instead.
        open(Screen.MainShell.route, menuPage = true, playing = null)
        assertThat(back to opened).isEqualTo(0 to emptyList<String>())
        // From a page of the menu it goes Home, from a page opened on top of one it goes back.
        open(Screen.Settings.route, menuPage = true)
        assertThat(back to opened).isEqualTo(0 to listOf(Screen.MainShell.route))
        save("49-settings-touch")
        open(Screen.MainShell.route, menuPage = false)
        assertThat(back to opened).isEqualTo(1 to listOf(Screen.MainShell.route))
    }

    @Test fun `long title on a focused card`() = page("31-card-long-title") {
        TvCard("A very long song title that cannot fit on one card", "Nova Reyes", "https://art.test/1", {})
    }

    @Test fun browsingStates() {
        val actions = TvSearchActions({}, {}, {}, {}, {}, {}, {}, {}, { opened += it }, {})
        page("32-search-empty", route = Screen.Search.createRoute()) {
            TvSearchLayout(SearchUiState("zzzz", SearchTab.TRACKS, SearchStatus.EMPTY), null, actions)
        }
        page("33-album-numbers", fullScreen = true, route = Screen.Playlist.route) {
            TvDetailLayout("Coastlines", "Nova Reyes · 2026 · 12 songs", "https://art.test/0", {}, emptyList()) {
                tracks.forEach { track -> item { TvDetailTrack(track, {}) } }
            }
        }
        page("34-identify-listening", route = "tv_explore") { TvRecognitionLayout("Listening…", true, null, null, null, {}, {}, null, null) }
    }

    @Test fun soundPages() {
        val vm = mockk<SettingsViewModel>(relaxed = true)
        every { vm.uiState } returns MutableStateFlow(SettingsScreenState())
        every { vm.misc } returns MutableStateFlow(MiscSettings(spatialisation = true, crossfadeEnabled = true))
        every { vm.loudness } returns MutableStateFlow(LoudnessSettings())
        every { vm.equalizer } returns MutableStateFlow(EqualizerSettings(enabled = true))
        val auto = mockk<AutoEqViewModel>(relaxed = true)
        every { auto.enabled } returns MutableStateFlow(false)
        page("40-sound", route = Screen.Settings.route) { TvAudioSettingsScreen({}, vm, auto) }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        save("41-equalizer")
    }

    @Test fun homeSections() {
        val vm = mockk<HomeSectionsViewModel>(relaxed = true)
        val state = MutableStateFlow(HomeSectionsViewModel.UiState(isLoaded = true))
        every { vm.uiState } returns state
        every { vm.moveSection(any(), any()) } answers {
            state.value = state.value.copy(sections = state.value.sections.toMutableList().apply { add(secondArg(), removeAt(firstArg())) })
        }
        page("42-home-sections", route = Screen.Settings.route) { TvHomeSectionsScreen(vm) }
        // Raccourcis, This Is, then Albums: up twice from the same window, and it is first.
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU)
        idle(400)
        save("43-home-section-move")
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(state.value.sections.take(3).map { it.id }).containsExactly("library:albums", "library:shortcuts", "library:this_is").inOrder()
    }

    @Test fun updateAndAccount() {
        val info = UpdateInfo(
            isUpdateAvailable = true, latestVersion = "5.4", currentVersion = "5.3", downloadFileName = "tv.apk", downloadDigest = "x", releaseNotes = "## New\n- Faster start",
        )
        var offered by androidx.compose.runtime.mutableStateOf(false)
        page(null) {
            TvButton("Page", { offered = true })
            if (offered) TvUpdatePrompt(info, {}, {}, {})
        }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        save("46-update-offer")
        var asked = 0
        show(light = false) { TvShell("tv_explore", tracks[0], true, true, { opened += it }, { asked++ }) { TvFocusScope { TvExploreScreen {} } } }
        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT)
        save("47-update-button")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        assertThat(asked).isEqualTo(1)
        page("43-update-download", route = Screen.Settings.route) { TvUpdateLayout(info.copy(downloadProgress = 42), {}, {}, {}) }
        page("44-update-failed", route = Screen.Settings.route) { TvUpdateLayout(info.copy(installError = "The download stopped."), {}, {}, {}) }
        page("45-account-error", route = Screen.Settings.route) {
            TvYouTubeAccountLayout("Sign in to see your playlists.", false, false, "That sign-in has expired.", "", {}, {}, {}, {}, {})
        }
    }

    @Test fun addonsFromPhone() {
        var shown by androidx.compose.runtime.mutableStateOf(false)
        page(null) {
            TvButton("Page", { shown = true })
            if (shown) TvPhoneAddonsDialog({ shown = false }, collect = { null }) {}
        }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        save("47-addons-from-phone")
    }

    @Test fun loading() {
        page("26-loading-home") { TvLoading("Loading music", TvLoadingShape.SHELVES) }
        page("27-loading-album") { TvLoading("Loading album", TvLoadingShape.DETAIL) }
    }

    @Test fun `seeking stays inside the song`() {
        assertThat(tvSeekTarget(4_000L, -10_000L, 200_000L)).isEqualTo(0L)
        assertThat(tvSeekTarget(195_000L, 10_000L, 200_000L)).isEqualTo(200_000L)
        assertThat(tvSeekTarget(50_000L, 10_000L, 200_000L)).isEqualTo(60_000L)
    }

    @Test fun releases() {
        val today = java.time.LocalDate.now()
        val list = tracks.mapIndexed { index, it -> TvRelease(index.toLong(), if (index % 3 == 0) "${it.title} (album)" else it.title, it.artist, today.minusDays(index * 3L).toString(), n = if (index % 3 == 0) 12 else 1, img = it.artworkUrl, piste = TvReleaseSong(it.title, it.artist, img = it.artworkUrl)) }
        page("60-releases", route = TV_RELEASES_ROUTE) { TvReleasesPage(TvReleaseNews(list.take(4), list), {}) { _, _, _ -> } }
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        save("61-releases-week")
    }

    @Test fun radar() = page("62-radar", route = TV_RADAR_ROUTE) {
        TvRadarPage(tracks.mapIndexed { index, it -> TvRelease(index.toLong(), it.title, it.artist, java.time.LocalDate.now().minusDays(index.toLong()).toString(), img = it.artworkUrl, piste = TvReleaseSong(it.title, it.artist)) }) { _, _ -> }
    }

    @Composable
    private fun HomePage() {
        val cards = tracks.map { TvBrowseCard(it.title, it.artist, it.artworkUrl, it) {} }
        TvHomeLayout(
            rows = listOf(
                TvHomeRow("", cards.take(8), "a", TvRowStyle.GRID),
                TvHomeRow("Your mixes", cards.drop(3), "b"),
                TvHomeRow("Quick picks", cards, "c", TvRowStyle.SONGS),
                TvHomeRow("Top artists", cards.map { it.copy(title = it.subtitle.orEmpty(), subtitle = null) }, "d", TvRowStyle.CIRCLES),
            ),
            chips = listOf("Energize", "Relax", "Focus", "Commute").map { HomeChip(it) }, selectedChip = null,
            status = null, error = null, onChip = {}, onRadio = {}, onYear = {}, onReleases = {}, onArrange = {}, newReleases = true, onRefresh = {}, onMore = null,
        )
    }

    private fun androidx.compose.foundation.lazy.LazyListScope.songRows() = tracks.forEach { track ->
        item { TvTrackRow(track.title, track.artist, track.artworkUrl, {}, onHold = {}) }
    }

    private fun player(name: String, panel: TvPanel?, light: Boolean = false) {
        val state = MusicPlayerState(
            current = tracks[0], queue = tracks, currentIndex = 0, isPlaying = true, shuffleEnabled = true,
            audioCodec = "FLAC", samplingRateKHz = 96.0, sourceLabel = "Your mixes",
        )
        val progress = MutableStateFlow(PlaybackProgressState(73_000L, 214_000L))
        val lyrics = LyricsUiState.Success(
            listOf(
                "The harbor lights are calling low", "I left my coat beside the door", "And every wave that comes and goes",
                "Remembers what we waited for", "So hold me till the morning breaks", "Hold me till the tide is still", "We'll count the stars the water takes",
            ).mapIndexed { index, text ->
                val start = 50_000L + index * 8_000L
                LyricLine(start, text = text, syllables = text.split(' ').mapIndexed { word, it -> LyricSyllable(start + word * 1_200L, 1_100L, it) })
            },
            isSynced = true,
        )
        show(light) {
            TvShell(Screen.MainShell.route, tracks[0], true, false, { opened += it }) { TvFocusScope(fullScreen = true) {
                TvPlayerLayout(state, progress, liked = true, panel = panel, notice = null, onSeek = {}, onControl = {}) { shown ->
                    if (shown == TvPanel.QUEUE) TvPlayerQueue(state, mockk<MusicPlayer>(relaxed = true))
                    else TvLyricsList(lyrics, progress, 0L, 1f, false, LyricsStyle.WAVE.toThemeSpec(), null, null, large = shown == TvPanel.LYRICS_FULL) {}
                }
            } }
        }
        save(name)
    }

    private fun page(name: String?, menu: Boolean = true, fullScreen: Boolean = false, route: String = Screen.MainShell.route, content: @Composable () -> Unit) {
        show(light = false) { TvShell(route, tracks[2], menu, menu, { opened += it }) { TvFocusScope(fullScreen, content) } }
        repeat(40) { if (focusLog.last().contains("true")) return@repeat; Thread.sleep(50); idle(50) }
        if (name != null) save(name)
        assertWithMessage("something is focused on ${name ?: route}: $focusLog").that(focusLog.last()).contains("true")
    }

    private fun show(light: Boolean, content: @Composable () -> Unit) {
        close()
        focusLog.clear()
        covers.set(0)
        // The default is a frame every millisecond, which makes an endless animation take minutes.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val built = Robolectric.buildActivity(ComponentActivity::class.java)
        controller = built
        activity.setTheme(android.R.style.Theme_Material_NoActionBar_Fullscreen)
        built.setup()
        val dark = Md3SchemeBuilder.buildLastWaveDarkScheme(amoled = false)
        val theme = ThemeUiState(
            darkColorScheme = dark, lightColorScheme = Md3SchemeBuilder.buildMonochromeLightScheme(),
            themeMode = if (light) ThemeMode.LIGHT else ThemeMode.DARK, colorScheme = dark, amoled = false,
            mode = AccentMode.MANUAL, accentColorHex = "#C9FB00", isLastWaveTheme = true,
        )
        activity.setContent {
            CompositionLocalProvider(LocalTvArtistPhotos provides { "https://art.test/photo" }) { LastWaveTheme(theme) {
                MaterialTheme(tvColors(MaterialTheme.colorScheme), MaterialTheme.shapes, tvTypography()) {
                    val input = LocalInputModeManager.current
                    TvGround { androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().onFocusChanged { focusLog += "${android.os.SystemClock.uptimeMillis()} ${it.hasFocus} ${input.inputMode}" }) { content() } }
                }
            } }
        }
        idle(1_500)
    }

    /** The controls hide after a real delay, then fade on the test's clock. */
    private fun ambient(name: String) {
        repeat(80) { Thread.sleep(100); idle(20) }
        idle(4_000)
        save(name)
    }

    /** One step per frame: a paused choreographer draws at most one frame each time the clock moves. */
    private fun idle(ms: Long) = repeat((ms / 16 + 1).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

    private fun topView(): View = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView ?: activity.window.decorView

    private fun key(action: Int, code: Int, repeat: Int = 0) {
        val now = android.os.SystemClock.uptimeMillis()
        topView().dispatchKeyEvent(KeyEvent(now, now, action, code, repeat))
        idle(50)
    }

    private fun press(vararg codes: Int) {
        codes.forEach {
            key(KeyEvent.ACTION_DOWN, it)
            key(KeyEvent.ACTION_UP, it)
            // Lists fill themselves while drawing, and nothing else draws here. Without this the next key would meet an empty list.
            topView().draw(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
            idle(50)
        }
        idle(1_000)
    }

    /** A finger goes down at the first place, along the others, and lifts at the last. */
    private fun touch(vararg places: Pair<Float, Float>) {
        val start = android.os.SystemClock.uptimeMillis()
        fun send(action: Int, place: Pair<Float, Float>) {
            val event = MotionEvent.obtain(start, android.os.SystemClock.uptimeMillis(), action, place.first, place.second, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            topView().dispatchTouchEvent(event)
            event.recycle()
            idle(50)
        }
        send(MotionEvent.ACTION_DOWN, places.first())
        places.drop(1).forEach { send(MotionEvent.ACTION_MOVE, it) }
        send(MotionEvent.ACTION_UP, places.last())
        idle(1_000)
    }

    private fun save(name: String) {
        // Covers load on real threads, then fade in on the test's clock.
        var seen = -1
        for (round in 1..20) {
            Thread.sleep(80)
            idle(150)
            if (round >= 5 && round % 4 == 0) { if (covers.get() in 1..seen) break else seen = covers.get() }
        }
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // A cover starts to fade in when it is first drawn, and only this draws.
        root.draw(canvas)
        topView().draw(canvas)
        idle(400)
        root.draw(canvas)
        if (topView() !== root) {
            canvas.drawColor(0x99000000.toInt())
            val top = topView()
            // A dialog smaller than the screen stands in its middle.
            canvas.translate((root.width - top.width) / 2f, (root.height - top.height) / 2f)
            top.draw(canvas)
        }
        val file = File("build/tv-screenshots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun fakeCover(seed: String): Bitmap {
        val random = Random(seed.hashCode() * 31)
        val hue = random.nextFloat() * 360f
        fun shade(shift: Float, s: Float, v: Float) = android.graphics.Color.HSVToColor(floatArrayOf((hue + shift) % 360f, s, v))
        val bitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 400f, 400f, shade(0f, 0.75f, 0.9f), shade(70f, 0.8f, 0.35f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 400f, 400f, paint)
        paint.shader = null
        repeat(3) {
            paint.color = shade(150f + it * 30f, 0.5f, 0.95f)
            paint.alpha = 150
            canvas.drawCircle(random.nextFloat() * 400f, random.nextFloat() * 400f, 50f + random.nextFloat() * 90f, paint)
        }
        return bitmap
    }
}
