package app.carrom.p2p.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.carrom.p2p.R
import app.carrom.p2p.look.Dye

/**
 * The whole palette. The board is the bright thing in the room: pale birch in
 * a plum lacquer frame, on a peacock-green cloth. Marigold marks whatever the
 * player should act on, lac red is kept for the queen and for fouls.
 */
object Ink {
    val Cloth = Color(0xFF000000 or Dye.FELT.toLong())
    val ClothDeep = Color(0xFF000000 or Dye.FELT_DEEP.toLong())
    val ClothLift = Color(0xFF000000 or Dye.FELT_LIFT.toLong())
    val Birch = Color(0xFF000000 or Dye.BIRCH.toLong())
    val BirchShade = Color(0xFF000000 or Dye.BIRCH_SHADE.toLong())
    val Plum = Color(0xFF000000 or Dye.PLUM.toLong())
    val PlumDeep = Color(0xFF000000 or Dye.PLUM_DEEP.toLong())
    val PlumLift = Color(0xFF000000 or Dye.PLUM_LIFT.toLong())
    val Brass = Color(0xFF000000 or Dye.BRASS.toLong())
    val Marigold = Color(0xFF000000 or Dye.MARIGOLD.toLong())
    val MarigoldDeep = Color(0xFF000000 or Dye.MARIGOLD_DEEP.toLong())
    val Lac = Color(0xFF000000 or Dye.LAC.toLong())
    val Ivory = Color(0xFF000000 or Dye.IVORY.toLong())
    val Line = Color(0xFF000000 or Dye.LINE.toLong())
    val Quiet = Color(0xFF000000 or Dye.QUIET.toLong())
    val Shade = Color(0xFF000000 or Dye.SHADE.toLong())
}

/**
 * Headings, names, scores and buttons are in Teko, a tall narrow face drawn
 * for Indian signboards, shipped with the app so that every phone shows the
 * same. Sentences stay in the phone's own face, which is what its owner reads
 * all day.
 */
private val Teko = FontFamily(
    Font(R.font.teko, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.teko, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
)

object Type {
    val Title = TextStyle(fontFamily = Teko, fontWeight = FontWeight.SemiBold, fontSize = 84.sp, lineHeight = 70.sp, letterSpacing = 0.5.sp)
    val Heading = TextStyle(fontFamily = Teko, fontWeight = FontWeight.SemiBold, fontSize = 38.sp, lineHeight = 38.sp)
    val Name = TextStyle(fontFamily = Teko, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 24.sp)
    val Score = TextStyle(fontFamily = Teko, fontWeight = FontWeight.SemiBold, fontSize = 38.sp, lineHeight = 36.sp)
    val Button = TextStyle(fontFamily = Teko, fontWeight = FontWeight.SemiBold, fontSize = 25.sp, lineHeight = 26.sp, letterSpacing = 0.3.sp)
    val Label = TextStyle(fontFamily = Teko, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 24.sp)
    val Body = TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
    val Small = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
}

private val Scheme = darkColorScheme(
    primary = Ink.Marigold,
    onPrimary = Ink.PlumDeep,
    secondary = Ink.Ivory,
    onSecondary = Ink.PlumDeep,
    background = Ink.Cloth,
    onBackground = Ink.Ivory,
    surface = Ink.ClothLift,
    onSurface = Ink.Ivory,
    surfaceVariant = Ink.ClothLift,
    onSurfaceVariant = Ink.Quiet,
    error = Ink.Lac,
    outline = Ink.Quiet,
)

@Composable
fun CarromTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Scheme,
        typography = Typography(bodyLarge = Type.Body, bodyMedium = Type.Body, bodySmall = Type.Small, labelLarge = Type.Button),
        content = content,
    )
}
