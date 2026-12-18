package app.rch.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import app.rch.R
import app.rch.domain.LatLon
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a [ShareCard] into a bitmap (SPEC §9), as in the design ("RCH: predlog izgleda", Share):
 * the logo and date on top, the map, route, chart or medal in the middle, and the numbers at the
 * bottom. Plain android.graphics, so it runs off the main thread and needs no window.
 */
class ShareRenderer(context: Context) {

    private val oswald: Typeface = ResourcesCompat.getFont(context, R.font.oswald) ?: Typeface.DEFAULT_BOLD
    private val sans = Typeface.create("sans-serif", Typeface.NORMAL)
    private val sansBold = Typeface.create("sans-serif", Typeface.BOLD)

    /**
     * The image for [card]. [template] matters only for a card with a route; [map] is the map
     * behind the route for [ShareTemplate.MAP], or null to draw the route without one.
     */
    fun render(card: ShareCard, template: ShareTemplate, format: ShareFormat, map: Bitmap?): Bitmap {
        val w = format.width
        val h = format.height
        val bitmap = createBitmap(w, h)
        val canvas = Canvas(bitmap)
        val m = Metrics.of(format)
        val sticker = template == ShareTemplate.ROUTE && card.hasRoute
        if (!sticker) canvas.drawColor(BG)

        val centered = when (card.visual) {
            is ShareVisual.Route -> template == ShareTemplate.NUMBERS || !card.hasRoute
            is ShareVisual.Badge, ShareVisual.None -> true
            is ShareVisual.Bars -> false
        }
        val numbersOnly = centered && card.visual !is ShareVisual.Badge

        if (numbersOnly) {
            // The numbers alone, big and in the middle.
            val block = layoutBottom(card, m, w, centered = true, bigSize = m.numbersBig)
            val top = m.headerBottom
            val shift = ((h - top - block.height) / 2f + top - block.top) - m.numbersLift
            drawBottom(canvas, card, block, shift, shadow = false)
        } else {
            val block = layoutBottom(card, m, w, centered, bigSize = m.big)
            val area = RectF(0f, m.headerBottom, w.toFloat(), block.top - m.visualGap)
            when (val visual = card.visual) {
                is ShareVisual.Route -> if (sticker) {
                    drawRoute(canvas, visual.route, inset(area, m.routeInset), Color.WHITE, m.stickerLine, glow = 0f, shadow = true)
                } else {
                    drawMap(canvas, visual, area, map, card.accent, m)
                }
                is ShareVisual.Bars -> drawBars(canvas, visual, inset(area, m.pad, m.pad * 0.6f), m)
                is ShareVisual.Badge -> drawBadge(canvas, visual, area)
                ShareVisual.None -> Unit
            }
            drawBottom(canvas, card, block, 0f, shadow = sticker)
        }
        drawHeader(canvas, card, m, w, shadow = sticker)
        return bitmap
    }

    /** Where the map goes on the image of [card], so [MapImage] can be asked for exactly that size. */
    fun mapArea(card: ShareCard, format: ShareFormat): RectF {
        val m = Metrics.of(format)
        val block = layoutBottom(card, m, format.width, centered = false, bigSize = m.big)
        return RectF(0f, m.headerBottom, format.width.toFloat(), block.top - m.visualGap)
    }

    // Header: three bars in the sport colors, "RCH" and the date.

    private fun drawHeader(canvas: Canvas, card: ShareCard, m: Metrics, w: Int, shadow: Boolean) {
        val k = m.k
        val baseline = m.headerTop + 16 * 3 * k
        val barW = 12 * k
        val gap = 6 * k
        val colors = intArrayOf(RUN, RIDE, HIKE)
        val heights = floatArrayOf(21f, 33f, 48f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (shadow) paint.setShadowLayer(8 * k, 0f, 2 * k, SHADOW)
        var x = m.pad
        colors.forEachIndexed { i, c ->
            paint.color = c
            canvas.drawRoundRect(x, baseline - heights[i] * k, x + barW, baseline, 3 * k, 3 * k, paint)
            x += barW + gap
        }
        val logo = text(oswald, 51 * k, TEXT, weight = 700, spacingEm = 0.12f, shadow = shadow)
        canvas.drawText("RCH", x + 18 * k, baseline, logo)
        if (card.date.isNotEmpty()) {
            val date = text(sans, 36 * k, if (shadow) TEXT else MUTED, shadow = shadow).apply { textAlign = Paint.Align.RIGHT }
            canvas.drawText(card.date, w - m.pad, baseline, date)
        }
    }

    // Bottom block: eyebrow, big number with its unit, subtitle, a row of numbers.

    private class Line(val text: String, val paint: Paint, val x: Float, val baseline: Float)

    private class Block(val lines: List<Line>, val top: Float, val bottom: Float) {
        val height: Float get() = bottom - top
    }

    private fun layoutBottom(card: ShareCard, m: Metrics, w: Int, centered: Boolean, bigSize: Float): Block {
        val k = m.k
        val width = w - 2 * m.pad
        val lines = mutableListOf<Line>()
        val bottom = m.height - m.bottomPad
        var y = bottom
        val align = if (centered) Paint.Align.CENTER else Paint.Align.LEFT
        val left = m.pad
        val mid = w / 2f

        if (card.stats.isNotEmpty()) {
            val value = text(oswald, m.statValue, TEXT, weight = 500)
            val label = text(sans, m.statLabel, MUTED, spacingEm = 0.09f)
            val labels = card.stats.map { it.label.uppercase() }
            // Shrink the row until it fits.
            fun columns() = card.stats.indices.map { i -> max(value.measureText(card.stats[i].value), label.measureText(labels[i])) }
            var cols = columns()
            while (cols.sum() + m.statGap * (cols.size - 1) > width && value.textSize > 20) {
                value.textSize *= 0.94f
                label.textSize *= 0.94f
                cols = columns()
            }
            val labelBaseline = y
            val valueBaseline = labelBaseline - capHeight(label) - 22 * k
            var x = if (centered) mid - (cols.sum() + m.statGap * (cols.size - 1)) / 2 else left
            card.stats.forEachIndexed { i, s ->
                val cx = if (centered) x + cols[i] / 2 else x
                lines += Line(s.value, Paint(value).apply { textAlign = align }, cx, valueBaseline)
                lines += Line(labels[i], Paint(label).apply { textAlign = align }, cx, labelBaseline)
                x += cols[i] + m.statGap
            }
            y = valueBaseline - capHeight(value) - 84 * k
        }

        card.subtitle?.let { sub ->
            val paint = text(sans, m.subtitle, MUTED).apply { textAlign = align }
            val fitted = ellipsize(sub, paint, width)
            lines += Line(fitted, paint, if (centered) mid else left, y)
            y -= capHeight(paint) + 40 * k
        }

        if (card.big.isNotEmpty()) {
            val big = text(oswald, bigSize, TEXT, weight = 600)
            val unit = text(oswald, m.unit, MUTED, weight = 400)
            val unitGap = if (card.unit.isEmpty()) 0f else 22 * k
            fun total() = big.measureText(card.big) + unitGap + (if (card.unit.isEmpty()) 0f else unit.measureText(card.unit))
            while (total() > width && big.textSize > 30) {
                big.textSize *= 0.95f
                unit.textSize *= 0.95f
            }
            val start = if (centered) mid - total() / 2 else left
            lines += Line(card.big, big, start, y)
            if (card.unit.isNotEmpty()) lines += Line(card.unit, unit, start + big.measureText(card.big) + unitGap, y)
            y -= capHeight(big) + 44 * k
        }

        if (card.eyebrow.isNotEmpty()) {
            val paint = text(sansBold, m.eyebrow, card.accent, spacingEm = 0.15f).apply { textAlign = align }
            val fitted = ellipsize(card.eyebrow.uppercase(), paint, width)
            lines += Line(fitted, paint, if (centered) mid else left, y)
            y -= capHeight(paint)
        }
        return Block(lines, y, bottom)
    }

    private fun drawBottom(canvas: Canvas, card: ShareCard, block: Block, shift: Float, shadow: Boolean) {
        block.lines.forEach { line ->
            val paint = if (shadow) Paint(line.paint).apply {
                setShadowLayer(10f, 0f, 3f, SHADOW)
                if (color == MUTED) color = TEXT
            } else line.paint
            canvas.drawText(line.text, line.x, line.baseline + shift, paint)
        }
    }

    // Middle: map, route, chart or medal.

    private fun drawMap(canvas: Canvas, visual: ShareVisual.Route, area: RectF, map: Bitmap?, accent: Int, m: Metrics) {
        if (map != null) {
            canvas.drawBitmap(map, null, area, Paint(Paint.FILTER_BITMAP_FLAG))
            // Soft edges into the background, so the map does not end in a hard line.
            val fadeTop = 90 * m.k
            val fadeBottom = 260 * m.k
            val paint = Paint()
            paint.shader = LinearGradient(0f, area.top, 0f, area.top + fadeTop, BG, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawRect(area.left, area.top, area.right, area.top + fadeTop, paint)
            paint.shader = LinearGradient(0f, area.bottom - fadeBottom, 0f, area.bottom, Color.TRANSPARENT, BG, Shader.TileMode.CLAMP)
            canvas.drawRect(area.left, area.bottom - fadeBottom, area.right, area.bottom + 1, paint)
            val credit = text(sans, 22 * m.k, MUTED).apply {
                textAlign = Paint.Align.RIGHT
                alpha = 170
            }
            canvas.drawText(MAP_CREDIT, area.right - m.pad, area.bottom - 8 * m.k, credit)
        } else {
            drawRoute(canvas, visual.route, inset(area, m.routeInset), accent, m.line, glow = m.glow, shadow = false)
        }
    }

    /** The route without a map: north up, true proportions, fitted into [box]. */
    private fun drawRoute(canvas: Canvas, route: List<List<LatLon>>, box: RectF, color: Int, width: Float, glow: Float, shadow: Boolean) {
        val segments = route.filter { it.size >= 2 }
        val all = segments.flatten()
        if (all.size < 2) return
        val north = all.maxOf { it.lat }
        val south = all.minOf { it.lat }
        val west = all.minOf { it.lon }
        val east = all.maxOf { it.lon }
        val xScale = cos(Math.toRadians((north + south) / 2))
        val spanX = max((east - west) * xScale, 1e-9)
        val spanY = max(north - south, 1e-9)
        val scale = min(box.width() / spanX, box.height() / spanY)
        val offsetX = box.left + (box.width() - spanX * scale) / 2
        val offsetY = box.top + (box.height() - spanY * scale) / 2
        val path = Path()
        segments.forEach { segment ->
            thin(segment).forEachIndexed { i, p ->
                val x = (offsetX + (p.lon - west) * xScale * scale).toFloat()
                val y = (offsetY + (north - p.lat) * scale).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }
        if (glow > 0) {
            paint.strokeWidth = glow
            paint.alpha = 46
            canvas.drawPath(path, paint)
            paint.alpha = 255
        }
        paint.strokeWidth = width
        if (shadow) paint.setShadowLayer(width * 0.8f, 0f, width * 0.2f, SHADOW)
        canvas.drawPath(path, paint)
    }

    private fun drawBars(canvas: Canvas, bars: ShareVisual.Bars, box: RectF, m: Metrics) {
        val n = bars.buckets.size
        if (n == 0) return
        val labelPaint = text(oswald, 30 * m.k, MUTED, weight = 400).apply { textAlign = Paint.Align.CENTER }
        val labelSpace = capHeight(labelPaint) + 26 * m.k
        val chart = RectF(box.left, box.top, box.right, box.bottom - labelSpace)
        val totals = bars.buckets.map { it.sum() }
        val top = max(totals.maxOrNull() ?: 0.0, 1e-9)
        val slot = chart.width() / n
        val barW = slot * if (n > 20) 0.62f else 0.56f
        val radius = min(barW / 2, 10 * m.k)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // A baseline, and empty buckets as small dots on it.
        paint.color = LINE
        canvas.drawRect(chart.left, chart.bottom - 2 * m.k, chart.right, chart.bottom, paint)
        bars.buckets.forEachIndexed { i, values ->
            val cx = chart.left + slot * (i + 0.5f)
            var y = chart.bottom
            val total = values.sum()
            if (total <= 0) return@forEachIndexed
            // Stack from the bottom; only the top piece gets rounded corners.
            val lastIndex = values.indexOfLast { it > 0 }
            values.forEachIndexed { s, v ->
                if (v <= 0) return@forEachIndexed
                val hgt = (v / top * chart.height()).toFloat()
                paint.color = bars.colors[s]
                val rect = RectF(cx - barW / 2, y - hgt, cx + barW / 2, y)
                if (s == lastIndex) {
                    canvas.drawRoundRect(rect, radius, radius, paint)
                    canvas.drawRect(rect.left, max(rect.top + radius, rect.bottom - radius), rect.right, rect.bottom, paint)
                } else {
                    canvas.drawRect(rect, paint)
                }
                y -= hgt
            }
        }
        bars.labels.forEachIndexed { i, label ->
            if (label.isEmpty()) return@forEachIndexed
            canvas.drawText(label, chart.left + slot * (i + 0.5f), box.bottom, labelPaint)
        }
    }

    private fun drawBadge(canvas: Canvas, badge: ShareVisual.Badge, area: RectF) {
        val d = min(area.width() * 0.62f, area.height() * 0.78f)
        val cx = area.centerX()
        val cy = area.centerY()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Glow, tinted fill, ring.
        val glow = min(d * 0.85f, area.width() / 2)
        paint.shader = RadialGradient(
            cx, cy, glow,
            intArrayOf(withAlpha(badge.color, 80), withAlpha(badge.color, 28), Color.TRANSPARENT),
            floatArrayOf(0.5f * d / glow, 0.75f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, glow, paint)
        paint.shader = null
        paint.color = blend(badge.color, BG, 0.22f)
        canvas.drawCircle(cx, cy, d / 2, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d * 0.05f
        paint.color = badge.color
        canvas.drawCircle(cx, cy, d / 2 - paint.strokeWidth / 2, paint)
        paint.style = Paint.Style.FILL
        if (badge.text != null) {
            val t = text(oswald, d * 0.36f, badge.color, weight = 600).apply { textAlign = Paint.Align.CENTER }
            while (t.measureText(badge.text) > d * 0.66f && t.textSize > 10) t.textSize *= 0.95f
            canvas.drawText(badge.text, cx, cy + capHeight(t) / 2, t)
        } else if (badge.icon != null) {
            val size = d * 0.44f
            val path = Path(badge.icon)
            path.transform(Matrix().apply {
                setScale(size / 24f, size / 24f)
                postTranslate(cx - size / 2, cy - size / 2)
            })
            paint.color = badge.color
            canvas.drawPath(path, paint)
        }
    }

    // Helpers.

    private fun text(face: Typeface, size: Float, color: Int, weight: Int = 0, spacingEm: Float = 0f, shadow: Boolean = false): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face
            textSize = size
            this.color = color
            letterSpacing = spacingEm
            if (weight > 0 && face === oswald) fontVariationSettings = "'wght' $weight"
            if (shadow) setShadowLayer(8f, 0f, 2f, SHADOW)
        }

    private fun capHeight(paint: Paint): Float {
        val bounds = Rect()
        paint.getTextBounds("H8", 0, 2, bounds)
        return bounds.height().toFloat()
    }

    private fun ellipsize(text: String, paint: Paint, width: Float): String =
        TextUtils.ellipsize(text, paint as? TextPaint ?: TextPaint(paint), width, TextUtils.TruncateAt.END).toString()

    private fun inset(r: RectF, dx: Float, dy: Float = dx) = RectF(r.left + dx, r.top + dy, r.right - dx, r.bottom - dy)

    private fun thin(points: List<LatLon>): List<LatLon> {
        if (points.size <= MAX_POINTS) return points
        val step = points.size.toDouble() / MAX_POINTS
        return List(MAX_POINTS) { points[(it * step).toInt()] } + points.last()
    }

    /**
     * Sizes in pixels. The story follows the design (360 × 640, three times larger); the square
     * post uses smaller type so the map keeps room. [k] scales gaps and strokes.
     */
    private class Metrics(
        val height: Float,
        val k: Float,
        val pad: Float,
        val headerTop: Float,
        val headerBottom: Float,
        val eyebrow: Float,
        val big: Float,
        val numbersBig: Float,
        val numbersLift: Float,
        val unit: Float,
        val subtitle: Float,
        val statValue: Float,
        val statLabel: Float,
        val statGap: Float,
        val bottomPad: Float,
        val visualGap: Float,
    ) {
        val routeInset get() = 110 * k
        val line get() = 15 * k
        val glow get() = 42 * k
        val stickerLine get() = 21 * k

        companion object {
            fun of(format: ShareFormat) = when (format) {
                ShareFormat.STORY -> Metrics(
                    height = 1920f, k = 1f, pad = 72f, headerTop = 66f, headerBottom = 162f,
                    eyebrow = 39f, big = 252f, numbersBig = 336f, numbersLift = 40f, unit = 78f, subtitle = 40f,
                    statValue = 78f, statLabel = 33f, statGap = 78f, bottomPad = 96f, visualGap = 40f,
                )
                ShareFormat.SQUARE -> Metrics(
                    height = 1080f, k = 0.8f, pad = 60f, headerTop = 50f, headerBottom = 130f,
                    eyebrow = 32f, big = 176f, numbersBig = 260f, numbersLift = 0f, unit = 58f, subtitle = 34f,
                    statValue = 60f, statLabel = 27f, statGap = 64f, bottomPad = 64f, visualGap = 24f,
                )
            }
        }
    }

    companion object {
        const val BG = 0xFF0B0D10.toInt()
        private const val TEXT = 0xFFF2F4F7.toInt()
        private const val MUTED = 0xFFC9CFD8.toInt()
        private const val LINE = 0xFF2A2F37.toInt()
        private const val SHADOW = 0x8C000000.toInt()
        const val RUN = 0xFF3BE08A.toInt()
        const val RIDE = 0xFF3BA7FF.toInt()
        const val HIKE = 0xFFFFB020.toInt()
        const val NEUTRAL = 0xFFE6E9EE.toInt()
        private const val MAX_POINTS = 2000

        /** OpenFreeMap's terms: credit OpenFreeMap, OpenMapTiles and OpenStreetMap. */
        const val MAP_CREDIT = "OpenFreeMap © OpenMapTiles © OpenStreetMap"

        private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

        private fun blend(color: Int, background: Int, amount: Float): Int {
            fun mix(a: Int, b: Int) = (a * amount + b * (1 - amount)).toInt()
            return Color.rgb(
                mix(Color.red(color), Color.red(background)),
                mix(Color.green(color), Color.green(background)),
                mix(Color.blue(color), Color.blue(background)),
            )
        }
    }
}
