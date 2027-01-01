@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package com.lastwave.app.tv

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.lastwave.app.data.feed.FeedAlbum
import com.lastwave.app.data.feed.FeedArtist
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.generate.isLocalFile
import com.lastwave.app.data.local.db.ListeningHistoryDao
import com.lastwave.app.data.local.db.SongPlayStatsDao
import com.lastwave.app.data.local.db.insertNewListens
import com.lastwave.app.data.local.db.listeningTrackKey
import com.lastwave.app.data.local.db.scrobbleListen
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.data.wrapped.WrappedRepository
import com.lastwave.app.data.ytmusic.YtMusicPreferences
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

private const val SYNC_ADDRESS = "https://spunes.vercel.app/api/synchro"
private const val EVERY_MS = 15 * 60_000L
private const val AFTER_EDIT_MS = 20_000L
private const val LISTENS_EVERY_MS = 30 * 60_000L
private const val USUAL_SECONDS = 210L

/** What the app calls its own listens in the history. */
private const val HERE = "local"
private const val LIKES_TITLE = "Titres likés"

/** What this TV remembers of the sync: the code, what both sides held last, and the tag of each playlist. */
@Serializable
internal data class TvSyncMemory(
    val code: String,
    val version: String = "",
    val at: Long = 0,
    val base: Map<String, String> = emptyMap(),
    val keys: Map<Long, String> = emptyMap(),
    val hearts: Set<String> = emptySet(),
    /** For each part kept apart from the playlists, the version read last and what this TV had then. */
    val parts: Map<String, TvSyncPart> = emptyMap(),
)

@Serializable
internal data class TvSyncPart(val version: String = "", val mark: String = "", val at: Long = 0)

/** The albums and artists the viewer added with +, here or on the phone. */
internal class TvAdded(items: List<SyncAdded> = emptyList()) {
    val albums = items.filter { it.s == "l" && !it.t.isNullOrBlank() }.map { FeedAlbum(it.t.orEmpty(), it.a.orEmpty(), it.img) }
    val artists = items.filter { it.s == "a" && !it.nom.isNullOrBlank() }.map { FeedArtist(it.nom.orEmpty(), artworkUrl = it.img) }
}

internal data class TvSyncUi(val linked: Boolean = false, val busy: Boolean = false, val at: Long = 0, val message: String? = null)

/** The code as typed: spaces and capitals do not matter. Null when it cannot be one. */
internal fun syncCodeOf(text: String): String? = text.lowercase().filterNot(Char::isWhitespace).takeIf { it.matches(Regex("[a-z]{8}")) }

/** Keeps playlists and liked songs the same here and on Wasaby's phone page, through the user's own private space. */
@Singleton
class TvPhoneSync @Inject constructor(
    @ApplicationContext context: Context,
    private val playlists: PlaylistRepository,
    private val youTube: YtMusicPreferences,
    private val http: OkHttpClient,
    private val library: TvLibraryMemory,
    private val history: ListeningHistoryDao,
    private val plays: SongPlayStatsDao,
    private val wrapped: Lazy<WrappedRepository>,
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "synchro-telephone.json"))
    private val lock = Mutex()
    private val _ui = MutableStateFlow(TvSyncUi())
    internal val ui = _ui.asStateFlow()

    private var heardElsewhere = 0

    private class Answer(val status: Int, val version: String, val body: ByteArray)

    /** Runs for as long as the app is on screen. */
    internal suspend fun keepInSync() = coroutineScope {
        launch {
            while (true) {
                syncNow(false)
                // The year was told from this TV's listens alone: tell it again with those of the other devices.
                if (heardElsewhere >= 30) { heardElsewhere = 0; launch { try { wrapped.get().loadOrBuild(tvWrappedYear(), forceRefresh = true) } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) { Log.w("LastWaveTv", "Year not refreshed", failure) } } }
                delay(EVERY_MS)
            }
        }
        launch { playlists.changes.debounce(AFTER_EDIT_MS).collect { syncNow(false, onlyIfEdited = true) } }
        launch { library.state.drop(1).debounce(AFTER_EDIT_MS).collect { syncNow(false) } }
        Unit
    }

    internal suspend fun link(text: String) {
        val code = syncCodeOf(text) ?: return say(tr("Le code a 8 lettres. Il est sur l'iPhone : bouton + en haut de l'accueil, puis Synchroniser iPhone, PC et télé."))
        _ui.update { it.copy(busy = true, message = null) }
        val status = try { call(code, "GET").status } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { 0 }
        when (status) {
            200, 204 -> { lock.withLock { write(TvSyncMemory(code)) }; syncNow(true) }
            401 -> say(tr("Ce code n'est pas le bon."))
            else -> say(tr("La synchro ne répond pas pour l'instant."))
        }
    }

    internal suspend fun unlink() = lock.withLock {
        withContext(Dispatchers.IO) { file.delete() }
        _ui.value = TvSyncUi()
        library.update { it.copy(base = emptyList()) }
    }

    private fun say(message: String) = _ui.update { it.copy(busy = false, message = message) }

    internal suspend fun syncNow(told: Boolean, onlyIfEdited: Boolean = false) = lock.withLock {
        val memory = read()
        if (memory == null) { _ui.value = TvSyncUi(); return@withLock }
        _ui.value = TvSyncUi(linked = true, busy = told, at = memory.at)
        try {
            val done = withContext(Dispatchers.Default) { run(memory, onlyIfEdited).let { if (onlyIfEdited) it else syncParts(it, told) } }
            _ui.value = TvSyncUi(linked = true, at = done.at, message = if (told) tr("Tout est à jour.") else null)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            Log.w("LastWaveTv", "Phone sync failed", failure)
            _ui.value = TvSyncUi(linked = true, at = memory.at, message = if (told) failure.message.takeIf { failure is SyncRefused } ?: tr("La synchro ne répond pas pour l'instant.") else null)
        }
    }

    private suspend fun syncParts(start: TvSyncMemory, told: Boolean): TvSyncMemory {
        var memory = start
        suspend fun part(name: String, mark: suspend () -> String, merge: suspend (String?) -> String?) {
            val last = memory.parts[name] ?: TvSyncPart()
            // Taken at the merge: what is edited during the upload still has to go next time.
            var met = mark()
            val version = syncPart(memory.code, "?quoi=$name", if (last.mark == met) last.version else "") { there -> merge(there).also { met = mark() } }
            memory = memory.copy(parts = memory.parts + (name to TvSyncPart(version, met, System.currentTimeMillis()))).also { write(it) }
        }
        part("suivis", { library.state.value.added.joinToString("\n") { it.key }.hashCode().toString() }) { there ->
            val theirs = there?.let { syncJson.decodeFromString(SyncAddedList.serializer(), it).suivis }.orEmpty()
            var send = false
            library.update { now ->
                val (all, lacks) = syncMergeAdded(now.added, now.base, theirs)
                send = lacks
                now.copy(added = all, base = all.map { it.key })
            }
            if (send) syncJson.encodeToString(SyncAddedList.serializer(), SyncAddedList(suivis = library.state.value.added)) else null
        }
        part("rangs", { library.state.value.shelves.hashCode().toString() }) { there ->
            val theirs = there?.let { syncJson.decodeFromString(SyncShelves.serializer(), it) } ?: SyncShelves()
            library.update { it.copy(shelves = syncMergeShelves(it.shelves, theirs)) }
            library.state.value.shelves.takeIf { it != theirs }?.let { syncJson.encodeToString(SyncShelves.serializer(), it) }
        }
        // They change with every song, and the space counts its uploads.
        if (told || System.currentTimeMillis() - (memory.parts["ecoutes"]?.at ?: 0) >= LISTENS_EVERY_MS) part("ecoutes", { history.getRecentForSource(HERE, 1).firstOrNull()?.eventId.orEmpty() }, ::mergeListens)
        return memory
    }

    /** Takes in the listens of the other devices, and gives back the shared copy with those of this TV when it lacks some. */
    private suspend fun mergeListens(text: String?): String? {
        val there = text?.let { syncJson.decodeFromString(SyncListens.serializer(), it) } ?: SyncListens()
        if (there.vide > 0) history.deleteUntil(there.vide)
        val covers = plays.getAll().associate { listeningTrackKey(it.title, it.artist) to it.artworkUrl?.takeIf { url -> url.startsWith("https:") } }
        val mine = history.getAll().filter { it.source == HERE && !it.artist.equals(tr("Podcast"), true) }.map { row ->
            val seconds = row.durationMs / 1000
            Triple(row.listenedAtMillis, SyncTrack(row.title, row.artist, row.album.ifBlank { null }, seconds.takeIf { it > 0 }?.toDouble(), covers[row.trackKey]), if (seconds > 0) seconds else USUAL_SECONDS)
        }
        // Its own come back too; they are recognised as the same plays.
        heardElsewhere += history.insertNewListens(there.songs.filter { it.first > there.vide }.map { (at, song, seconds) ->
            scrobbleListen("wasaby", "", song.t, song.a, song.al.orEmpty(), at, (song.d?.takeIf { it > 0 } ?: seconds.toDouble()).times(1000).toLong())
        })
        return syncAddListens(there, mine)?.let { syncJson.encodeToString(SyncListens.serializer(), it) }
    }

    /** One part of the space. [merge] gets what is there, null when nothing is, and answers what to put in its place, null to leave it. */
    private suspend fun syncPart(code: String, what: String, known: String, merge: suspend (String?) -> String?): String {
        var version = known
        repeat(4) {
            val answer = call(code, "GET", version, what = what)
            val there = when (answer.status) {
                304 -> return version
                204 -> null
                200 -> unzip(answer.body)
                else -> throw IOException("$what answered ${answer.status}")
            }
            val send = merge(there) ?: return answer.version
            val sent = call(code, "PUT", answer.version, zip(send), what)
            if (sent.status == 200) return sent.version
            if (sent.status != 412) throw IOException("$what upload answered ${sent.status}")
            version = ""
        }
        throw IOException("$what kept changing")
    }

    private class SyncRefused(message: String) : IOException(message)

    private suspend fun run(start: TvSyncMemory, onlyIfEdited: Boolean): TvSyncMemory {
        var memory = start
        repeat(4) {
            val edited = syncModified(snapshot(memory).lists, memory.base)
            if (onlyIfEdited && !edited) return memory
            val answer = call(memory.code, "GET", if (edited) "" else memory.version)
            val there = when (answer.status) {
                304 -> return memory.copy(at = System.currentTimeMillis()).also { write(it) }
                204 -> SyncLibrary()
                200 -> syncJson.decodeFromString(SyncLibrary.serializer(), unzip(answer.body))
                401 -> throw SyncRefused(tr("Ce code n'est plus valable. Arrête la synchro, puis saisis le nouveau."))
                else -> throw IOException("Sync answered ${answer.status}")
            }
            // Read again after the download: what was edited meanwhile counts too.
            val now = snapshot(memory)
            val merged = syncMerge(now.lists, memory.base, there.listes)
            val written = apply(now, merged) ?: return@repeat
            // Remember the tags at once, or a refused upload would make these look like new playlists.
            memory = memory.copy(keys = written)
            write(memory)
            var version = answer.version
            if (merged.send) {
                val sent = call(memory.code, "PUT", answer.version, zip(syncJson.encodeToString(SyncLibrary.serializer(), SyncLibrary(listes = merged.remote))))
                if (sent.status == 412) return@repeat
                if (sent.status != 200) throw IOException("Sync upload answered ${sent.status}")
                version = sent.version
            }
            return memory.copy(version = version, at = System.currentTimeMillis(), base = merged.base, hearts = now.hearts).also { write(it) }
        }
        throw IOException("Playlists kept changing")
    }

    private class Snapshot(val lists: List<SyncLocal>, val rows: Map<Long, SavedPlaylist>, val hearts: Set<String>)

    private suspend fun snapshot(memory: TvSyncMemory): Snapshot {
        val rows = playlists.getAll().filter { it.mode == "custom" && it.remotePlaylistId == null }
        val likesRow = rows.firstOrNull { it.title.startsWith(LIKES_TITLE) }
        // The app's own hearts are only read: writing there could send them all to a connected YouTube account.
        val hearts = playlists.getLikedSongs()?.tracks.orEmpty().filterNot { it.isLocalFile() }.map { it.toSync() }
        val stored = likesRow?.tracks.orEmpty().map { it.toSync() }
        val likes = syncHearts(stored, hearts, memory.hearts)
        val lists = rows.filter { it.id != likesRow?.id }.map { row ->
            val key = memory.keys[row.id]
            SyncLocal(key, SyncList(key.orEmpty(), row.title, row.customCoverUri?.takeIf { it.startsWith("https:") }, row.tracks.map { it.toSync() }), row.id)
        }
        return Snapshot(
            listOf(SyncLocal(SYNC_LIKES, SyncList(SYNC_LIKES, LIKES_TITLE, null, likes), likesRow?.id, changed = likes != stored)) + lists,
            rows.associateBy { it.id },
            hearts.mapTo(mutableSetOf()) { it.key },
        )
    }

    /** Writes the merged lists. Null when a playlist was edited in between: the round starts again. */
    private suspend fun apply(now: Snapshot, merged: SyncResult): Map<Long, String>? {
        val kept = merged.local.mapNotNullTo(mutableSetOf()) { it.rowId }
        val removed = now.lists.mapNotNull { it.rowId }.filter { it !in kept }
        val changed = merged.local.filter { it.changed && !(it.rowId == null && it.list.p.isEmpty() && it.k == SYNC_LIKES) }
        if (changed.isNotEmpty() && youTube.syncedPlaylistIds.first() == null) {
            // Without a choice, the YouTube sync would copy every new playlist to the account.
            youTube.setSyncedPlaylistIds(now.rows.keys)
        }
        val known = now.rows.values.asSequence().flatMap { it.tracks }.associateBy { it.toSync().key }
        var complete = true
        // Newest first on screen: the last one written comes first.
        changed.sortedBy { it.rowId != null }.asReversed().forEach { item ->
            val row = item.rowId?.let(now.rows::get)
            val title = if (item.k == SYNC_LIKES) row?.title ?: LIKES_TITLE else item.list.nom
            val tracks = item.list.p.map { track -> known[track.key] ?: track.toSong() }
            complete = playlists.writeFromSync(item.rowId, title, tracks, item.list.img, row?.tracks.orEmpty()) && complete
        }
        playlists.setCustomCovers(buildMap {
            merged.local.filter { !it.changed || it.list.il != null }.forEach { item ->
                val id = item.rowId ?: return@forEach
                val cover = item.list.img ?: return@forEach
                val shown = now.rows[id]?.customCoverUri
                if (shown == null || (item.list.il != null && shown != cover)) put(id, cover)
            }
        })
        removed.forEach { playlists.delete(it) }
        if (changed.isNotEmpty()) playlists.syncApplied()
        if (!complete) return null
        val tags = merged.local.mapNotNull { item -> item.rowId?.let { it to item.list.k } }.toMap()
        if (merged.local.none { it.rowId == null }) return tags
        // The rows just created: find each one back by its content.
        val fresh = playlists.getAll().filter { it.mode == "custom" && it.id !in now.rows }.toMutableList()
        val added = merged.local.filter { it.rowId == null && it.k != SYNC_LIKES }.mapNotNull { item ->
            val songs = item.list.p.map { it.key }
            fresh.firstOrNull { row -> row.title == item.list.nom && row.tracks.map { it.toSync().key } == songs }
                ?.also(fresh::remove)?.let { it.id to item.list.k }
        }
        return tags + added
    }

    private suspend fun call(code: String, method: String, version: String = "", body: ByteArray? = null, what: String = ""): Answer = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(SYNC_ADDRESS + what).header("Authorization", "Bearer $code").header("Cache-Control", "no-store")
            .apply { if (version.isNotEmpty()) header("X-Version", version) }
            .method(method, body?.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            Answer(response.code, response.header("X-Version").orEmpty(), response.body?.bytes() ?: ByteArray(0))
        }
    }

    private suspend fun read(): TvSyncMemory? = withContext(Dispatchers.IO) {
        try { syncJson.decodeFromString(TvSyncMemory.serializer(), file.readFully().decodeToString()) } catch (_: Exception) { null }
    }

    private suspend fun write(memory: TvSyncMemory) = withContext(Dispatchers.IO) {
        val out = file.startWrite()
        try {
            out.write(syncJson.encodeToString(TvSyncMemory.serializer(), memory).encodeToByteArray())
            file.finishWrite(out)
        } catch (failure: IOException) {
            file.failWrite(out)
            throw failure
        }
    }
}

private fun zip(text: String): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.encodeToByteArray()) } }.toByteArray()

private fun unzip(bytes: ByteArray): String = GZIPInputStream(bytes.inputStream()).use { it.readBytes().decodeToString() }

internal fun GeneratedTrack.toSync() = SyncTrack(
    t = name, a = artist, al = album?.takeIf { it.isNotBlank() }, d = durationMs?.takeIf { it > 0 }?.let { it / 1000.0 },
    img = artworkUrl?.takeIf { it.startsWith("https:") },
)

internal fun SyncTrack.toSong() = GeneratedTrack(
    name = t, artist = a, artworkUrl = img, album = al?.takeIf { it.isNotBlank() }, durationMs = d?.takeIf { it > 0 }?.let { (it * 1000).toLong() },
)
