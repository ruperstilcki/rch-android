package app.rch.ui.share

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.R
import app.rch.data.PrivacyZone
import app.rch.data.attempt
import app.rch.data.local.ActivityEntity
import app.rch.domain.LatLon
import app.rch.domain.Medal
import app.rch.domain.Polyline
import app.rch.domain.RoutePrivacy
import app.rch.domain.Sport
import app.rch.domain.Statistics
import app.rch.domain.StatsPeriod
import app.rch.domain.StatsReport
import app.rch.share.MapImage
import app.rch.share.ShareCard
import app.rch.share.ShareFiles
import app.rch.share.ShareFormat
import app.rch.share.ShareRenderer
import app.rch.share.ShareTemplate
import app.rch.share.ShareVisual
import app.rch.ui.common.appContainer
import app.rch.ui.record.appLocale
import app.rch.ui.stats.StatsSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** What a share screen is for, as one string for the navigation route. */
sealed interface ShareSubject {
    data class Activity(val id: String) : ShareSubject
    data class Stats(val selection: StatsSelection) : ShareSubject
    data class MedalOf(val id: String) : ShareSubject

    fun encode(): String = when (this) {
        is Activity -> "activity:$id"
        is Stats -> "stats:${selection.period}:${selection.anchor}:${selection.sport?.key ?: "all"}"
        is MedalOf -> "medal:$id"
    }

    companion object {
        fun decode(value: String): ShareSubject? {
            val parts = value.split(':')
            return when (parts.firstOrNull()) {
                "activity" -> parts.getOrNull(1)?.let(::Activity)
                "medal" -> parts.getOrNull(1)?.let(::MedalOf)
                "stats" -> runCatching {
                    Stats(StatsSelection(StatsPeriod.valueOf(parts[1]), LocalDate.parse(parts[2]), Sport.fromKey(parts[3])))
                }.getOrNull()
                else -> null
            }
        }
    }
}

/** The data behind an image, loaded once. */
private sealed interface Source {
    data class ActivityRoute(val row: ActivityEntity, val route: RoutePrivacy.Visible) : Source
    data class Period(val report: StatsReport) : Source
    data class MedalEarned(val medal: Medal) : Source
    data object Missing : Source
}

/** Sharing an activity, a period or a medal as an image (SPEC §9). */
@Composable
fun ShareScreen(subject: String, onBack: () -> Unit) {
    val container = appContainer()
    val profile by container.profile.profile.collectAsStateWithLifecycle()
    val privacyM = profile?.privacyZoneM ?: PrivacyZone.DEFAULT
    val source by produceState<Source?>(null, subject, privacyM) {
        value = withContext(Dispatchers.Default) {
            when (val s = ShareSubject.decode(subject)) {
                is ShareSubject.Activity -> {
                    val row = container.activities.observe(s.id).first()?.takeIf { it.deletedAt == null }
                    if (row == null) {
                        Source.Missing
                    } else {
                        val track = attempt { container.activities.track(row.id) }.getOrNull()
                            ?.groupBy { it.segment }?.values
                            ?.map { seg -> seg.map { LatLon(it.sample.lat, it.sample.lon) } }
                            ?.takeIf { r -> r.any { it.size >= 2 } }
                        val route = track ?: listOf(Polyline.decode(row.route))
                        Source.ActivityRoute(row, RoutePrivacy.hideEnds(route, privacyM))
                    }
                }
                is ShareSubject.Stats -> {
                    val zone = ZoneId.systemDefault()
                    val list = container.activities.activities.first()
                    val sel = s.selection
                    Source.Period(Statistics.report(list, sel.period, sel.anchor, LocalDate.now(zone), sel.sport, zone))
                }
                is ShareSubject.MedalOf -> {
                    val board = container.records.board.filterNotNull().first()
                    board.all.firstOrNull { it.type.id == s.id && it.isEarned }?.let { Source.MedalEarned(it) } ?: Source.Missing
                }
                null -> Source.Missing
            }
        }
    }
    val locale = appLocale
    val card = when (val s = source) {
        is Source.ActivityRoute -> activityCard(s.row, s.route, locale)
        is Source.Period -> statsCard(s.report, locale)
        is Source.MedalEarned -> medalCard(s.medal, locale)
        else -> null
    }
    ShareContent(
        card = card,
        missing = source == Source.Missing,
        privacyM = privacyM,
        onBack = onBack,
    )
}

/** The preview, the choice of template and size, and the buttons. Also used by the debug preview. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareContent(
    card: ShareCard?,
    missing: Boolean,
    privacyM: Int,
    onBack: () -> Unit,
    startTemplate: ShareTemplate = ShareTemplate.MAP,
    startFormat: ShareFormat = ShareFormat.STORY,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val renderer = remember { ShareRenderer(context) }
    val templates = when {
        card == null -> emptyList()
        card.hasRoute -> listOf(ShareTemplate.MAP, ShareTemplate.ROUTE, ShareTemplate.NUMBERS)
        else -> listOf(ShareTemplate.NUMBERS)
    }
    var chosen by rememberSaveable { mutableStateOf(startTemplate) }
    val template = chosen.takeIf { it in templates } ?: templates.firstOrNull() ?: ShareTemplate.NUMBERS
    var format by rememberSaveable { mutableStateOf(startFormat) }
    var busy by remember { mutableStateOf(false) }

    // The map is fetched once per card and size; switching templates only redraws.
    val map by produceState<MapResult?>(null, card, format) {
        value = null
        val c = card ?: return@produceState
        val route = (c.visual as? ShareVisual.Route)?.route
        value = if (route == null || !c.hasRoute) {
            MapResult(null)
        } else {
            val area = renderer.mapArea(c, format)
            MapResult(MapImage.snapshot(context, route, area.width().toInt(), area.height().toInt(), c.accent))
        }
    }
    val image by produceState<Bitmap?>(null, card, template, format, map) {
        value = null
        val c = card ?: return@produceState
        val m = map ?: if (template == ShareTemplate.MAP && c.hasRoute) return@produceState else MapResult(null)
        value = withContext(Dispatchers.Default) { renderer.render(c, template, format, m.bitmap) }
    }

    val chooserTitle = stringResource(R.string.share_chooser)
    val saved = stringResource(R.string.share_saved)
    val saveFailed = stringResource(R.string.share_save_failed)
    val noApp = stringResource(R.string.share_no_app)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.share_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (missing || card == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (missing) {
                    Text(
                        stringResource(R.string.share_missing),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(32.dp),
                    )
                } else {
                    CircularProgressIndicator()
                }
            }
            return@Scaffold
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
        ) {
            BoxWithConstraints(Modifier.weight(1f)) {
                // The preview leaves room for the choices below it, so short screens need no scrolling.
                val previewMax = (maxHeight - CONTROLS_HEIGHT).coerceAtLeast(PREVIEW_MIN)
                val previewWidth = maxWidth - 36.dp
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SharePreview(image, format, previewWidth, previewMax, transparent = template == ShareTemplate.ROUTE && card.hasRoute)

                    if (templates.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            templates.forEach { t ->
                                FilterChip(
                                    selected = template == t,
                                    onClick = { chosen = t },
                                    label = {
                                        Text(
                                            stringResource(
                                                when (t) {
                                                    ShareTemplate.MAP -> R.string.share_template_map
                                                    ShareTemplate.ROUTE -> R.string.share_template_route
                                                    ShareTemplate.NUMBERS -> R.string.share_template_numbers
                                                },
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ShareFormat.entries.forEachIndexed { i, f ->
                            SegmentedButton(
                                selected = format == f,
                                onClick = { format = f },
                                shape = SegmentedButtonDefaults.itemShape(i, ShareFormat.entries.size),
                            ) {
                                Text(stringResource(if (f == ShareFormat.STORY) R.string.share_format_story else R.string.share_format_square))
                            }
                        }
                    }
                    Notes(card, template, privacyM, mapMissing = template == ShareTemplate.MAP && map != null && map?.bitmap == null)
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (ShareFiles.canSave) {
                    OutlinedButton(
                        onClick = {
                            val bitmap = image ?: return@OutlinedButton
                            busy = true
                            scope.launch {
                                val ok = ShareFiles.save(context, bitmap)
                                busy = false
                                snackbar.showSnackbar(if (ok) saved else saveFailed)
                            }
                        },
                        enabled = image != null && !busy,
                        modifier = Modifier.weight(1f).height(52.dp),
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.share_save))
                    }
                }
                Button(
                    onClick = {
                        val bitmap = image ?: return@Button
                        busy = true
                        scope.launch {
                            val uri = ShareFiles.write(context, bitmap)
                            busy = false
                            try {
                                context.startActivity(ShareFiles.chooser(uri, chooserTitle))
                            } catch (_: ActivityNotFoundException) {
                                snackbar.showSnackbar(noApp)
                            }
                        }
                    },
                    enabled = image != null && !busy,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.share_send))
                }
            }
        }
    }
}

/** Template chips, format buttons and notes under the preview, with their gaps. */
private val CONTROLS_HEIGHT = 180.dp
private val PREVIEW_MIN = 240.dp

/** A map snapshot, or null when there was none to be had. */
private class MapResult(val bitmap: Bitmap?)

@Composable
private fun SharePreview(image: Bitmap?, format: ShareFormat, maxWidth: Dp, maxHeight: Dp, transparent: Boolean) {
    val shape = RoundedCornerShape(16.dp)
    val description = stringResource(R.string.share_preview_description)
    val ratio = format.width.toFloat() / format.height
    Box(
        Modifier
            .width(minOf(maxWidth * (if (format == ShareFormat.STORY) 0.62f else 0.86f), maxHeight * ratio))
            .aspectRatio(ratio)
            .clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        if (transparent) Checkerboard()
        if (image != null) {
            Image(image.asImageBitmap(), contentDescription = description, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        } else {
            if (!transparent) Canvas(Modifier.fillMaxSize()) { drawRect(Color(ShareRenderer.BG)) }
            CircularProgressIndicator()
        }
    }
}

/** Grey squares behind a transparent image, as image editors show it. */
@Composable
private fun Checkerboard() {
    Canvas(Modifier.fillMaxSize()) {
        val cell = 12.dp.toPx()
        drawRect(Color(0xFF3A3F47))
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else cell
            while (x < size.width) {
                drawRect(Color(0xFF2C3038), Offset(x, y), Size(cell, cell))
                x += 2 * cell
            }
            y += cell
            row++
        }
    }
}

/** Why the image looks as it does: privacy zone, no map without internet. */
@Composable
private fun Notes(card: ShareCard, template: ShareTemplate, privacyM: Int, mapMissing: Boolean) {
    val route = card.visual as? ShareVisual.Route ?: return
    val lines = buildList {
        if (template != ShareTemplate.NUMBERS) {
            when {
                !card.hasRoute && route.trimmed -> add(stringResource(R.string.share_privacy_all))
                route.trimmed -> add(stringResource(R.string.share_privacy, zoneLabel(privacyM)))
            }
        }
        if (mapMissing && card.hasRoute) add(stringResource(R.string.share_no_map))
    }
    lines.forEach {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun zoneLabel(meters: Int): String =
    if (meters >= 1000) stringResource(R.string.unit_km_int, meters / 1000) else stringResource(R.string.unit_m, meters)
