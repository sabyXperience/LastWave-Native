package com.lastwave.app.tv

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.playlist.SavedPlaylist
import java.time.LocalDate
import org.junit.Test

class TvReleasesTest {
    private val today = LocalDate.of(2026, 12, 31)
    private fun release(id: Long, daysAgo: Long, artist: String = "A$id") =
        TvRelease(id, "R$id", artist, today.minusDays(daysAgo).toString(), piste = TvReleaseSong("S$id", artist))
    private fun list(title: String, vararg songs: GeneratedTrack) = SavedPlaylist(title.hashCode().toLong(), title, "", "custom", songs.toList(), 0L)
    private fun song(name: String, artist: String, album: String? = null) = GeneratedTrack(name, artist, "https://x/$name", album = album)

    @Test fun `a week runs from Friday to Thursday`() {
        assertThat(tvFriday(today)).isEqualTo(LocalDate.of(2026, 12, 25))
        assertThat(tvFriday(today.plusDays(1))).isEqualTo(LocalDate.of(2027, 1, 1))
        assertThat(tvWeekTitle(LocalDate.of(2026, 12, 25), today)).isEqualTo("Cette semaine")
        assertThat(tvWeekTitle(LocalDate.of(2026, 12, 18), today)).isEqualTo("Vendredi 18 décembre")
    }

    @Test fun `the viewer's artists lead their week and nothing is shown twice`() {
        val weeks = TvReleaseNews(listOf(release(2, 2)), listOf(release(1, 1), release(2, 2), release(3, 9))).weeks
        assertThat(weeks.map { week -> week.second.map { it.id } }).containsExactly(listOf(2L, 1L), listOf(3L)).inOrder()
    }

    @Test fun `the radar looks further back only when the month was quiet`() {
        val busy = (1L..12L).map { release(it, it) } + release(50, 60)
        assertThat(tvRadar(busy, today).map { it.id }).isEqualTo((1L..12L).toList())
        assertThat(tvRadar(listOf(release(50, 60), release(1, 1)), today).map { it.id }).containsExactly(1L, 50L).inOrder()
    }

    @Test fun `what the page answers is read`() {
        val read = syncJson.decodeFromString(TvRelease.serializer(), """{"id":7,"t":"Festin","a":"Djeffi","date":"2026-12-14","genre":"single","n":1,"img":"https://i","rang":5,"piste":{"id":"dz:1","t":"Festin","a":"Djeffi","al":"Festin","d":162,"img":"https://i"}}""")
        assertThat(read.piste.playable().durationMs).isEqualTo(162_000L)
        assertThat(read.day).isEqualTo(LocalDate.of(2026, 12, 14))
    }

    @Test fun `albums and radios come from the library`() {
        val collection = tvCollection(listOf(
            list("Titres likés", song("a", "Jul"), song("b", "Jul")),
            list("Soirée", song("c", "SCH", "JVLIVS"), song("d", "SCH", "JVLIVS"), song("e", "SCH", "JVLIVS"), song("f", "Gazo", "Drill")),
            list("Albums enregistrés (Spotify)", song("g", "Laylow", "Trinity")),
        ))
        assertThat(collection.albums.map { it.title }).containsExactly("Trinity", "JVLIVS").inOrder()
        assertThat(collection.radios.map { it.name }.first()).isEqualTo("Jul")
        assertThat(collection.radios.map { it.name }).containsExactly("Jul", "SCH", "Gazo", "Laylow")
        assertThat(collection.radios.first { it.name == "SCH" }.artworkUrl).startsWith("https://x/")
    }

    @Test fun `the library is sorted by the style of its artists`() {
        val lists = listOf(
            list("A", song("a", "Jul"), song("b", "Jul"), song("c", "SCH"), song("d", "SCH, Jul")),
            list("B", song("a", "Jul"), song("e", "Adele"), song("f", "Adele"), song("g", "Adele"), song("h", "Inconnu")),
        )
        val styles = tvSortByStyle(lists, mapOf("jul" to "Rap", "sch" to "Rap", "adele" to "Pop", "inconnu" to ""))
        assertThat(styles.map { it.name to it.songs.size }).containsExactly("Rap" to 4, "Pop" to 3).inOrder()
    }

    @Test fun `the favourite playlists are recognised by name`() {
        assertThat(listOf("Rane", "RANE 2", "Different World", "Different world (Spotify)").all { list(it).isTvFavourite }).isTrue()
        assertThat(listOf("Méditerranée", "Souterraine", "World").any { list(it).isTvFavourite }).isFalse()
    }
}
