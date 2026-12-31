package app.carrom.p2p.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A small picture to tap, drawn on a field of 24 by 24. */
@Composable
fun IconButton(says: String, onClick: () -> Unit, modifier: Modifier = Modifier, ink: Color = Ink.Ivory, draw: DrawScope.(Color) -> Unit) = Box(
    modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = says },
    contentAlignment = Alignment.Center,
) {
    Canvas(Modifier.size(24.dp)) { scale(size.width / 24f, Offset.Zero) { draw(ink) } }
}

/** GitHub's own mark, in one colour, which is how they allow it to be used for a link to them. */
private val OCTOCAT: Path by lazy {
    PathParser().parsePathString(
        "M10.226 17.284c-2.965-.36-5.054-2.493-5.054-5.256 0-1.123.404-2.336 1.078-3.144-.292-.741-.247-2.314.09-2.965.898-.112 2.111.36 2.83 1.01" +
            ".853-.269 1.752-.404 2.853-.404 1.1 0 1.999.135 2.807.382.696-.629 1.932-1.1 2.83-.988.315.606.36 2.179.067 2.942.72.854 1.101 2 1.101 3.167" +
            " 0 2.763-2.089 4.852-5.098 5.234.763.494 1.28 1.572 1.28 2.807v2.336c0 .674.561 1.056 1.235.786 4.066-1.55 7.255-5.615 7.255-10.646" +
            "C23.5 6.188 18.334 1 11.978 1 5.62 1 .5 6.188.5 12.545c0 4.986 3.167 9.12 7.435 10.669.606.225 1.19-.18 1.19-.786V20.63a2.9 2.9 0 0 1-1.078.224" +
            "c-1.483 0-2.359-.808-2.987-2.313-.247-.607-.517-.966-1.034-1.033-.27-.023-.359-.135-.359-.27 0-.27.45-.471.898-.471.652 0 1.213.404 1.797 1.235" +
            ".45.651.921.943 1.483.943.561 0 .92-.202 1.437-.719.382-.381.674-.718.944-.943",
    ).toPath()
}

fun DrawScope.github(ink: Color) = drawPath(OCTOCAT, ink)

/** A loudspeaker, with waves coming out of it or a line through it. */
fun DrawScope.speaker(ink: Color, on: Boolean) {
    val body = Path().apply {
        moveTo(2.5f, 9f)
        lineTo(6.5f, 9f)
        lineTo(11.5f, 4.5f)
        lineTo(11.5f, 19.5f)
        lineTo(6.5f, 15f)
        lineTo(2.5f, 15f)
        close()
    }
    drawPath(body, ink)
    drawPath(body, ink, style = Stroke(1.4f, join = StrokeJoin.Round))
    val line = Stroke(1.9f, cap = StrokeCap.Round)
    if (on) {
        for (r in listOf(3.6f, 7.4f)) drawPath(Path().apply { arcTo(Rect(Offset(12.6f, 12f), r), -48f, 96f, true) }, ink, style = line)
    } else {
        drawLine(ink, Offset(15.4f, 9.2f), Offset(21f, 14.8f), line.width, StrokeCap.Round)
        drawLine(ink, Offset(21f, 9.2f), Offset(15.4f, 14.8f), line.width, StrokeCap.Round)
    }
}
