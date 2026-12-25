@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lastwave.app.ui.moods.MoodsRoutes
import com.lastwave.app.ui.navigation.Screen

private class TvDestination(val title: String, val detail: String, val icon: ImageVector, val route: String)

private val tvDestinations = listOf(
    TvDestination("Ambiances et genres", "Pour chaque moment", Icons.Rounded.Mood, MoodsRoutes.GROUPS),
    TvDestination("Découvrir", "Des titres choisis pour toi", Icons.Rounded.AutoAwesome, Screen.Discover.route),
    TvDestination("Nouveautés", "De tes artistes", Icons.Rounded.NewReleases, Screen.NewReleases.route),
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
    val colors = MaterialTheme.colorScheme
    LazyVerticalGrid(
        GridCells.Fixed(4), Modifier.fillMaxSize().focusRestorer(),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 40.dp),
    ) {
        item(key = "title", span = { GridItemSpan(maxLineSpan) }) { TvHeading("Explorer") }
        items(tvDestinations, key = { it.route }) { place ->
            TvAction(
                place.title, { onNavigate(place.route) }, Modifier.fillMaxWidth().height(128.dp), shape = RoundedCornerShape(20.dp), focusScale = 1.05f,
            ) { focused ->
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Icon(place.icon, contentDescription = null, Modifier.size(32.dp), tint = if (focused) colors.surface else colors.onSurface)
                    Spacer(Modifier.weight(1f))
                    Text(place.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(place.detail, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (focused) colors.surface else colors.onSurfaceVariant)
                }
            }
        }
    }
}
