package io.github.nindzyago.torrentodrive.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Simple 24×24 stroke icons as in the mockups, drawn by hand without an icon library. */
enum class Icon { Heart, HeartOutline, Grid, Mic, Search, Play, Pause, Prev, Next, Plus, Lock, ChevronUp, ChevronDown, Download, Gear, Globe, Info, Check, Bulb, Contrast }

@Composable
fun TvIcon(icon: Icon, color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val u = this.size.width / 24f
        val stroke = Stroke(width = 2f * u, cap = StrokeCap.Round)
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        when (icon) {
            Icon.Heart, Icon.HeartOutline -> {
                val heart = Path().apply {
                    moveTo(12f * u, 20f * u)
                    cubicTo(4f * u, 14.5f * u, 3f * u, 11f * u, 3f * u, 8.8f * u)
                    cubicTo(3f * u, 6f * u, 5.1f * u, 4f * u, 7.6f * u, 4f * u)
                    cubicTo(9.4f * u, 4f * u, 11f * u, 5f * u, 12f * u, 6.6f * u)
                    cubicTo(13f * u, 5f * u, 14.6f * u, 4f * u, 16.4f * u, 4f * u)
                    cubicTo(18.9f * u, 4f * u, 21f * u, 6f * u, 21f * u, 8.8f * u)
                    cubicTo(21f * u, 11f * u, 20f * u, 14.5f * u, 12f * u, 20f * u)
                    close()
                }
                if (icon == Icon.Heart) drawPath(heart, color) else drawPath(heart, color, style = stroke)
            }
            Icon.Grid -> listOf(4f to 4f, 13f to 4f, 4f to 13f, 13f to 13f).forEach { (x, y) -> drawRoundRect(color, p(x, y), Size(7f * u, 7f * u), CornerRadius(1.5f * u), style = stroke) }
            Icon.Mic -> {
                drawRoundRect(color, p(9f, 3f), Size(6f * u, 11f * u), CornerRadius(3f * u), style = stroke)
                arc(color, stroke, u)
                drawLine(color, p(12f, 18f), p(12f, 21f), 2f * u, StrokeCap.Round)
            }
            Icon.Search -> {
                drawCircle(color, 7f * u, p(11f, 11f), style = stroke)
                drawLine(color, p(16f, 16f), p(20f, 20f), 2f * u, StrokeCap.Round)
            }
            Icon.Play -> drawPath(Path().apply { moveTo(7f * u, 4f * u); lineTo(20f * u, 12f * u); lineTo(7f * u, 20f * u); close() }, color)
            Icon.Pause -> {
                drawRoundRect(color, p(6f, 4f), Size(4f * u, 16f * u), CornerRadius(1f * u))
                drawRoundRect(color, p(14f, 4f), Size(4f * u, 16f * u), CornerRadius(1f * u))
            }
            // previous / next episode: a triangle against a bar
            Icon.Prev -> {
                drawPath(Path().apply { moveTo(19f * u, 5f * u); lineTo(8f * u, 12f * u); lineTo(19f * u, 19f * u); close() }, color)
                drawLine(color, p(6f, 5f), p(6f, 19f), 2.5f * u, StrokeCap.Round)
            }
            Icon.Next -> {
                drawPath(Path().apply { moveTo(5f * u, 5f * u); lineTo(16f * u, 12f * u); lineTo(5f * u, 19f * u); close() }, color)
                drawLine(color, p(18f, 5f), p(18f, 19f), 2.5f * u, StrokeCap.Round)
            }
            Icon.Plus -> {
                drawLine(color, p(12f, 5f), p(12f, 19f), 2f * u, StrokeCap.Round)
                drawLine(color, p(5f, 12f), p(19f, 12f), 2f * u, StrokeCap.Round)
            }
            Icon.Lock -> {
                drawRoundRect(color, p(5f, 11f), Size(14f * u, 10f * u), CornerRadius(2f * u), style = stroke)
                drawArc(color, 180f, 180f, false, p(8f, 4f), Size(8f * u, 8f * u), style = stroke)
            }
            // a bulb with an open bottom, and its base in two lines
            Icon.Bulb -> {
                drawArc(color, 125f, 290f, false, p(6f, 3f), Size(12f * u, 12f * u), style = stroke)
                drawLine(color, p(8.6f, 13.9f), p(9.5f, 17f), 2f * u, StrokeCap.Round)
                drawLine(color, p(15.4f, 13.9f), p(14.5f, 17f), 2f * u, StrokeCap.Round)
                drawLine(color, p(9.5f, 17f), p(14.5f, 17f), 2f * u, StrokeCap.Round)
                drawLine(color, p(10.5f, 21f), p(13.5f, 21f), 2f * u, StrokeCap.Round)
            }
            Icon.ChevronUp -> {
                drawLine(color, p(6f, 15f), p(12f, 9f), 2f * u, StrokeCap.Round)
                drawLine(color, p(12f, 9f), p(18f, 15f), 2f * u, StrokeCap.Round)
            }
            Icon.ChevronDown -> {
                drawLine(color, p(6f, 9f), p(12f, 15f), 2f * u, StrokeCap.Round)
                drawLine(color, p(12f, 15f), p(18f, 9f), 2f * u, StrokeCap.Round)
            }
            Icon.Gear -> {
                // eight teeth around a ring, with a hole in the middle
                val teeth = Path()
                for (i in 0 until 8) {
                    val c = i * 45f
                    fun at(deg: Float, r: Float): Offset {
                        val a = Math.toRadians(deg.toDouble())
                        return p(12f + r * kotlin.math.cos(a).toFloat(), 12f + r * kotlin.math.sin(a).toFloat())
                    }
                    listOf(at(c - 14f, 7.4f), at(c - 8f, 10f), at(c + 8f, 10f), at(c + 14f, 7.4f)).forEachIndexed { k, pt ->
                        if (i == 0 && k == 0) teeth.moveTo(pt.x, pt.y) else teeth.lineTo(pt.x, pt.y)
                    }
                }
                teeth.close()
                drawPath(teeth, color, style = Stroke(width = 1.8f * u, join = StrokeJoin.Round))
                drawCircle(color, 3f * u, p(12f, 12f), style = Stroke(width = 1.8f * u))
            }
            // half of it dark: how things look
            Icon.Contrast -> {
                drawCircle(color, 9f * u, p(12f, 12f), style = Stroke(width = 2f * u))
                drawArc(color, -90f, 180f, true, p(5f, 5f), Size(14f * u, 14f * u))
            }
            Icon.Globe -> {
                drawCircle(color, 9f * u, p(12f, 12f), style = stroke)
                drawOval(color, p(8f, 3f), Size(8f * u, 18f * u), style = Stroke(width = 1.6f * u))
                drawLine(color, p(3f, 12f), p(21f, 12f), 1.6f * u)
                drawLine(color, p(4.6f, 7.5f), p(19.4f, 7.5f), 1.4f * u)
                drawLine(color, p(4.6f, 16.5f), p(19.4f, 16.5f), 1.4f * u)
            }
            Icon.Info -> {
                drawCircle(color, 9f * u, p(12f, 12f), style = stroke)
                drawCircle(color, 1.3f * u, p(12f, 7.8f))
                drawLine(color, p(12f, 11f), p(12f, 17f), 2f * u, StrokeCap.Round)
            }
            Icon.Check -> {
                drawLine(color, p(5f, 12.5f), p(10f, 17.5f), 2.4f * u, StrokeCap.Round)
                drawLine(color, p(10f, 17.5f), p(19f, 7f), 2.4f * u, StrokeCap.Round)
            }
            Icon.Download -> {
                drawLine(color, p(12f, 4f), p(12f, 15f), 2f * u, StrokeCap.Round)
                drawLine(color, p(7f, 10f), p(12f, 15f), 2f * u, StrokeCap.Round)
                drawLine(color, p(12f, 15f), p(17f, 10f), 2f * u, StrokeCap.Round)
                drawLine(color, p(5f, 20f), p(19f, 20f), 2f * u, StrokeCap.Round)
            }
        }
    }
}

private fun DrawScope.arc(color: Color, stroke: Stroke, u: Float) {
    // microphone arc: M5 11 a7 7 0 0 0 14 0
    drawArc(color, 0f, 180f, false, Offset(5f * u, 4f * u), Size(14f * u, 14f * u), style = stroke)
}
