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
    // With LastWave green on, no other colour is used.
    val colours: List<TvPreference> = if (theme.isLastWaveTheme) emptyList() else {
        listOf(tvChoice("Couleur d'accent", theme.mode, AccentMode.entries, ::tvAccentLabel) { viewModel.setAccentMode(it) }) + tvPlayerColourSettings(misc, viewModel)
    }
    TvSettingsLayout(listOf(
        TvSettingsGroup("Comptes", Icons.Rounded.AccountCircle, listOf(
            tvLink("Compte YouTube Music", if (account.isConnected) account.accountName.ifBlank { "Connecté" } else "Non connecté") { onNavigate("tv_youtube_account") },
            tvToggle("Synchroniser les playlists avec YouTube", ytSync) { viewModel.setYtSyncEnabled(it) },
            tvToggle("Synchroniser l'historique avec YouTube", historySync) { viewModel.setYtHistorySyncEnabled(it) },
            tvLink("Choix de synchro et sauvegarde") { onNavigate("tv_native_settings") },
        )),
        TvSettingsGroup("Lecture", Icons.Rounded.PlayCircle, listOf(tvLink("Automix") { onNavigate("tv_automix") }) + tvPlaybackSettings(misc, viewModel)),
        TvSettingsGroup("Son", Icons.Rounded.GraphicEq, listOf(
            tvLink("Égaliseur, volume et effets") { onNavigate("tv_audio_settings") },
            tvToggle("Égaliseur", eq.enabled) { viewModel.setEqualizerEnabled(it) },
        ) + tvQualitySettings(misc, viewModel)),
        TvSettingsGroup("Paroles", Icons.Rounded.Lyrics, tvLyricsSettings(misc, viewModel)),
        TvSettingsGroup("Apparence", Icons.Rounded.Palette, listOf(
            tvChoice("Thème", theme.themeMode, ThemeMode.entries, { if (it == ThemeMode.SYSTEM) "Comme la télé" else it.name.tvLabel() }) { viewModel.setThemeMode(it) },
            tvToggle("Noir pur", theme.amoled) { viewModel.setAmoled(it) },
            tvToggle("Vert LastWave", theme.isLastWaveTheme) { viewModel.setLastWaveTheme(it) },
        ) + colours + listOf(tvLink("Sections de l'accueil") { onNavigate(Screen.HomeSections.route) })),
        TvSettingsGroup("Appli", Icons.Rounded.Tv, listOf(
            tvLink("Mises à jour de l'appli", if (update.isUpdateAvailable) "Nouvelle version" else update.currentVersion) { onNavigate("tv_updates") },
            tvChoice("Langue", AppLanguage.fromTag(misc.appLanguageTag), AppLanguage.SELECTABLE, {
                if (it == AppLanguage.SYSTEM) "Comme la télé" else it.nativeDisplayName()
            }) { viewModel.setAppLanguage(it) },
            tvLink("Téléchargements") { onNavigate(Screen.Downloads.route) },
            tvLink("Stockage") { onNavigate(Screen.Storage.route) },
            tvLink("Extensions") { onNavigate(Screen.ProviderModules.route) },
            tvLink("Autorisations") { onNavigate("tv_permissions") },
        )),
        TvSettingsGroup("Trouver un réglage", Icons.Rounded.Search, emptyList()),
    ))
    ui.toastMessage?.let { TvNoticeDialog(it, viewModel::dismissToast) }
}

private fun tvAccentLabel(mode: AccentMode): String = when (mode) {
    AccentMode.MANUAL -> "Couleur enregistrée"
    AccentMode.DYNAMIC -> "D'après le fond d'écran"
    AccentMode.MONOCHROME -> "Noir et blanc"
}

internal fun enabled(value: Boolean): String = if (value) "Activé" else "Désactivé"

@Composable
internal fun TvPermissionsScreen() {
    val context = LocalContext.current
    val request = LocalTvRequestPermission.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }
    val permissions = listOfNotNull(
        "Musique sur cette télé" to TrackDownloadManager.getRequiredAudioPermission(),
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) "Micro, pour reconnaître les titres" to Manifest.permission.RECORD_AUDIO else null,
    )
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 40.dp)) {
        item { TvHeading("Autorisations") }
        item { Text("L'écoute en ligne n'a besoin d'aucune d'elles. Autorise seulement ce que tu veux utiliser.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(permissions, key = { it.second }) { (label, permission) ->
            val granted = remember(refresh, permission) { ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED }
            TvSettingRow(label, if (granted) "Autorisé" else "Non autorisé", { request(permission); refresh++ })
        }
    }
}
