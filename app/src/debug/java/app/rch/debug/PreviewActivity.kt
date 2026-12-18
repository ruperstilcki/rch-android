package app.rch.debug

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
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
 * screen: home, stats, medals, celebrate; period (stats): WEEK, MONTH, YEAR, ALL; sport: run, ride,
 * hike; light: true for the light theme.
 */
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
        setContent { RchTheme(!light) { Preview(screen, period, sport) } }
    }
}

@Composable
private fun Preview(screen: String, startPeriod: StatsPeriod, startSport: Sport?) {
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
