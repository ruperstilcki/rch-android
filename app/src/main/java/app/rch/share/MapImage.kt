package app.rch.share

import android.content.Context
import android.graphics.Bitmap
import app.rch.BuildConfig
import app.rch.domain.LatLon
import app.rch.domain.distanceM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Point
import kotlin.coroutines.resume
import kotlin.math.cos

/**
 * The map behind a shared route (SPEC §9): an OpenFreeMap snapshot with the route drawn in it,
 * framed on what the privacy zone left. Null without internet or when it takes too long; the
 * image then shows the route alone.
 */
object MapImage {

    suspend fun snapshot(context: Context, route: List<List<LatLon>>, width: Int, height: Int, color: Int): Bitmap? {
        val segments = route.filter { it.size >= 2 }
        if (segments.isEmpty() || width <= 0 || height <= 0) return null
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(TIMEOUT_MS) { take(context.applicationContext, segments, width, height, color) }
        }
    }

    private suspend fun take(context: Context, route: List<List<LatLon>>, width: Int, height: Int, color: Int): Bitmap? =
        suspendCancellableCoroutine { cont ->
            MapLibre.getInstance(context)
            val lines = MultiLineString.fromLngLats(route.map { s -> s.map { Point.fromLngLat(it.lon, it.lat) } })
            val style = Style.Builder()
                .fromUri(BuildConfig.MAP_STYLE_URL.ifEmpty { STYLE_DARK })
                .withSource(GeoJsonSource(SOURCE, lines))
                .withLayer(
                    LineLayer(GLOW, SOURCE).withProperties(
                        PropertyFactory.lineColor(color),
                        PropertyFactory.lineWidth(42f / RATIO),
                        PropertyFactory.lineOpacity(0.22f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ),
                )
                .withLayer(
                    LineLayer(LINE, SOURCE).withProperties(
                        PropertyFactory.lineColor(color),
                        PropertyFactory.lineWidth(15f / RATIO),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ),
                )
            val pad = (110 / RATIO).toInt()
            val options = MapSnapshotter.Options((width / RATIO).toInt(), (height / RATIO).toInt())
                .withPixelRatio(RATIO)
                .withStyleBuilder(style)
                .withRegion(bounds(route.flatten()))
                .withPadding(pad, pad, pad, pad)
                .withLogo(false)
                .withAttribution(false)
            val snapshotter = MapSnapshotter(context, options)
            cont.invokeOnCancellation { snapshotter.cancel() }
            snapshotter.start(
                { snapshot -> if (cont.isActive) cont.resume(snapshot.bitmap) },
                { _ -> if (cont.isActive) cont.resume(null) },
            )
        }

    /** The route's box, at least [MIN_SPAN_M] across, so a short route is not zoomed in to the street. */
    private fun bounds(points: List<LatLon>): LatLngBounds {
        var north = points.maxOf { it.lat }
        var south = points.minOf { it.lat }
        var east = points.maxOf { it.lon }
        var west = points.minOf { it.lon }
        val midLat = (north + south) / 2
        val tall = distanceM(LatLon(north, west), LatLon(south, west))
        if (tall < MIN_SPAN_M) {
            val grow = (MIN_SPAN_M - tall) / 2 / METERS_PER_DEGREE
            north += grow
            south -= grow
        }
        val wide = distanceM(LatLon(midLat, west), LatLon(midLat, east))
        if (wide < MIN_SPAN_M) {
            val grow = (MIN_SPAN_M - wide) / 2 / (METERS_PER_DEGREE * cos(Math.toRadians(midLat)))
            east += grow
            west -= grow
        }
        return LatLngBounds.Builder().include(LatLng(north, east)).include(LatLng(south, west)).build()
    }

    private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
    private const val SOURCE = "share-route"
    private const val GLOW = "share-route-glow"
    private const val LINE = "share-route-line"
    private const val RATIO = 2.5f
    private const val TIMEOUT_MS = 15_000L
    private const val MIN_SPAN_M = 600.0
    private const val METERS_PER_DEGREE = 111_320.0
}
