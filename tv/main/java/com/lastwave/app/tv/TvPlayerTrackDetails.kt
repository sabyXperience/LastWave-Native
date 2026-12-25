package com.lastwave.app.tv

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.ui.common.TrackDetailsViewModel

@Composable
internal fun TvPlayerTrackDetailsDialog(
    track: PlayableTrack,
    onDismiss: () -> Unit,
    viewModel: TrackDetailsViewModel = hiltViewModel(),
) {
    val specs by viewModel.specs.collectAsStateWithLifecycle()
    LaunchedEffect(track) {
        viewModel.load(track.title, track.artist, track.album, track.artworkUrl, track.videoId, track.durationMs)
    }
    TvPlayerDialog("Détails audio et informations", onDismiss) {
        val details = specs
        if (details == null || details.title != track.title || details.artist != track.artist) {
            item { TvLoading("Recherche des détails du titre") }
        } else {
            val rows = listOfNotNull(
                "Titre" to details.title,
                "Artiste" to details.artist,
                details.album?.let { "Album" to it },
                "Qualité" to details.qualityBadge,
                "Codec audio" to details.audioCodec,
                "Résolution" to details.bitDepthSampleRate,
                details.bitrate?.let { "Débit" to it },
                "Source" to details.provider,
                "Durée" to details.durationText,
                if (details.downloadedEntity != null) "Téléchargement" to "Enregistré sur cet appareil" else if (details.isDownloading) "Téléchargement" to "En cours" else null,
                details.genre?.let { "Genre" to it },
                details.composer?.let { "Compositeur" to it },
                details.releaseDate?.let { "Date de sortie" to it },
                details.label?.let { "Label" to it },
                details.trackNumber?.let { "Numéro de piste" to "$it${details.trackCount?.let { total -> " sur $total" }.orEmpty()}" },
                details.discNumber?.let { "Numéro de disque" to "$it${details.discCount?.let { total -> " sur $total" }.orEmpty()}" },
                details.contentRating?.let { "Classification" to it },
                if (details.isScrobbleStatsLoaded) "Tes écoutes" to details.userPlayCount.toString() else null,
                details.lastPlayedText?.let { "Dernière écoute" to it },
                details.wikiSummary?.let { "À propos de ce titre" to it },
            )
            items(rows, key = { it.first }) { (label, value) -> TvTrackDetailRow(label, value) }
        }
    }
}

@Composable
private fun TvTrackDetailRow(label: String, value: String) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .border(2.dp, if (focused) MaterialTheme.colorScheme.onSurface else Color.Transparent, RoundedCornerShape(12.dp))
            .focusable().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
