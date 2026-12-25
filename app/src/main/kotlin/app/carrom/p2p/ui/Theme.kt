package app.carrom.p2p.ui

import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The whole palette. The board is the bright thing in the room: pale birch in
 * a plum lacquer frame, on a peacock-green cloth. Marigold marks whatever the
 * player should act on, lac red is kept for the queen and for fouls.
 */
object Ink {
    val Cloth = Color(0xFF0F3A40)
    val ClothDeep = Color(0xFF0A2A2F)
    val ClothLift = Color(0xFF184A51)
    val Birch = Color(0xFFEBD6A8)
    val BirchShade = Color(0xFFD9BE86)
    val Plum = Color(0xFF3A1C2A)
    val PlumDeep = Color(0xFF28121C)
    val PlumLift = Color(0xFF55303F)
    val Marigold = Color(0xFFF2A922)
    val Lac = Color(0xFFD6304A)
    val Ivory = Color(0xFFF7F0E0)
    val IvoryShade = Color(0xFFD9CDB2)
    val Charcoal = Color(0xFF26262C)
    val CharcoalLift = Color(0xFF45454E)
    val Line = Color(0xFF4A2B3A)
    val Quiet = Color(0xFF9DBDBC)
}

/**
 * Two system faces, so nothing has to ship with the app: condensed bold for
 * names, scores and headings, the way a club scoreboard is lettered, and the
 * regular face for sentences.
 */
private val Condensed = FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD))

object Type {
    val Title = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 64.sp, lineHeight = 60.sp, letterSpacing = (-1).sp)
    val Heading = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 34.sp)
    val Name = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 22.sp)
    val Score = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 30.sp)
    val Button = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp)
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
