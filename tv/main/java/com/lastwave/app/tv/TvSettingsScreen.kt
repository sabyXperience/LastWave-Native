package com.lastwave.app.tv

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.download.TrackDownloadManager
import com.lastwave.app.data.local.*
import com.lastwave.app.ui.navigation.Screen
import com.lastwave.app.ui.settings.SettingsViewModel

@Composable
internal fun TvSettingsScreen(onNavigate: (String) -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val misc by viewModel.misc.collectAsStateWithLifecycle()
    val theme by viewModel.theme.collectAsStateWithLifecycle()
    val account by viewModel.ytConnection.collectAsStateWithLifecycle()
    val ytSync by viewModel.ytSyncEnabled.collectAsStateWithLifecycle()
    val historySync by viewModel.ytHistorySyncEnabled.collectAsStateWithLifecycle()
    val eq by viewModel.equalizer.collectAsStateWithLifecycle()
    val update by viewModel.updateInfo.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    // The accent is always Wasaby's green, so only the player's own colours are left to choose.
    val colours: List<TvPreference> = tvPlayerColourSettings(misc, viewModel)
    TvSettingsLayout(listOf(
        TvSettingsGroup(tr("Comptes"), Icons.Rounded.AccountCircle, listOf(
            tvLink(tr("Compte YouTube Music"), if (account.isConnected) account.accountName.ifBlank { tr("Connecté") } else tr("Non connecté")) { onNavigate("tv_youtube_account") },
            tvToggle(tr("Synchroniser les playlists avec YouTube"), ytSync) { viewModel.setYtSyncEnabled(it) },
            tvToggle(tr("Synchroniser l'historique avec YouTube"), historySync) { viewModel.setYtHistorySyncEnabled(it) },
            tvLink(tr("Choix de synchro et sauvegarde")) { onNavigate("tv_native_settings") },
        )),
        TvSettingsGroup(tr("Lecture"), Icons.Rounded.PlayCircle, listOf(tvLink("Automix") { onNavigate("tv_automix") }) + tvPlaybackSettings(misc, viewModel)),
        TvSettingsGroup(tr("Son"), Icons.Rounded.GraphicEq, listOf(
            tvLink(tr("Égaliseur, volume et effets")) { onNavigate("tv_audio_settings") },
            tvToggle(tr("Égaliseur"), eq.enabled) { viewModel.setEqualizerEnabled(it) },
        ) + tvQualitySettings(misc, viewModel)),
        TvSettingsGroup(tr("Paroles"), Icons.Rounded.Lyrics, tvLyricsSettings(misc, viewModel)),
        TvSettingsGroup(tr("Apparence"), Icons.Rounded.Palette, listOf(
            tvChoice(tr("Thème"), theme.themeMode, ThemeMode.entries, { if (it == ThemeMode.SYSTEM) tr("Comme la télé") else it.name.tvLabel() }) { viewModel.setThemeMode(it) },
            tvToggle(tr("Noir pur"), theme.amoled) { viewModel.setAmoled(it) },
        ) + colours + listOf(tvLink(tr("Sections de l'accueil")) { onNavigate(Screen.HomeSections.route) })),
        TvSettingsGroup(tr("Appli"), Icons.Rounded.Tv, listOf(
            tvLink(tr("Mises à jour de l'appli"), if (update.isUpdateAvailable) tr("Nouvelle version") else update.currentVersion) { onNavigate("tv_updates") },
            tvChoice(tr("Langue"), AppLanguage.fromTag(misc.appLanguageTag), TV_LANGUAGES, {
                if (it == AppLanguage.SYSTEM) tr("Comme la télé") else it.nativeDisplayName()
            }) { viewModel.setAppLanguage(it) },
            tvLink(tr("Téléchargements")) { onNavigate(Screen.Downloads.route) },
            tvLink(tr("Stockage")) { onNavigate(Screen.Storage.route) },
            tvLink(tr("Extensions")) { onNavigate(Screen.ProviderModules.route) },
            tvLink(tr("Autorisations")) { onNavigate("tv_permissions") },
        )),
        TvSettingsGroup(tr("Trouver un réglage"), Icons.Rounded.Search, emptyList()),
    ))
    ui.toastMessage?.let { TvNoticeDialog(it, viewModel::dismissToast) }
}

internal fun enabled(value: Boolean): String = if (value) tr("Activé") else tr("Désactivé")

@Composable
internal fun TvPermissionsScreen() {
    val context = LocalContext.current
    val request = LocalTvRequestPermission.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }
    val permissions = listOfNotNull(
        tr("Musique sur cette télé") to TrackDownloadManager.getRequiredAudioPermission(),
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) tr("Micro, pour reconnaître les titres") to Manifest.permission.RECORD_AUDIO else null,
    )
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 40.dp)) {
        item { TvHeading(tr("Autorisations")) }
        item { Text(tr("L'écoute en ligne n'a besoin d'aucune d'elles. Autorise seulement ce que tu veux utiliser."), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(permissions, key = { it.second }) { (label, permission) ->
            val granted = remember(refresh, permission) { ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED }
            TvSettingRow(label, if (granted) tr("Autorisé") else tr("Non autorisé"), { request(permission); refresh++ })
        }
    }
}
