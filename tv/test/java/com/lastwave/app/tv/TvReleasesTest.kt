package com.lastwave.app.tv

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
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

    @Test fun `each playlist goes on the shelf its name says`() {
        fun on(shelf: String?, vararg names: String) = names.forEach { assertWithMessage(it).that(list(it).tvShelf).isEqualTo(shelf) }
        on("Rane et Different World", "Rane ", "RANE - London", "Different World", "Different world (Spotify)")
        on("Lounge et vintage", "LOUNGE MUSIC 2027", "Vintage Café - Official Playlist", "Vintage Lounge Café ", "Covers 2026 🎸 Lounge & Chill Covers of Popular Songs")
        on("Pour dormir et se détendre", "Sommeil (Méthode Scientifique)", "Binaural Beats for Sleep", "Unblock All Chakras 🌼", "CORTISOL Detox 741 Hz", "Musique pour dormir - Méditation")
        on("Latino", "Latin Pop Cocktail Bar 🍹", "Latino Mix 2027 🔥 Latinos 2027", "Latino Mix 2026 🌶️ Musique Reggaeton", "CALIENTE", "This Is Shakira", "This Is Jesse & Joy", "Jessie et Joy", "This Is Latin Mafia")
        on("Par années", "Années 80", "90s Hits", "Rock années 90-2000", "Tubes 2010", "Années 2020", "100 Essential Hits - 70s")
        on("Radios et mix", "Radio Firestone", "Firestone Radio", "Mix Pop")
        on(null, "This Is Joy Division", "Vos titres préférés de 2020", "Méditerranée", "Souterraine", "Platinum", "French", "BEST SONGS", "Titres likés", "La vie est belle")
    }

    @Test fun `the library is searched without accents and shows a song once`() {
        val lists = listOf(
            list("Soirée d'été", song("a", "Jul"), song("Café crème", "Zaz", "Paris")),
            list("This Is Zaz", song("Café crème", "Zaz", "Paris")),
        )
        assertThat(tvSearchLibrary(lists, "ete soiree").playlists.map { it.title }).containsExactly("Soirée d'été")
        val zaz = tvSearchLibrary(lists, "ZAZ")
        assertThat(zaz.playlists.map { it.title }).containsExactly("This Is Zaz")
        assertThat(zaz.artists.map { it.name }).containsExactly("Zaz")
        assertThat(zaz.songs.map { it.name }).containsExactly("Café crème")
        assertThat(tvSearchLibrary(lists, "paris").albums.map { it.title }).containsExactly("Paris")
        assertThat(tvSearchLibrary(lists, "cafe zaz").songs).hasSize(1)
        assertThat(tvSearchLibrary(lists, "metallica").isEmpty).isTrue()
        assertThat(tvSearchLibrary(lists, " ").isEmpty).isTrue()
    }

    @Test fun `what was added on the phone is read, albums first in their row`() {
        val sent = """{"v":1,"suivis":[{"s":"l","id":5,"t":"JVLIVS","a":"SCH","aId":1,"img":"https://i","an":"2018"},{"s":"a","id":7,"nom":"Shakira","img":"https://s"}]}"""
        val added = TvAdded(syncJson.decodeFromString(SyncAddedList.serializer(), sent).suivis)
        assertThat(added.artists.map { it.name to it.artworkUrl }).containsExactly("Shakira" to "https://s")
        val lists = listOf(list("Soirée", song("a", "SCH", "JVLIVS"), song("b", "SCH", "JVLIVS"), song("c", "SCH", "JVLIVS"), song("d", "Gazo", "KMT"), song("e", "Gazo", "KMT"), song("f", "Gazo", "KMT")))
        assertThat(tvCollection(lists, added.albums).albums.map { it.title }).containsExactly("JVLIVS", "KMT").inOrder()
    }

    @Test fun `a playlist goes where the viewer puts it, and a shelf that holds one always exists`() {
        val phone = """{"v":1,"o":{"le":5,"l":[{"n":"Sport"},{"n":"Albums"},{"n":"Latino","c":1}]},"p":{"latino mix":{"r":"Sport","le":5},"rane":{"r":"-","le":5},"soirée":{"r":"Fête","le":5}}}"""
        val shelves = syncJson.decodeFromString(SyncShelves.serializer(), phone)
        assertThat(shelves.of(list("Latino  Mix (Spotify)"))).containsExactly("Sport")
        assertThat(shelves.of(list("Rane"))).isEmpty()
        assertThat(shelves.of(list("This Is Shakira"))).containsExactly("This Is", "Latino").inOrder()
        assertThat(shelves.all.map { it.n }).containsExactly(
            "This Is", "Rane et Different World", "Lounge et vintage", "Pour dormir et se détendre", "Sport", "Albums", "Types de musique", "Artistes", "Latino", "Par années", "Radios et mix", "Fête",
        ).inOrder()
        assertThat(shelves.all.filter { it.hidden }.map { it.n }).containsExactly("Latino")
        assertThat(shelves.create("sport", 9)!!.second).isEqualTo("Sport")
        assertThat(shelves.create("Albums", 9)).isNull()
        assertThat(shelves.create(" Été ", 9)!!.first.all.first().n).isEqualTo("Été")
        val without = shelves.delete("Sport", 9)
        assertThat(without.all.map { it.n }).doesNotContain("Sport")
        assertThat(without.of(list("Latino Mix"))).containsExactly("Latino")
        // The newest choice wins on both sides, and a second meeting changes nothing.
        val merged = syncMergeShelves(shelves.place("Rane", "Fête", 7), without)
        assertThat(merged.p["rane"]!!.r).isEqualTo("Fête")
        assertThat(merged.p["latino mix"]!!.r).isEmpty()
        assertThat(syncMergeShelves(merged, merged)).isEqualTo(merged)
        assertThat(syncJson.encodeToString(SyncShelves.serializer(), merged)).contains(""""rane":{"r":"Fête","le":7}""")
    }

    @Test fun `what is added here and on the phone meets, and a removal stays one`() {
        val racine = SyncAdded("l", "Racine carrée", "Stromae", id = 11)
        val mine = SyncAdded("a", nom = "Aitana")
        val (all, send) = syncMergeAdded(listOf(mine), emptyList(), listOf(racine))
        assertThat(all).containsExactly(racine, mine)
        assertThat(send).isTrue()
        assertThat(syncMergeAdded(listOf(mine), listOf("l:11", "a:aitana"), all).first).containsExactly(mine)
        assertThat(syncMergeAdded(all, listOf("l:11", "a:aitana"), listOf(mine))).isEqualTo(listOf(mine) to false)
        assertThat(SyncAdded("l", "racine  CARRÉE", "stromae").sameAs(racine)).isTrue()
    }

    @Test fun `listens add up once, and erased ones stay away`() {
        val there = syncJson.decodeFromString(SyncListens.serializer(), """{"v":1,"vide":100,"e":[[200,0,44],[300,1,30]],"f":[{"t":"A","a":"Jul","d":180.5,"id":"it:1"},{"t":"B","a":"SCH"}]}""")
        fun heard(at: Long, title: String) = Triple(at, SyncTrack(title, "Jul"), 180L)
        assertThat(syncAddListens(there, listOf(heard(200, "a"), heard(50, "C")))).isNull()
        val sent = syncAddListens(there, listOf(heard(200, "a"), heard(250, "A"), heard(400, "C")))!!
        assertThat(sent.e).containsExactly(listOf(200L, 0L, 44L), listOf(250L, 0L, 180L), listOf(300L, 1L, 30L), listOf(400L, 2L, 180L)).inOrder()
        assertThat(sent.f.first().id).isEqualTo("it:1")
        assertThat(sent.vide).isEqualTo(100)
        assertThat(syncAddListens(sent, listOf(heard(400, "C")))).isNull()
        assertThat(syncAddListens(SyncListens(), emptyList())).isNull()
    }
}
