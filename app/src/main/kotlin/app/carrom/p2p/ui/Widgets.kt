package app.carrom.p2p.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.carrom.p2p.look.rememberFelt

// Everything here is lit by the same lamp as the board: up and to the left.
// A slab is bright along its top and left edges and in shade along the
// others; a hollow is the other way about.

/** The table everything lies on: peacock felt, brightest under the lamp. */
@Composable
fun Modifier.felt(): Modifier {
    val tile by rememberFelt()
    val weave = remember(tile) { tile?.let { ShaderBrush(ImageShader(it, TileMode.Repeated, TileMode.Repeated)) } }
    return drawBehind {
        if (weave != null) drawRect(weave) else drawRect(Ink.Cloth)
        val reach = maxOf(size.width, size.height) * 1.25f
        drawRect(
            Brush.radialGradient(
                0f to Ink.Ivory.copy(alpha = 0.075f),
                0.45f to Color.Transparent,
                1f to Ink.Shade.copy(alpha = 0.42f),
                center = Offset(size.width * 0.22f, size.height * 0.10f),
                radius = reach,
            ),
        )
    }
}

private fun DrawScope.slab(top: Color, mid: Color, low: Color, radius: Float, edge: Color) {
    val corner = CornerRadius(radius)
    drawRoundRect(Brush.verticalGradient(listOf(top, mid, low)), cornerRadius = corner)
    val line = 1.dp.toPx()
    val inset = Offset(line / 2, line / 2)
    val within = Size(size.width - line, size.height - line)
    // The edge towards the lamp catches it; the edge away from it does not.
    drawRoundRect(
        Brush.linearGradient(0f to edge, 0.45f to Color.Transparent, 1f to Ink.Shade.copy(alpha = 0.55f), start = Offset.Zero, end = Offset(size.width * 0.35f, size.height)),
        topLeft = inset,
        size = within,
        cornerRadius = corner,
        style = Stroke(line),
    )
}

/** A slab of plum lacquer, the stuff the frame of the board is made of. */
fun Modifier.lacquer(radius: Dp = 16.dp, lifted: Boolean = false): Modifier = drawBehind {
    slab(
        if (lifted) Ink.PlumLift else Ink.PlumLift.copy(alpha = 1f).mixed(Ink.Plum, 0.55f),
        Ink.Plum,
        Ink.PlumDeep,
        radius.toPx(),
        Ink.Ivory.copy(alpha = if (lifted) 0.42f else 0.26f),
    )
}

/** A channel cut into lacquer for things to lie in: dark, with its far lip catching the lamp. */
fun Modifier.hollow(radius: Dp = 12.dp): Modifier = drawBehind {
    val corner = CornerRadius(radius.toPx())
    drawRoundRect(Brush.verticalGradient(listOf(Ink.Shade.copy(alpha = 0.78f), Ink.Shade.copy(alpha = 0.50f))), cornerRadius = corner)
    val line = 1.dp.toPx()
    drawRoundRect(
        Brush.linearGradient(0f to Ink.Shade.copy(alpha = 0.6f), 0.5f to Color.Transparent, 1f to Ink.Ivory.copy(alpha = 0.20f), start = Offset.Zero, end = Offset(size.width * 0.2f, size.height)),
        topLeft = Offset(line / 2, line / 2),
        size = Size(size.width - line, size.height - line),
        cornerRadius = corner,
        style = Stroke(line),
    )
}

/** A slip of birch laid on the table, the stuff of the board itself. What the players say is written on it. */
fun Modifier.slip(radius: Dp = 14.dp): Modifier = drawBehind {
    val r = radius.toPx()
    drawRoundRect(Ink.Shade.copy(alpha = 0.38f), topLeft = Offset(1.5.dp.toPx(), 3.dp.toPx()), cornerRadius = CornerRadius(r))
    slab(Ink.Birch.mixed(Ink.Ivory, 0.45f), Ink.Birch, Ink.Birch.mixed(Ink.BirchShade, 0.6f), r, Ink.Ivory)
}

/** A round button turned from the lacquer of the frame, with a brass ring let into it. [lit], it is marigold. */
fun Modifier.boss(lit: Boolean): Modifier = drawBehind {
    val r = size.minDimension / 2
    if (lit) slab(Ink.Marigold.mixed(Ink.Ivory, 0.30f), Ink.Marigold, Ink.MarigoldDeep.mixed(Ink.Marigold, 0.45f), r, Ink.Ivory.copy(alpha = 0.75f))
    else slab(Ink.PlumLift, Ink.Plum, Ink.PlumDeep, r, Ink.Ivory.copy(alpha = 0.42f))
    drawCircle(if (lit) Ink.PlumDeep.copy(alpha = 0.55f) else Ink.Brass.copy(alpha = 0.85f), r - 4.dp.toPx(), style = Stroke(1.dp.toPx()))
}

private fun Color.mixed(other: Color, t: Float) = Color(
    red + (other.red - red) * t,
    green + (other.green - green) * t,
    blue + (other.blue - blue) * t,
    1f,
)

@Composable
private fun Plate(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    words: Color,
    paint: DrawScope.(pressed: Boolean) -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .drawBehind { paint(pressed) }
            .clickable(touch, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(PaddingValues(horizontal = 24.dp, vertical = 12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        // Teko sits high in its line, so the words are let down a little to look centred.
        Text(text, style = Type.Button, color = words, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp))
    }
}

/** The one thing this screen most wants you to do: marigold lacquer, like the striker. */
@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Plate(text, onClick, modifier, enabled, if (enabled) Ink.PlumDeep else Ink.Quiet) { pressed ->
        val r = 14.dp.toPx()
        when {
            !enabled -> slab(Ink.ClothLift, Ink.ClothLift, Ink.ClothDeep, r, Ink.Ivory.copy(alpha = 0.12f))
            pressed -> slab(Ink.MarigoldDeep.mixed(Ink.Marigold, 0.5f), Ink.Marigold, Ink.Marigold, r, Color.Transparent)
            else -> slab(Ink.Marigold.mixed(Ink.Ivory, 0.30f), Ink.Marigold, Ink.MarigoldDeep.mixed(Ink.Marigold, 0.45f), r, Ink.Ivory.copy(alpha = 0.75f))
        }
    }
}

/** Anything else worth a button: plum lacquer with a brass line round it, like the frame. */
@Composable
fun OtherButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Plate(text, onClick, modifier, enabled, if (enabled) Ink.Ivory else Ink.Quiet) { pressed ->
        val r = 14.dp.toPx()
        if (pressed) slab(Ink.PlumDeep, Ink.Plum, Ink.Plum, r, Color.Transparent)
        else slab(Ink.PlumLift, Ink.Plum, Ink.PlumDeep, r, Ink.Ivory.copy(alpha = 0.34f))
        val inset = 4.dp.toPx()
        drawRoundRect(
            Ink.Brass.copy(alpha = if (enabled) 0.85f else 0.3f),
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2 * inset, size.height - 2 * inset),
            cornerRadius = CornerRadius(r - inset),
            style = Stroke(1.dp.toPx()),
        )
    }
}

@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(contentColor = Ink.Ivory),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 12.dp),
        modifier = modifier.heightIn(min = 48.dp),
    ) { Text(text, style = Type.Body, textDecoration = TextDecoration.Underline) }
}
