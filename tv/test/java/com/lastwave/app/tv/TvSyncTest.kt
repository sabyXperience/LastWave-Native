package com.lastwave.app.tv

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TvSyncTest {
    private fun songs(letters: String) = letters.map { SyncTrack(it.toString(), "x") }
    private fun list(name: String, letters: String, key: String = "") = SyncList(key, name, null, songs(letters))
    private fun local(name: String, letters: String, id: Long, key: String? = null) = SyncLocal(key, list(name, letters, key.orEmpty()), id)
    private fun likes(letters: String) = SyncLocal(SYNC_LIKES, list("", letters, SYNC_LIKES), 1)
    private fun SyncResult.shown() = remote.associate { it.nom.trim() to it.p.joinToString("") { song -> song.t } }

    @Test fun `the same playlist is recognised by its name and nothing is doubled or lost`() {
        val there = listOf(list("Titres likés", "bc", SYNC_LIKES), list("Rane ", "abca", "r"), list("Albums enregistrés", "ab", "s"), list("iPhone", "z", "i"))
        val merged = syncMerge(listOf(likes("ab"), local("Rane", "abca", 2), local("Albums enregistrés (Spotify)", "ab", 3), local("TV", "q", 4)), emptyMap(), there) { "new" }
        assertThat(merged.shown()).containsExactly("Titres likés", "bca", "Rane", "abca", "Albums enregistrés", "ab", "iPhone", "z", "TV", "q")
        assertThat(merged.local.first { it.rowId == 2L }.changed).isFalse()
        assertThat(merged.local.first { it.rowId == null }.k).isEqualTo("i")
        assertThat(merged.send).isTrue()
        val again = syncMerge(merged.local.map { it.copy(changed = false) }, merged.base, merged.remote)
        assertThat(again.send).isFalse()
        assertThat(again.local.any { it.changed }).isFalse()
        assertThat(syncModified(again.local, again.base)).isFalse()
    }

    @Test fun `a removal follows, an edit on both sides keeps everything`() {
        val there = listOf(list("", "", SYNC_LIKES), list("A", "ab", "a"), list("B", "xy", "b"), list("C", "cd", "c"))
        val base = there.associate { it.k to syncPrint(it) }
        val here = listOf(likes(""), local("A", "abc", 2, "a"), local("B", "xy", 3, "b"))
        val merged = syncMerge(here, base, listOf(there[0], there[1].copy(p = songs("abd")), there[3]))
        assertThat(merged.shown()).containsExactly("", "", "A", "abdc")
    }

    @Test fun `an empty side never wipes the other`() {
        val lists = "abcdefgh".mapIndexed { index, c -> local("$c", "$c$c", index + 2L, "$c") }
        val base = (lists.map { it.list } + likes("").list).associate { it.k to syncPrint(it) }
        assertThat(syncMerge(listOf(likes("")) + lists, base, emptyList()).remote).hasSize(9)
        assertThat(syncMerge(listOf(likes("")) + lists, base, listOf(likes("").list)).remote).hasSize(9)
        assertThat(syncMerge(listOf(likes("")), base, listOf(likes("").list) + lists.map { it.list }).remote).hasSize(9)
    }

    @Test fun `a cover picked on the phone replaces the one of this TV, any other does not`() {
        val here = local("A", "ab", 2, "a").let { it.copy(list = it.list.copy(img = "https://old")) }
        val base = mapOf("a" to syncPrint(here.list), SYNC_LIKES to syncPrint(likes("").list))
        fun met(there: SyncList) = syncMerge(listOf(likes(""), here), base, listOf(likes("").list, there))
        val plain = met(here.list.copy(img = "https://phone"))
        assertThat(plain.local[1].list.img).isEqualTo("https://old")
        val picked = met(here.list.copy(img = "https://phone", il = 5))
        assertThat(picked.local[1].list.img).isEqualTo("https://phone")
        assertThat(picked.remote[1].il).isEqualTo(5)
        assertThat(picked.send).isFalse()
        val edited = met(here.list.copy(img = "https://phone", il = 5, p = songs("abc")))
        assertThat(edited.local[1].list.img).isEqualTo("https://phone")
        assertThat(edited.local[1].changed).isTrue()
    }

    @Test fun `hearts of this TV join the liked songs`() {
        val likes = songs("abc")
        assertThat(syncHearts(likes, songs("dc"), setOf("a|x", "c|x")).map { it.t }).containsExactly("d", "b", "c").inOrder()
        assertThat(syncHearts(likes, songs("c"), setOf("c|x"))).isEqualTo(likes)
    }

    @Test fun `what the phone writes is read, and the code may be typed with a space`() {
        val read = syncJson.decodeFromString(SyncLibrary.serializer(), """{"v":1,"listes":[{"k":"a","nom":"Été","p":[{"t":"T","a":"A","d":214,"id":"cs:a t"}],"neuf":1}]}""")
        val song = read.listes.single().p.single()
        assertThat(song.toSong().durationMs).isEqualTo(214_000L)
        assertThat(song.toSong().toSync().key).isEqualTo(song.key)
        assertThat(syncJson.encodeToString(SyncTrack.serializer(), SyncTrack("T", "A"))).isEqualTo("""{"t":"T","a":"A"}""")
        assertThat(syncCodeOf("ABCD efgh ")).isEqualTo("abcdefgh")
        assertThat(syncCodeOf("abcd")).isNull()
    }
}
