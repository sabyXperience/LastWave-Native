package com.lastwave.app.tv

import com.lastwave.app.data.feed.FeedAlbum
import com.lastwave.app.data.feed.FeedArtist
import com.lastwave.app.data.playlist.SavedPlaylist
import com.lastwave.app.util.ArtistHelper

/** What Home shows of the library besides its playlists. */
internal class TvCollection(val albums: List<FeedAlbum> = emptyList(), val radios: List<FeedArtist> = emptyList())

/** One song of an album is not the album. */
private const val ALBUM_SONGS = 3

/** The albums [added] on the phone, those that a good part of is in the library, saved ones first, and a radio for each favourite artist. */
internal fun tvCollection(playlists: List<SavedPlaylist>, added: List<FeedAlbum> = emptyList()): TvCollection {
    val songs = playlists.flatMap { list -> list.tracks.map { it to list.title.startsWith("Albums enregistrés", true) } }
    val albums = songs.filter { !it.first.album.isNullOrBlank() }
        .groupBy { (song, _) -> syncText(song.album.orEmpty()) to syncText(ArtistHelper.primaryArtist(song.albumArtist ?: song.artist)) }
        .values.map { group -> Triple(group.first().first, group.distinctBy { it.first.key }.size, group.any { it.second }) }
        .filter { (_, count, saved) -> saved || count >= ALBUM_SONGS }
        .sortedWith(compareByDescending<Triple<*, Int, Boolean>> { it.third }.thenByDescending { it.second })
        .take(60).map { (song, _, _) -> FeedAlbum(song.album.orEmpty(), ArtistHelper.primaryArtist(song.albumArtist ?: song.artist), song.artworkUrl) }
    val pictures = songs.map { it.first }.filter { it.artworkUrl != null }.associate { syncText(ArtistHelper.primaryArtist(it.artist)) to it.artworkUrl }
    return TvCollection((added + albums).distinctBy { syncText(it.title) to syncText(it.artist) }, tvLibraryArtists(playlists, 20).map { FeedArtist(it, artworkUrl = pictures[syncText(it)]) })
}

internal fun tvStyleCards(styles: List<TvStyle>, onNavigate: (String) -> Unit) = styles.map { style ->
    TvBrowseCard(style.name, "${style.songs.size} titres") { onNavigate(tvStyleRoute(style.name)) }
}

internal const val TV_YEARS = "Par années"

/** The shelves the viewer asked for, in their order below "This Is", each with the names that belong on it. */
internal val tvShelves = listOf(
    "Rane et Different World" to Regex("""\branes?\b|\bdiff?er?ent world\b"""),
    "Lounge et vintage" to Regex("""\blounge\b|\bvintage\b"""),
    "Pour dormir et se détendre" to Regex("""\bsommeil\b|\bsleep|\bdormir\b|\bcortisol\b|\bchakras?\b|\bbinaural|\bmeditation|\brelax|\bzen\b|\bspirituel"""),
    "Latino" to Regex("""\blatin[oa]?s?\b|\breggaeton\b|\bsalsa\b|\bbachata\b|\bcaliente\b|\bshakira\b|\bjess[eiy]e? (et |and |y )?joy\b"""),
    TV_YEARS to Regex("""\b(70|80|90|19[6-9]0|2000|2010) ?s?\b|\bannees (20|2020)\b|\b2020 ?s\b"""),
    "Radios et mix" to Regex("""^radio\b|\bradio$|^mix\b"""),
)

/** The first shelf that fits, so a playlist is never on two of them. A "This Is" one is on its own row as well. */
internal val SavedPlaylist.tvShelf: String?
    get() = tvPlain(title).let { name -> tvShelves.firstOrNull { it.second.containsMatchIn(name) }?.first }

/** The styles offered before the viewer's own are known, each with the words that find it. */
internal val tvStyles = listOf(
    "Rap français" to "rap français", "Pop" to "pop", "R&B" to "r&b", "Afro" to "afrobeats", "Électro" to "electronic", "Variété française" to "variété française",
    "Rock" to "rock", "Reggaeton" to "reggaeton", "Hip-hop" to "hip-hop", "Soul et funk" to "soul", "Reggae" to "reggae", "Jazz" to "jazz", "Classique" to "classical", "Métal" to "metal",
)
