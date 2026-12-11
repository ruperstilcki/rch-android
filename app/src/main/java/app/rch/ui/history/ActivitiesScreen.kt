package app.rch.ui.history

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.rch.R
import app.rch.ui.common.TabScreen

@Composable
fun ActivitiesScreen() {
    TabScreen(
        title = stringResource(R.string.tab_activities),
        placeholder = stringResource(R.string.activities_placeholder),
        phase = stringResource(R.string.coming_phases, 3, 4),
    )
}
