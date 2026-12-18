package app.rch.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MilitaryTech
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.rch.R
import app.rch.data.local.ActivityEntity
import app.rch.tracking.RecordingState
import app.rch.ui.common.appContainer
import app.rch.ui.history.ActivitiesScreen
import app.rch.ui.history.ActivityDetailScreen
import app.rch.ui.home.HomeScreen
import app.rch.ui.importer.ImportScreen
import app.rch.ui.medals.MedalCelebration
import app.rch.ui.medals.MedalsScreen
import app.rch.ui.record.RecordScreen
import app.rch.ui.record.RecoveryDialog
import app.rch.ui.settings.SettingsScreen
import app.rch.ui.share.ShareScreen
import app.rch.ui.share.ShareSubject
import app.rch.ui.stats.StatsScreen
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

private data class Tab(val route: Any, val routeClass: KClass<*>, @param:StringRes val label: Int, val icon: ImageVector)

private val leftTabs = listOf(
    Tab(HomeRoute, HomeRoute::class, R.string.tab_home, Icons.Outlined.Home),
    Tab(ActivitiesRoute, ActivitiesRoute::class, R.string.tab_activities, Icons.AutoMirrored.Outlined.List),
)
private val rightTabs = listOf(
    Tab(StatsRoute, StatsRoute::class, R.string.tab_stats, Icons.Outlined.BarChart),
    Tab(MedalsRoute, MedalsRoute::class, R.string.tab_medals, Icons.Outlined.MilitaryTech),
)

/** Four tabs with the Start button in the middle; recording and settings open over them. */
@Composable
fun AppNavHost() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showTabs = destination != null && (leftTabs + rightTabs).any { destination.hasRoute(it.routeClass) }
    val container = appContainer()
    val recorder = container.recorder
    val inbox = container.importInbox
    val openImport by inbox.openRequested.collectAsStateWithLifecycle()
    val celebrate by container.records.celebrate.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var unfinished by remember { mutableStateOf<ActivityEntity?>(null) }

    // Opened while recording (the app was closed from the recent apps, the service kept going):
    // straight to the recording. Otherwise look for a recording the phone stopped (SPEC §5.1).
    LaunchedEffect(Unit) {
        if (recorder.state.value != RecordingState.Idle) {
            nav.navigate(RecordRoute) { launchSingleTop = true }
        } else {
            unfinished = recorder.unfinished()
        }
    }

    // Files from "Open with" or "Share", or a tap on the import notification (SPEC §10.2).
    LaunchedEffect(openImport) {
        if (openImport) {
            nav.navigate(ImportRoute) { launchSingleTop = true }
            inbox.opened()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (showTabs) {
                val selected = (leftTabs + rightTabs).firstOrNull { destination?.hasRoute(it.routeClass) == true }?.routeClass
                TabBar(selected, onTab = { nav.navigateTab(it) }, onStart = { nav.navigate(RecordRoute) })
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = HomeRoute, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable<HomeRoute> {
                HomeScreen(
                    onSettings = { nav.navigate(SettingsRoute) },
                    onOpenActivity = { nav.navigate(ActivityDetailRoute(it)) },
                    onMedals = { nav.navigateTab(MedalsRoute) },
                    onImport = { nav.navigate(ImportRoute) },
                )
            }
            composable<ActivitiesRoute> {
                ActivitiesScreen(onOpen = { nav.navigate(ActivityDetailRoute(it)) }, onImport = { nav.navigate(ImportRoute) })
            }
            composable<StatsRoute> {
                StatsScreen(
                    onShare = { nav.navigate(ShareRoute(ShareSubject.Stats(it).encode())) },
                    onImport = { nav.navigate(ImportRoute) },
                )
            }
            composable<MedalsRoute> {
                MedalsScreen(
                    onOpenActivity = { nav.navigate(ActivityDetailRoute(it)) },
                    onShare = { nav.navigate(ShareRoute(ShareSubject.MedalOf(it.type.id).encode())) },
                    onImport = { nav.navigate(ImportRoute) },
                )
            }
            composable<RecordRoute> { RecordScreen(onClose = { nav.popBackStack() }) }
            composable<SettingsRoute> { SettingsScreen(onBack = { nav.popBackStack() }, onImport = { nav.navigate(ImportRoute) }) }
            composable<ImportRoute> { ImportScreen(onBack = { nav.popBackStack() }) }
            composable<ActivityDetailRoute> { entry ->
                ActivityDetailScreen(
                    entry.toRoute<ActivityDetailRoute>().id,
                    onBack = { nav.popBackStack() },
                    onShare = { nav.navigate(ShareRoute(ShareSubject.Activity(it).encode())) },
                )
            }
            composable<ShareRoute> { entry ->
                ShareScreen(entry.toRoute<ShareRoute>().subject, onBack = { nav.popBackStack() })
            }
        }
    }

    // New medals and records (SPEC §8), never over a recording, its summary or an import.
    val calm = destination != null && listOf(RecordRoute::class, ImportRoute::class, ShareRoute::class).none { destination.hasRoute(it) }
    if (celebrate.isNotEmpty() && calm && unfinished == null) {
        MedalCelebration(
            medals = celebrate,
            onShare = { medal ->
                container.records.celebrated()
                nav.navigate(ShareRoute(ShareSubject.MedalOf(medal.type.id).encode()))
            },
            onDismiss = { container.records.celebrated() },
        )
    }

    unfinished?.let { row ->
        RecoveryDialog(
            activity = row,
            onContinue = {
                unfinished = null
                scope.launch {
                    recorder.continueUnfinished(row)
                    nav.navigate(RecordRoute) { launchSingleTop = true }
                }
            },
            onSave = {
                unfinished = null
                scope.launch {
                    recorder.finishUnfinished(row)
                    nav.navigate(RecordRoute) { launchSingleTop = true }
                }
            },
            onDiscard = {
                unfinished = null
                scope.launch { recorder.discardUnfinished(row) }
            },
        )
    }
}

private fun NavHostController.navigateTab(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** The bottom bar; [selected] is the route class of the open tab. Also used by the debug preview. */
@Composable
internal fun TabBar(selected: KClass<*>?, onTab: (Any) -> Unit, onStart: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(72.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leftTabs.forEach { TabItem(it, selected, onTab) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Surface(
                        onClick = onStart,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(58.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.action_start), Modifier.size(30.dp))
                        }
                    }
                }
                rightTabs.forEach { TabItem(it, selected, onTab) }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TabItem(tab: Tab, open: KClass<*>?, onTab: (Any) -> Unit) {
    val selected = open == tab.routeClass
    val color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .weight(1f)
            .height(72.dp)
            .selectable(selected = selected, role = Role.Tab, onClick = { onTab(tab.route) }),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(tab.icon, contentDescription = null, tint = color)
        Text(stringResource(tab.label), color = color, fontSize = 11.sp, maxLines = 1)
    }
}
