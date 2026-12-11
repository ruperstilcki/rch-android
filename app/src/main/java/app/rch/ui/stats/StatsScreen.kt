package app.rch.ui.stats

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.rch.R
import app.rch.ui.common.TabScreen

@Composable
fun StatsScreen() {
    TabScreen(
        title = stringResource(R.string.tab_stats),
        placeholder = stringResource(R.string.stats_placeholder),
        phase = stringResource(R.string.coming_phase, 5),
    )
}
