package app.rch

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.data.ThemeMode
import app.rch.ui.navigation.AuthGate
import app.rch.ui.theme.RchTheme

class MainActivity : ComponentActivity() {

    // Android 12 and older get the in-app language here; 13+ uses the per-app locale (AppLocale).
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        val settings = (application as RchApp).container.settings
        // Not again when the activity is recreated, as for a language change.
        if (savedInstanceState == null) handle(intent)
        setContent {
            val mode by settings.theme.collectAsStateWithLifecycle()
            val dark = when (mode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            LaunchedEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(style, style)
            }
            RchTheme(dark) { AuthGate() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** GPX, TCX and FIT files from "Open with" and "Share" (SPEC §10.2), or the import notification. */
    private fun handle(intent: Intent?) {
        val inbox = (application as RchApp).container.importInbox
        if (intent?.action == ACTION_OPEN_IMPORT) {
            inbox.receive(emptyList())
            return
        }
        val uris = when (intent?.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        // Only what another app hands over, never a file of RCH's own.
        val outside = uris.filter { it.scheme == "content" && it.authority?.startsWith(packageName) == false }
        if (outside.isNotEmpty()) inbox.receive(outside)
    }

    companion object {
        const val ACTION_OPEN_IMPORT = "app.rch.action.OPEN_IMPORT"
    }
}
