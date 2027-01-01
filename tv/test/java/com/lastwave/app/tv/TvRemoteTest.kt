package com.lastwave.app.tv

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.generate.GeneratedTrack
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Before
import org.junit.Test

class TvRemoteTest {
    private val asked = mutableListOf<String>()
    private var secret = "le-bon-code"
    private val server = TvRemoteServer(0, { secret }, { "<p>é</p>" }) { path, query, body ->
        asked += "$path $query $body"
        if (path == "etat" || path == "action") JsonObject(mapOf("t" to JsonPrimitive("Été"))) else null
    }

    @Before fun open() = server.start(5_000, true)
    @After fun close() = server.stop()

    private fun call(path: String, code: String? = secret, body: String? = null): Pair<Int, String> {
        val request = Request.Builder().url("http://127.0.0.1:${server.listeningPort}$path").apply {
            code?.let { header("X-Wasaby", it) }
            body?.let { post(it.toRequestBody()) }
        }.build()
        return OkHttpClient().newCall(request).execute().use { it.code to it.body!!.string() }
    }

    @Test fun `the page is filled without breaking its script`() {
        assertThat(remotePage("<html lang=\"{{fr}}\">'{{La télé n’a pas pu le faire.}}' '{{Lire « {0} » juste après}}'"))
            .isEqualTo("<html lang=\"fr\">'La télé n’a pas pu le faire.' 'Lire « {0} » juste après'")
    }

    @Test fun `the page opens for anyone, the music only with the code`() {
        assertThat(call("/", code = null)).isEqualTo(200 to "<p>é</p>")
        assertThat(call("/api/etat", code = null).first).isEqualTo(401)
        assertThat(call("/api/action", code = "autre", body = "{}").first).isEqualTo(401)
        assertThat(asked).isEmpty()
        assertThat(call("/api/etat")).isEqualTo(200 to "{\"t\":\"Été\"}")
        val old = secret
        secret = "nouveau"
        assertThat(call("/api/etat", code = old).first).isEqualTo(401)
    }

    @Test fun `words and orders arrive whole, a bad order is refused`() {
        assertThat(call("/api/cherche?q=C%C3%A9line%20Dion").first).isEqualTo(404)
        assertThat(call("/api/action", body = "{\"t\":\"Été\"}").first).isEqualTo(200)
        assertThat(asked).containsExactly("cherche {q=Céline Dion} null", "action {} {\"t\":\"Été\"}").inOrder()
        assertThat(call("/api/action", body = "pas du json").first).isEqualTo(400)
    }

    @Test fun `a changed playlist still plays the song that was tapped`() {
        val songs = listOf("a", "b", "c").map { GeneratedTrack(it, "x") }
        assertThat(remoteIndex(songs, 1, "b")).isEqualTo(1)
        assertThat(remoteIndex(songs, 0, "c")).isEqualTo(2)
        assertThat(remoteIndex(songs, 9, "z")).isEqualTo(2)
    }

    @Test fun `a search result comes back from the phone as the same song`() {
        val song = com.lastwave.app.playback.PlayableTrack("Titre", "Artiste", artworkUrl = "https://a/b.jpg", videoId = "abcdefghijk", durationMs = 1000)
        assertThat(song.toRemote().toTrack()).isEqualTo(song)
        assertThat(JsonObject(emptyMap()).toTrack()).isNull()
    }
}
