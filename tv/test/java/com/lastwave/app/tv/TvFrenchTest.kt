package com.lastwave.app.tv

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TvFrenchTest {
    @Test
    fun `sources are shown in French and playlist names stay as they are`() {
        assertThat(tvSource("Home")).isEqualTo("Accueil")
        assertThat(tvSource("Stromae Radio")).isEqualTo("Radio Stromae")
        assertThat(tvSource("Infinite Radio")).isEqualTo("Radio infinie")
        assertThat(tvSource("Twins 2026")).isEqualTo("Twins 2026")
    }
}
