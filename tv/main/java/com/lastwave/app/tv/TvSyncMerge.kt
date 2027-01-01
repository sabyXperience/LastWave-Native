package com.lastwave.app.tv

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.util.UUID

/** One song as Wasaby's phone page writes it: title, artist, album, seconds, cover, its own id. */
@Serializable
internal data class SyncTrack(
    val t: String = "",
    val a: String = "",
    val al: String? = null,
    val d: Double? = null,
    val img: String? = null,
    val id: String? = null,
) {
    val key: String get() = "${syncText(t)}|${syncText(a)}"
}

/** [il] says when the cover was picked by hand on the phone: such a cover replaces the one of this TV. */
@Serializable
internal data class SyncList(val k: String, val nom: String = "", val img: String? = null, val p: List<SyncTrack> = emptyList(), val il: Long? = null)

@Serializable
internal data class SyncLibrary(val v: Int = 1, val listes: List<SyncList> = emptyList())

/** An album ([s] is "l", with [t] and [a]) or an artist ("a", with [nom]) added with +. */
@Serializable
internal data class SyncAdded(
    val s: String, val t: String? = null, val a: String? = null, val nom: String? = null, val img: String? = null,
    // The phone's own numbers and year, 0 for what was added here. They are only carried along.
    val id: Long = 0, val aId: JsonElement? = null, val an: JsonElement? = null,
) {
    val key: String get() = "$s:" + if (id != 0L) "$id" else syncText(nom ?: t.orEmpty())
    fun sameAs(other: SyncAdded) = s == other.s && syncText((nom ?: t).orEmpty()) == syncText((other.nom ?: other.t).orEmpty()) && syncText(a.orEmpty()) == syncText(other.a.orEmpty())
}

/** Same rule as fusionnerSuivis on the phone: one goes away only when a side that had it took it out. Also says whether the shared copy lacks something. */
internal fun syncMergeAdded(here: List<SyncAdded>, known: List<String>, there: List<SyncAdded>): Pair<List<SyncAdded>, Boolean> {
    val base = if (there.isEmpty()) emptySet() else known.toSet()
    fun kept(list: List<SyncAdded>, other: Set<String>) = list.filterNot { it.key in base && it.key !in other }.let { if (tooMany(list.size - it.size, list.size)) list else it }
    val mine = here.mapTo(mutableSetOf()) { it.key }
    val theirs = there.mapTo(mutableSetOf()) { it.key }
    val all = kept(there, mine).filter { it.key !in mine } + kept(here, theirs)
    return all to (all.mapTo(mutableSetOf()) { it.key } != theirs)
}

/** The newest choice wins, for the order of the shelves and for each playlist, as fusionnerRangs does. */
internal fun syncMergeShelves(here: SyncShelves, there: SyncShelves) = SyncShelves(
    o = listOfNotNull(there.o, here.o).maxByOrNull { it.le },
    p = there.p + here.p.filter { (name, place) -> place.le > (there.p[name]?.le ?: -1) },
)

/** Listens of every device: [e] holds when, which song of [f], and its seconds. Nothing up to [vide] counts: it was erased on purpose. */
@Serializable
internal data class SyncListens(val v: Int = 1, val vide: Long = 0, val e: List<List<Long>> = emptyList(), val f: List<SyncTrack> = emptyList()) {
    val songs: List<Triple<Long, SyncTrack, Long>> get() = e.mapNotNull { row -> f.getOrNull(row.getOrNull(1)?.toInt() ?: -1)?.let { Triple(row[0], it, row.getOrElse(2) { 0 }) } }
}

/** [there] with what it lacks of [mine], or null when it lacks nothing. */
internal fun syncAddListens(there: SyncListens, mine: List<Triple<Long, SyncTrack, Long>>, max: Int = 20_000): SyncListens? {
    val seen = there.songs.mapTo(mutableSetOf()) { it.first to it.second.key }
    val fresh = mine.filter { it.first > there.vide && seen.add(it.first to it.second.key) }
    // What falls past the limit would be sent again each time.
    val all = (there.songs + fresh).sortedBy { it.first }.takeLast(max)
    if (fresh.isEmpty() || fresh.none { it.first >= all.first().first }) return null
    val songs = all.map { it.second }.distinctBy { it.key }
    val place = songs.withIndex().associate { it.value.key to it.index.toLong() }
    return SyncListens(vide = there.vide, e = all.map { listOf(it.first, place.getValue(it.second.key), it.third) }, f = songs)
}

@Serializable
internal data class SyncAddedList(val suivis: List<SyncAdded> = emptyList())

/** A playlist of this TV. [k] is its shared name tag, unknown until it first meets the other side. */
internal data class SyncLocal(val k: String?, val list: SyncList, val rowId: Long?, val changed: Boolean = false)

internal data class SyncResult(
    val local: List<SyncLocal>,
    val remote: List<SyncList>,
    val base: Map<String, String>,
    val send: Boolean,
)

internal val syncJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

/** The liked songs, the one list both sides always have. */
internal const val SYNC_LIKES = "aimes"

private val spaces = Regex("\\s+")

internal fun syncText(text: String): String = text.trim().replace(spaces, " ").lowercase()

internal fun syncName(name: String): String = syncText(name).removeSuffix(" (spotify)")

internal fun syncPrint(list: SyncList): String {
    var hash = -3750763034362895579L
    fun mix(text: String) = text.forEach { hash = (hash xor it.code.toLong()) * 1099511628211L }
    if (list.k != SYNC_LIKES) mix(syncText(list.nom))
    list.p.forEach { mix("\n" + it.key) }
    return "${list.p.size}.${hash.toULong().toString(36)}"
}

/** Every song of both; one that a side holds twice stays twice. */
internal fun syncUnion(first: List<SyncTrack>, second: List<SyncTrack>): List<SyncTrack> {
    val left = first.groupingBy { it.key }.eachCount().toMutableMap()
    return first + second.filter { track ->
        val count = left[track.key] ?: 0
        if (count > 0) left[track.key] = count - 1
        count == 0
    }
}

internal fun syncModified(here: List<SyncLocal>, base: Map<String, String>): Boolean =
    here.size != base.size || here.any { it.k == null || base[it.k] != syncPrint(it.list) }

private fun tooMany(removed: Int, total: Int) = removed > 5 && removed > total / 2

/**
 * Brings this TV and the shared copy together, same rules as synchro.js on the phone: [known] is what
 * both held last time. In doubt, keep: a playlist or a song only goes away when one side took it out.
 */
internal fun syncMerge(
    here: List<SyncLocal>,
    known: Map<String, String>,
    there: List<SyncList>,
    newKey: () -> String = { UUID.randomUUID().toString().replace("-", "").take(16) },
): SyncResult {
    val base = if (there.isEmpty()) emptyMap() else known
    val remoteByKey = there.associateBy { it.k }
    val taken = here.mapNotNullTo(mutableSetOf()) { it.k }
    val mine = here.map { local ->
        if (local.k != null) return@map local.copy(list = local.list.copy(k = local.k))
        val same = there.filter { it.k !in taken && it.k !in base && syncName(it.nom) == syncName(local.list.nom) }
        val songs = local.list.p.map { it.key }
        val key = (same.firstOrNull { other -> other.p.map { it.key } == songs } ?: same.firstOrNull())?.k ?: newKey()
        taken += key
        local.copy(k = key, list = local.list.copy(k = key))
    }
    fun untouched(list: SyncList) = list.k != SYNC_LIKES && base[list.k] != null && base[list.k] == syncPrint(list)
    val goneThere = mine.filter { it.list.k !in remoteByKey && untouched(it.list) }.mapTo(mutableSetOf()) { it.list.k }
    val goneHere = there.filter { it.k !in taken && untouched(it) }.mapTo(mutableSetOf()) { it.k }
    if (tooMany(goneThere.size, mine.size)) goneThere.clear()
    if (tooMany(goneHere.size, there.size)) goneHere.clear()

    val local = mutableListOf<SyncLocal>()
    val remote = mutableListOf<SyncList>()
    var send = goneHere.isNotEmpty()
    for (item in mine) {
        val list = item.list
        if (list.k in goneThere) continue
        val other = remoteByKey[list.k]
        if (other == null) { local += item; remote += list; send = true; continue }
        val print = syncPrint(list)
        val otherPrint = syncPrint(other)
        val cover = if (other.il != null) other.img else list.img ?: other.img
        when {
            print == otherPrint -> {
                local += item.copy(list = list.copy(img = cover, il = other.il))
                remote += if (other.img == null) other.copy(img = cover) else other
                if (other.img == null && cover != null) send = true
            }
            print == base[list.k] -> { local += item.copy(list = other.copy(img = cover), changed = true); remote += other }
            otherPrint == base[list.k] -> { local += item.copy(list = list.copy(img = cover, il = other.il)); remote += list.copy(img = cover, il = other.il); send = true }
            else -> {
                val both = other.copy(img = cover, p = syncUnion(other.p, list.p))
                local += item.copy(list = both, changed = true); remote += both; send = true
            }
        }
    }
    for (list in there) if (list.k !in taken && list.k !in goneHere) { local += SyncLocal(list.k, list, null, true); remote += list }
    return SyncResult(local, remote, remote.associate { it.k to syncPrint(it) }, send)
}

/** Hearts given or taken back on this TV since [before], carried over to the shared liked songs. */
internal fun syncHearts(likes: List<SyncTrack>, hearts: List<SyncTrack>, before: Set<String>): List<SyncTrack> {
    val now = hearts.mapTo(mutableSetOf()) { it.key }
    val present = likes.mapTo(mutableSetOf()) { it.key }
    val removed = (before - now).takeUnless { tooMany(it.size, before.size) }.orEmpty()
    return hearts.filter { it.key !in before && present.add(it.key) } + likes.filter { it.key !in removed }
}
