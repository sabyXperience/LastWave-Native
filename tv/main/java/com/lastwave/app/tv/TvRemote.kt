package com.lastwave.app.tv

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.lastwave.app.R
import com.lastwave.app.data.generate.GeneratedTrack
import com.lastwave.app.data.music.InnerTubeMusicApi
import com.lastwave.app.data.playlist.PlaylistRepository
import com.lastwave.app.data.playlist.TrackLikeController
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.playback.toPlayableTrack
import com.lastwave.app.ui.navigation.AppRouteNavigator
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

private const val REMOTE_PORT = 8765
private const val MAX_BODY = 16_384
private const val WAIT_MS = 20_000L

/**
 * The phone remote's own small site, on the home network only. The page itself is public; everything it asks for
 * needs the secret from the QR code, in a header that another web site cannot send here.
 */
internal class TvRemoteServer(
    port: Int,
    private val secret: () -> String,
    private val page: () -> String,
    private val answer: (path: String, query: Map<String, String>, body: JsonObject?) -> JsonElement?,
) : NanoHTTPD(port) {
    override fun serve(session: IHTTPSession): Response = respond(session).apply {
        // One request per connection: a kept one would close under the phone after five seconds.
        addHeader("Connection", "close")
        addHeader("Cache-Control", "no-store")
        addHeader("X-Content-Type-Options", "nosniff")
        addHeader("X-Frame-Options", "DENY")
        addHeader("Referrer-Policy", "no-referrer")
    }

    private fun respond(session: IHTTPSession): Response {
        if (session.uri == "/" && session.method == Method.GET) {
            return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", page()).apply {
                addHeader("Content-Security-Policy", "default-src 'none'; img-src https:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'")
            }
        }
        if (!session.uri.startsWith("/api/")) return refuse(Response.Status.NOT_FOUND)
        val given = session.headers["x-wasaby"].orEmpty().encodeToByteArray()
        if (!MessageDigest.isEqual(given, secret().encodeToByteArray())) return refuse(Response.Status.UNAUTHORIZED)
        return try {
            val body = when (session.method) {
                Method.GET -> null
                Method.POST -> Json.parseToJsonElement(read(session)).jsonObject
                else -> return refuse(Response.Status.METHOD_NOT_ALLOWED)
            }
            val query = session.parameters.mapValues { it.value.firstOrNull().orEmpty() }
            val result = answer(session.uri.removePrefix("/api/"), query, body) ?: return refuse(Response.Status.NOT_FOUND)
            newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", result.toString())
        } catch (_: IllegalArgumentException) {
            refuse(Response.Status.BAD_REQUEST)
        } catch (failure: Exception) {
            Log.w("LastWaveTv", "Remote request failed", failure)
            refuse(Response.Status.INTERNAL_ERROR)
        }
    }

    private fun read(session: IHTTPSession): String {
        val size = session.headers["content-length"]?.toIntOrNull() ?: 0
        require(size in 1..MAX_BODY)
        val bytes = ByteArray(size)
        var done = 0
        while (done < size) {
            val count = session.inputStream.read(bytes, done, size - done)
            if (count < 0) throw IOException("Request cut short")
            done += count
        }
        return bytes.decodeToString()
    }

    private fun refuse(status: Response.Status) = newFixedLengthResponse(status, "application/json; charset=utf-8", "{}")
}

/** Lets a phone on the same Wi-Fi drive the music of this TV. */
@Singleton
class TvRemote @Inject constructor(
    @ApplicationContext private val context: Context,
    private val player: Lazy<MusicPlayer>,
    private val playlists: PlaylistRepository,
    private val music: Lazy<InnerTubeMusicApi>,
    private val likes: Lazy<TrackLikeController>,
    private val navigator: AppRouteNavigator,
) {
    private val file = File(context.noBackupFilesDir, "telecommande.txt")
    private var server: TvRemoteServer? = null

    @Volatile private var known: String? = null

    /** Kept between launches, so the phone's shortcut goes on working. */
    @Synchronized
    private fun secret(): String = known
        ?: (runCatching { file.readText() }.getOrNull()?.takeIf { it.length == 22 } ?: newSecret()).also { known = it }

    private fun newSecret(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(16).also(SecureRandom()::nextBytes)).also { file.writeText(it) }

    /** The phones linked so far have to scan again. */
    @Synchronized
    internal fun renew() { known = newSecret() }

    @Synchronized
    internal fun start() {
        if (server?.isAlive == true) return
        for (port in REMOTE_PORT until REMOTE_PORT + 5) {
            val next = TvRemoteServer(port, ::secret, ::page, ::answer)
            try {
                next.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
                server = next
                return
            } catch (busy: IOException) {
                Log.w("LastWaveTv", "Remote port $port is taken", busy)
                next.stop()
            }
        }
    }

    /** The music may go on without the app on screen: the phone then keeps its hold on it. */
    @Synchronized
    internal fun stopIfSilent() {
        if (player.get().state.value.isPlaying) return
        server?.stop()
        server = null
    }

    /** What the QR code holds, or null without a home network. */
    @Synchronized
    internal fun link(): String? {
        val port = server?.takeIf { it.isAlive }?.listeningPort ?: return null
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val address = manager.allNetworks.asSequence().filter { network ->
            val caps = manager.getNetworkCapabilities(network)
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true || caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        }.flatMap { manager.getLinkProperties(it)?.linkAddresses.orEmpty().asSequence() }
            .map { it.address }.filterIsInstance<Inet4Address>().firstOrNull { !it.isLoopbackAddress }?.hostAddress ?: return null
        return "http://$address:$port/?c=${secret()}"
    }

    private fun page(): String = remotePage(context.resources.openRawResource(R.raw.telecommande).use { it.readBytes().decodeToString() })

    private fun answer(path: String, query: Map<String, String>, body: JsonObject?): JsonElement? = runBlocking {
        withTimeout(WAIT_MS) {
            when {
                body != null -> if (path == "action" && act(body)) now() else null
                path == "etat" -> now()
                path == "file" -> queue()
                path == "playlists" -> buildJsonArray {
                    playlists.getAll().filter { it.tracks.isNotEmpty() }.forEach { row ->
                        add(buildJsonObject {
                            put("id", row.id)
                            put("nom", row.title)
                            put("n", row.tracks.size)
                            putCover(row.tvCover())
                        })
                    }
                }
                path == "playlist" -> playlists.getAll().firstOrNull { it.id == query["id"]?.toLongOrNull() }?.let { row ->
                    buildJsonArray { row.tracks.forEach { track -> add(buildJsonObject { put("t", track.name); put("a", track.artist); putCover(track.artworkUrl) }) } }
                }
                path == "cherche" -> buildJsonArray {
                    music.get().searchSongs(query["q"].orEmpty().take(120), 25).forEach { add(it.toPlayableTrack().toRemote()) }
                }
                else -> null
            }
        }
    }

    private suspend fun now(): JsonObject = withContext(Dispatchers.Main) {
        val state = player.get().state.value
        val track = state.current
        buildJsonObject {
            if (track != null) {
                put("titre", track.toRemote())
                put("aime", likes.get().isLiked(track))
            }
            put("joue", state.isPlaying)
            put("charge", state.isBuffering)
            put("position", player.get().currentPositionMs())
            put("duree", state.durationMs)
            put("hasard", state.shuffleEnabled)
            put("repete", state.repeatMode)
        }
    }

    private suspend fun queue(): JsonElement = withContext(Dispatchers.Main) {
        val state = player.get().state.value
        val next = if (state.shuffleEnabled) player.get().peekUpcomingIndices(10) else (state.currentIndex + 1..state.currentIndex + 60).toList()
        buildJsonArray { next.forEach { i -> state.queue.getOrNull(i)?.let { add(JsonObject(it.toRemote() + ("i" to JsonPrimitive(i)))) } } }
    }

    private suspend fun act(body: JsonObject): Boolean {
        val songs = if (body.text("faire") == "jouer") {
            playlists.getAll().firstOrNull { it.id == body.number("id") }?.tracks?.takeIf { it.isNotEmpty() } ?: return false
        } else {
            emptyList()
        }
        return withContext(Dispatchers.Main) {
            val player = player.get()
            when (body.text("faire")) {
                "lecture" -> player.togglePlayPause()
                "suivant" -> player.next()
                "precedent" -> player.previous()
                "aller" -> player.seekTo(body.number("position")?.coerceAtLeast(0) ?: return@withContext false)
                "hasard" -> player.toggleShuffle()
                "repete" -> player.cycleRepeatMode()
                "volume" -> context.getSystemService(AudioManager::class.java).adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if ((body.number("sens") ?: 0) > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI,
                )
                "aimer" -> likes.get().toggle(player.state.value.current ?: return@withContext false)
                "file" -> player.seekToQueueItem(body.number("i")?.toInt()?.takeIf { it in player.state.value.queue.indices } ?: return@withContext false)
                "jouer" -> {
                    val random = body.text("hasard") == "oui"
                    player.playQueue(
                        songs.map(GeneratedTrack::toPlayableTrack),
                        if (random) songs.indices.random() else remoteIndex(songs, body.number("i")?.toInt() ?: 0, body.text("t")),
                        sourceLabel = "Playlist", startShuffled = random,
                    )
                    navigator.navigateTo("tv_player")
                }
                "titre" -> {
                    player.play(body.toTrack() ?: return@withContext false)
                    navigator.navigateTo("tv_player")
                }
                "ensuite" -> player.playNext(body.toTrack() ?: return@withContext false)
                else -> return@withContext false
            }
            true
        }
    }
}

/** The page's texts stand in {{…}}. A straight apostrophe would end the script's own strings, so they get curly ones. */
internal fun remotePage(page: String): String = Regex("\\{\\{(.+?)\\}\\}(?!\\})").replace(page) {
    if (it.groupValues[1] == "fr") tvLocale.language else tr(it.groupValues[1].replace('’', '\'')).replace('\'', '’')
}

/** The song the phone showed at [index]; found by its title when the playlist changed since. */
internal fun remoteIndex(songs: List<GeneratedTrack>, index: Int, title: String?): Int =
    if (title == null || songs.getOrNull(index)?.name == title) index.coerceIn(songs.indices)
    else songs.indexOfFirst { it.name == title }.takeIf { it >= 0 } ?: index.coerceIn(songs.indices)

private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.number(name: String) = (this[name] as? JsonPrimitive)?.longOrNull

/** Only covers that the phone can load as well. */
private fun JsonObjectBuilder.putCover(address: String?) { if (address?.startsWith("https://") == true) put("img", address) }

internal fun PlayableTrack.toRemote(): JsonObject = buildJsonObject {
    put("t", title)
    put("a", artist)
    putCover(artworkUrl)
    videoId?.let { put("v", it) }
    durationMs?.let { put("d", it) }
}

/** A search result sent back by the phone. */
internal fun JsonObject.toTrack(): PlayableTrack? {
    val title = text("t")?.takeIf { it.isNotBlank() } ?: return null
    return PlayableTrack(
        title = title,
        artist = text("a").orEmpty(),
        artworkUrl = text("img")?.takeIf { it.startsWith("https://") },
        videoId = text("v")?.takeIf { it.matches(Regex("[\\w-]{11}")) },
        durationMs = number("d")?.takeIf { it > 0 },
    )
}
