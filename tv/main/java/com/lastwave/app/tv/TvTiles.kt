package com.lastwave.app.tv

import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation
import com.lastwave.app.R
import kotlin.math.min
import kotlin.math.pow

/** One way in on the search page. [key] is the list Wasaby's web page makes for it; its picture is a drawing or a tinted photo of [artist]. */
internal class TvTile(val title: String, val colour: Long, val key: String, val artist: String? = null, @DrawableRes val drawing: Int? = null) {
    val route: String get() = if (key == "radio") TV_RADIO_ROUTE else "tv_mood/$key"
}

/** The same tiles, in the same order, as web/tuiles.js of Wasaby's web page. */
internal val tvTiles = listOf(
    TvTile("Radio", 0xFFFF013E, "radio", drawing = R.drawable.tv_tile_ondes),
    TvTile("Hits du moment", 0xFFE2B400, "hits", artist = "Bruno Mars"),
    TvTile("Rap francophone", 0xFF618CEF, "genre-18", artist = "Ninho"),
    TvTile("Classements", 0xFF8A8A12, "top", drawing = R.drawable.tv_tile_barres),
    TvTile("Pop française", 0xFFF55C89, "genre-50000064", artist = "Vitaa"),
    TvTile("Chill", 0xFF1F7F85, "chill", drawing = R.drawable.tv_tile_vagues),
    TvTile("Jeux vidéo", 0xFFB06FB6, "jeux", drawing = R.drawable.tv_tile_manette),
    TvTile("Enfants", 0xFF21B845, "genre-4", drawing = R.drawable.tv_tile_ballons),
    TvTile("Karaoké", 0xFFF8455B, "karaoke", drawing = R.drawable.tv_tile_micro),
    TvTile("Concerts", 0xFF8A1420, "concerts", drawing = R.drawable.tv_tile_scene),
    TvTile("Pop", 0xFFF44F80, "genre-14", artist = "Ariana Grande"),
    TvTile("R&B", 0xFF9573E0, "genre-15", artist = "SZA"),
    TvTile("Les années 80", 0xFFE3AE01, "annees-80", artist = "Mylène Farmer"),
    TvTile("Les années 90", 0xFFE3AE01, "annees-90", artist = "Céline Dion"),
    TvTile("Les années 2000", 0xFFE3AE01, "annees-2000", artist = "Diam's"),
    TvTile("Les années 2010", 0xFFE3AE01, "annees-2010", artist = "Stromae"),
    TvTile("Rap US", 0xFF5F8DEF, "rapus", artist = "Kendrick Lamar"),
    TvTile("Dance", 0xFF00B96D, "genre-17", artist = "David Guetta"),
    TvTile("Électronique", 0xFF00B96D, "genre-7", artist = "Daft Punk"),
    TvTile("Jazz", 0xFF00A9CD, "genre-11", artist = "John Coltrane"),
    TvTile("Soul/Funk", 0xFF8081EE, "soulfunk", artist = "Michael Jackson"),
    TvTile("Musique africaine", 0xFF7FA30E, "afro", artist = "Burna Boy"),
    TvTile("Amapiano", 0xFF03BE78, "amapiano", artist = "Kabza De Small"),
    TvTile("Femmes alpha", 0xFFA042D3, "femmes", artist = "Aya Nakamura"),
    TvTile("Pride", 0xFFEE78C8, "pride", artist = "Lady Gaga"),
    TvTile("DJ Mixes", 0xFF03BE76, "djmix", artist = "DJ Snake"),
    TvTile("Rock", 0xFFEC5E3A, "genre-21", artist = "The Black Keys"),
    TvTile("Alternative", 0xFFC7BC01, "genre-20", artist = "Arctic Monkeys"),
    TvTile("Soirée", 0xFFAC2C75, "soiree", drawing = R.drawable.tv_tile_confettis),
    TvTile("Bonne humeur", 0xFFD97A24, "humeur", drawing = R.drawable.tv_tile_bulles),
    TvTile("Motivation", 0xFF980033, "motivation", drawing = R.drawable.tv_tile_marches),
    TvTile("Concentration", 0xFF8A4700, "calme", drawing = R.drawable.tv_tile_labyrinthe),
    TvTile("Sommeil", 0xFF752F9B, "sommeil", drawing = R.drawable.tv_tile_nuages),
    TvTile("Fitness", 0xFFB4C400, "sport", drawing = R.drawable.tv_tile_disques),
    TvTile("Coup de blues", 0xFF2A548C, "triste", drawing = R.drawable.tv_tile_pluie),
    TvTile("Films et séries", 0xFFAB74E8, "genre-16", artist = "Hans Zimmer"),
    TvTile("Musique arabe", 0xFFDF6500, "arabe", artist = "Nancy Ajram"),
    TvTile("Musiques du monde", 0xFF009638, "genre-19", artist = "Amadou & Mariam"),
    TvTile("Musique classique", 0xFFB663D8, "genre-5", artist = "Khatia Buniatishvili"),
    TvTile("Acoustique", 0xFFB1BF04, "acoustique", artist = "John Mayer"),
    TvTile("Musique latino", 0xFFEE3A82, "genre-12", artist = "Bad Bunny"),
    TvTile("Reggae", 0xFF68B712, "genre-24", artist = "Bob Marley & The Wailers"),
    TvTile("K-pop", 0xFFF75B8B, "genre-51", artist = "BTS"),
    TvTile("Anime", 0xFFA975E8, "anime", drawing = R.drawable.tv_tile_eclair),
    TvTile("Metal", 0xFFEE454A, "genre-1153", artist = "Metallica"),
    TvTile("Hard rock", 0xFFED623C, "hardrock", artist = "AC/DC"),
    TvTile("Blues", 0xFF2299DB, "genre-2", artist = "B.B. King"),
    TvTile("Country", 0xFFE08519, "country", artist = "Luke Combs"),
    TvTile("Les indispensables", 0xFF9B2F8C, "indispensables", artist = "Queen"),
    TvTile("Les années 2020", 0xFFE3AE01, "annees-2020", artist = "The Weeknd"),
    TvTile("Amour", 0xFFE0245E, "amour", drawing = R.drawable.tv_tile_coeurs),
    TvTile("Sur la route", 0xFF1D6FB8, "route", drawing = R.drawable.tv_tile_route),
)

@Composable
internal fun TvPictureTile(tile: TvTile, onClick: () -> Unit, modifier: Modifier) {
    val colour = Color(tile.colour)
    TvAction(
        tr(tile.title), onClick, modifier.aspectRatio(401f / 225f), shape = RoundedCornerShape(16.dp), color = colour, contentColor = Color.White,
        focusedColor = colour, focusedContentColor = Color.White, focusedBorder = Color.White,
    ) {
        Box(Modifier.fillMaxSize().background(colour)) {
            if (tile.drawing != null) Image(painterResource(tile.drawing), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else if (tile.artist != null) {
                val context = LocalContext.current
                AsyncImage(
                    model = remember(tile, context) {
                        ImageRequest.Builder(context).data("https://spunes.vercel.app/api/infos?photo=" + Uri.encode(tile.artist))
                            .size(Size.ORIGINAL).allowHardware(false).transformations(TvTint(tile.colour.toInt())).crossfade(200).build()
                    },
                    contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                tr(tile.title), Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 8.dp, bottom = 10.dp), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall.copy(shadow = Shadow(Color(0x80000000), Offset(0f, 1f), 6f)),
            )
        }
    }
}

/** A photo in one colour. What is behind the person, measured at the photo's edges, becomes that colour, so only the person stands out. */
internal class TvTint(private val colour: Int) : Transformation {
    override val cacheKey = "tvTint-$colour"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val scaled = Bitmap.createScaledBitmap(input, SIDE, SIDE, true)
        val photo = IntArray(SIDE * SIDE)
        scaled.getPixels(photo, 0, SIDE, 0, 0, SIDE, SIDE)
        if (scaled !== input) scaled.recycle()
        fun light(x: Int, y: Int): Float = photo[y * SIDE + x].let { (0.3f * (it shr 16 and 255) + 0.59f * (it shr 8 and 255) + 0.11f * (it and 255)) / 255f }
        val edges = (2 until HEIGHT * 55 / 100 step 4).flatMap { y -> listOf(6, 20, SIDE - 21, SIDE - 7).map { light(it, y - TOP) } }.sorted()
        val behind = edges[edges.size / 2]
        val dark = behind < 0.38f
        val fade = SIDE * if (dark) 0.34f else 0.2f
        val out = IntArray(WIDTH * HEIGHT) { colour }
        for (y in 0 until HEIGHT) for (x in 0 until SIDE) {
            val light = light(x, y - TOP)
            var shade = if (dark) 0.4f + 0.8f * light else min(1f, 0.06f + 0.97f * (light / behind).pow(1.5f))
            val edge = min(x, SIDE - 1 - x) / fade
            if (edge < 1f) shade += (1f - shade) * (1f - edge * edge * (3f - 2f * edge))
            shade = min(1f, shade)
            fun part(shift: Int) = ((colour shr shift and 255) * shade).toInt() shl shift
            out[y * WIDTH + LEFT + x] = (255 shl 24) or part(16) or part(8) or part(0)
        }
        return Bitmap.createBitmap(out, WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    }

    private companion object {
        const val WIDTH = 400
        const val HEIGHT = 225
        const val SIDE = 290
        const val LEFT = 78
        /** The photo starts a little above the tile. */
        const val TOP = -14
    }
}
