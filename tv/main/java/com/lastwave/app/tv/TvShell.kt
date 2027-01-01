package com.lastwave.app.tv

import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.background
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lastwave.app.R
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.ui.navigation.Screen

internal const val TV_PLAYER_ROUTE = "tv_player"

private data class TvMenuItem(val label: String, val icon: ImageVector, val route: String)

private val tvMenu = listOf(
    TvMenuItem("Accueil", Icons.Rounded.Home, Screen.MainShell.route),
    TvMenuItem("Recherche", Icons.Rounded.Search, Screen.Search.createRoute()),
    TvMenuItem("Explorer", Icons.Rounded.Explore, "tv_explore"),
    TvMenuItem("Bibliothèque", Icons.Rounded.LibraryMusic, Screen.Playlist.route),
    TvMenuItem("Paramètres", Icons.Rounded.Settings, Screen.Settings.route),
)

/** The menu entry [route] belongs to, or null for pages opened from another page. */
internal fun tvMenuRoute(route: String?): String? =
    tvMenu.firstOrNull { it.route.substringBefore('?') == route?.substringBefore('?') }?.route

/** Page area with the menu along its top, as Spotify has it on TV: the song playing, the pages, then the settings. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvShell(
    selected: String,
    playing: PlayableTrack?,
    showMenu: Boolean,
    onMenuPage: Boolean,
    onNavigate: (String) -> Unit,
    onUpdate: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val menu = remember { TvMenuState() }
    val atHome = onMenuPage && selected == Screen.MainShell.route
    SideEffect {
        menu.onMenuPage = onMenuPage && showMenu
        menu.home = if (atHome) null else { { onNavigate(Screen.MainShell.route) } }
    }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent {
        // Only a press upwards enters the menu. Focus that lands there by itself goes back to the page.
        if (!menu.focused) menu.reached = it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp
        false
    }) {
        Box(Modifier.fillMaxSize().onFocusChanged { menu.pageFocused = it.hasFocus }) {
            CompositionLocalProvider(LocalTvMenu provides menu, LocalTvPlaying provides playing) { content() }
        }
        if (menu.leaving) {
            val context = LocalContext.current
            // The music keeps playing, as it does with the Home key.
            TvConfirmDialog(tr("Quitter Wasaby ?"), if (playing != null) tr("La musique en cours continue.") else null, tr("Quitter"), { menu.leaving = false }, cancel = tr("Rester")) {
                context.findActivity()?.moveTaskToBack(true)
            }
        }
        if (!showMenu) return@Box
        val memory = remember { TvFocusMemory() }
        CompositionLocalProvider(LocalTvMenu provides menu, LocalTvFocusMemory provides memory) { AnimatedVisibility(!menu.hidden, enter = fadeIn(tween(180)), exit = fadeOut(tween(360))) { Row(
            Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 27.dp).height(44.dp)
                .onFocusChanged { menu.focused = it.hasFocus; if (!it.hasFocus) menu.reached = false }
                .onPreviewKeyEvent {
                    // The page reaches up behind the menu, so nothing of it counts as below. Letting go of the menu gives it the focus back.
                    val down = it.key == Key.DirectionDown
                    if (it.type == KeyEventType.KeyDown) menu.reached = !down
                    down
                }
                .focusProperties { onEnter = { if (menu.pageFocused && !menu.reached) cancelFocusChange() else menu.selected.requestFocus() } }
                .focusGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            fun open(route: String) {
                // Letting go of the menu lets the page take the focus.
                menu.reached = false
                if (route != selected || !onMenuPage) onNavigate(route)
            }
            // The song's name needs more room than the settings, so the pages stand a little right of the middle.
            Row(Modifier.weight(1.5f).padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (LocalTvTouch.current && !atHome) TvBackButton(44.dp)
                val source = menu.source
                if (playing != null && source == null) TvAction(
                    "playing", { open(TV_PLAYER_ROUTE) }, Modifier.semantics { contentDescription = tr("En lecture : {0}", playing.title) },
                    shape = RoundedCornerShape(4.dp), focusScale = 1.03f, color = Color.Transparent,
                ) { TvMenuSong(playing, playing.title, playing.artist, Icons.Rounded.PlayArrow) }
                if (playing != null && !source.isNullOrEmpty()) TvMenuSong(playing, tr("Lecture à partir de"), source)
            }
            tvMenu.filter { it.route != Screen.Settings.route }.forEach { item ->
                val here = item.route == selected
                TvMenuButton(tr(item.label), here, { open(item.route) }, if (here) Modifier.focusRequester(menu.selected) else Modifier) {
                    Icon(item.icon, contentDescription = null, modifier = Modifier.size(22.dp))
                    Text(tr(item.label), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            // Until it is installed, a new version stands where the logo is.
            Row(if (onUpdate == null) Modifier.weight(1f) else Modifier.padding(start = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                val settings = tvMenu.last()
                val here = settings.route == selected
                TvMenuButton(tr(settings.label), here, { open(settings.route) }, if (here) Modifier.focusRequester(menu.selected) else Modifier) {
                    Icon(settings.icon, contentDescription = null, modifier = Modifier.size(24.dp))
                }
                if (onUpdate == null) TvLogo(40.dp) else TvAction(
                    "update", { menu.reached = false; onUpdate() }, Modifier.height(36.dp), shape = RoundedCornerShape(18.dp), focusScale = 1f,
                    color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                ) { Text(tr("Mettre à jour"), Modifier.padding(horizontal = 14.dp).wrapContentHeight(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1) }
            }
        } } }
    }
}

/** The left end of the menu: the song in the player, or what it plays from. */
@Composable
private fun TvMenuSong(song: PlayableTrack, title: String, detail: String, icon: ImageVector? = null) = Row(
    Modifier.widthIn(max = 212.dp).height(44.dp).clip(RoundedCornerShape(4.dp)).background(LocalContentColor.current.copy(alpha = 0.16f)).clearAndSetSemantics { },
    verticalAlignment = Alignment.CenterVertically,
) {
    // Small, as the name has little room here and stands in large in the player.
    val small = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp)
    TvArtwork(rememberTvCover(song), Modifier.size(44.dp), RoundedCornerShape(0.dp), sizePx = 128)
    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
        Text(title, style = small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, Modifier.graphicsLayer { alpha = 0.7f }, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(20.dp))
}

/** The Wasaby logo, with the rounded corners of its icon. */
@Composable
internal fun TvLogo(size: Dp) = androidx.compose.foundation.Image(
    painterResource(R.drawable.tv_logo), contentDescription = null,
    modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.24f)),
)

/** The remote's Back key, for a finger. */
@Composable
internal fun TvBackButton(size: Dp, modifier: Modifier = Modifier) {
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    TvIconButton(Icons.AutoMirrored.Rounded.ArrowBack, tr("Retour"), { back?.onBackPressed() }, modifier, size)
}

@Composable
private fun TvMenuButton(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    TvAction(
        label, onClick, modifier.height(44.dp).semantics { contentDescription = label },
        shape = RoundedCornerShape(22.dp), focusScale = 1f, color = Color.Transparent,
        contentColor = if (selected) colors.onSurface else colors.onSurface.copy(alpha = 0.8f),
    ) {
        Row(
            Modifier.fillMaxHeight().padding(horizontal = 11.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp), content = content,
        )
    }
}
