package app.rch.ui.auth

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rch.R
import app.rch.data.SignInNotConfiguredException
import app.rch.data.attempt
import app.rch.data.messageRes
import app.rch.data.isNetwork
import app.rch.domain.Sport
import app.rch.ui.common.RchLogo
import app.rch.ui.common.appContainer
import app.rch.ui.common.icon
import app.rch.ui.common.label
import app.rch.ui.common.legalNotice
import app.rch.ui.theme.color
import kotlinx.coroutines.launch

/** Google sign-in, required once on the first start (SPEC §4.4). */
@Composable
fun SignInScreen() {
    val container = appContainer()
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var errorRes by remember { mutableIntStateOf(0) }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            RchLogo()
            Spacer(Modifier.height(28.dp))
            Text(
                stringResource(R.string.signin_title).uppercase(),
                style = MaterialTheme.typography.displaySmall,
                lineHeight = 46.sp,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.signin_tagline),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Sport.entries.forEach { SportRow(it) }
            }
            Spacer(Modifier.height(36.dp))
            Button(
                enabled = !busy && activity != null,
                onClick = {
                    val act = activity ?: return@Button
                    scope.launch {
                        busy = true
                        errorRes = 0
                        attempt { container.auth.signInWithGoogle(act) }.onFailure { e ->
                            errorRes = when {
                                e is SignInNotConfiguredException -> R.string.signin_not_configured
                                e.isNetwork() -> e.messageRes()
                                else -> R.string.signin_failed
                            }
                        }
                        busy = false
                    }
                },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(stringResource(R.string.signin_google), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
            }
            if (errorRes != 0) {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(errorRes),
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.signin_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                legalNotice(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SportRow(sport: Sport) {
    val accent = sport.color
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(shape = CircleShape, color = accent.copy(alpha = 0.16f), modifier = Modifier.size(40.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(sport.icon, contentDescription = null, tint = accent) }
        }
        Text(stringResource(sport.label), style = MaterialTheme.typography.titleMedium)
    }
}
