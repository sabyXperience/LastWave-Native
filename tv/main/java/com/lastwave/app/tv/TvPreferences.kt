package com.lastwave.app.tv

import com.lastwave.app.data.local.*
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.settings.SettingsViewModel

internal fun tvPlaybackSettings(misc: MiscSettings, vm: SettingsViewModel): List<TvPreference> = listOf(
    tvToggle(tr("Continuer avec des titres similaires"), misc.autoplaySimilarEnabled) { vm.setAutoplaySimilarEnabled(it) },
    tvToggle(tr("Fondu enchaîné"), misc.crossfadeEnabled) { vm.setCrossfadeEnabled(it) },
    tvChoice(tr("Durée du fondu"), misc.crossfadeSeconds, (1..12).toList(), { "$it s" }) { vm.setCrossfadeSeconds(it) },
    tvToggle(tr("Clips vidéo"), misc.musicVideoEnabled) { vm.setMusicVideoEnabled(it) },
    tvToggle(tr("Podcasts"), misc.podcastsEnabled) { vm.setPodcastsEnabled(it) },
    tvToggle(tr("Arrêter quand l'appli est fermée"), misc.stopPlaybackOnTaskRemoved) { vm.setStopPlaybackOnTaskRemoved(it) },
)

internal fun tvQualitySettings(misc: MiscSettings, vm: SettingsViewModel): List<TvPreference> = listOf(
    tvToggle(tr("Spatialisation"), misc.spatialisation, tr("La musique s'ouvre autour de toi. Les voix restent devant.")) { vm.setSpatialisation(it) },
    tvToggle(tr("Préférer le son sans perte"), misc.preferLosslessStreaming) { vm.setPreferLosslessStreaming(it) },
    tvChoice(tr("Démarrage des titres"), misc.hiResStart, HiResStart.entries, { tvFr(it.title) }) { vm.setHiResStart(it) },
    tvChoice(tr("Qualité d'écoute en ligne"), misc.wifiStreamingQuality, listOf(28, 27, 6, 5, -1, 4), ::tvQualityLabel) { vm.setWifiStreamingQuality(it) },
    tvChoice(tr("Qualité de téléchargement"), misc.downloadQuality, listOf(-2, 28, 27, 7, 6, 5, -1, 4), ::tvQualityLabel) { vm.setDownloadQuality(it) },
    tvToggle(tr("Clarté Studio Master"), misc.isStudioMasterClarityEnabled) { vm.setStudioMasterClarity(it) },
    tvToggle(tr("Effets audio du système"), misc.systemEffectsMode) { vm.setSystemEffectsMode(it) },
)

internal fun tvLyricsSettings(misc: MiscSettings, vm: SettingsViewModel): List<TvPreference> = listOf(
    tvToggle(tr("Paroles mot à mot"), misc.wordByWordLyrics) { vm.setWordByWordLyrics(it) },
    tvChoice(tr("Source des paroles"), misc.lyricsProvider, LyricsProvider.entries - LyricsProvider.SPOTIFY, { tvFr(it.title) }) { vm.setLyricsProvider(it) },
    tvChoice(tr("Style des paroles"), misc.lyricsStyle, LyricsStyle.entries, { tvFr(it.displayName) }) { vm.setLyricsStyle(it) },
    tvToggle(tr("Télécharger les paroles avec les titres"), misc.downloadLyrics) { vm.setDownloadLyrics(it) },
)

internal fun tvPlayerColourSettings(misc: MiscSettings, vm: SettingsViewModel): List<TvPreference> = listOf(
    tvToggle(tr("Les couleurs suivent le titre"), misc.dynamicNowPlayingEnabled) { vm.setDynamicNowPlaying(it) },
)

internal fun tvQualityLabel(quality: Int): String = when (quality) {
    LosslessMusicApi.QUALITY_DOLBY_ATMOS -> "Dolby Atmos"
    LosslessMusicApi.QUALITY_MAX_HI_RES -> tr("Hi-Res · 24 bits / 192 kHz")
    LosslessMusicApi.QUALITY_HI_RES_96 -> tr("Hi-Res · 24 bits / 96 kHz")
    LosslessMusicApi.QUALITY_CD_LOSSLESS -> tr("CD sans perte")
    LosslessMusicApi.QUALITY_MP3_320 -> tr("Standard · 320 kbit/s")
    LosslessMusicApi.QUALITY_DATA_SAVER -> tr("Économie de données")
    LosslessMusicApi.QUALITY_YOUTUBE -> "YouTube Music"
    DOWNLOAD_QUALITY_SELECT_AT_DOWNLOAD_TIME -> tr("Demander à chaque fois")
    else -> quality.toString()
}
