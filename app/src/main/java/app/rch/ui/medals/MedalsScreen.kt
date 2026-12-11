package app.rch.ui.medals

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.rch.R
import app.rch.ui.common.TabScreen

@Composable
fun MedalsScreen() {
    TabScreen(
        title = stringResource(R.string.tab_medals),
        placeholder = stringResource(R.string.medals_placeholder),
        phase = stringResource(R.string.coming_phase, 6),
    )
}
