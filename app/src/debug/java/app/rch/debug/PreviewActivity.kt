package app.rch.debug

import app.rch.data.PrivacyZone
import app.rch.domain.Polyline
import app.rch.domain.RoutePrivacy
import app.rch.share.ShareFormat
import app.rch.share.ShareTemplate
import app.rch.ui.record.appLocale
import app.rch.ui.share.ShareContent
import app.rch.ui.share.activityCard
import app.rch.ui.share.medalCard
import app.rch.ui.share.statsCard
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import app.rch.AppLocale
import app.rch.domain.Medals
import app.rch.domain.Sport
import app.rch.domain.Statistics
import app.rch.domain.StatsPeriod
import app.rch.ui.home.HomeContent
import app.rch.ui.medals.MedalCelebration
import app.rch.ui.medals.MedalsContent
import app.rch.ui.navigation.HomeRoute
import app.rch.ui.navigation.MedalsRoute
import app.rch.ui.navigation.StatsRoute
import app.rch.ui.navigation.TabBar
import app.rch.ui.record.autoTitle
import app.rch.ui.stats.StatsContent
import app.rch.ui.theme.RchTheme
import java.time.LocalDate
import java.time.ZoneId

/**
 * Debug builds only: the app's screens with [DemoData], no account and no server.
 *
 *     adb shell am start -n app.rch/.debug.PreviewActivity --es screen stats --es period MONTH
 *
 * screen: home, stats, medals, celebrate, share; period (stats): WEEK, MONTH, YEAR, ALL; sport: run,
 * ride, hike; light: true for the light theme. For share: of = activity, stats or medal (medal: a
 * medal id, as pr.run.5000), template = MAP, ROUTE or NUMBERS, format = STORY or SQUARE.
 */
/** What the share preview shows. */
private data class ShareDemo(val of: String, val medal: String, val template: ShareTemplate, val format: ShareFormat)

class PreviewActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val light = intent.getStringExtra("light") == "true"
        val bars = if (light) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen") ?: "home"
        val period = intent.getStringExtra("period")?.let { StatsPeriod.valueOf(it) } ?: StatsPeriod.MONTH
        val sport = intent.getStringExtra("sport")?.let { Sport.fromKey(it) }
        val share = ShareDemo(
            of = intent.getStringExtra("of") ?: "activity",
            medal = intent.getStringExtra("medal") ?: "pr.run.5000",
            template = intent.getStringExtra("template")?.let { ShareTemplate.valueOf(it) } ?: ShareTemplate.MAP,
            format = intent.getStringExtra("format")?.let { ShareFormat.valueOf(it) } ?: ShareFormat.STORY,
        )
        setContent { RchTheme(!light) { Preview(screen, period, sport, share) } }
    }
}

@Composable
private fun Preview(screen: String, startPeriod: StatsPeriod, startSport: Sport?, share: ShareDemo) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val resources = LocalResources.current
    val demo = remember {
        val d = DemoData.create(today)
        DemoData.Demo(d.activities.map { it.copy(title = autoTitle(resources, Sport.fromKey(it.sport)!!, it.startTime)) }, d.efforts)
    }
    val board = remember { Medals.board(Medals.prepare(demo.activities, demo.efforts, zone), today) }
    var period by remember { mutableStateOf(startPeriod) }
    var sport by remember { mutableStateOf(startSport) }
    var anchor by remember { mutableStateOf(today) }
    var tab by remember { mutableStateOf(screen) }

    if (tab == "recording") {
        // A run in the city, 7.4 km in: numbers as they look mid-run.
        val run = remember { demo.activities.first { it.sport == Sport.RUN.key && it.route != null && it.place == "Ada Ciganlija" } }
        val points = remember { Polyline.decode(run.route!!) }
        val part = remember { points.take((points.size * 0.53).toInt().coerceAtLeast(2)) }
        val stats = remember {
            app.rch.domain.RecordingStats(
                distanceM = 7_420.0, elapsedMs = 2_356_000, activeMs = 2_331_000, movingMs = 2_295_000,
                currentSpeed = 3.31, avgSpeed = 7_420.0 / 2_295.0, maxSpeed = 4.4,
                ascentM = 64.0, altitudeM = 118.0, minAltM = 76.0, maxAltM = 131.0,
                steps = 6_810, cadence = 172.0, avgCadence = 170.0,
            )
        }
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) { app.rch.ui.record.RecordingScreen(
            state = app.rch.tracking.RecordingState.Active(
                activityId = "demo", sport = Sport.RUN, startTime = System.currentTimeMillis() - 2_356_000,
                stats = stats, route = listOf(part), position = part.last(), gps = app.rch.tracking.GpsSignal.GOOD,
            ),
            onPause = {}, onResume = {}, onFinish = {},
        ) }
        return
    }
    if (tab == "licenses") {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) { app.rch.ui.common.LicensesDialog(onDismiss = {}) }
        return
    }
    if (tab == "share") {
        val locale = appLocale
        val card = when (share.of) {
            "stats" -> statsCard(remember { Statistics.report(demo.activities, startPeriod, today, today, startSport, zone) }, locale)
            "medal" -> medalCard(board.all.first { it.type.id == share.medal }, locale)
            else -> {
                val row = remember { demo.activities.filter { (startSport == null || it.sport == startSport.key) && it.route.isNotEmpty() }.maxBy { it.startTime } }
                val route = remember(row) { RoutePrivacy.hideEnds(listOf(Polyline.decode(row.route)), PrivacyZone.DEFAULT) }
                activityCard(row, route, locale)
            }
        }
        ShareContent(card, missing = false, privacyM = PrivacyZone.DEFAULT, onBack = {}, startTemplate = share.template, startFormat = share.format)
        return
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            val selected = when (tab) {
                "stats" -> StatsRoute::class
                "medals", "celebrate" -> MedalsRoute::class
                else -> HomeRoute::class
            }
            TabBar(selected, onTab = { route ->
                tab = when (route) {
                    StatsRoute -> "stats"
                    MedalsRoute -> "medals"
                    else -> "home"
                }
            }, onStart = {})
        },
    ) { padding ->
        val modifier = Modifier.padding(padding).consumeWindowInsets(padding)
        androidx.compose.foundation.layout.Box(modifier) {
            when (tab) {
                "stats" -> {
                    val report = remember(period, sport, anchor) { Statistics.report(demo.activities, period, anchor, today, sport, zone) }
                    StatsContent(
                        activities = demo.activities,
                        report = report,
                        today = today,
                        onPeriod = { period = it; anchor = today },
                        onSport = { sport = it },
                        onShift = { anchor = Statistics.shift(period, anchor, it) },
                        onShare = {},
                        onImport = {},
                    )
                }
                "medals", "celebrate" -> {
                    MedalsContent(board, 0, onOpenActivity = {}, onShare = {}, onImport = {})
                    if (tab == "celebrate") {
                        val medals = listOfNotNull(board.records.getValue(Sport.RUN).firstOrNull { it.isEarned })
                        MedalCelebration(medals, onShare = {}, onDismiss = { tab = "medals" })
                    }
                }
                else -> {
                    val week = remember { Statistics.report(demo.activities, StatsPeriod.WEEK, today, today, null, zone) }
                    HomeContent(
                        name = "Ana",
                        activities = demo.activities,
                        week = week,
                        board = board,
                        today = today,
                        onSettings = {},
                        onOpenActivity = {},
                        onMedals = { tab = "medals" },
                        onImport = {},
                    )
                }
            }
        }
    }
}
