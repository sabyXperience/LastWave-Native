package com.lastwave.app.tv

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.lastwave.app.data.download.TrackDownloadManager
import com.lastwave.app.playback.LinkPlaybackResolver
import com.lastwave.app.playback.MusicPlaybackService
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.ui.navigation.AppRouteNavigator
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.ui.theme.LastWaveTheme
import com.lastwave.app.ui.theme.ThemeViewModel
import com.lastwave.app.util.AppLocaleManager
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val TV_PLAYLIST_DROP = "playlists-a-ajouter.json"

/** {"playlist title": "cover address"} */
internal const val TV_COVER_DROP = "pochettes-a-poser.json"

internal val LocalTvVoiceSearch = staticCompositionLocalOf<() -> Unit> { {} }
internal val LocalTvRequestPermission = staticCompositionLocalOf<(String) -> Unit> { {} }

@AndroidEntryPoint
class TvActivity : FragmentActivity() {
    @Inject lateinit var musicPlayer: Lazy<MusicPlayer>
    @Inject lateinit var linkPlaybackResolver: Lazy<LinkPlaybackResolver>
    @Inject lateinit var navigator: AppRouteNavigator
    @Inject lateinit var downloads: Lazy<TrackDownloadManager>
    @Inject lateinit var appLocaleManager: AppLocaleManager
    @Inject lateinit var settingsPreferences: com.lastwave.app.data.local.SettingsPreferences
    @Inject lateinit var youTubePreferences: Lazy<com.lastwave.app.data.ytmusic.YtMusicPreferences>
    @Inject lateinit var playlists: Lazy<com.lastwave.app.data.playlist.PlaylistRepository>
    @Inject lateinit var phoneSync: Lazy<TvPhoneSync>
    @Inject lateinit var remote: Lazy<TvRemote>

    private var systemMessage by mutableStateOf<String?>(null)
    private var touch by mutableStateOf(false)

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        systemMessage = if (granted) tr("Autorisation accordée") else tr("Autorisation refusée. L'écoute en ligne reste possible. Tu peux changer cela dans les paramètres Android.")
        if (granted && ContextCompat.checkSelfPermission(this, TrackDownloadManager.getRequiredAudioPermission()) == PackageManager.PERMISSION_GRANTED) {
            lifecycleScope.launch(Dispatchers.IO) {
                try { downloads.get().restoreDownloadsAfterReinstall() }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) { android.util.Log.w("LastWaveTv", "Download restore unavailable", failure) }
            }
        }
    }

    private val voiceSearch = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
                navigator.navigateTo(Screen.Search.createRoute(it))
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrap(newBase).also(::tvLoadWords))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        if (Build.VERSION.SDK_INT >= 33) {
            lifecycleScope.launch { appLocaleManager.syncFromSystemIfNeeded() }
        } else {
            lifecycleScope.launch {
                settingsPreferences.settings.map { it.appLanguageTag }.distinctUntilChanged().drop(1).collect { recreate() }
            }
        }
        if (savedInstanceState == null) handleIntent(intent)
        importDroppedPlaylists()
        applyDroppedCovers()
        lifecycleScope.launch(Dispatchers.Default) {
            repeatOnLifecycle(Lifecycle.State.STARTED) { phoneSync.get().keepInSync() }
        }
        setContent {
            val theme: ThemeViewModel = hiltViewModel()
            val state by theme.uiState.collectAsStateWithLifecycle()
            LastWaveTheme(state) {
                CompositionLocalProvider(
                    LocalTvVoiceSearch provides ::startVoiceSearch,
                    LocalTvRequestPermission provides ::requestOptionalPermission,
                    LocalTvTouch provides touch,
                ) {
                    TvApp(systemMessage) { systemMessage = null }
                }
            }
        }
    }

    /** Ajoute les playlists du fichier depose par le Mac, puis l'efface. Les playlists deja la restent. */
    private fun importDroppedPlaylists() {
        lifecycleScope.launch(Dispatchers.IO) {
            val file = getExternalFilesDir(null)?.resolve(TV_PLAYLIST_DROP) ?: return@launch
            if (!file.isFile) return@launch
            val result = try {
                // Sans choix fait, la synchro YouTube recopierait toute la bibliotheque sur le compte : on la limite a l'existant.
                val sync = youTubePreferences.get()
                if (sync.syncedPlaylistIds.first() == null) sync.setSyncedPlaylistIds(playlists.get().getAll().mapTo(mutableSetOf()) { it.id })
                playlists.get().importPublicMirror(file.readText())
            } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) { Result.failure(failure) }
            result.onSuccess { file.delete() }
                .onFailure { android.util.Log.w("LastWaveTv", "Playlist import failed", it) }
            val message = result.fold({ tr("{0} dans ta bibliothèque", tvCount(it, "playlist")) }, { tr("Les playlists n'ont pas pu être ajoutées.") })
            kotlinx.coroutines.withContext(Dispatchers.Main) { systemMessage = message }
        }
    }

    /** Pose les pochettes du fichier depose par le Mac sur les playlists du meme nom. Leurs titres ne changent pas. */
    private fun applyDroppedCovers() {
        lifecycleScope.launch(Dispatchers.IO) {
            val file = getExternalFilesDir(null)?.resolve(TV_COVER_DROP) ?: return@launch
            if (!file.isFile) return@launch
            try {
                val covers = org.json.JSONObject(file.readText())
                playlists.get().setCustomCovers(
                    playlists.get().getAll().associate { it.id to covers.optString(it.title) }.filterValues { it.startsWith("https://") },
                )
                file.delete()
            } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) {
                android.util.Log.w("LastWaveTv", "Covers not applied", failure)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch(Dispatchers.IO) { remote.get().start() }
    }

    override fun onStop() {
        super.onStop()
        remote.get().stopIfSilent()
        com.lastwave.app.diagnostics.Diagnostics.flush()
    }

    override fun onDestroy() {
        if (isFinishing) com.lastwave.app.diagnostics.Diagnostics.markCleanShutdown(this)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                val service = Intent(this, MusicPlaybackService::class.java).setAction(intent.action)
                intent.extras?.let { service.putExtras(it) }
                ContextCompat.startForegroundService(this, service)
                navigator.navigateTo("tv_player")
            }
            Intent.ACTION_SEARCH -> navigator.navigateTo(Screen.Search.createRoute(intent.getStringExtra(SearchManager.QUERY).orEmpty()))
            Intent.ACTION_VIEW, Intent.ACTION_SEND -> {
                val uri = intent.data
                if ((uri?.scheme == "lastwave" && uri.host in listOf("jam", "sync")) ||
                    (uri?.scheme in listOf("https", "http") && uri?.host in listOf("jam.clashgram.org", "jam.clashprojects.qd.je"))) {
                    navigator.navigateTo(Screen.Jam.createRoute(uri?.getQueryParameter("code")))
                } else if (uri?.host != "auth-callback") {
                    linkPlaybackResolver.get().handleIntent(intent)
                    navigator.navigateTo("tv_player")
                }
            }
            TrackDownloadManager.ACTION_VIEW_DOWNLOADS -> navigator.navigateTo(Screen.Downloads.route)
        }
        if (intent.getBooleanExtra("tv_now_playing", false)) navigator.navigateTo("tv_player")
    }

    private fun startVoiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, tr("Rechercher dans Wasaby"))
        runCatching { voiceSearch.launch(intent) }.onFailure {
            systemMessage = tr("La saisie vocale n'est pas disponible sur cet appareil. Utilise la recherche avec la télécommande ou un clavier.")
        }
    }

    private fun requestOptionalPermission(name: String) {
        if (name == Manifest.permission.POST_NOTIFICATIONS && Build.VERSION.SDK_INT < 33) {
            systemMessage = tr("Cette version d'Android n'a pas besoin de l'autorisation des notifications.")
            return
        }
        runCatching { permission.launch(name) }.onFailure {
            systemMessage = tr("Cette autorisation ne peut pas être demandée sur cet appareil. L'écoute en ligne reste possible.")
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        touch = true
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER) touch = false
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.action == KeyEvent.ACTION_UP) onBackPressedDispatcher.onBackPressed()
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            return super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action,
                KeyEvent.KEYCODE_DPAD_CENTER, event.repeatCount, event.metaState, event.deviceId, event.scanCode, event.flags, event.source))
        }
        if (TvMediaKeys.handle(event, musicPlayer.get())) return true
        return super.dispatchKeyEvent(event)
    }
}
