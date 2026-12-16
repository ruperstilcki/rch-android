package app.rch.ui.record

import android.view.Gravity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.rch.BuildConfig
import app.rch.domain.LatLon
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Point

/**
 * The route on an OpenFreeMap map (SPEC §5.1). While recording it follows [position] and only
 * zooms; on the summary ([follow] false) it shows the whole route and can be moved freely.
 */
@Composable
fun RouteMap(
    route: List<List<LatLon>>,
    position: LatLon?,
    color: Color,
    follow: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val styleUrl = BuildConfig.MAP_STYLE_URL.ifEmpty { if (dark) STYLE_DARK else STYLE_LIGHT }
    val paddingPx = with(LocalDensity.current) { FIT_PADDING_DP.dp.roundToPx() }
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var centered by remember { mutableStateOf(false) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(styleUrl) {
        style = null
        mapView.getMapAsync { m ->
            map = m
            m.uiSettings.apply {
                setCompassEnabled(!follow)
                setRotateGesturesEnabled(!follow)
                setTiltGesturesEnabled(false)
                setScrollGesturesEnabled(!follow)
                setLogoGravity(Gravity.BOTTOM or Gravity.START)
            }
            m.setStyle(Style.Builder().fromUri(styleUrl)) { s ->
                s.addSource(GeoJsonSource(ROUTE))
                s.addLayer(
                    LineLayer(ROUTE, ROUTE).withProperties(
                        PropertyFactory.lineColor(color.toArgb()),
                        PropertyFactory.lineWidth(5f),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ),
                )
                s.addSource(GeoJsonSource(POSITION))
                s.addLayer(
                    CircleLayer(POSITION, POSITION).withProperties(
                        PropertyFactory.circleColor(color.toArgb()),
                        PropertyFactory.circleRadius(7f),
                        PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
                        PropertyFactory.circleStrokeWidth(2.5f),
                    ),
                )
                style = s
            }
        }
    }

    LaunchedEffect(style, route) {
        val s = style ?: return@LaunchedEffect
        val lines = route.filter { it.size >= 2 }.map { segment -> segment.map { Point.fromLngLat(it.lon, it.lat) } }
        s.getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(MultiLineString.fromLngLats(lines))
        if (!follow && !centered) {
            centered = true
            map?.moveCamera(fitRoute(route.flatten(), paddingPx) ?: return@LaunchedEffect)
        }
    }

    LaunchedEffect(style, position) {
        val s = style ?: return@LaunchedEffect
        val source = s.getSourceAs<GeoJsonSource>(POSITION) ?: return@LaunchedEffect
        val here = position
        if (here == null) {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return@LaunchedEffect
        }
        source.setGeoJson(Point.fromLngLat(here.lon, here.lat))
        if (follow) {
            val target = LatLng(here.lat, here.lon)
            if (centered) {
                map?.easeCamera(CameraUpdateFactory.newLatLng(target), EASE_MS)
            } else {
                centered = true
                map?.moveCamera(CameraUpdateFactory.newLatLngZoom(target, FOLLOW_ZOOM))
            }
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun fitRoute(points: List<LatLon>, paddingPx: Int) = when {
    points.isEmpty() -> null
    else -> {
        val north = points.maxOf { it.lat }
        val south = points.minOf { it.lat }
        val east = points.maxOf { it.lon }
        val west = points.minOf { it.lon }
        if (north - south < MIN_SPAN_DEG && east - west < MIN_SPAN_DEG) {
            CameraUpdateFactory.newLatLngZoom(LatLng((north + south) / 2, (east + west) / 2), FOLLOW_ZOOM)
        } else {
            CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(north, east, south, west), paddingPx)
        }
    }
}

private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
private const val ROUTE = "rch-route"
private const val POSITION = "rch-position"
private const val FOLLOW_ZOOM = 16.0
private const val EASE_MS = 800
private const val FIT_PADDING_DP = 32
private const val MIN_SPAN_DEG = 0.0005
