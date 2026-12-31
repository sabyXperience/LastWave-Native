package com.lastwave.app.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Pictures more than parts of the interface, so they are not from the theme. All dark enough for white text. */
private val tvVividColours = listOf(
    0xFF7B2FF7 to 0xFFC81D8E, 0xFFE0245E to 0xFFF26A1B, 0xFF1F4FE0 to 0xFF12A5D6, 0xFF0B7A5B to 0xFF2BAE66,
    0xFFC2410C to 0xFFE8930C, 0xFFBE185D to 0xFF8B2BE2, 0xFF0E7490 to 0xFF14B8A6, 0xFF4338CA to 0xFFDB2777,
    0xFF9D1BB2 to 0xFF5B2BE0, 0xFFB91C1C to 0xFFDB2777, 0xFF15803D to 0xFF65A30D, 0xFF1D4ED8 to 0xFF7C3AED,
)

/** Neighbouring numbers give colours that look different. */
internal fun tvVivid(index: Int): Brush = tvVividColours[index.mod(tvVividColours.size)].let { (from, to) -> Brush.linearGradient(listOf(Color(from), Color(to))) }

@Composable
internal fun TvVividIcon(icon: ImageVector, colour: Int) =
    Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp).background(tvVivid(colour), CircleShape).padding(7.dp))

/** A bright way in to somewhere, with its picture leaning out of the corner. The focus only frames it, so it keeps its colour. */
@Composable
internal fun TvColourTile(title: String, icon: ImageVector, colour: Int, onClick: () -> Unit, modifier: Modifier, detail: String? = null, focusScale: Float = 1.05f) = TvAction(
    title, onClick, modifier, shape = RoundedCornerShape(16.dp), focusScale = focusScale, color = Color.Transparent, contentColor = Color.White,
    focusedColor = Color.Transparent, focusedContentColor = Color.White, focusedBorder = Color.White,
) {
    Box(Modifier.fillMaxSize().background(tvVivid(colour))) {
        Icon(icon, contentDescription = null, Modifier.align(Alignment.BottomEnd).offset(12.dp, 12.dp).size(76.dp).rotate(-16f), tint = Color.White.copy(alpha = 0.38f))
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, Modifier.padding(end = 32.dp), style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
