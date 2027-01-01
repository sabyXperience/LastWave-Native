package com.lastwave.app.tv

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TvPhoneSyncViewModel @Inject constructor(private val sync: TvPhoneSync) : ViewModel() {
    internal val ui = sync.ui
    internal fun link(code: String) { viewModelScope.launch { sync.link(code) } }
    internal fun syncNow() { viewModelScope.launch { sync.syncNow(true) } }
    internal fun unlink() { viewModelScope.launch { sync.unlink() } }
}

/** Joins this TV to the playlists of Wasaby on the iPhone, with the code shown there. */
@Composable
internal fun TvPhoneSyncSettings(viewModel: TvPhoneSyncViewModel = hiltViewModel()) {
    val state by viewModel.ui.collectAsStateWithLifecycle()
    var code by rememberSaveable { mutableStateOf("") }
    var stopping by remember { mutableStateOf(false) }
    var remote by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TvHeading(tr("Wasaby sur l'iPhone"))
        TvPreferenceRow(tvLink(tr("Télécommande sur l'iPhone"), hint = tr("Choisis la musique de la télé depuis ton téléphone.")) { remote = true })
        if (state.linked) {
            val last = if (state.at <= 0) tr("Jamais") else DateUtils.getRelativeTimeSpanString(state.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            TvPreferenceRow(tvLink(tr("Synchroniser avec l'iPhone"), if (state.busy) tr("Synchronisation…") else last, tr("Playlists, titres likés, rangées, albums, artistes et statistiques sont les mêmes partout.")) {
                if (!state.busy) viewModel.syncNow()
            })
            TvPreferenceRow(tvLink(tr("Arrêter la synchro sur cette télé")) { stopping = true })
        } else {
            Text(
                tr("Sur l'iPhone : bouton + en haut de l'accueil, puis Synchroniser iPhone, PC et télé. Saisis ici le code de 8 lettres."),
                Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TvTextField(code, { code = it }, tr("Code de l'iPhone"), onDone = { if (!state.busy) viewModel.link(code) })
            if (code.isNotBlank()) TvButton(if (state.busy) tr("Connexion…") else tr("Relier à l'iPhone"), { if (!state.busy) viewModel.link(code) })
        }
        state.message?.let { Text(it, Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyLarge) }
    }
    if (remote) TvRemoteDialog({ remote = false })
    if (stopping) TvConfirmDialog(tr("Arrêter la synchro sur cette télé ?"), tr("Tes playlists restent ici. Elles ne suivront plus celles de l'iPhone."), tr("Arrêter"), { stopping = false }) { viewModel.unlink() }
}
