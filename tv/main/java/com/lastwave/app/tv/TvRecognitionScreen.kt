package com.lastwave.app.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.ui.recognition.MusicRecognitionViewModel
import com.lastwave.app.ui.recognition.RecognitionError
import com.lastwave.app.ui.recognition.RecognitionState

@Composable
internal fun TvRecognitionScreen(viewModel: MusicRecognitionViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val hasMic = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) }
    var internalAudio by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.startWithProjectionResult(context, result.resultCode, result.data!!)
        } else notice = tr("La capture du son n'a pas été autorisée. La lecture continue normalement.")
    }
    val startCapture: () -> Unit = {
        if (internalAudio && Build.VERSION.SDK_INT >= 29) {
            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            runCatching { projection.launch(checkNotNull(manager).createScreenCaptureIntent()) }
                .onFailure { notice = tr("La capture du son interne n'est pas disponible sur cette télé.") }
        } else viewModel.start(context = context)
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCapture() else viewModel.onPermissionDenied()
    }
    val start: (Boolean) -> Unit = { internal ->
        internalAudio = internal
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startCapture()
        else runCatching { microphone.launch(Manifest.permission.RECORD_AUDIO) }.onFailure { viewModel.onPermissionDenied() }
    }
    DisposableEffect(viewModel) { onDispose { viewModel.dismiss(context) } }
    val busy = state == RecognitionState.Listening || state == RecognitionState.Identifying
    BackHandler(busy) { viewModel.dismiss(context) }
    val found = state as? RecognitionState.Found
    TvRecognitionLayout(
        status = when (val current = state) {
            RecognitionState.Listening -> tr("Écoute en cours…")
            RecognitionState.Identifying -> tr("Identification…")
            is RecognitionState.Found -> if (current.isResolving) tr("Ouverture du titre…") else current.error?.let { tr("Impossible d'ouvrir ce titre. Vérifie ta connexion et réessaie.") }
            is RecognitionState.Failed -> current.error.tvMessage()
            else -> notice ?: if (hasMic) null else tr("Cette télé n'a pas de micro utilisable par les applis. Tu peux quand même reconnaître ce que joue cette télé.")
        },
        busy = busy,
        title = found?.song?.title, artist = found?.song?.artist, cover = found?.song?.coverUrl,
        onPlay = { found?.let { viewModel.playSong(it.song) } },
        onCancel = { viewModel.dismiss(context) },
        onListen = if (hasMic) ({ start(false) }) else null,
        onDeviceAudio = if (Build.VERSION.SDK_INT >= 29) ({ start(true) }) else null,
    )
}

private fun RecognitionError.tvMessage(): String = when (this) {
    RecognitionError.PERMISSION -> tr("Wasaby n'a pas le droit d'utiliser le micro. Autorise-le dans les paramètres de la télé.")
    RecognitionError.MICROPHONE -> tr("Impossible d'utiliser le micro. Réessaie.")
    RecognitionError.SILENCE -> tr("Aucun son entendu. Monte la musique et réessaie.")
    RecognitionError.NO_MATCH -> tr("Aucun titre trouvé. Réessaie à un autre moment du morceau.")
    RecognitionError.RATE_LIMITED -> tr("Trop d'essais. Attends une minute et réessaie.")
    RecognitionError.NETWORK -> tr("Pas de connexion. Vérifie le réseau et réessaie.")
    RecognitionError.PLAYBACK -> tr("Impossible d'ouvrir ce titre. Réessaie.")
}

/** One thing in the middle: the microphone, or the song it found. */
@Composable
internal fun TvRecognitionLayout(
    status: String?,
    busy: Boolean,
    title: String?,
    artist: String?,
    cover: String?,
    onPlay: () -> Unit,
    onCancel: () -> Unit,
    onListen: (() -> Unit)?,
    onDeviceAudio: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(bottom = 27.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        if (title != null) TvArtwork(cover, Modifier.size(220.dp), RoundedCornerShape(16.dp), sizePx = 600)
        else Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
            if (busy) TvListeningRing()
            Box(Modifier.fillMaxSize().background(if (busy) colors.primary else colors.primaryContainer, CircleShape))
            Icon(Icons.Rounded.Mic, contentDescription = null, Modifier.size(72.dp), tint = if (busy) colors.surface else colors.onPrimaryContainer)
        }
        Text(title ?: tr("Reconnaître un titre"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(status ?: artist ?: tr("Trouve le nom d'un titre joué près de toi ou sur cette télé."), style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 640.dp))
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (busy) TvButton(tr("Annuler"), onCancel, icon = Icons.Rounded.Close)
            else {
                if (title != null) TvButton(tr("Lire ce titre"), onPlay, icon = Icons.Rounded.PlayArrow, selected = true)
                if (onListen != null) TvButton(tr("Écouter avec le micro"), onListen, icon = Icons.Rounded.Mic)
                if (onDeviceAudio != null) TvButton(tr("Reconnaître le son de cette télé"), onDeviceAudio, icon = Icons.Rounded.Tv)
            }
        }
    }
}

/** A ring that spreads from the microphone while it listens. It is only drawn again, never laid out again. */
@Composable
private fun TvListeningRing() {
    val spread = rememberInfiniteTransition(label = "tvListening")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1_600, easing = LinearOutSlowInEasing)), label = "tvListening")
    val color = MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxSize().drawBehind { drawCircle(color, size.minDimension / 2 * (1f + 0.32f * spread.value), alpha = 0.35f * (1f - spread.value)) })
}
