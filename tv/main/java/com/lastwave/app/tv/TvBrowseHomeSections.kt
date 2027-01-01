@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.ui.settings.HomeSectionsViewModel

@Composable
fun TvHomeSectionsScreen(viewModel: HomeSectionsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        Modifier.fillMaxSize().focusRestorer(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 40.dp),
    ) {
        item(key = "title") { TvHeading(tr("Sections de l'accueil")) }
        if (!state.isLoaded) item(key = "loading") { TvLoading(tr("Chargement des préférences de l'accueil")) }
        if (state.isLoaded) {
            item(key = "controls") {
                TvButtonRow {
                    item { TvButton(tr("Tout afficher"), viewModel::showAll) }
                    item { TvButton(tr("Réinitialiser l'ordre et l'affichage"), viewModel::resetAll) }
                }
            }
            item(key = "hint") { Text(tr("OK affiche ou masque une section. Maintiens OK pour la déplacer ou l'épingler en haut."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(state.sections, key = { it.id }, contentType = { "section" }) { section ->
                val title = section.titleRes?.let { stringResource(it) } ?: section.rawTitle?.let(::tvFr) ?: section.id
                val visible = section.id !in state.hiddenSections
                val pinned = section.id in state.pinnedSections
                TvSettingRow(
                    if (pinned) tr("{0} · Épinglée", title) else title, enabled(visible), { viewModel.toggleVisibility(section.id, !visible) },
                    onHold = { editing = section.id },
                )
            }
        }
    }
    val index = state.sections.indexOfFirst { it.id == editing }
    val section = state.sections.getOrNull(index) ?: return
    val close = { editing = null }
    val wide = Modifier.fillMaxWidth()
    // Stays open while moving, so a section goes up several places with several presses.
    TvPlayerDialog("${index + 1} · " + (section.titleRes?.let { stringResource(it) } ?: section.rawTitle?.let(::tvFr) ?: section.id), close) {
        item { TvButton(tr("Monter"), { if (index > 0) viewModel.moveSection(index, index - 1) }, wide) }
        item { TvButton(tr("Descendre"), { if (index < state.sections.lastIndex) viewModel.moveSection(index, index + 1) }, wide) }
        item { TvButton(if (section.id in state.pinnedSections) tr("Désépingler") else tr("Épingler en haut"), { viewModel.togglePin(section.id); close() }, wide) }
        item { TvButton(tr("Terminé"), close, wide) }
    }
}
