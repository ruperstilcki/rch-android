package app.rch.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.R
import app.rch.ui.common.Avatar
import app.rch.ui.common.ComingSoonCard
import app.rch.ui.common.RchLogo
import app.rch.ui.common.ScreenTitle
import app.rch.ui.common.appContainer

@Composable
fun HomeScreen(onSettings: () -> Unit) {
    val profile by appContainer().profile.profile.collectAsStateWithLifecycle()
    val profileLabel = stringResource(R.string.home_profile)

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RchLogo(Modifier.weight(1f))
            Avatar(
                profile?.displayName.orEmpty(),
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onSettings)
                    .semantics { contentDescription = profileLabel },
            )
        }
        ScreenTitle(stringResource(R.string.home_week_title))
        ComingSoonCard(stringResource(R.string.home_placeholder), stringResource(R.string.coming_phase, 5))
    }
}
