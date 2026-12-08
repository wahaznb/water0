package com.water0.hydration.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.sin

/**
 * Draws a moon-jelly silhouette in local coordinates. The bell contracts
 * while the trailing arms and tentacles respond with a phase delay.
 */
internal fun DrawScope.drawJellyfish(
    center: Offset,
    radius: Float,
    time: Float,
    phase: Float,
    heading: Float,
    opacity: Float,
    body: Color,
    highlight: Color
) {
    if (radius <= 0f || opacity <= 0f) return
    val pulse = sin(time * 0.85f + phase)
    val width = radius * (1f + pulse * 0.11f)
    val height = radius * (1.05f - pulse * 0.13f)
    val tilt = heading + sin(time * 0.3f + phase) * 6f
    withTransform({
        translate(center.x, center.y)
        rotate(tilt, Offset.Zero)
    }) {
        for (i in 0 until 11) {
            val side = (i - 5f) / 5f
            val startX = side * width * 0.82f
            val length = radius * (3.4f + (i % 4) * 0.40f)
            val tentacle = Path().apply {
                moveTo(startX, 0f)
                for (step in 1..16) {
                    val t = step / 16f
                    lineTo(
                        startX + side * radius * 0.25f * t +
                            jellyTailOffset(time, t, phase + i * 0.52f) * radius,
                        length * t
                    )
                }
            }
            drawPath(tentacle, body.copy(alpha = opacity * 0.35f),
                style = Stroke(width = radius * 0.035f, cap = StrokeCap.Round))
        }

        for (side in listOf(-1f, 1f)) {
            val sway = sin(time * 0.7f + phase + side) * radius * 0.16f
            val arm = Path().apply {
                moveTo(side * width * 0.20f, 0f)
                cubicTo(side * width * 0.75f, radius * 0.45f,
                    side * width * 0.68f + sway, radius * 1.2f,
                    side * width * 0.28f + sway, radius * 2.0f)
                cubicTo(side * width * 0.14f, radius * 1.45f,
                    side * width * 0.10f, radius * 0.65f,
                    0f, 0f)
                close()
            }
            drawPath(arm, body.copy(alpha = opacity * 0.25f))
            drawPath(arm, highlight.copy(alpha = opacity * 0.28f),
                style = Stroke(width = radius * 0.035f))
        }

        val bell = Path().apply {
            moveTo(-width, 0f)
            cubicTo(-width * 0.98f, -height * 1.45f, width * 0.98f, -height * 1.45f, width, 0f)
            for (i in 0 until 8) {
                val x = width - i * width / 4f
                quadraticBezierTo(x - width / 8f, radius * 0.16f, x - width / 4f, 0f)
            }
            close()
        }
        drawPath(bell, Brush.verticalGradient(
            listOf(highlight.copy(alpha = opacity * 0.32f), body.copy(alpha = opacity * 0.22f)),
            startY = -height * 1.2f, endY = radius * 0.18f
        ))
        drawPath(bell, highlight.copy(alpha = opacity * 0.58f),
            style = Stroke(width = radius * 0.055f, cap = StrokeCap.Round))

        for (i in -2..2) {
            val rib = Path().apply {
                moveTo(0f, -height * 0.95f)
                quadraticBezierTo(width * i * 0.12f, -height * 0.62f, width * i * 0.32f, -height * 0.08f)
            }
            drawPath(rib, highlight.copy(alpha = opacity * 0.22f),
                style = Stroke(width = radius * 0.025f))
        }
        drawCircle(highlight.copy(alpha = opacity * 0.32f), radius * 0.12f, Offset(0f, -height * 0.42f))
    }
}
