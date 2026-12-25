package com.lastwave.app.tv

import com.lastwave.app.data.local.*
import com.lastwave.app.data.lossless.LosslessMusicApi
import com.lastwave.app.ui.player.LyricsStyle
import com.lastwave.app.ui.settings.SettingsViewModel

internal fun tvPlaybackSettings(misc: MiscSettings, vm: SettingsViewModel): List<TvPreference> = listOf(
    tvToggle("Continuer avec des titres similaires", misc.autoplaySimilarEnabled) { vm.setAutoplaySimilarEnabled(it) },
    tvToggle("Fondu enchaîné", misc.crossfadeEnabled) { vm.setCrossfadeEnabled(it) },
    tvChoice("Durée du fondu", misc.crossfadeSeconds, (1..12).toList(), { "$it s" }) { vm.setCrossfadeSeconds(it) },
    tvToggle("Clips vidéo", misc.musicVideoEnabled) { vm.setMusicVideoEnabled(it) },
    tvToggle("Podcasts", misc.podcastsEnabled) { vm.setPodcastsEnabled(it) },
    tvToggle("Arrêter quand l'appli est fermée", misc.stopPlaybackOnTaskRemoved) { vm.setStopPlaybackOnTaskRemoved(it) },
)

internal fun tvQualitySettings(misc: MiscSettings, vm: SettingsViewModel): List<TvPreference> = listOf(
    tvToggle("Spatialisation", misc.spatialisation, "La musique s'ouvre autour de toi. Les voix restent devant.") { vm.setSpatialisation(it) },
    tvToggle("Préférer le son sans perte", misc.preferLosslessStreaming) { vm.setPreferLosslessStreaming(it) },
    tvChoice("Démarrage des titres", misc.hiResStart, HiResStart.entries, { tvFr(it.title) }) { vm.setHiResStart(it) },
    tvChoice("Qualité d'écoute en ligne", misc.wifiStreamingQuality, listOf(28, 27, 6, 5, -1, 4), ::tvQualityLabel) { vm.setWifiStreamingQuality(it) },
    tvChoice("Qualité de téléchargement", misc.downloadQuality, listOf(-2, 28, 27, 7, 6, 5, -1, 4), ::tvQualityLabel) { vm.setDownloadQuality(it) },
    tvToggle("Clarté Studio Master", misc.isStudioMasterClarityEnabled) { vm.setStudioMasterClarity(it) },
    tvToggle("Effets audio du système", misc.systemEffectsMode) { vm.setSystemEffectsMode(it) },
)

internal fun tvLyricsSettings(misc: MiscSettings, vm: SettingsViewModel): List<TvPreference> = listOf(
    tvToggle("Paroles mot à mot", misc.wordByWordLyrics) { vm.setWordByWordLyrics(it) },
    tvChoice("Source des paroles", misc.lyricsProvider, LyricsProvider.entries - LyricsProvider.SPOTIFY, { tvFr(it.title) }) { vm.setLyricsProvider(it) },
    tvChoice("Style des paroles", misc.lyricsStyle, LyricsStyle.entries, { tvFr(it.displayName) }) { vm.setLyricsStyle(it) },
    tvToggle("Garder l'écran allumé avec les paroles", misc.keepLyricsScreenAwake) { vm.setKeepLyricsScreenAwake(it) },
    tvToggle("Télécharger les paroles avec les titres", misc.downloadLyrics) { vm.setDownloadLyrics(it) },
)

internal fun tvPlayerColourSettings(misc: MiscSettings, vm: SettingsViewModel): List<TvPreference> = listOf(
    tvToggle("Les couleurs suivent le titre", misc.dynamicNowPlayingEnabled) { vm.setDynamicNowPlaying(it) },
)

internal fun tvQualityLabel(quality: Int): String = when (quality) {
    LosslessMusicApi.QUALITY_DOLBY_ATMOS -> "Dolby Atmos"
    LosslessMusicApi.QUALITY_MAX_HI_RES -> "Hi-Res · 24 bits / 192 kHz"
    LosslessMusicApi.QUALITY_HI_RES_96 -> "Hi-Res · 24 bits / 96 kHz"
    LosslessMusicApi.QUALITY_CD_LOSSLESS -> "CD sans perte"
    LosslessMusicApi.QUALITY_MP3_320 -> "Standard · 320 kbit/s"
    LosslessMusicApi.QUALITY_DATA_SAVER -> "Économie de données"
    LosslessMusicApi.QUALITY_YOUTUBE -> "YouTube Music"
    DOWNLOAD_QUALITY_SELECT_AT_DOWNLOAD_TIME -> "Demander à chaque fois"
    else -> quality.toString()
}
