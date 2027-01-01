@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.lastwave.app.ui.moods.MoodsRoutes
import com.lastwave.app.ui.navigation.Screen

private class TvDestination(val title: String, val detail: String, val icon: ImageVector, val route: String)

private val tvDestinations = listOf(
    TvDestination("Ambiances et genres", "Pour chaque moment", Icons.Rounded.Mood, MoodsRoutes.GROUPS),
    TvDestination("Découvrir", "Des titres choisis pour toi", Icons.Rounded.AutoAwesome, Screen.Discover.route),
    TvDestination("Radar des sorties", "Les nouveautés de tes artistes", Icons.Rounded.Radar, TV_RADAR_ROUTE),
    TvDestination("Podcasts", "Émissions et épisodes", Icons.Rounded.Podcasts, Screen.Podcasts.route),
    TvDestination("Tes genres", "Ce que tu écoutes le plus", Icons.Rounded.Category, Screen.Genres.route),
    TvDestination("Écouter ensemble", "Le même titre, en même temps", Icons.Rounded.Groups, Screen.Jam.createRoute()),
    TvDestination("Reconnaître un titre", "Quel est ce titre ?", Icons.Rounded.TravelExplore, "tv_recognition"),
    TvDestination("Historique", "Ce que tu as écouté", Icons.Rounded.History, "tv_history"),
    TvDestination("Statistiques d'écoute", "Ton temps en musique", Icons.Rounded.BarChart, Screen.ListeningStats.route),
    TvDestination("Importer des playlists", "Depuis d'autres applis", Icons.Rounded.LibraryAdd, Screen.ExternalPlaylistImport.route),
    TvDestination("Sections de l'accueil", "Organise ton accueil", Icons.Rounded.Dashboard, Screen.HomeSections.route),
    TvDestination("Titres exclus", "Jamais proposés", Icons.Rounded.Block, Screen.ExcludedSongs.route),
)

@Composable
internal fun TvExploreScreen(onNavigate: (String) -> Unit) {
    LazyVerticalGrid(
        GridCells.Fixed(4), Modifier.fillMaxSize().focusRestorer(),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 40.dp),
    ) {
        item(key = "title", span = { GridItemSpan(maxLineSpan) }) { TvHeading(tr("Explorer")) }
        item(key = TV_WRAPPED_ROUTE, span = { GridItemSpan(2) }) {
            TvColourTile(tr("Ton année {0} en musique", tvWrappedYear()), Icons.Rounded.Celebration, 7, { onNavigate(TV_WRAPPED_ROUTE) }, Modifier.fillMaxWidth().height(92.dp), tr("Tes titres, tes artistes et tes habitudes"), focusScale = 1.02f)
        }
        item(key = TV_RELEASES_ROUTE, span = { GridItemSpan(2) }) {
            TvColourTile(tr("Sorties du vendredi"), Icons.Rounded.NewReleases, 6, { onNavigate(TV_RELEASES_ROUTE) }, Modifier.fillMaxWidth().height(92.dp), tr("Les nouveautés de la semaine"), focusScale = 1.02f)
        }
        itemsIndexed(tvDestinations, key = { _, place -> place.route }) { index, place ->
            TvColourTile(tr(place.title), place.icon, index, { onNavigate(place.route) }, Modifier.fillMaxWidth().height(128.dp), tr(place.detail))
        }
    }
}
