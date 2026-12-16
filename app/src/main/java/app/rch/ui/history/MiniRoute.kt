package app.rch.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.rch.domain.LatLon
import app.rch.domain.Polyline
import kotlin.math.cos
import kotlin.math.max

/**
 * The shape of a route without map tiles, for the list (SPEC §6): fast enough for hundreds of rows.
 * North is up and the proportions are true.
 */
@Composable
fun MiniRoute(route: String, color: Color, modifier: Modifier = Modifier) {
    val points = remember(route) { thin(Polyline.decode(route), MAX_DRAWN) }
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val pad = 6.dp.toPx()
        val north = points.maxOf { it.lat }
        val south = points.minOf { it.lat }
        val west = points.minOf { it.lon }
        val east = points.maxOf { it.lon }
        val xScale = cos(Math.toRadians((north + south) / 2))
        val spanX = max((east - west) * xScale, 1e-9)
        val spanY = max(north - south, 1e-9)
        val scale = minOf((size.width - 2 * pad) / spanX, (size.height - 2 * pad) / spanY)
        val offsetX = (size.width - spanX * scale) / 2
        val offsetY = (size.height - spanY * scale) / 2
        fun at(p: LatLon) = Offset(
            (offsetX + (p.lon - west) * xScale * scale).toFloat(),
            (offsetY + (north - p.lat) * scale).toFloat(),
        )
        val path = Path().apply {
            val first = at(points.first())
            moveTo(first.x, first.y)
            for (i in 1 until points.size) at(points[i]).let { lineTo(it.x, it.y) }
        }
        drawPath(path, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, radius = 3.dp.toPx(), center = at(points.first()))
    }
}

private fun thin(points: List<LatLon>, max: Int): List<LatLon> {
    if (points.size <= max) return points
    val step = points.size.toDouble() / max
    return List(max) { points[(it * step).toInt()] } + points.last()
}

private const val MAX_DRAWN = 200
