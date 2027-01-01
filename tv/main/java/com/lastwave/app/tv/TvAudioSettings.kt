package com.lastwave.app.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.local.EQ_BAND_FREQS_HZ
import com.lastwave.app.data.local.EQ_MAX_GAIN_DB
import com.lastwave.app.data.local.EqualizerPresets
import com.lastwave.app.data.local.MAX_USER_EQ_PRESETS
import com.lastwave.app.data.local.eqPresetNameProblem
import com.lastwave.app.playback.LoudnessMode
import com.lastwave.app.ui.settings.SettingsViewModel
import com.lastwave.app.ui.settings.autoeq.AutoEqViewModel

private enum class TvEqPresetAction { SAVE, RENAME, DELETE }

@Composable
fun TvAudioSettingsScreen(
    onNavigate: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    autoEq: AutoEqViewModel = hiltViewModel(),
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    var equalizer by rememberSaveable { mutableStateOf(false) }
    val firstTab = remember { FocusRequester() }
    BackHandler(equalizer && !LocalTvMenu.current.inUse) { equalizer = false; firstTab.requestFocus() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(horizontal = 6.dp)) { TvHeading(tr("Son")) }
        Row(Modifier.padding(horizontal = 6.dp).focusRestorer(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton(tr("Effets et volume sonore"), { equalizer = false }, Modifier.focusRequester(firstTab), selected = !equalizer)
            TvButton(tr("Égaliseur"), { equalizer = true }, selected = equalizer)
        }
        if (equalizer) TvGraphicEqualizer(viewModel) else TvSoundPanel(viewModel, autoEq, onNavigate)
    }
    ui.toastMessage?.let { TvNoticeDialog(it, viewModel::dismissToast) }
}

@Composable
private fun TvSoundPanel(viewModel: SettingsViewModel, autoEq: AutoEqViewModel, onNavigate: (String) -> Unit) {
    val misc by viewModel.misc.collectAsStateWithLifecycle()
    val correction by autoEq.enabled.collectAsStateWithLifecycle()
    val loudness by viewModel.loudness.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp)) {
        item { TvHeading(tr("Effets")) }
        item {
            TvPreferenceRow(tvToggle(tr("Spatialisation"), misc.spatialisation, tr("La musique s'ouvre autour de toi. Les voix restent devant.")) { viewModel.setSpatialisation(it) })
        }
        item {
            TvPreferenceRow(tvToggle(tr("Clarté Studio Master"), misc.isStudioMasterClarityEnabled, tr("Des voix plus claires et plus de détails.")) { viewModel.setStudioMasterClarity(it) })
        }
        item {
            TvPreferenceRow(tvToggle(tr("Utiliser les effets sonores de la télé"), misc.systemEffectsMode, tr("Désactive l'égaliseur et les effets de l'appli.")) { viewModel.setSystemEffectsMode(it) })
        }
        // The TV has no AutoEQ editor, but a restored phone backup can bring a correction along.
        if (correction) item { TvPreferenceRow(tvToggle(tr("Correction du casque venant de ton téléphone"), true) { autoEq.setEnabled(false) }) }
        item { TvHeading(tr("Volume sonore")) }
        item {
            TvPreferenceRow(tvChoice(tr("Égaliser le volume"), loudness.mode, LoudnessMode.entries, ::tvLoudnessLabel) { viewModel.setLoudnessMode(it) })
        }
        if (loudness.mode != LoudnessMode.OFF) item {
            TvSavedSlider(tr("Plus fort ou moins fort"), loudness.preampDb, 12f) { viewModel.setLoudnessPreamp(it) }
        }
        item { TvHeading(tr("Entre les titres")) }
        item { TvPreferenceRow(tvToggle(tr("Fondu enchaîné"), misc.crossfadeEnabled) { viewModel.setCrossfadeEnabled(it) }) }
        if (misc.crossfadeEnabled) item {
            TvPreferenceRow(tvChoice(tr("Durée du fondu"), misc.crossfadeSeconds, (1..12).toList(), { "$it s" }) { viewModel.setCrossfadeSeconds(it) })
        }
        item { TvPreferenceRow(tvLink("Automix", hint = tr("Enchaîne les titres comme un DJ.")) { onNavigate("tv_automix") }) }
    }
}

// Never "Off": a row shows that word as a switch, and this one opens a list.
private fun tvLoudnessLabel(mode: LoudnessMode): String = when (mode) {
    LoudnessMode.OFF -> tr("Sans changement")
    LoudnessMode.TRACK -> tr("Tous les titres au même niveau")
    LoudnessMode.ALBUM -> tr("Tous les albums au même niveau")
}

@Composable
private fun TvGraphicEqualizer(viewModel: SettingsViewModel) {
    val eq by viewModel.equalizer.collectAsStateWithLifecycle()
    var presetDialog by remember { mutableStateOf<TvEqPresetAction?>(null) }
    var picking by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<String?>(null) }
    var oldName by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val problem = eqPresetNameProblem(name, eq, renaming = oldName.takeIf { presetDialog == TvEqPresetAction.RENAME })
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 40.dp)) {
        item {
            TvPreferenceRow(tvToggle(tr("Égaliseur"), eq.enabled, if (eq.enabled) null else tr("Active-le pour entendre les réglages ci-dessous.")) { viewModel.setEqualizerEnabled(it) })
        }
        item { TvSettingRow(tr("Préréglage"), if (eq.presetName == EqualizerPresets.FLAT.name) tr("Neutre") else eq.presetName, { picking = true }) }
        EQ_BAND_FREQS_HZ.forEachIndexed { index, frequency ->
            tvBandHeading(index)?.let { heading -> item(key = heading) { TvHeading(heading) } }
            item(key = "band:$index") {
                TvSavedSlider(tvBandName(frequency), eq.gainsDb.getOrElse(index) { 0f }, EQ_MAX_GAIN_DB, { viewModel.previewEqBandGain(index, it) }) { viewModel.setEqBandGain(index, it) }
            }
        }
        item { TvHeading(tr("Cette courbe")) }
        if (eq.userPresets.size < MAX_USER_EQ_PRESETS) item {
            TvSettingRow(tr("Enregistrer comme préréglage"), "", { name = ""; presetDialog = TvEqPresetAction.SAVE })
        }
        item { TvSettingRow(tr("Remettre à plat"), "", { viewModel.applyEqPreset(EqualizerPresets.FLAT.name) }) }
    }
    if (picking) TvPlayerDialog(tr("Préréglage"), { picking = false }, (eq.userPresets + EqualizerPresets.ALL).indexOfFirst { it.name == eq.presetName }.coerceAtLeast(0)) {
        val wide = Modifier.fillMaxWidth()
        fun pick(preset: String) { viewModel.applyEqPreset(preset); picking = false }
        items(eq.userPresets, key = { "own:${it.name}" }) { preset ->
            TvAction(preset.name, { pick(preset.name) }, wide, onHold = { managing = preset.name; picking = false }, shape = RoundedCornerShape(24.dp)) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(preset.name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (preset.name == eq.presetName) tr("Utilisé · Maintiens OK pour modifier") else tr("Maintiens OK pour modifier"), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        items(EqualizerPresets.ALL, key = { "built:${it.name}" }) { preset ->
            TvButton(
                if (preset === EqualizerPresets.FLAT) tr("Neutre") else preset.name, { pick(preset.name) }, wide,
                Icons.Rounded.Check.takeIf { preset.name == eq.presetName }, preset.name == eq.presetName,
            )
        }
    }
    managing?.let { preset -> TvPlayerDialog(preset, { managing = null }) {
        item { TvButton(tr("Renommer"), { name = preset; oldName = preset; presetDialog = TvEqPresetAction.RENAME; managing = null }, Modifier.fillMaxWidth()) }
        item { TvButton(tr("Supprimer"), { oldName = preset; presetDialog = TvEqPresetAction.DELETE; managing = null }, Modifier.fillMaxWidth()) }
    } }
    when (val action = presetDialog) {
        null -> Unit
        TvEqPresetAction.DELETE -> TvConfirmDialog(tr("Supprimer « {0} » ?", oldName), null, tr("Supprimer le préréglage"), { presetDialog = null }) { viewModel.deleteEqPreset(oldName) }
        else -> TvPlayerDialog(if (action == TvEqPresetAction.SAVE) tr("Enregistrer le préréglage") else tr("Renommer le préréglage"), { presetDialog = null }) {
            item { TvTextField(name, { name = it }, tr("Nom du préréglage"), error = problem != null && name.isNotEmpty()) }
            if (problem != null && name.isNotEmpty()) item { Text(problem, style = MaterialTheme.typography.bodyLarge) }
            if (problem == null) item {
                TvButton(tr("Enregistrer"), {
                    if (action == TvEqPresetAction.SAVE) viewModel.saveEqPreset(name) else viewModel.renameEqPreset(oldName, name)
                    presetDialog = null
                }, Modifier.fillMaxWidth())
            }
        }
    }
}

/** A dB slider from -[max] to [max]. It moves at once and is heard through [preview]; the value is written when the key or the finger is let go. */
@Composable
private fun TvSavedSlider(title: String, saved: Float, max: Float, preview: (Float) -> Unit = {}, save: (Float) -> Unit) {
    var draft by remember { mutableStateOf<Float?>(null) }
    var dirty by remember { mutableStateOf(false) }
    val write by rememberUpdatedState(save)
    fun flush() {
        if (dirty) draft?.let(write)
        dirty = false
    }
    // The written value has come back from the disk, or a preset replaced it.
    LaunchedEffect(saved) { if (!dirty) draft = null }
    DisposableEffect(Unit) { onDispose { flush() } }
    val value = draft ?: saved
    TvSliderRow(title, value, -max..max, 0.5f, tvDecibels(value), Modifier.onPreviewKeyEvent { if (it.type == KeyEventType.KeyUp) flush(); false }, ::flush) {
        draft = it
        dirty = true
        preview(it)
    }
}

internal fun tvDecibels(value: Float): String = if (value == 0f) "0 dB" else "%+.1f dB".format(value)

internal fun tvBandName(hz: Int): String = when {
    hz < 1000 -> "$hz Hz"
    hz % 1000 == 0 -> "${hz / 1000} kHz"
    else -> "${hz / 1000}.${hz % 1000 / 100} kHz"
}

/** What the bands from [index] on are heard as. */
private fun tvBandHeading(index: Int): String? = when (EQ_BAND_FREQS_HZ[index]) {
    25 -> tr("Basses")
    250 -> tr("Voix")
    4000 -> tr("Aigus")
    else -> null
}
