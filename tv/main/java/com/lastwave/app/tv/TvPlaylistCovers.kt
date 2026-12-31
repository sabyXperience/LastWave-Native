package com.lastwave.app.tv

import com.lastwave.app.BuildConfig
import com.lastwave.app.R
import com.lastwave.app.data.playlist.LIKED_SONGS_MODE
import com.lastwave.app.data.playlist.SavedPlaylist

/** Liked songs, both the app's own and the ones brought over from Spotify. */
internal val SavedPlaylist.isTvLikes: Boolean get() = mode == LIKED_SONGS_MODE || title.startsWith("Titres likés")

/** The cover of a playlist: the chosen one, a heart for liked songs, else the one of its first song. */
internal fun SavedPlaylist.tvCover(): String? = customCoverUri?.takeIf(String::isNotBlank)
    ?: (if (isTvLikes) "android.resource://${BuildConfig.APPLICATION_ID}/${R.drawable.tv_likes}" else null)
    ?: remoteArtworkUrl
    ?: tracks.firstOrNull()?.artworkUrl

/** The wide shortcuts at the top of Home: liked songs first, then the library in its own order. */
internal fun tvShortcuts(playlists: List<SavedPlaylist>, limit: Int = 8): List<SavedPlaylist> =
    playlists.filterNot { it.isTvThisIs || (it.tracks.isEmpty() && (it.remoteTrackCount ?: 0) == 0) }.sortedByDescending(SavedPlaylist::isTvLikes).take(limit)

/** Spotify's "This Is ..." playlists, one per artist. */
internal val SavedPlaylist.isTvThisIs: Boolean get() = title.startsWith("This Is ", ignoreCase = true)
