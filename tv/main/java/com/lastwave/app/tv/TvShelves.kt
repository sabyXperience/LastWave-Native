@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lastwave.app.tv

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lastwave.app.data.playlist.SavedPlaylist
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

internal const val TV_SHELVES_ROUTE = "tv_shelves"
internal const val TV_THIS_IS = "This Is"
internal const val TV_ALBUMS = "Albums"
internal const val TV_STYLES = "Types de musique"
internal const val TV_ARTISTS = "Artistes"
private const val TV_OTHERS = "Autres playlists"

/** Where a playlist goes that the viewer took off every shelf. */
private const val NO_SHELF = "-"

private val withoutPlaylists = listOf(TV_ALBUMS, TV_STYLES, TV_ARTISTS)
private val builtIn = listOf(TV_THIS_IS) + tvShelves.map { it.first } + withoutPlaylists

/** A shelf by its name [n]; [c] is 1 while it is hidden. */
@Serializable
internal data class SyncShelf(val n: String, val c: Int? = null) { val hidden get() = c == 1 }

@Serializable
internal data class SyncShelfOrder(val le: Long = 0, val l: List<SyncShelf> = emptyList())

@Serializable
internal data class SyncPlace(val r: String = "", val le: Long = 0)

/** How the viewer arranged the library, as synchro.js writes it: the order of the shelves, and the shelf picked for a playlist, by its name. */
@Serializable
internal data class SyncShelves(val v: Int = 1, val o: SyncShelfOrder? = null, val p: Map<String, SyncPlace> = emptyMap()) {
    /** Every shelf, in order. One that holds a playlist always exists. */
    val all: List<SyncShelf>
        get() {
            val list = o?.l.orEmpty().toMutableList()
            fun has(name: String) = list.any { it.n == name }
            builtIn.forEachIndexed { index, name -> if (!has(name)) list.add(if (index == 0) 0 else list.indexOfFirst { it.n == builtIn[index - 1] } + 1, SyncShelf(name)) }
            p.values.forEach { if (it.r.isNotEmpty() && it.r != NO_SHELF && !has(it.r)) list += SyncShelf(it.r) }
            return list
        }

    fun placeOf(playlist: SavedPlaylist): String = p[syncName(playlist.title)]?.r.orEmpty()

    /** The shelf picked by hand, or those its name says: a "This Is" one can be on a second shelf. */
    fun of(playlist: SavedPlaylist): List<String> = when (val place = placeOf(playlist)) {
        "" -> listOfNotNull(TV_THIS_IS.takeIf { playlist.isTvThisIs }, playlist.tvShelf)
        NO_SHELF -> emptyList()
        else -> listOf(place)
    }

    fun place(title: String, shelf: String, now: Long) = copy(p = p + (syncName(title) to SyncPlace(shelf, now)))
    fun order(shelves: List<SyncShelf>, now: Long) = copy(o = SyncShelfOrder(now, shelves))

    /** Null when the name is taken by a shelf that holds no playlists. */
    fun create(name: String, now: Long): Pair<SyncShelves, String>? {
        val plain = tvPlain(name)
        val same = all.firstOrNull { tvPlain(it.n) == plain }
        return when {
            plain.isBlank() || plain == tvPlain(TV_OTHERS) || same?.n in withoutPlaylists -> null
            same != null -> this to same.n
            else -> order(listOf(SyncShelf(name.trim())) + all, now) to name.trim()
        }
    }

    fun delete(name: String, now: Long) =
        copy(p = p.mapValues { (_, place) -> if (place.r == name) SyncPlace("", now) else place }).let { it.order(it.all.filter { shelf -> shelf.n != name }, now) }
}

/** What of the library is this TV's to remember: the shelves, and the albums and artists added with +. [base] is what was shared last. */
@Serializable
internal data class TvLibraryState(val shelves: SyncShelves = SyncShelves(), val added: List<SyncAdded> = emptyList(), val base: List<String> = emptyList())

@Singleton
class TvLibraryMemory @Inject constructor(@ApplicationContext context: Context) {
    private val file = context.getSharedPreferences("tv_library", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        file.getString("state", null)?.let { runCatching { syncJson.decodeFromString(TvLibraryState.serializer(), it) }.getOrNull() } ?: TvLibraryState(),
    )
    internal val state = _state.asStateFlow()

    internal fun update(change: (TvLibraryState) -> TvLibraryState) {
        _state.update(change)
        file.edit().putString("state", syncJson.encodeToString(TvLibraryState.serializer(), _state.value)).apply()
    }
}

@HiltViewModel
internal class TvLibraryViewModel @Inject constructor(private val memory: TvLibraryMemory) : ViewModel() {
    val state = memory.state
    private fun shelves(change: (SyncShelves, Long) -> SyncShelves) = memory.update { it.copy(shelves = change(it.shelves, System.currentTimeMillis())) }

    fun place(playlist: SavedPlaylist, shelf: String) = shelves { now, at -> now.place(playlist.title, shelf, at) }
    fun renamed(playlist: SavedPlaylist, title: String) { state.value.shelves.placeOf(playlist).takeIf(String::isNotEmpty)?.let { shelf -> shelves { now, at -> now.place(title, shelf, at) } } }
    fun order(all: List<SyncShelf>) = shelves { now, at -> now.order(all, at) }
    fun delete(shelf: String) = shelves { now, at -> now.delete(shelf, at) }

    /** The shelf of that name, made if there is none. Null when it cannot have that name. */
    fun create(name: String): String? = state.value.shelves.create(name, System.currentTimeMillis())?.let { (made, shelf) -> shelves { _, _ -> made }; shelf }

    fun toggle(item: SyncAdded) = memory.update { now ->
        now.copy(added = if (now.added.any(item::sameAs)) now.added.filterNot(item::sameAs) else listOf(item) + now.added)
    }
}

/** Every shelf a playlist can go on, and a new one. */
@Composable
internal fun TvPlacePlaylistDialog(playlist: SavedPlaylist, viewModel: TvLibraryViewModel, onDismiss: () -> Unit) {
    val library by viewModel.state.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var taken by remember { mutableStateOf(false) }
    val place = library.shelves.placeOf(playlist)
    val wide = Modifier.fillMaxWidth()
    TvPlayerDialog(tr("Mettre « {0} » dans…", playlist.title), onDismiss) {
        item { TvButton(tr("Automatique, selon son nom"), { viewModel.place(playlist, ""); onDismiss() }, wide, selected = place.isEmpty()) }
        items(library.shelves.all.filter { it.n !in withoutPlaylists }, key = { it.n }) { shelf ->
            TvButton(tr(shelf.n), { viewModel.place(playlist, shelf.n); onDismiss() }, wide, selected = place == shelf.n)
        }
        item { TvButton(tr(TV_OTHERS), { viewModel.place(playlist, NO_SHELF); onDismiss() }, wide, selected = place == NO_SHELF) }
        item { TvTextField(name, { name = it; taken = false }, tr("Nom d'une nouvelle rangée")) }
        if (name.isNotBlank()) item {
            TvButton(if (taken) tr("Ce nom est déjà pris") else tr("Créer la rangée et l'y mettre"), {
                val shelf = viewModel.create(name)
                if (shelf == null) taken = true else { viewModel.place(playlist, shelf); onDismiss() }
            }, wide)
        }
    }
}

@Composable
internal fun TvShelvesScreen(viewModel: TvLibraryViewModel = hiltViewModel()) {
    val library by viewModel.state.collectAsStateWithLifecycle()
    TvShelvesPage(library.shelves.all, viewModel::order, viewModel::delete)
}

@Composable
internal fun TvShelvesPage(shelves: List<SyncShelf>, onOrder: (List<SyncShelf>) -> Unit, onDelete: (String) -> Unit) {
    var editing by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize().focusRestorer(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 40.dp)) {
        item(key = "title") { TvHeading(tr("Organiser les rangées")) }
        item(key = "hint") {
            Text(tr("OK affiche ou masque une rangée ; ses playlists restent dans « {0} ». Maintiens OK pour la déplacer.", tr(TV_OTHERS)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(shelves, key = { it.n }) { shelf ->
            TvSettingRow(tr(shelf.n), enabled(!shelf.hidden), { onOrder(shelves.map { if (it == shelf) it.copy(c = if (it.hidden) null else 1) else it }) }, onHold = { editing = shelf.n })
        }
    }
    val index = shelves.indexOfFirst { it.n == editing }
    val shelf = shelves.getOrNull(index) ?: return
    val close = { editing = null }
    val wide = Modifier.fillMaxWidth()
    fun move(by: Int) { if (index + by in shelves.indices) onOrder(shelves.toMutableList().apply { add(index + by, removeAt(index)) }) }
    TvPlayerDialog("${index + 1} · ${tr(shelf.n)}", close) {
        item { TvButton(tr("Monter"), { move(-1) }, wide) }
        item { TvButton(tr("Descendre"), { move(1) }, wide) }
        if (shelf.n !in builtIn) item { TvButton(tr("Supprimer la rangée, garder ses playlists"), { onDelete(shelf.n); close() }, wide) }
        item { TvButton(tr("Terminé"), close, wide) }
    }
}
