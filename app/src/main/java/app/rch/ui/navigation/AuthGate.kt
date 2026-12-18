package app.rch.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.R
import app.rch.data.Account
import app.rch.data.Backend
import app.rch.data.attempt
import app.rch.ui.auth.SignInScreen
import app.rch.ui.common.appContainer
import kotlinx.coroutines.launch

/**
 * What the user sees before the app proper (SPEC §4.4): "server not set up", the sign-in screen,
 * or the app. Kept outside the NavHost so these screens never sit in the back stack.
 */
@Composable
fun AuthGate() {
    if (!Backend.isConfigured) {
        NotConfiguredScreen()
        return
    }
    val container = appContainer()
    val account by container.auth.account.collectAsStateWithLifecycle(Account.Loading)
    when (val a = account) {
        Account.Loading -> Surface(Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        Account.SignedOut -> SignInScreen()
        is Account.SignedIn -> {
            // Creates the profile on the first sign-in; offline it waits for the next start.
            // Then the activities: send what waits, download what changed elsewhere (SPEC §11).
            LaunchedEffect(a.userId) {
                attempt { container.profile.ensureExists(a.userId, a.name) }
                container.applicationScope.launch { container.activities.sync() }
                container.records.start()
            }
            AppNavHost()
        }
    }
}

@Composable
private fun NotConfiguredScreen() {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Outlined.CloudOff, contentDescription = null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.not_configured_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.not_configured_text, "firebase.projectId, firebase.appId, firebase.apiKey", "local.properties"),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
