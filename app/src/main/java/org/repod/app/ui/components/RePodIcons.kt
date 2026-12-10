package org.repod.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

enum class RePodIcon { PLAY, PAUSE, BACK, NEXT, PREVIOUS, INFO, REWIND, FORWARD, SOUND, LOCK, WIFI }

/** Small native vector icons, without a large external icon dependency. */
@Composable
fun RePodGlyph(icon: RePodIcon, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(
            tint, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), 1.8f * u, StrokeCap.Round,
        )
        fun triangle(left: Float, top: Float, right: Float, bottom: Float, reversed: Boolean = false) {
            drawPath(
                Path().apply {
                    moveTo((if (reversed) right else left) * u, top * u)
                    lineTo((if (reversed) left else right) * u, (top + bottom) / 2 * u)
                    lineTo((if (reversed) right else left) * u, bottom * u)
                    close()
                }, tint,
            )
        }
        when (icon) {
            RePodIcon.LOCK -> {
                drawRoundRect(tint, Offset(5 * u, 10 * u), Size(14 * u, 11 * u), style = Stroke(1.7f * u))
                drawArc(tint, 180f, 180f, false, Offset(8 * u, 3 * u), Size(8 * u, 14 * u), style = Stroke(1.7f * u))
                line(12f, 14f, 12f, 17f)
            }
            RePodIcon.PLAY -> triangle(8f, 4f, 20f, 20f)
            RePodIcon.PAUSE -> {
                drawRoundRect(tint, Offset(6 * u, 4 * u), Size(4 * u, 16 * u))
                drawRoundRect(tint, Offset(14 * u, 4 * u), Size(4 * u, 16 * u))
            }
            RePodIcon.BACK -> {
                line(15f, 5f, 8f, 12f)
                line(8f, 12f, 15f, 19f)
            }
            RePodIcon.NEXT -> { triangle(5f, 5f, 16f, 19f); line(19f, 5f, 19f, 19f) }
            RePodIcon.PREVIOUS -> { triangle(8f, 5f, 19f, 19f, true); line(5f, 5f, 5f, 19f) }
            RePodIcon.INFO -> {
                drawCircle(tint, 9 * u, Offset(12 * u, 12 * u), style = Stroke(1.6f * u))
                drawCircle(tint, u, Offset(12 * u, 7.5f * u))
                line(12f, 11f, 12f, 17f)
            }
            RePodIcon.REWIND, RePodIcon.FORWARD -> {
                val reverse = icon == RePodIcon.REWIND
                triangle(3f, 6f, 11f, 18f, reverse)
                triangle(12f, 6f, 20f, 18f, reverse)
            }
            RePodIcon.WIFI -> {
                // Three arcs over a dot, opening upwards.
                for ((radius, width) in listOf(9f to 1.8f, 6f to 1.8f, 3f to 1.8f)) drawArc(tint, 225f, 90f, false,
                    Offset((12 - radius) * u, (19 - radius) * u), Size(2 * radius * u, 2 * radius * u), style = Stroke(width * u, cap = StrokeCap.Round))
                drawCircle(tint, 1.4f * u, Offset(12 * u, 19 * u))
            }
            RePodIcon.SOUND -> {
                line(6f, 9f, 6f, 15f)
                line(10f, 5f, 10f, 19f)
                line(14f, 8f, 14f, 16f)
                line(18f, 10f, 18f, 14f)
            }
        }
    }
}
