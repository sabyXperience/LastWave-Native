package com.lastwave.app.tv

import com.google.common.truth.Truth.assertThat
import com.lastwave.app.data.model.ArtistPageData
import com.lastwave.app.data.music.InnerTubeMusicApi
import com.lastwave.app.data.music.YouTubeMusicEntity
import com.lastwave.app.data.music.YouTubeMusicEntityKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

class TvArtistPhotosTest {
    private val api = mockk<InnerTubeMusicApi>()
    private val photos = TvArtistPhotosViewModel(api)

    private fun answers(name: String, page: ArtistPageData?) {
        coEvery { api.searchArtists(any(), any()) } returns listOf(YouTubeMusicEntity(YouTubeMusicEntityKind.ARTIST, name, browseId = "UC1"))
        coEvery { api.fetchArtistPage(any(), any(), any(), any()) } returns page
    }

    @Test fun `an artist is looked up once`() = runTest {
        answers("Nova Reyes", ArtistPageData(name = "Nova Reyes", browseId = "UC1", bannerUrl = "https://a.test/wide"))
        repeat(2) { assertThat(photos.find("Nova Reyes")).isEqualTo("https://a.test/wide") }
        coVerify(exactly = 1) { api.searchArtists(any(), any()) }
    }

    @Test fun `another artist's photo is never shown`() = runTest {
        answers("Someone Else", null)
        assertThat(photos.find("Nova Reyes")).isNull()
    }

    @Test fun `no network means no photo`() = runTest {
        coEvery { api.searchArtists(any(), any()) } throws java.io.IOException("offline")
        assertThat(photos.find("Nova Reyes")).isNull()
    }

    @Test fun `Google cuts the photo to the screen`() {
        assertThat(tvPhotoUrl("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj")).isEqualTo("https://lh3.googleusercontent.com/abc=w1280-h720-p-l90-rj")
    }
}
